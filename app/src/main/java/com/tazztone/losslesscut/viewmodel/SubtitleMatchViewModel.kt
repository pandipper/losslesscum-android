package com.tazztone.losslesscut.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tazztone.losslesscut.data.AppPreferences
import com.tazztone.losslesscut.data.WorkingDirectoryStore
import com.tazztone.losslesscut.domain.di.IoDispatcher
import com.tazztone.losslesscut.domain.model.SrtCodec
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
    private var managedOutputUri: Uri? = null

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
     * Resolves `<working>/output` and `<working>/archive` once per scan.
     *
     * A manually chosen export folder is left alone; only a missing target is filled in. The
     * managed output folder is remembered so the split subtitles land in `output/` even when the
     * user's export folder points somewhere else.
     */
    private suspend fun ensureFolders() {
        val treeUri = workingDirectoryStore.getTreeUri() ?: return
        val result = workingDirectoryStore.provisionManagedFolders(treeUri)
        managedOutputUri = result.outputUri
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
            _state.value = current.copy(writing = true, failed = false)

            val bySource = chosen.groupBy { it.subtitle.uri }
            val sourceHasFailure = mutableSetOf<String>()
            var written = 0

            for ((sourceUri, pairs) in bySource) {
                val content = workingDirectoryStore.readTextFile(Uri.parse(sourceUri)).orEmpty()
                val cues = SrtCodec.parse(content)
                for (pair in pairs) {
                    val sliced = SrtCodec.sliceToRange(
                        cues,
                        pair.clip.timeRange.startMs..pair.clip.timeRange.endMs
                    )
                    val result = runCatching {
                        storageUtils.writeSubtitleSidecar(
                            pair.clip.outputFileName,
                            SrtCodec.serialize(sliced),
                            managedOutputUri
                        )
                    }.getOrNull()
                    if (result != null) {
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
                failed = written == 0
            )
        }
    }
}
