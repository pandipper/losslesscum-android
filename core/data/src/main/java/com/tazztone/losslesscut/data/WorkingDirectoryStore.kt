package com.tazztone.losslesscut.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.tazztone.losslesscut.domain.model.WorkingDirectoryEntry
import kotlinx.coroutines.Dispatchers
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lists media files under a user-granted SAF tree instead of sending them to the system picker.
 *
 * The picker shows thumbnails and requires a full navigation each time, which is wasted effort when
 * the user always works in the same folder. A tree URI is granted once, persists across restarts,
 * and needs no storage permission — the app only sees the folder the user chose.
 */
@Singleton
class WorkingDirectoryStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val preferences: AppPreferences
) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Creates the two managed sub-folders under the granted working directory and points the export
     * and archive targets at them.
     *
     * A SAF tree grant is recursive: permission on a directory covers everything created inside it,
     * so the app can make `<working>/output` and `<working>/archive` itself and write to them
     * without a second picker. That is the whole point — the user used to have to grant three
     * separate folders before a first export, and the two extra grants were pure friction.
     *
     * Idempotent: re-granting the same directory reuses the existing children instead of failing or
     * creating `archive (1)`. Returns the resolved targets so the caller can report what happened;
     * any folder that could not be created comes back as null and its target is left untouched.
     */
    suspend fun provisionManagedFolders(treeUri: Uri): ManagedFolderResult = withContext(Dispatchers.IO) {
        val parent = DocumentFile.fromTreeUri(context, treeUri)
            ?: return@withContext ManagedFolderResult(null, null, null, null)

        val output = ensureChildDirectory(parent, OUTPUT_DIR_NAME)
        val archive = ensureChildDirectory(parent, ARCHIVE_DIR_NAME)
        ManagedFolderResult(
            outputUri = output?.uri,
            archiveUri = archive?.uri,
            outputName = output?.name,
            archiveName = archive?.name
        )
    }

    /**
     * Finds a child directory by name or creates it.
     *
     * `DocumentFile.createDirectory` does not fail when the name is taken — providers either return
     * the existing document or disambiguate to `archive (1)`, and both outcomes are wrong here: the
     * first is fine, the second silently forks the archive into a second folder on every re-grant.
     * Listing first is the only reliable way to get "reuse if present, create if absent".
     */
    private fun ensureChildDirectory(parent: DocumentFile, name: String): DocumentFile? {
        val existing = parent.listFiles().firstOrNull { it.isDirectory && it.name == name }
        if (existing != null) return existing
        val created = runCatching { parent.createDirectory(name) }.getOrNull()
        return created ?: parent.listFiles().firstOrNull { it.isDirectory && it.name == name }
    }

    /**
     * Persists the managed output folder as the export target.
     *
     * Stored through the same preference the manual picker writes, so the existing export path needs
     * no special case: it already resolves `customOutputUriFlow` and creates files under it.
     */
    suspend fun adoptOutputFolder(uri: Uri) {
        preferences.setCustomOutputUri(uri.toString())
    }

    /** Persists the managed archive folder, replacing any folder the user picked by hand. */
    fun adoptArchiveFolder(uri: Uri, displayName: String?) {
        setArchiveTreeUri(uri)
        setArchiveDisplayName(displayName ?: ARCHIVE_DIR_NAME)
    }

    data class ManagedFolderResult(
        val outputUri: Uri?,
        val archiveUri: Uri?,
        val outputName: String?,
        val archiveName: String?
    ) {
        val isComplete: Boolean get() = outputUri != null && archiveUri != null
    }

    fun getTreeUri(): Uri? =
        prefs.getString(KEY_TREE_URI, null)?.let { runCatching { Uri.parse(it) }.getOrNull() }

    fun setTreeUri(uri: Uri?) {
        prefs.edit().apply {
            if (uri == null) remove(KEY_TREE_URI) else putString(KEY_TREE_URI, uri.toString())
        }.apply()
    }

    fun getDisplayName(): String? = prefs.getString(KEY_TREE_NAME, null)

    fun setDisplayName(name: String?) {
        prefs.edit().apply {
            if (name.isNullOrBlank()) remove(KEY_TREE_NAME) else putString(KEY_TREE_NAME, name)
        }.apply()
    }

    /**
     * Lists video, audio and subtitle files in the working directory, newest first.
     *
     * Queries the documents provider directly rather than walking [DocumentFile.listFiles]: the
     * latter issues one `lastModified()`/`length()` call per file, which takes tens of seconds on a
     * phone folder with a few hundred clips. A single cursor query returns only the columns the
     * list needs.
     */
    suspend fun listEntries(): List<WorkingDirectoryEntry> = withContext(Dispatchers.IO) {
        val treeUri = getTreeUri() ?: return@withContext emptyList()
        val childrenUri = runCatching {
            DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri)
            )
        }.getOrNull() ?: return@withContext emptyList()

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE
        )

        val entries = mutableListOf<WorkingDirectoryEntry>()
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val modIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val sizeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)

                while (cursor.moveToNext()) {
                    val documentId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = cursor.getString(mimeIdx) ?: continue
                    val kind = classify(mime, name) ?: continue
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                    entries += WorkingDirectoryEntry(
                        uri = childUri.toString(),
                        displayName = name,
                        kind = kind,
                        lastModifiedMs = if (cursor.isNull(modIdx)) 0L else cursor.getLong(modIdx),
                        sizeBytes = if (cursor.isNull(sizeIdx)) 0L else cursor.getLong(sizeIdx)
                    )
                }
            }
        }
        entries.sortedWith(
            compareByDescending<WorkingDirectoryEntry> { it.lastModifiedMs }
                .thenBy { it.displayName.lowercase() }
        )
    }

    /**
     * Recursively scans the granted tree for videos and subtitles, skipping archive folders.
     *
     * The home list only needs the top level, but subtitle matching has to see clips exported
     * into `output/` and source subtitles kept in any sub-folder. `archive/` is skipped because
     * archived originals are not candidates for another match.
     */
    suspend fun scanEntriesRecursive(): List<WorkingDirectoryEntry> = withContext(Dispatchers.IO) {
        val treeUri = getTreeUri() ?: return@withContext emptyList()
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return@withContext emptyList()

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE
        )

        val entries = mutableListOf<WorkingDirectoryEntry>()
        val pending = ArrayDeque<String>()
        pending.add(rootId)

        while (pending.isNotEmpty()) {
            val parentId = pending.removeLast()
            val childrenUri = runCatching {
                DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            }.getOrNull() ?: continue

            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val modIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    val sizeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)

                    while (cursor.moveToNext()) {
                        val documentId = cursor.getString(idIdx) ?: continue
                        val name = cursor.getString(nameIdx) ?: continue
                        val mime = cursor.getString(mimeIdx) ?: continue

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (name.equals(ARCHIVE_DIR_NAME, ignoreCase = true)) continue
                            pending.add(documentId)
                            continue
                        }

                        val kind = classify(mime, name) ?: continue
                        val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                        entries += WorkingDirectoryEntry(
                            uri = childUri.toString(),
                            displayName = name,
                            kind = kind,
                            lastModifiedMs = if (cursor.isNull(modIdx)) 0L else cursor.getLong(modIdx),
                            sizeBytes = if (cursor.isNull(sizeIdx)) 0L else cursor.getLong(sizeIdx)
                        )
                    }
                }
            }
        }

        entries.sortedWith(
            compareByDescending<WorkingDirectoryEntry> { it.lastModifiedMs }
                .thenBy { it.displayName.lowercase() }
        )
    }

    /**
     * Copies a subtitle file into app cache so it survives the tree grant going stale and can be
     * parsed without holding the provider open.
     */
    suspend fun readTextFile(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                decodeSubtitleBytes(stream.readBytes())
            }
        }.getOrNull()
    }

    private fun decodeSubtitleBytes(bytes: ByteArray): String = when {
        bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
            String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
            String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
            String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        else -> String(bytes, Charsets.UTF_8)
    }


    fun getArchiveTreeUri(): Uri? =
        prefs.getString(KEY_ARCHIVE_URI, null)?.let { runCatching { Uri.parse(it) }.getOrNull() }

    fun setArchiveTreeUri(uri: Uri?) {
        prefs.edit().apply {
            if (uri == null) remove(KEY_ARCHIVE_URI) else putString(KEY_ARCHIVE_URI, uri.toString())
        }.apply()
    }

    fun getArchiveDisplayName(): String? = prefs.getString(KEY_ARCHIVE_NAME, null)

    fun setArchiveDisplayName(name: String?) {
        prefs.edit().apply {
            if (name.isNullOrBlank()) remove(KEY_ARCHIVE_NAME) else putString(KEY_ARCHIVE_NAME, name)
        }.apply()
    }

    /**
     * Copies a source file into the archive folder and, when the copy succeeded, asks the caller to
     * drop the original.
     *
     * A move is done as copy-then-delete rather than `DocumentsContract.moveDocument`: the latter
     * throws when source and destination live on different providers or volumes, which is the common
     * case when the archive is a separate folder grant.
     */
    suspend fun archiveFile(sourceUri: Uri, displayName: String): Boolean = withContext(Dispatchers.IO) {
        val archiveUri = getArchiveTreeUri() ?: return@withContext false
        val parent = DocumentFile.fromTreeUri(context, archiveUri) ?: return@withContext false
        if (!parent.exists() || !parent.canWrite()) return@withContext false

        var target: DocumentFile? = null
        try {
            target = parent.createFile("application/octet-stream", displayName)
                ?: return@withContext false
            val input = context.contentResolver.openInputStream(sourceUri)
                ?: return@withContext false
            input.use { source ->
                val output = context.contentResolver.openOutputStream(target.uri)
                    ?: return@withContext false
                output.use { dest -> source.copyTo(dest) }
            }
            target.exists() && target.length() > 0
        } catch (e: Exception) {
            false
        } finally {
            // A created-but-not-filled document must never survive: it shows up in the archive as a
            // 0-byte entry with the right name, which is worse than no archive at all because the
            // user reads it as "the copy happened".
            val created = target
            if (created != null && (!created.exists() || created.length() == 0L)) {
                runCatching { created.delete() }
            }
        }
    }

    /**
     * Moves a source subtitle into the archive folder after its split copies were written.
     *
     * The copy-then-delete order matches [archiveFile]: the original is only removed when the
     * archived copy exists and has content.
     */
    suspend fun archiveAndRemove(sourceUri: Uri, displayName: String): Boolean = withContext(Dispatchers.IO) {
        if (!archiveFile(sourceUri, displayName)) return@withContext false
        runCatching { context.contentResolver.delete(sourceUri, null, null) }.isSuccess
    }

    private fun classify(mime: String, name: String): WorkingDirectoryEntry.Kind? = when {
        mime.startsWith("video/") -> WorkingDirectoryEntry.Kind.VIDEO
        mime.startsWith("audio/") -> WorkingDirectoryEntry.Kind.AUDIO
        mime == "application/x-subrip" || name.endsWith(".srt", ignoreCase = true) ->
            WorkingDirectoryEntry.Kind.SUBTITLE
        else -> null
    }

    companion object {
        private const val PREFS_NAME = "working_directory_prefs"
        private const val KEY_TREE_URI = "working_directory_tree_uri"
        private const val KEY_TREE_NAME = "working_directory_name"
        private const val KEY_ARCHIVE_URI = "archive_tree_uri"
        private const val KEY_ARCHIVE_NAME = "archive_name"

        /**
         * Managed sub-folder names, created inside the granted working directory.
         *
         * Plain names, not `.`-prefixed ones. A dot directory works fine through SAF — providers do
         * not hide it from `createDirectory` or from a tree listing, so reads and writes are
         * unaffected — but most system file managers hide dot entries, so the user would have to
         * enable "show hidden files" to find their own exports. That is a worse trade than it
         * looks, because the privacy it would buy is already handled where it actually matters:
         * files written through this tree never enter MediaStore, so the gallery never indexes
         * them regardless of the folder name. See [com.tazztone.losslesscut.utils.StorageUtils.createMediaOutputUri].
         */
        const val OUTPUT_DIR_NAME = "output"
        const val ARCHIVE_DIR_NAME = "archive"
    }
}
