package com.tazztone.losslesscut.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tazztone.losslesscut.data.AppPreferences
import com.tazztone.losslesscut.domain.cache.IAnalysisCache
import com.tazztone.losslesscut.domain.di.IoDispatcher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val undoLimit: Int = 30,
    val customOutputUri: String? = null,
    val accentColor: String = "cyan",
    val autoExtractWaveforms: Boolean = true,
    val visualFrameStep: Int = 5,
    val cacheCapacityMB: Int = 1000,
    val cacheRetentionDays: Int = 30,
    val cacheUsageBytes: Long = 0L,
    val language: String = "system",
    val deleteOriginalAfterExport: Boolean = false,
    val archiveAfterExport: Boolean = false,
    val defaultOrientation: String = "portrait",
    val archiveFolderName: String? = null,
    val isClearingCache: Boolean = false,
    val cacheClearSuccessMessage: Boolean = false,
    val subtitleRules: List<String> = com.tazztone.losslesscut.domain.model.SubtitleNumberRules.DEFAULT_RULES,
    val standardizeFileNames: Boolean = true
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferences: AppPreferences,
    private val workingDirectoryStore: com.tazztone.losslesscut.data.WorkingDirectoryStore,
    private val analysisCache: IAnalysisCache?,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                preferences.undoLimitFlow,
                preferences.customOutputUriFlow,
                preferences.accentColorFlow,
                preferences.autoExtractWaveformsFlow,
                preferences.defaultVisualFrameStepFlow,
                preferences.cacheCapacityMBFlow,
                preferences.cacheRetentionDaysFlow,
                preferences.languageFlow,
                preferences.deleteOriginalAfterExportFlow
            ) { args ->
                val undoLimit = args[INDEX_UNDO_LIMIT] as Int
                val customOutputUri = args[INDEX_CUSTOM_OUTPUT_URI] as String?
                val accentColor = args[INDEX_ACCENT_COLOR] as String
                val autoExtractWaveforms = args[INDEX_AUTO_EXTRACT_WAVEFORMS] as Boolean
                val visualFrameStep = args[INDEX_VISUAL_FRAME_STEP] as Int
                val cacheCapacityMB = args[INDEX_CACHE_CAPACITY_MB] as Int
                val cacheRetentionDays = args[INDEX_CACHE_RETENTION_DAYS] as Int
                val language = args[INDEX_LANGUAGE] as String
                val deleteOriginalAfterExport = args[INDEX_DELETE_ORIGINAL_AFTER_EXPORT] as Boolean

                _uiState.value.copy(
                    undoLimit = undoLimit,
                    customOutputUri = customOutputUri,
                    accentColor = accentColor,
                    autoExtractWaveforms = autoExtractWaveforms,
                    visualFrameStep = visualFrameStep,
                    cacheCapacityMB = cacheCapacityMB,
                    cacheRetentionDays = cacheRetentionDays,
                    language = language,
                    deleteOriginalAfterExport = deleteOriginalAfterExport
                )
            }.collect { newState ->
                _uiState.value = newState
            }
        }

        // Orientation is watched separately: it changes from the editor's rotate button as well as
        // from this screen, and keeping it out of the main combine keeps that block under its flow
        // limit.
        viewModelScope.launch {
            preferences.defaultOrientationFlow.collect { orientation ->
                _uiState.update { it.copy(defaultOrientation = orientation) }
            }
        }

        // Same reason as orientation.
        viewModelScope.launch {
            preferences.archiveAfterExportFlow.collect { archive ->
                _uiState.update { it.copy(archiveAfterExport = archive) }
            }
        }

        viewModelScope.launch {
            preferences.subtitleRulesFlow.collect { rules ->
                _uiState.update { it.copy(subtitleRules = rules) }
            }
        }

        viewModelScope.launch {
            preferences.standardizeFileNamesFlow.collect { enabled ->
                _uiState.update { it.copy(standardizeFileNames = enabled) }
            }
        }

        refreshCacheUsage()
        refreshArchiveFolderName()
    }

    fun refreshArchiveFolderName() {
        _uiState.value = _uiState.value.copy(
            archiveFolderName = workingDirectoryStore.getArchiveDisplayName()
        )
    }

    /**
     * Clears the archive target and re-points it at the managed `<working>/archive` folder.
     *
     * Just nulling the preference would leave the archive switch on with nowhere to copy, and the
     * post-export step silently skips archiving in that state. Falling back to the managed folder
     * keeps the feature usable, and falls back to "unset" only when there is no working directory
     * to point into.
     */
    fun resetArchiveFolder() {
        viewModelScope.launch(ioDispatcher) {
            val treeUri = workingDirectoryStore.getTreeUri()
            if (treeUri == null) {
                workingDirectoryStore.setArchiveTreeUri(null)
                workingDirectoryStore.setArchiveDisplayName(null)
                refreshArchiveFolderName()
                return@launch
            }
            val result = workingDirectoryStore.provisionManagedFolders(treeUri)
            val archiveUri = result.archiveUri
            if (archiveUri != null) {
                workingDirectoryStore.adoptArchiveFolder(archiveUri, result.archiveName)
            } else {
                workingDirectoryStore.setArchiveTreeUri(null)
                workingDirectoryStore.setArchiveDisplayName(null)
            }
            refreshArchiveFolderName()
        }
    }

    fun refreshCacheUsage() {
        viewModelScope.launch(ioDispatcher) {
            val usage = analysisCache?.getCacheUsageBytes() ?: 0L
            _uiState.update { it.copy(cacheUsageBytes = usage) }
        }
    }

    fun setLanguage(language: String) {
        viewModelScope.launch(ioDispatcher) {
            preferences.setLanguage(language)
        }
    }

    fun setDeleteOriginalAfterExport(enabled: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            preferences.setDeleteOriginalAfterExport(enabled)
        }
    }

    fun setDefaultOrientation(orientation: String) {
        viewModelScope.launch(ioDispatcher) {
            preferences.setDefaultOrientation(orientation)
        }
    }

    fun setArchiveAfterExport(enabled: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            preferences.setArchiveAfterExport(enabled)
        }
    }

    fun setStandardizeFileNames(enabled: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            preferences.setStandardizeFileNames(enabled)
        }
    }

    fun addSubtitleRule(pattern: String) {
        if (!com.tazztone.losslesscut.domain.model.SubtitleNumberExtractor.isValidPattern(pattern)) return
        val rules = listOf(pattern) + _uiState.value.subtitleRules
        _uiState.update { it.copy(subtitleRules = rules) }
        viewModelScope.launch(ioDispatcher) {
            preferences.setSubtitleRules(rules)
        }
    }
    fun updateSubtitleRule(index: Int, pattern: String) {
        if (!com.tazztone.losslesscut.domain.model.SubtitleNumberExtractor.isValidPattern(pattern)) return
        val current = _uiState.value.subtitleRules
        if (index !in current.indices) return
        val rules = current.toMutableList().apply { set(index, pattern) }
        _uiState.update { it.copy(subtitleRules = rules) }
        viewModelScope.launch(ioDispatcher) {
            preferences.setSubtitleRules(rules)
        }
    }

    fun deleteSubtitleRule(index: Int) {
        val current = _uiState.value.subtitleRules
        if (index !in current.indices) return
        val rules = current.toMutableList().apply { removeAt(index) }
        _uiState.update { it.copy(subtitleRules = rules) }
        viewModelScope.launch(ioDispatcher) {
            preferences.setSubtitleRules(rules)
        }
    }

    fun moveSubtitleRule(index: Int, direction: Int) {
        val current = _uiState.value.subtitleRules
        val target = index + direction
        if (index !in current.indices || target !in current.indices) return
        val rules = current.toMutableList().apply {
            val moved = removeAt(index)
            add(target, moved)
        }
        _uiState.update { it.copy(subtitleRules = rules) }
        viewModelScope.launch(ioDispatcher) {
            preferences.setSubtitleRules(rules)
        }
    }

    fun setUndoLimit(limit: Int) {
        viewModelScope.launch(ioDispatcher) {
            preferences.setUndoLimit(limit)
        }
    }

    fun setCustomOutputUri(uri: String?) {
        viewModelScope.launch(ioDispatcher) {
            preferences.setCustomOutputUri(uri)
        }
    }

    /**
     * Resets the export target back to the managed `<working>/output` folder, or to the MediaStore
     * default when no working directory is granted.
     *
     * Resetting to a bare null used to mean "fall back to Movies/LosslessCut", even when a working
     * directory was granted and its `output/` folder already existed. That contradicted what the
     * working-folder feature promises, and it left the archive pointing somewhere else entirely.
     * Re-adopting the managed folder keeps both targets consistent; null is now only the true
     * no-working-directory case.
     */
    fun resetOutputFolder() {
        viewModelScope.launch(ioDispatcher) {
            val treeUri = workingDirectoryStore.getTreeUri()
            if (treeUri == null) {
                preferences.setCustomOutputUri(null)
                return@launch
            }
            val result = workingDirectoryStore.provisionManagedFolders(treeUri)
            preferences.setCustomOutputUri(result.outputUri?.toString())
        }
    }

    fun setAccentColor(color: String) {
        viewModelScope.launch(ioDispatcher) {
            preferences.setAccentColor(color)
        }
    }

    fun setAutoExtractWaveforms(enabled: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            preferences.setAutoExtractWaveforms(enabled)
        }
    }

    fun setVisualFrameStep(step: Int) {
        viewModelScope.launch(ioDispatcher) {
            preferences.setDefaultVisualFrameStep(step)
        }
    }

    fun setCacheCapacityMB(capacityMB: Int) {
        viewModelScope.launch(ioDispatcher) {
            preferences.setCacheCapacityMB(capacityMB)
            refreshCacheUsage()
        }
    }

    fun setCacheRetentionDays(days: Int) {
        viewModelScope.launch(ioDispatcher) {
            preferences.setCacheRetentionDays(days)
            refreshCacheUsage()
        }
    }

    fun clearCache() {
        viewModelScope.launch(ioDispatcher) {
            _uiState.update { it.copy(isClearingCache = true) }
            analysisCache?.clearCache()
            val usage = analysisCache?.getCacheUsageBytes() ?: 0L
            _uiState.update { 
                it.copy(
                    cacheUsageBytes = usage,
                    isClearingCache = false,
                    cacheClearSuccessMessage = true
                )
            }
        }
    }

    fun clearCacheMessageShown() {
        _uiState.update { it.copy(cacheClearSuccessMessage = false) }
    }

    companion object {
        private const val INDEX_UNDO_LIMIT = 0
        private const val INDEX_CUSTOM_OUTPUT_URI = 1
        private const val INDEX_ACCENT_COLOR = 2
        private const val INDEX_AUTO_EXTRACT_WAVEFORMS = 3
        private const val INDEX_VISUAL_FRAME_STEP = 4
        private const val INDEX_CACHE_CAPACITY_MB = 5
        private const val INDEX_CACHE_RETENTION_DAYS = 6
        private const val INDEX_LANGUAGE = 7
        private const val INDEX_DELETE_ORIGINAL_AFTER_EXPORT = 8
    }
}
