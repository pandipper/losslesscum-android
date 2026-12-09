package com.tazztone.losslesscut.domain.usecase

import com.tazztone.losslesscut.domain.di.IoDispatcher
import com.tazztone.losslesscut.domain.model.*
import com.tazztone.losslesscut.domain.repository.IVideoEditingRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import javax.inject.Inject

public class ExportUseCase @Inject constructor(
    private val repository: IVideoEditingRepository,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    public sealed class Result {
        public data class Success(
            val count: Int,
            val outputUris: List<String> = emptyList(),
            val deleteOriginalAfterExport: Boolean = false,
            val sourceUris: List<String> = emptyList()
        ) : Result()
        /**
         * [error] is the whole diagnostic chain, newline separated, most specific line first.
         * [headline] is what a toast can actually show; the rest goes to the log.
         */
        public data class Failure(val error: String) : Result() {
            public val headline: String get() = error.lineSequence().firstOrNull().orEmpty()
        }
        /**
         * Progress tick. [phase] names the stage; the UI turns it into localized text, because the
         * domain module is pure JVM and cannot hold string resources. Previously this carried a
         * hardcoded English sentence, which leaked into the otherwise translated UI.
         */
        public data class Progress(val percentage: Int, val phase: Phase) : Result()

        public sealed class Phase {
            /**
             * Emitted before the first byte of work, so the overlay has something to say during the
             * window where a failure can still be immediate. Without it the first frame of the
             * progress screen is an untitled spinner and a fast failure looks like "nothing
             * happened".
             */
            public object Preparing : Phase()
            public object Merging : Phase()
            public data class SavingSegment(val index: Int, val total: Int) : Phase()
        }
    }

    public data class Params(
        val clips: List<MediaClip>,
        val selectedClipIndex: Int,
        val keepAudio: Boolean,
        val keepVideo: Boolean,
        val rotationOverride: Int?,
        val mergeSegments: Boolean,
        val selectedTracks: List<Int>? = null,
        val deleteOriginalAfterExport: Boolean = false
    )

    public fun execute(params: Params): Flow<Result> = flow {
        try {
            // Emitted before anything else can fail. A segment export that dies in the muxer
            // finishes in milliseconds, and without a first tick the progress overlay never got a
            // frame: the user saw the editor again and a bare toast, which reads as "the export
            // button does nothing". One emission up front makes the sequence visible.
            emit(Result.Progress(0, Result.Phase.Preparing))
            if (params.clips.isEmpty()) {
                emit(Result.Failure("No clips to export"))
                return@flow
            }
            if (params.selectedClipIndex !in params.clips.indices) {
                emit(Result.Failure("Selected clip index is invalid"))
                return@flow
            }
            if (params.mergeSegments) {
                mergeSegments(params).collect { emit(it) }
            } else {
                cutSegments(params).collect { emit(it) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(Result.Failure(describe("Export aborted", e)))
        }
    }.flowOn(ioDispatcher)

    private fun mergeSegments(params: Params): Flow<Result> = flow {
        val segments = params.clips.flatMap { clip ->
            clip.segments.filter { it.action == SegmentAction.KEEP }
                .map { seg -> clip.copy(segments = listOf(seg)) }
        }

        if (segments.isEmpty()) {
            emit(Result.Failure("No tracks found to merge"))
            return@flow
        }

        emit(Result.Progress(0, Result.Phase.Merging))
        
        val firstClip = params.clips[params.selectedClipIndex]
        val extension = if (!params.keepVideo) "m4a" else "mp4"
        val baseName = firstClip.fileName.substringBeforeLast(".")
        val outputUri = repository.createMediaOutputUri("${baseName}_merged.$extension", !params.keepVideo)

        if (outputUri == null) {
            emit(Result.Failure("Failed to create output file"))
            return@flow
        }

        try {
            val result = repository.executeLosslessMerge(
                outputUri, segments, params.keepAudio, params.keepVideo,
                params.rotationOverride, params.selectedTracks
            )

            val sourceUris = params.clips.map { it.uri }.distinct()
            result.fold(
                onSuccess = {
                    emit(
                        Result.Success(
                            count = 1,
                            outputUris = listOf(outputUri),
                            deleteOriginalAfterExport = params.deleteOriginalAfterExport,
                            sourceUris = sourceUris
                        )
                    )
                },
                onFailure = {
                    emit(failureWithCleanup(describe("Merge failed", it), listOf(outputUri)))
                }
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            cleanupOutputs(listOf(outputUri))
            throw e
        } catch (e: Exception) {
            cleanupOutputs(listOf(outputUri))
            throw e
        }
    }

    private fun cutSegments(params: Params): Flow<Result> = flow {
        val selectedClip = params.clips[params.selectedClipIndex]
        val segments = selectedClip.segments.filter { it.action == SegmentAction.KEEP }

        if (segments.isEmpty()) {
            emit(Result.Failure("No tracks found to cut"))
            return@flow
        }

        var successCount = 0
        val outputUris = mutableListOf<String>()
        val createdOutputUris = mutableListOf<String>()
        val errors = mutableListOf<String>()

        try {
            for ((index, segment) in segments.withIndex()) {
                currentCoroutineContext().ensureActive()
                val progress = ((index.toFloat() / segments.size) * 100).toInt()
                emit(Result.Progress(progress, Result.Phase.SavingSegment(index + 1, segments.size)))

                val extension = if (!params.keepVideo) "m4a" else "mp4"
                val timeSuffix = "_${TimeUtils.formatFilenameDuration(segment.startMs)}" +
                        "-${TimeUtils.formatFilenameDuration(segment.endMs)}"
                val baseName = selectedClip.fileName.substringBeforeLast(".")
                val outputUri = repository.createMediaOutputUri("$baseName$timeSuffix.$extension", !params.keepVideo)

                if (outputUri == null) {
                    // Name the file and the likely cause. "Failed to create output file" alone
                    // told the user nothing: the usual reason is a custom export folder whose SAF
                    // grant no longer permits writing, and that is fixable from Settings.
                    errors.add(
                        "Failed to create output file for segment ${index + 1} " +
                            "($baseName$timeSuffix.$extension): the export folder is not writable"
                    )
                    continue
                }
                createdOutputUris.add(outputUri)

                val result = repository.executeLosslessCut(
                    selectedClip.uri, outputUri, segment.startMs, segment.endMs,
                    params.keepAudio, params.keepVideo,
                    params.rotationOverride ?: selectedClip.rotation, params.selectedTracks
                )
                result.fold(
                    onSuccess = {
                        outputUris.add(outputUri)
                        successCount++
                    },
                    onFailure = { errors.add(describe("Segment ${index + 1} failed", it)) }
                )
            }

            if (errors.isEmpty() && successCount > 0) {
                emit(
                    Result.Success(
                        count = successCount,
                        outputUris = outputUris,
                        deleteOriginalAfterExport = params.deleteOriginalAfterExport,
                        sourceUris = listOf(selectedClip.uri)
                    )
                )
            } else if (errors.isNotEmpty()) {
                emit(failureWithCleanup(errors.joinToString("\n"), createdOutputUris))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            cleanupOutputs(createdOutputUris)
            throw e
        } catch (e: Exception) {
            cleanupOutputs(createdOutputUris)
            throw e
        }
    }

    private suspend fun failureWithCleanup(message: String, outputUris: List<String>): Result.Failure {
        val cleanupFailures = cleanupOutputs(outputUris)
        return if (cleanupFailures.isEmpty()) {
            Result.Failure(message)
        } else {
            Result.Failure("$message\nFailed to clean up output: ${cleanupFailures.joinToString()}")
        }
    }

    /**
     * Flattens [t] and its cause chain into one newline-separated diagnostic block.
     *
     * A bare `exception.message` was the reason a failed export could only report "Segment 1
     * failed": the muxer wraps the real reason one or two levels down, and `IOException` from
     * MediaMuxer often carries a null message while its cause says everything. Keeping the chain
     * (plus the exception class, which is the part that is never empty) is what makes the report
     * actionable. The first line stays short enough for a toast; [Result.Failure.headline] picks
     * it out.
     */
    private fun describe(prefix: String, t: Throwable): String = buildString {
        append(prefix).append(": ")
        append(t.describeSelf())
        var cause = t.cause
        var depth = 0
        while (cause != null && cause !== t && depth < MAX_CAUSE_DEPTH) {
            append('\n')
            append("  caused by ")
            append(cause.describeSelf())
            cause = cause.cause
            depth++
        }
    }

    private fun Throwable.describeSelf(): String {
        val type = this::class.java.simpleName.ifBlank { "Exception" }
        val message = message?.takeIf { it.isNotBlank() }
        return if (message == null) type else "$type: $message"
    }

    private suspend fun cleanupOutputs(outputUris: List<String>): List<String> = withContext(NonCancellable) {
        outputUris.distinct().filterNot { repository.deleteOutput(it) }
    }

    private companion object {
        /** Bounded so a self-referential or pathological chain cannot build an endless message. */
        private const val MAX_CAUSE_DEPTH = 5
    }
}
