package com.tazztone.losslesscut.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tazztone.losslesscut.data.AppPreferences
import com.tazztone.losslesscut.data.SafLock
import com.tazztone.losslesscut.data.WorkingDirectoryStore
import com.tazztone.losslesscut.domain.di.IoDispatcher
import com.tazztone.losslesscut.domain.model.VideoRenameCandidate
import com.tazztone.losslesscut.domain.model.VideoRenamePlanner
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class RenameUiState(
    val visible: Boolean = false,
    val scanning: Boolean = false,
    val running: Boolean = false,
    val items: List<VideoRenameCandidate> = emptyList(),
    val selected: Set<String> = emptySet()
)

@HiltViewModel
class RenameViewModel @Inject constructor(
    private val workingDirectoryStore: WorkingDirectoryStore,
    private val preferences: AppPreferences,
    private val safLock: SafLock,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : ViewModel() {

    private val _state = MutableStateFlow(RenameUiState())
    val state: StateFlow<RenameUiState> = _state.asStateFlow()

    fun open() {
        val current = _state.value
        if (current.visible || current.scanning || current.running) return
        _state.value = RenameUiState(visible = true, scanning = true)
        viewModelScope.launch(ioDispatcher) {
            try {
                val rules = preferences.subtitleRulesFlow.first()
                val entries = workingDirectoryStore.scanEntriesRecursive()
                val namesByFolder = mutableMapOf<String, List<String>>()
                for (parent in entries.mapNotNull { it.parentUri }.distinct()) {
                    namesByFolder[parent] = safLock.withLock {
                        workingDirectoryStore.listChildNames(Uri.parse(parent))
                    }
                }
                val items = VideoRenamePlanner.plan(entries, rules, namesByFolder)
                _state.value = _state.value.copy(
                    scanning = false,
                    items = items,
                    selected = items.filterNot { it.blocked }.map { it.uri }.toSet()
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(scanning = false)
            }
        }
    }

    fun close() {
        val current = _state.value
        if (current.scanning || current.running) return
        _state.value = current.copy(visible = false)
    }

    fun toggle(uri: String) {
        val current = _state.value
        if (current.scanning || current.running) return
        val item = current.items.firstOrNull { it.uri == uri } ?: return
        if (item.blocked) return
        val selected = if (uri in current.selected) current.selected - uri else current.selected + uri
        _state.value = current.copy(selected = selected)
    }

    fun toggleAll() {
        val current = _state.value
        if (current.scanning || current.running) return
        val selectable = current.items.filterNot { it.blocked }.map { it.uri }.toSet()
        _state.value = current.copy(
            selected = if (current.selected.containsAll(selectable)) emptySet() else selectable
        )
    }

    fun confirm() {
        val current = _state.value
        if (current.scanning || current.running) return
        val chosen = current.items.filter { !it.blocked && it.uri in current.selected }
        if (chosen.isEmpty()) return
        _state.value = current.copy(running = true)
        viewModelScope.launch(ioDispatcher) {
            try {
                for (item in chosen) {
                    safLock.withLock {
                        workingDirectoryStore.renameDocument(Uri.parse(item.uri), item.targetName)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Rename failures stay silent by requirement.
            } finally {
                _state.value = _state.value.copy(running = false, visible = false)
            }
        }
    }
}
