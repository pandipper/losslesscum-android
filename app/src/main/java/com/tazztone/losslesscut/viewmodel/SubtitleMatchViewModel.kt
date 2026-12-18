package com.tazztone.losslesscut.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tazztone.losslesscut.data.AppPreferences
import com.tazztone.losslesscut.data.WorkingDirectoryStore
import com.tazztone.losslesscut.domain.di.IoDispatcher
import com.tazztone.losslesscut.domain.model.ExportFileNaming
import com.tazztone.losslesscut.domain.model.OutputFolders
import com.tazztone.losslesscut.domain.model.SrtCodec
import com.tazztone.losslesscut.domain.model.SubtitleClip
import com.tazztone.losslesscut.domain.model.SubtitlePair
import com.tazztone.losslesscut.domain.model.SubtitlePairing
import com.tazztone.losslesscut.utils.StorageUtils
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SubtitleMatchUiState(
    val scanning: Boolean = true,
    val writing: Boolean = false,
    val pairs: List<SubtitlePair> = emptyList(),
    val selected: Set<Int> = emptySet(),
    val writtenCount: Int? = null,
    val archivedCount: Int = 0,
    val moveFailedCount: Int = 0,
    val failed: Boolean = false
)

@HiltViewModel
class SubtitleMatchViewModel @Inject constructor(
    private val workingDirectoryStore: WorkingDirectoryStore,
    private val preferences: AppPreferences,
    private val storageUtils: StorageUtils,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : ViewModel() {

    private val _state = MutableStateFlow(SubtitleMatchUiState())
    val state: StateFlow<SubtitleMatchUiState> = _state.asStateFlow()

    private var scanStarted = false
    private var managedWithSubtitleUri: Uri? = null

    fun startScanIfNeeded() {
        if (scanStarted) return
        scanStarted = true
        scan()
    }

    private fun scan() {
        viewModelScope.launch(ioDispatcher) {
            _state.value = SubtitleMatchUiState(scanning = true)
            ensureFolders()
            val rules = preferences.subtitleRulesFlow.first()
            val entries = workingDirectoryStore.scanEntriesRecursive()
            val pairs = SubtitlePairing.pair(entries, rules)
            _state.value = SubtitleMatchUiState(
                scanning = false,
                pairs = pairs,
                selected = pairs.indices.toSet()
            )
        }
    }

    /**
     * Resolves `<working>/output`, `<working>/output/with_subtitle` and `<working>/archive` once
     * per scan.
     *
     * A manually chosen export folder is left alone; only a missing target is filled in. The
     * managed folders are remembered so matched videos and their split subtitles land in
     * `output/with_subtitle/` even when the user's export folder points somewhere else.
     */
    private suspend fun ensureFolders() {
        val treeUri = workingDirectoryStore.getTreeUri() ?: return
        val result = workingDirectoryStore.provisionManagedFolders(treeUri)
        managedWithSubtitleUri = result.outputUri?.let { output ->
            workingDirectoryStore.ensureChildFolder(output, OutputFolders.WITH_SUBTITLE)
        }
        if (preferences.customOutputUriFlow.first() == null) {
            result.outputUri?.let { workingDirectoryStore.adoptOutputFolder(it) }
        }
        if (workingDirectoryStore.getArchiveTreeUri() == null) {
            result.archiveUri?.let { workingDirectoryStore.adoptArchiveFolder(it, result.archiveName) }
        }
    }

    fun togglePair(index: Int) {
        val current = _state.value
        if (index !in current.pairs.indices) return
        val selected = if (index in current.selected) {
            current.selected - index
        } else {
            current.selected + index
        }
        _state.value = current.copy(selected = selected)
    }
    fun toggleAll() {
        val current = _state.value
        val allSelected = current.selected.size == current.pairs.size
        _state.value = current.copy(
            selected = if (allSelected) emptySet() else current.pairs.indices.toSet()
        )
    }

    fun confirm() {
        val current = _state.value
        if (current.writing || current.writtenCount != null) return
        val chosen = current.pairs.filterIndexed { index, _ -> index in current.selected }
        if (chosen.isEmpty()) return

        viewModelScope.launch(ioDispatcher) {
            _state.value = current.copy(writing = true, failed = false, moveFailedCount = 0)

            val rules = preferences.subtitleRulesFlow.first()
            val standardize = preferences.standardizeFileNamesFlow.first()
            val targetFolder = managedWithSubtitleUri
            val namesByFolder = mutableMapOf<String, MutableSet<String>>()
            val placements = mutableMapOf<String, ClipPlacement>()
            val moveFailures = mutableSetOf<String>()
            val bySource = chosen.groupBy { it.subtitle.uri }
            val sourceHasFailure = mutableSetOf<String>()
            var written = 0

            for ((sourceUri, pairs) in bySource) {
                val content = workingDirectoryStore.readTextFile(Uri.parse(sourceUri)).orEmpty()
                val cues = SrtCodec.parse(content)
                for (pair in pairs) {
                    val clip = pair.clip
                    val placement = placements.getOrPut(clip.uri) {
                        placeClip(
                            clip = clip,
                            targetFolder = targetFolder,
                            rules = rules,
                            standardize = standardize,
                            namesByFolder = namesByFolder,
                            moveFailures = moveFailures
                        )
                    }
                    if (placement.folderUri.isEmpty()) {
                        sourceHasFailure += sourceUri
                        continue
                    }
                    val folderUri = Uri.parse(placement.folderUri)
                    val names = namesIn(folderUri, namesByFolder)
                    val sidecarName = ExportFileNaming.uniqueName(
                        placement.baseName + ".srt",
                        names
                    )
                    val sliced = SrtCodec.sliceToRange(
                        cues,
                        clip.timeRange.startMs..clip.timeRange.endMs
                    )
                    val result = runCatching {
                        storageUtils.writeSubtitleSidecar(
                            sidecarName,
                            SrtCodec.serialize(sliced),
                            folderUri
                        )
                    }.getOrNull()
                    if (result != null) {
                        names += sidecarName
                        written++
                    } else {
                        sourceHasFailure += sourceUri
                    }
                }
            }

            var archived = 0
            for ((sourceUri, pairs) in bySource) {
                if (sourceUri in sourceHasFailure) continue
                if (workingDirectoryStore.archiveAndRemove(
                        Uri.parse(sourceUri),
                        pairs.first().subtitle.displayName
                    )
                ) {
                    archived++
                }
            }

            _state.value = _state.value.copy(
                writing = false,
                writtenCount = written,
                archivedCount = archived,
                moveFailedCount = moveFailures.size,
                failed = written == 0
            )
        }
    }

    /**
     * Puts one matched video into `output/with_subtitle` under the name its subtitle will use.
     *
     * `DocumentsContract.moveDocument` is preferred because it is a metadata operation inside the
     * working tree: a large video is not copied. When the provider refuses the move, the video is
     * left exactly where it was and the subtitle is written beside it instead, so the pair stays
     * usable and the caller can tell the user that something was left behind.
     */
    private suspend fun placeClip(
        clip: SubtitleClip,
        targetFolder: Uri?,
        rules: List<String>,
        standardize: Boolean,
        namesByFolder: MutableMap<String, MutableSet<String>>,
        moveFailures: MutableSet<String>
    ): ClipPlacement {
        val sourceParent = clip.parentUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val originalBase = clip.displayName.substringBeforeLast('.')
        val desiredName = ExportFileNaming.standardizedClipFileName(
            clip.displayName,
            rules,
            standardize
        )
        val target = targetFolder
        if (target == null) {
            moveFailures += clip.uri
            return ClipPlacement(sourceParent?.toString().orEmpty(), originalBase)
        }
        if (sourceParent?.toString() == target.toString()) {
            return renameInPlace(
                clip, target, desiredName, originalBase, namesByFolder, moveFailures
            )
        }
        if (sourceParent == null) {
            // Without the source folder the video cannot be moved and no sidecar can be placed
            // beside it; report the failure instead of writing a subtitle into the target folder.
            moveFailures += clip.uri
            return ClipPlacement("", originalBase)
        }
        return moveInto(
            clip, sourceParent, target, desiredName, originalBase, namesByFolder, moveFailures
        )
    }

    /** Renames a clip that already sits in the target folder; no move is needed. */
    private suspend fun renameInPlace(
        clip: SubtitleClip,
        target: Uri,
        desiredName: String,
        originalBase: String,
        namesByFolder: MutableMap<String, MutableSet<String>>,
        moveFailures: MutableSet<String>
    ): ClipPlacement {
        val names = namesIn(target, namesByFolder)
        names.remove(clip.displayName)
        val unique = ExportFileNaming.uniquePairName(desiredName, names)
        if (unique == clip.displayName) {
            names += clip.displayName
            return ClipPlacement(target.toString(), originalBase)
        }
        val renamed = workingDirectoryStore.renameDocument(Uri.parse(clip.uri), unique)
        if (renamed != null) {
            names += renamed
            return ClipPlacement(target.toString(), renamed.substringBeforeLast('.'))
        }
        names += clip.displayName
        moveFailures += clip.uri
        return ClipPlacement(target.toString(), originalBase)
    }

    /** Moves a clip from another folder into the target folder under [desiredName]. */
    private suspend fun moveInto(
        clip: SubtitleClip,
        sourceParent: Uri,
        target: Uri,
        desiredName: String,
        originalBase: String,
        namesByFolder: MutableMap<String, MutableSet<String>>,
        moveFailures: MutableSet<String>
    ): ClipPlacement {
        val targetNames = namesIn(target, namesByFolder)
        val unique = ExportFileNaming.uniquePairName(desiredName, targetNames)
        val finalName = workingDirectoryStore.moveDocument(
            sourceUri = Uri.parse(clip.uri),
            sourceParentUri = sourceParent,
            targetParentUri = target,
            targetName = unique
        )
        if (finalName != null) {
            targetNames += finalName
            return ClipPlacement(target.toString(), finalName.substringBeforeLast('.'))
        }
        moveFailures += clip.uri
        namesIn(sourceParent, namesByFolder) += clip.displayName
        return ClipPlacement(sourceParent.toString(), originalBase)
    }

    private suspend fun namesIn(
        folderUri: Uri,
        namesByFolder: MutableMap<String, MutableSet<String>>
    ): MutableSet<String> {
        val key = folderUri.toString()
        return namesByFolder.getOrPut(key) {
            workingDirectoryStore.listChildNames(folderUri).toMutableSet()
        }
    }

    private data class ClipPlacement(
        val folderUri: String,
        val baseName: String
    )
}
