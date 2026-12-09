package com.tazztone.losslesscut.data

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.documentfile.provider.DocumentFile
import com.tazztone.losslesscut.domain.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Writes a text report describing a failed export into the user's granted working directory.
 *
 * The export path is the one place where a failure can be genuinely opaque: `MediaMuxer` reports
 * problems through a nested exception whose message is often empty, and the device may be running
 * a codec the source does not agree with. Without a report the only options were "connect adb" or
 * "guess".
 *
 * The report goes into `<working directory>/diagnostics/` through SAF, the same tree the user
 * already granted for input and output. That means it is visible in their file manager next to the
 * clips, needs no second permission, and never enters the gallery (SAF writes do not go through
 * MediaStore). If the working directory grant is missing or unwritable, the report is skipped — a
 * diagnostic must never make a failed export worse by crashing.
 */
@Singleton
class ExportDiagnostics @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val preferences: AppPreferences,
    private val workingDirectoryStore: WorkingDirectoryStore,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {

    /**
     * Persists a report for [failure] into the granted working directory and returns its URI.
     *
     * Every field is best-effort: a report is worth having even if half of it is missing, so each
     * probe is individually guarded rather than aborting the whole file.
     */
    suspend fun writeReport(
        failure: String,
        settings: ExportSettingsSnapshot,
        clip: ClipSnapshot?
    ): Uri? = withContext(ioDispatcher) {
        runCatching {
            val root = workingDirectoryStore.getTreeUri()
                ?.let { DocumentFile.fromTreeUri(context, it) }
                ?.takeIf { it.exists() && it.canWrite() }
                ?: return@withContext null

            val dir = root.findFile(REPORT_DIR_NAME)
                ?.takeIf { it.isDirectory }
                ?: root.createDirectory(REPORT_DIR_NAME)
                ?: return@withContext null

            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val report = dir.createFile("text/plain", "export-failure-$stamp.txt")
                ?: return@withContext null

            context.contentResolver.openOutputStream(report.uri)?.use { out ->
                out.write(render(failure, settings, clip, stamp).toByteArray(Charsets.UTF_8))
            } ?: return@withContext null

            // Keep the newest handful only; a stuck export would otherwise fill storage silently.
            dir.listFiles()
                ?.filter { it.name?.startsWith(REPORT_PREFIX) == true }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(MAX_REPORTS)
                ?.forEach { it.delete() }

            report.uri
        }.getOrNull()
    }

    /**
     * Renders the report.
     *
     * Plain `key: value` lines, not JSON: the audience is a human reading it in a mail client or
     * pasting it into a chat, and the failure text itself is multi-line.
     */
    private suspend fun render(
        failure: String,
        settings: ExportSettingsSnapshot,
        clip: ClipSnapshot?,
        stamp: String
    ): String = buildString {
        appendLine("LosslessCum export failure report")
        appendLine("generated: $stamp")
        appendLine("version: ${BuildConfigVersion.NAME} (${BuildConfigVersion.CODE})")
        appendLine()
        appendLine("=== device ===")
        appendLine("manufacturer: ${Build.MANUFACTURER}")
        appendLine("model: ${Build.MODEL}")
        appendLine("android: ${Build.VERSION.RELEASE} (api ${Build.VERSION.SDK_INT})")
        appendLine("abi: ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine()
        appendLine("=== export request ===")
        appendLine("keepVideo: ${settings.keepVideo}")
        appendLine("keepAudio: ${settings.keepAudio}")
        appendLine("mergeSegments: ${settings.mergeSegments}")
        appendLine("rotationOverride: ${settings.rotationOverride ?: "none"}")
        appendLine("selectedTracks: ${settings.selectedTracks ?: "all"}")
        appendLine("deleteOriginal: ${settings.deleteOriginalAfterExport}")
        appendLine("segments: ${settings.segmentCount}")
        appendLine()
        appendLine("=== source clip ===")
        if (clip == null) {
            appendLine("(clip unavailable)")
        } else {
            appendLine("name: ${clip.fileName}")
            appendLine("durationMs: ${clip.durationMs}")
            appendLine("size: ${clip.width}x${clip.height}")
            appendLine("rotation: ${clip.rotation}")
            appendLine("fps: ${clip.fps}")
            appendLine("videoMime: ${clip.videoMime ?: "none"}")
            appendLine("audioMime: ${clip.audioMime ?: "none"}")
            appendLine("audio: ${clip.sampleRate} Hz / ${clip.channelCount} ch")
            appendLine("isAudioOnly: ${clip.isAudioOnly}")
        }
        appendLine()
        appendLine("=== output targets ===")
        val customOutput = runCatching { preferences.customOutputUriFlow.first() }.getOrNull()
        appendLine("customOutputUri: ${customOutput ?: "none (MediaStore default)"}")
        if (customOutput != null) {
            // The single most common cause of "Failed to create output file": the grant still
            // exists as a string but the provider no longer allows writing through it.
            val doc = runCatching { DocumentFile.fromTreeUri(context, Uri.parse(customOutput)) }.getOrNull()
            appendLine("outputCanWrite: ${doc?.canWrite() ?: false}")
            appendLine("outputExists: ${doc?.exists() ?: false}")
        }
        appendLine("archiveTreeUri: ${workingDirectoryStore.getArchiveTreeUri() ?: "none"}")
        appendLine("workingDirectory: ${workingDirectoryStore.getTreeUri() ?: "none"}")
        appendLine()
        appendLine("=== failure ===")
        appendLine(failure)
    }

    /** Immutable copy of the export request, so the report does not hold a ViewModel reference. */
    data class ExportSettingsSnapshot(
        val keepVideo: Boolean,
        val keepAudio: Boolean,
        val mergeSegments: Boolean,
        val rotationOverride: Int?,
        val selectedTracks: List<Int>?,
        val deleteOriginalAfterExport: Boolean,
        val segmentCount: Int
    )

    /** Immutable copy of the source clip properties that matter for muxing. */
    data class ClipSnapshot(
        val fileName: String,
        val durationMs: Long,
        val width: Int,
        val height: Int,
        val rotation: Int,
        val fps: Float,
        val videoMime: String?,
        val audioMime: String?,
        val sampleRate: Int,
        val channelCount: Int,
        val isAudioOnly: Boolean
    )

    private companion object {
        /** Folder created inside the granted working directory. */
        const val REPORT_DIR_NAME = "diagnostics"
        const val REPORT_PREFIX = "export-failure-"
        /** Reports kept on disk; older ones are pruned so a repeated failure cannot fill storage. */
        const val MAX_REPORTS = 10
    }
}

/**
 * Version numbers for the report.
 *
 * `core:data` does not depend on the `:app` BuildConfig, and adding that dependency for two strings
 * would invert the module graph. The app writes the real values in through [buildConfigValues] at
 * startup instead.
 */
object BuildConfigVersion {
    @Volatile
    var NAME: String = "unknown"

    @Volatile
    var CODE: Int = 0

    fun provide(name: String, code: Int) {
        NAME = name
        CODE = code
    }
}
