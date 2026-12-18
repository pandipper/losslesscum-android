package com.tazztone.losslesscut.domain.usecase

import com.tazztone.losslesscut.domain.di.IoDispatcher
import com.tazztone.losslesscut.domain.model.*
import com.tazztone.losslesscut.domain.model.ExportPlanner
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
    /**
     * One file that was written, with the source ranges it contains.
     *
     * The ranges are what subtitle slicing needs: a sidecar has to be cut with exactly the segments
     * that went into *that* file, otherwise the cues of file 1 leak into file 2's timeline.
     */
    public data class ExportedFile(
        val uri: String,
        val fileName: String,
        val ranges: List<LongRange>,
        val durationMs: Long
    )

    public sealed class Result {
        public data class Success(
            val count: Int,
            val outputUris: List<String> = emptyList(),
            val files: List<ExportedFile> = emptyList(),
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
        val deleteOriginalAfterExport: Boolean = false,
        val numberRules: List<String> = emptyList(),
        val standardizeFileNames: Boolean = true,
        val withSubtitle: Boolean = false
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
            writeGroups(params).collect { emit(it) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(Result.Failure(describe("Export aborted", e)))
        }
    }.flowOn(ioDispatcher)

    /**
     * Writes one file per [ExportGroup].
     *
     * A group of one segment is a plain cut; a group of several is a merge of just those segments.
     * Both paths share the naming and cleanup logic, which is why they are no longer two separate
     * flows: the old split meant grouped exports fell back to one-file-per-segment.
     */
    private fun writeGroups(params: Params): Flow<Result> = flow {
        val groups = ExportPlanner.plan(params.clips, params.mergeSegments)
        if (groups.isEmpty()) {
            emit(Result.Failure("No tracks found to cut"))
            return@flow
        }

        val extension = if (!params.keepVideo) "m4a" else "mp4"
        val nameOwner = params.clips.getOrNull(params.selectedClipIndex)
            ?: params.clips.first()
        val names = OutputNaming(
            extension = extension,
            combinedBaseName = nameOwner.fileName.substringBeforeLast("."),
            combined = params.mergeSegments,
            rules = params.numberRules,
            standardize = params.standardizeFileNames
        )
        val subFolder = ExportPlanner.subFolderFor(params.withSubtitle)

        val createdUris = mutableListOf<String>()
        val files = mutableListOf<ExportedFile>()
        val errors = mutableListOf<String>()

        try {
            for ((index, group) in groups.withIndex()) {
                currentCoroutineContext().ensureActive()
                val progress = ((index.toFloat() / groups.size) * 100).toInt()
                val clip = params.clips[group.clipIndex]
                emit(Result.Progress(progress, Result.Phase.SavingSegment(index + 1, groups.size)))

                val fileName = names.next(clip.fileName, group)
                val outputUri = repository.createMediaOutputUri(fileName, !params.keepVideo, subFolder)
                if (outputUri == null) {
                    // Name the file and the likely cause. "Failed to create output file" alone
                    // told the user nothing: the usual reason is a custom export folder whose SAF
                    // grant no longer permits writing, and that is fixable from Settings.
                    errors.add(
                        "Failed to create output file for segment ${index + 1} " +
                            "($fileName): the export folder is not writable"
                    )
                    continue
                }
                createdUris.add(outputUri)

                val result = writeGroup(params, clip, group, outputUri)
                result.fold(
                    onSuccess = {
                        // Providers may rename on collision; the sidecar must follow the name
                        // the video actually got, not the one that was requested.
                        val actualName = repository.getDisplayName(outputUri) ?: fileName
                        names.markUsed(fileName)
                        names.markUsed(actualName)
                        files += ExportedFile(
                            uri = outputUri,
                            fileName = actualName,
                            ranges = group.segments.map { it.startMs..it.endMs },
                            durationMs = group.durationMs
                        )
                    },
                    onFailure = { error -> errors.add(describe("Segment ${index + 1} failed", error)) }
                )
            }

            if (errors.isEmpty() && files.isNotEmpty()) {
                emit(
                    Result.Success(
                        count = files.size,
                        outputUris = files.map { it.uri },
                        files = files,
                        deleteOriginalAfterExport = params.deleteOriginalAfterExport,
                        sourceUris = params.clips.map { it.uri }.distinct()
                    )
                )
            } else if (errors.isNotEmpty()) {
                emit(failureWithCleanup(errors.joinToString("\n"), createdUris))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            cleanupOutputs(createdUris)
            throw e
        } catch (e: Exception) {
            cleanupOutputs(createdUris)
            throw e
        }
    }

    /**
     * Writes one group into [outputUri].
     *
     * The return type is spelled `kotlin.Result` on purpose: this class declares its own nested
     * `Result` for the export stream, and an unqualified `Result<String>` here resolves to that one
     * and fails to compile.
     *
     * Combined mode always goes through the merge pipeline, even when it happens to hold a single
     * segment: the two pipelines differ in how they treat the source rotation and the track set, and
     * silently switching a "merge everything" export onto the cut path would change its output.
     */
    private suspend fun writeGroup(
        params: Params,
        clip: MediaClip,
        group: ExportGroup,
        outputUri: String
    ): kotlin.Result<String> {
        if (!params.mergeSegments && group.segments.size == 1) {
            val segment = group.segments.first()
            return repository.executeLosslessCut(
                clip.uri, outputUri, segment.startMs, segment.endMs,
                params.keepAudio, params.keepVideo,
                params.rotationOverride ?: clip.rotation, params.selectedTracks
            )
        }
        // The merge path wants one clip per segment: the muxer reads each entry as an independent
        // span of its own source file.
        val pieces = group.segments.map { clip.copy(segments = listOf(it)) }
        return repository.executeLosslessMerge(
            outputUri, pieces, params.keepAudio, params.keepVideo,
            params.rotationOverride, params.selectedTracks
        )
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

    /**
     * Names each output file.
     *
     * Combined mode keeps `<clip>_merged.<ext>`, a single segment gets the timecode suffix. Names
     * already handed out in this run are avoided even when the provider cannot list the just-
     * created file yet (MediaStore hides pending rows), and the storage layer additionally resolves
     * collisions against files that were in the target folder before this export.
     */
    private class OutputNaming(
        private val extension: String,
        private val combinedBaseName: String,
        private val combined: Boolean,
        private val rules: List<String>,
        private val standardize: Boolean
    ) {
        private val used = mutableSetOf<String>()

        fun next(clipFileName: String, group: ExportGroup): String {
            val candidate = when {
                combined -> ExportFileNaming.mergedFileName(
                    sourceFileName = "$combinedBaseName.$extension",
                    rules = rules,
                    extension = extension,
                    standardize = standardize
                )
                group.segments.size > 1 -> ExportFileNaming.mergedFileName(
                    sourceFileName = clipFileName,
                    rules = rules,
                    extension = extension,
                    standardize = standardize
                )
                else -> {
                    val segment = group.segments.first()
                    ExportFileNaming.segmentFileName(
                        sourceFileName = clipFileName,
                        rules = rules,
                        extension = extension,
                        startMs = segment.startMs,
                        endMs = segment.endMs,
                        standardize = standardize
                    )
                }
            }
            return ExportFileNaming.uniqueName(candidate, used)
        }

        /** Records the name a file actually ended up with, which may differ from the requested one. */
        fun markUsed(fileName: String) {
            used.add(fileName)
        }
    }

    private companion object {
        /** Bounded so a self-referential or pathological chain cannot build an endless message. */
        private const val MAX_CAUSE_DEPTH = 5
    }
}
