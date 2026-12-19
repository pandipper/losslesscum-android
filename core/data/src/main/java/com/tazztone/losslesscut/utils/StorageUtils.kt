package com.tazztone.losslesscut.utils

import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.documentfile.provider.DocumentFile
import com.tazztone.losslesscut.data.AppPreferences
import com.tazztone.losslesscut.domain.model.ExportFileNaming
import dagger.hilt.android.qualifiers.ApplicationContext
import com.tazztone.losslesscut.domain.di.IoDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

sealed class MediaDeletionResult {
    data class Success(val removedUris: List<Uri>) : MediaDeletionResult()
    data class RequiresPermissionPrompt(
        val intentSender: IntentSender,
        val mediaStoreUris: List<Uri>,
        val deferredDocumentUris: List<Uri>
    ) : MediaDeletionResult()
    data class Failed(
        val exception: Throwable,
        val removedUris: List<Uri>,
        val remainingUris: List<Uri>
    ) : MediaDeletionResult()
}

@Singleton
class StorageUtils @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val preferences: AppPreferences,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {

    suspend fun getFileName(uri: Uri): String = withContext(ioDispatcher) {
        var name = "video.mp4"
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    name = cursor.getString(0) ?: "video.mp4"
                }
            }
        name
    }

    /**
     * Display name of the document behind [uri], or null when the provider does not report one.
     *
     * Subtitle sidecars use the name the provider actually assigned, which may differ from the
     * requested one when the target folder already had a file with that name.
     */
    suspend fun getDisplayNameOrNull(uri: Uri): String? = withContext(ioDispatcher) {
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    /**
     * Byte size of the document behind [uri], or 0 when the provider does not report one.
     *
     * Feeds the "storage saved" statistic. A provider is free to omit `COLUMN_SIZE` (some cloud
     * providers do), and that must read as "unknown" rather than as a zero-byte file: a zero here
     * would quietly inflate the saved-space total by the size of the whole source.
     */
    suspend fun getFileSize(uri: Uri): Long = withContext(ioDispatcher) {
        runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else 0L
                } ?: 0L
        }.getOrDefault(0L)
    }


    /**
     * Creates the output document for an export.
     *
     * Two completely different mechanisms, and the difference is user-visible:
     *
     * - **Custom folder (SAF tree)**: `DocumentFile.createFile` writes straight into the granted
     *   folder. Nothing is inserted into MediaStore, so the result does **not** appear in the
     *   gallery — which is exactly what someone archiving raw footage wants. The trade-off is that
     *   the file is only reachable through a file manager, not through Photos.
     * - **No custom folder**: a MediaStore row in `Movies/LosslessCut` (or `Music/…` for audio),
     *   created pending and finalized after the muxer finishes. This one *does* show up in the
     *   gallery, because that is what a default export should do.
     *
     * When [subFolder] is set, the file is created inside that child folder (created on demand).
     * A name collision in the target folder is resolved with `_1`, `_2`, ... before the extension
     * instead of overwriting or letting the provider invent its own name.
     *
     * A `.nomedia` file is deliberately not used: it only affects the scanner's directory walk, and
     * under SAF several providers refuse to create it at all, so it cannot be relied on. Choosing
     * the SAF branch is the reliable way to stay out of the gallery.
     */
    suspend fun createMediaOutputUri(
        fileName: String,
        isAudioOnly: Boolean,
        suffix: String? = null,
        subFolder: String? = null
    ): Uri? {
        val baseName = fileName.substringBeforeLast(".")
        val extension = fileName.substringAfterLast(".", "mp4")
        val finalFileName = if (suffix != null) "${baseName}${suffix}.${extension}" else fileName
        val mimeType = if (isAudioOnly) "audio/mp4" else "video/mp4"

        val customUriString = preferences.customOutputUriFlow.first()
        if (customUriString != null) {
            return createCustomOutput(customUriString, finalFileName, mimeType, subFolder)
        }

        val resolver = context.contentResolver
        val collection = if (isAudioOnly) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
        }

        val basePath = if (isAudioOnly) {
            Environment.DIRECTORY_MUSIC + "/LosslessCut"
        } else {
            Environment.DIRECTORY_MOVIES + "/LosslessCut"
        }
        val relativePath = if (subFolder.isNullOrBlank()) {
            basePath
        } else {
            "$basePath/$subFolder"
        }

        // MediaStore resolves duplicates by appending " (1)", which is not the `_1` the naming
        // rule promises. Look up the names already present in the destination folder and choose
        // the same `_1`, `_2`, ... suffix the SAF branch uses.
        val existingNames = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                resolver.query(
                    collection,
                    arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
                    arrayOf("$relativePath/"),
                    null
                )?.use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow(
                        MediaStore.MediaColumns.DISPLAY_NAME
                    )
                    buildList {
                        while (cursor.moveToNext()) {
                            if (!cursor.isNull(nameIndex)) cursor.getString(nameIndex)?.let(::add)
                        }
                    }
                }.orEmpty()
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val uniqueName = ExportFileNaming.uniqueName(finalFileName, existingNames)

        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, uniqueName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        return resolver.insert(collection, contentValues)
    }

    fun finalizeVideo(uri: Uri) {
        finalizeMedia(uri)
    }

    /** Creates an export document inside the configured SAF output folder. */
    private fun createCustomOutput(
        customUriString: String,
        fileName: String,
        mimeType: String,
        subFolder: String?
    ): Uri? {
        val parentDoc = DocumentFile.fromTreeUri(context, Uri.parse(customUriString))
            ?.takeIf { it.exists() && it.canWrite() } ?: return null
        val folder = if (subFolder.isNullOrBlank()) {
            parentDoc
        } else {
            ensureChildDirectory(parentDoc, subFolder)
        }
        if (folder == null || !folder.canWrite()) return null
        return runCatching {
            // In `with_subtitle` a sidecar is written beside the video, so the chosen name
            // must keep both the media name and the matching `.srt` name free.
            val reservedName = uniqueOutputName(
                folder,
                fileName,
                reserveSidecar = !subFolder.isNullOrBlank()
            )
            val created = folder.createFile(mimeType, reservedName) ?: return@runCatching null
            // Some providers return a bare document URI without the tree prefix; rebuild it
            // with the tree so later operations can still find the parent folder.
            treeScopedUri(created.uri, folder.uri)
        }.getOrNull()
    }

    fun finalizeAudio(uri: Uri) {
        finalizeMedia(uri)
    }

    private fun finalizeMedia(uri: Uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val updatedDetails = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            try {
                resolver.update(uri, updatedDetails, null, null)
            } catch (e: UnsupportedOperationException) {
                Log.d("StorageUtils", "Skipping IS_PENDING update for non-MediaStore URI from ${uri.authority}", e)
            } catch (e: SecurityException) {
                Log.w("StorageUtils", "No permission to finalize URI from ${uri.authority}", e)
            }
        }
    }

    /**
     * Writes an exported subtitle next to the media output.
     *
     * SRT is written as a plain sidecar file rather than muxed into the MP4. Producing a `tx3g`
     * track would require building the sample tables by hand, and Android's MediaMuxer has no
     * subtitle support to do it for us; a sidecar plays everywhere and is what editors load anyway.
     *
     * Prefers the custom output folder when one is configured so the subtitle lands beside the clip.
     * By default a name collision is resolved with `_1`, `_2`, ... before the extension; callers
     * that already checked for an existing subtitle pass [unique] as false to keep the exact name.
     */
    suspend fun writeSubtitleSidecar(
        fileName: String,
        content: String,
        targetFolderUri: Uri? = null,
        unique: Boolean = true
    ): Uri? {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val folderUri = targetFolderUri ?: preferences.customOutputUriFlow.first()?.let { Uri.parse(it) }
        if (folderUri != null) {
            val parentDoc = DocumentFile.fromTreeUri(context, folderUri)
            if (parentDoc != null && parentDoc.exists() && parentDoc.canWrite()) {
                val target = runCatching {
                    val targetName = if (unique) uniqueOutputName(parentDoc, fileName) else fileName
                    parentDoc.createFile("application/x-subrip", targetName)
                }.getOrNull()
                if (target != null) {
                    val written = runCatching {
                        context.contentResolver.openOutputStream(target.uri)?.use { it.write(bytes) }
                    }.isSuccess
                    if (written) return target.uri
                    runCatching { target.delete() }
                }
            }
        }
        return null
    }

    /**
     * Writes a subtitle under a temporary name and then renames it to [fileName].
     *
     * The temporary document uses `application/octet-stream` and a `.tmp` suffix so a concurrent
     * directory scan cannot mistake a half-written file for a source subtitle. The temporary file
     * is removed when writing or renaming fails.
     */
    suspend fun writeSubtitleSidecarAtomically(
        fileName: String,
        content: String,
        targetFolderUri: Uri
    ): Uri? {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val parent = DocumentFile.fromTreeUri(context, targetFolderUri)
            ?.takeIf { it.exists() && it.canWrite() } ?: return null
        val temp = runCatching {
            parent.createFile("application/octet-stream", "$fileName.tmp")
        }.getOrNull() ?: return null
        var finalUri: Uri? = null
        try {
            val written = runCatching {
                context.contentResolver.openOutputStream(temp.uri)?.use { it.write(bytes) }
            }.isSuccess
            if (!written) return null
            val renamed = runCatching {
                DocumentsContract.renameDocument(context.contentResolver, temp.uri, fileName)
            }.getOrNull() ?: return null
            val actualName = getDisplayNameOrNull(renamed) ?: fileName
            if (!actualName.equals(fileName, ignoreCase = true)) {
                runCatching { DocumentFile.fromSingleUri(context, renamed)?.delete() }
                return null
            }
            finalUri = renamed
            return renamed
        } finally {
            if (finalUri == null) {
                runCatching { temp.delete() }
            }
        }
    }

    /**
     * Writes a sidecar next to an already-created video, using the video's final name.
     *
     * The media output and its subtitle therefore stay paired even when the target folder had a
     * name collision and the video was saved with a `_1` suffix. The folder is derived from the
     * video URI; providers whose document ids do not expose the parent fall back to
     * `<custom output>/[subFolder]`. When neither yields a folder (a MediaStore video with no
     * custom folder configured), the sidecar cannot be written and null is returned.
     */
    suspend fun writeSubtitleSidecarBeside(
        videoUri: Uri,
        videoDisplayName: String,
        content: String,
        subFolder: String? = null
    ): Uri? {
        val sidecarName = videoDisplayName.substringBeforeLast('.') + ".srt"
        val folderUri = folderOfVideo(videoUri) ?: outputSubFolderUri(subFolder)
        return writeSubtitleSidecar(sidecarName, content, folderUri)
    }

    /** Resolves `<custom output>/[subFolder]`, creating the child folder when needed. */
    suspend fun outputSubFolderUri(subFolder: String?): Uri? {
        val customUriString = preferences.customOutputUriFlow.first() ?: return null
        val parent = DocumentFile.fromTreeUri(context, Uri.parse(customUriString)) ?: return null
        if (!parent.exists() || !parent.canWrite()) return null
        return if (subFolder.isNullOrBlank()) {
            parent.uri
        } else {
            ensureChildDirectory(parent, subFolder)?.uri
        }
    }

    /** Adds the tree prefix to a bare document URI returned by a provider. */
    private fun treeScopedUri(documentUri: Uri, folderUri: Uri): Uri {
        if (DocumentsContract.isTreeUri(documentUri)) return documentUri
        val authority = folderUri.authority
        val treeUri = authority?.let { value ->
            runCatching {
                DocumentsContract.buildTreeDocumentUri(
                    value,
                    DocumentsContract.getTreeDocumentId(folderUri)
                )
            }.getOrNull()
        }
        val documentId = runCatching { DocumentsContract.getDocumentId(documentUri) }.getOrNull()
        if (treeUri == null || documentId == null) return documentUri
        return runCatching {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        }.getOrDefault(documentUri)
    }

    /** The SAF tree URI that contains [documentUri], or null when it is not a tree document. */
    private fun folderOfVideo(documentUri: Uri): Uri? {
        if (!DocumentsContract.isTreeUri(documentUri)) return null
        val authority = documentUri.authority ?: return null
        val treeId = DocumentsContract.getTreeDocumentId(documentUri)
        val documentId = DocumentsContract.getDocumentId(documentUri)
        val parentId = documentId.substringBeforeLast('/', missingDelimiterValue = "")
        if (parentId.isEmpty()) return null
        val treeUri = DocumentsContract.buildTreeDocumentUri(authority, treeId)
        return if (parentId == treeId) {
            treeUri
        } else {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId)
        }
    }

    /**
     * Returns [name] when it is free in [folder], otherwise `name_1`, `name_2`, ... before the
     * extension. The check is case-insensitive because some storage providers are.
     */
    fun uniqueOutputName(
        folder: DocumentFile,
        name: String,
        reserveSidecar: Boolean = false
    ): String {
        val existing = folder.listFiles()
            .filter { !it.isDirectory }
            .mapNotNull { it.name }
        return if (reserveSidecar) {
            ExportFileNaming.uniquePairName(name, existing)
        } else {
            ExportFileNaming.uniqueName(name, existing)
        }
    }

    /**
     * Finds a child directory by name or creates it. `createDirectory` silently forks a name into
     * `name (1)` on some providers, so the existing child is always looked up first.
     */
    fun ensureChildDirectory(parent: DocumentFile, name: String): DocumentFile? {
        parent.listFiles().firstOrNull { it.isDirectory && it.name == name }?.let { return it }
        val created = runCatching { parent.createDirectory(name) }.getOrNull()
        return created ?: parent.listFiles().firstOrNull { it.isDirectory && it.name == name }
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun deleteOutput(uri: Uri): Boolean = withContext(ioDispatcher) {
        try {
            context.contentResolver.delete(uri, null, null) > 0
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("StorageUtils", "Failed to delete output URI from ${uri.authority}", e)
            false
        }
    }

    suspend fun deleteOriginalMedia(uri: Uri): MediaDeletionResult = deleteOriginalMedia(listOf(uri))

    suspend fun deleteOriginalMedia(uris: List<Uri>): MediaDeletionResult = withContext(ioDispatcher) {
        val distinctUris = uris.distinct()
        if (distinctUris.isEmpty()) return@withContext MediaDeletionResult.Success(emptyList())
        val (documentUris, mediaStoreUris) = distinctUris.partition { DocumentsContract.isDocumentUri(context, it) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mediaStoreUris.isNotEmpty()) {
            return@withContext createTrashRequestResult(mediaStoreUris, documentUris, distinctUris)
        }

        val orderedUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            mediaStoreUris + documentUris
        } else {
            documentUris + mediaStoreUris
        }
        deleteUris(orderedUris)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun createTrashRequestResult(
        mediaStoreUris: List<Uri>,
        documentUris: List<Uri>,
        allUris: List<Uri>
    ): MediaDeletionResult = try {
        val intentSender = MediaStore.createTrashRequest(context.contentResolver, mediaStoreUris, true).intentSender
        MediaDeletionResult.RequiresPermissionPrompt(
            intentSender = intentSender,
            mediaStoreUris = mediaStoreUris,
            deferredDocumentUris = documentUris
        )
    } catch (e: SecurityException) {
        MediaDeletionResult.Failed(e, emptyList(), allUris)
    } catch (e: IllegalArgumentException) {
        MediaDeletionResult.Failed(e, emptyList(), allUris)
    } catch (e: UnsupportedOperationException) {
        MediaDeletionResult.Failed(e, emptyList(), allUris)
    } catch (e: ClassCastException) {
        MediaDeletionResult.Failed(e, emptyList(), allUris)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun deleteUris(orderedUris: List<Uri>): MediaDeletionResult {
        val removedUris = mutableListOf<Uri>()

        for ((index, uri) in orderedUris.withIndex()) {
            try {
                val removed = if (DocumentsContract.isDocumentUri(context, uri)) {
                    DocumentsContract.deleteDocument(context.contentResolver, uri)
                } else {
                    context.contentResolver.delete(uri, null, null) > 0
                }
                if (!removed) {
                    return MediaDeletionResult.Failed(
                        IOException("Failed to delete URI: $uri"),
                        removedUris.toList(),
                        orderedUris.drop(index)
                    )
                }
                removedUris += uri
            } catch (e: CancellationException) {
                throw e
            } catch (e: RecoverableSecurityException) {
                return MediaDeletionResult.RequiresPermissionPrompt(
                    intentSender = e.userAction.actionIntent.intentSender,
                    mediaStoreUris = listOf(uri),
                    deferredDocumentUris = orderedUris.drop(index + 1)
                )
            } catch (e: Exception) {
                return MediaDeletionResult.Failed(e, removedUris.toList(), orderedUris.drop(index))
            }
        }
        return MediaDeletionResult.Success(removedUris)
    }
}
