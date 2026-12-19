package com.tazztone.losslesscut.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

import com.tazztone.losslesscut.domain.cache.IAnalysisCache
import com.tazztone.losslesscut.domain.model.SubtitleNumberRules
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "lossless_cut_prefs")

@Singleton
class AppPreferences @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val analysisCache: IAnalysisCache? = null
) {

    private object PreferencesKeys {
        val UNDO_LIMIT = intPreferencesKey("undo_limit")
        val ACCENT_COLOR = stringPreferencesKey("accent_color")
        val CUSTOM_OUTPUT_URI = stringPreferencesKey("custom_output_uri")
        val AUTO_EXTRACT_WAVEFORMS = booleanPreferencesKey("auto_extract_waveforms")
        val DEFAULT_VISUAL_FRAME_STEP = intPreferencesKey("default_visual_frame_step")
        val CACHE_CAPACITY_MB = intPreferencesKey("cache_capacity_mb")
        val CACHE_RETENTION_DAYS = intPreferencesKey("cache_retention_days")
        val LANGUAGE = stringPreferencesKey("language")
        val DELETE_ORIGINAL_AFTER_EXPORT = booleanPreferencesKey("delete_original_after_export")
        val DEFAULT_ORIENTATION = stringPreferencesKey("default_orientation")
        val ARCHIVE_AFTER_EXPORT = booleanPreferencesKey("archive_after_export")
        val MERGE_SEGMENTS_DEFAULT = booleanPreferencesKey("merge_segments_default")
        val SUBTITLE_RULES = stringPreferencesKey("subtitle_number_rules")
        val SUBTITLE_VISIBLE = booleanPreferencesKey("subtitle_visible")
        val SUBTITLE_FONT_SIZE = intPreferencesKey("subtitle_font_size")
        val SUBTITLE_BOLD = booleanPreferencesKey("subtitle_bold")
        val SUBTITLE_SHADOW_PERCENT = intPreferencesKey("subtitle_shadow_percent")
        val STANDARDIZE_EXPORT_NAMES = booleanPreferencesKey("standardize_export_names")
    }

    private val sharedPrefs = context.getSharedPreferences("theme_prefs", Context.MODE_PRIVATE)

    fun getAccentColorSync(): String {
        return sharedPrefs.getString("accent_color", "cyan") ?: "cyan"
    }

    /**
     * Synchronous language read for Application/Activity startup, mirroring [accentColorFlow].
     *
     * The DataStore flow drives the settings UI, but locale has to be applied before the first
     * Activity inflates any resources, which rules out a suspending read. `autoStoreLocales`
     * (see AndroidManifest) only restores the locale on API < 33 and never on 33+, so this
     * mirror is the single reliable startup source on every API level.
     */
    fun getLanguageSync(): String {
        return sharedPrefs.getString(KEY_LANGUAGE, LANGUAGE_SYSTEM) ?: LANGUAGE_SYSTEM
    }

    val accentColorFlow: Flow<String> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.ACCENT_COLOR] ?: "cyan"
        }

    val undoLimitFlow: Flow<Int> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.UNDO_LIMIT] ?: 30
        }

    val customOutputUriFlow: Flow<String?> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.CUSTOM_OUTPUT_URI]
        }

    val autoExtractWaveformsFlow: Flow<Boolean> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.AUTO_EXTRACT_WAVEFORMS] ?: false
        }

    val defaultVisualFrameStepFlow: Flow<Int> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.DEFAULT_VISUAL_FRAME_STEP] ?: DEFAULT_FRAME_STEP
        }

    suspend fun setUndoLimit(limit: Int) {
        require(limit in 1..100) { "Undo limit must be between 1 and 100" }
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.UNDO_LIMIT] = limit
        }
    }

    suspend fun setAccentColor(colorName: String) {
        sharedPrefs.edit().putString("accent_color", colorName).apply()
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.ACCENT_COLOR] = colorName
        }
    }

    suspend fun setCustomOutputUri(uri: String?) {
        context.dataStore.edit { preferences ->
            if (uri == null) {
                preferences.remove(PreferencesKeys.CUSTOM_OUTPUT_URI)
            } else {
                preferences[PreferencesKeys.CUSTOM_OUTPUT_URI] = uri
            }
        }
    }

    suspend fun setAutoExtractWaveforms(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.AUTO_EXTRACT_WAVEFORMS] = enabled
        }
    }

    suspend fun setDefaultVisualFrameStep(frameStep: Int) {
        require(frameStep == AUTO_FRAME_STEP || frameStep in MIN_FRAME_STEP..MAX_FRAME_STEP) {
            "Frame step must be 0 (Auto) or between $MIN_FRAME_STEP and $MAX_FRAME_STEP"
        }
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.DEFAULT_VISUAL_FRAME_STEP] = frameStep
        }
    }

    val cacheCapacityMBFlow: Flow<Int> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.CACHE_CAPACITY_MB] ?: DEFAULT_CACHE_CAPACITY_MB
        }

    val cacheRetentionDaysFlow: Flow<Int> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.CACHE_RETENTION_DAYS] ?: DEFAULT_CACHE_RETENTION_DAYS
        }

    val languageFlow: Flow<String> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.LANGUAGE] ?: "system"
        }

    val deleteOriginalAfterExportFlow: Flow<Boolean> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.DELETE_ORIGINAL_AFTER_EXPORT] ?: false
        }

    suspend fun setDeleteOriginalAfterExport(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.DELETE_ORIGINAL_AFTER_EXPORT] = enabled
        }
    }

    suspend fun setLanguage(language: String) {
        // Mirror into SharedPreferences so the next cold start can apply the locale
        // synchronously in Application.onCreate(), before any Activity is created.
        sharedPrefs.edit().putString(KEY_LANGUAGE, language).apply()
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.LANGUAGE] = language
        }
    }

    suspend fun setCacheCapacityMB(capacityMB: Int) {
        require(capacityMB in MIN_CACHE_CAPACITY_MB..MAX_CACHE_CAPACITY_MB) {
            "Cache capacity must be between $MIN_CACHE_CAPACITY_MB and $MAX_CACHE_CAPACITY_MB MiB"
        }
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.CACHE_CAPACITY_MB] = capacityMB
        }
        analysisCache?.updateCachePolicy(capacityMB * BYTES_PER_MIB, cacheRetentionDaysFlow.first())
    }

    suspend fun setCacheRetentionDays(days: Int) {
        require(days in MIN_CACHE_RETENTION_DAYS..MAX_CACHE_RETENTION_DAYS) {
            "Cache retention must be between $MIN_CACHE_RETENTION_DAYS and $MAX_CACHE_RETENTION_DAYS days"
        }
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.CACHE_RETENTION_DAYS] = days
        }
        analysisCache?.updateCachePolicy(cacheCapacityMBFlow.first() * BYTES_PER_MIB, days)
    }

    suspend fun applyAnalysisCachePolicy() {
        analysisCache?.updateCachePolicy(
            cacheCapacityMBFlow.first() * BYTES_PER_MIB,
            cacheRetentionDaysFlow.first()
        )
    }

    /**
     * Preferred editor orientation: "portrait" or "landscape".
     *
     * Shared by the settings row and the editor's rotate button so the two always agree: rotating
     * in the editor records the new default instead of only flipping the current activity.
     */
    val defaultOrientationFlow: Flow<String> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { preferences ->
            preferences[PreferencesKeys.DEFAULT_ORIENTATION] ?: ORIENTATION_PORTRAIT
        }

    /** Synchronous read for Activity startup, where collecting a Flow would be too late. */
    suspend fun getDefaultOrientation(): String = defaultOrientationFlow.first()

    suspend fun setDefaultOrientation(orientation: String) {
        require(orientation == ORIENTATION_PORTRAIT || orientation == ORIENTATION_LANDSCAPE) {
            "Orientation must be $ORIENTATION_PORTRAIT or $ORIENTATION_LANDSCAPE"
        }
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.DEFAULT_ORIENTATION] = orientation
        }
    }

    /**
     * Whether the export dialog should archive the sources. Remembered so the user does not have to
     * re-tick the same two boxes before every export.
     */
    val archiveAfterExportFlow: Flow<Boolean> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { preferences ->
            preferences[PreferencesKeys.ARCHIVE_AFTER_EXPORT] ?: false
        }

    suspend fun setArchiveAfterExport(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.ARCHIVE_AFTER_EXPORT] = enabled
        }
    }

    /** Last used "merge segments into one file" choice in the export dialog. */
    val mergeSegmentsDefaultFlow: Flow<Boolean> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { preferences ->
            preferences[PreferencesKeys.MERGE_SEGMENTS_DEFAULT] ?: true
        }

    suspend fun setMergeSegmentsDefault(merge: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.MERGE_SEGMENTS_DEFAULT] = merge
        }
    }

    /**
     * User-editable number extraction rules, in order.
     *
     * No stored value means the built-in list has never been touched. An explicitly stored empty
     * list is respected: deleting every rule must stay deleted instead of silently restoring the
     * defaults on the next scan.
     */
    val subtitleRulesFlow: Flow<List<String>> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { preferences ->
            val raw = preferences[PreferencesKeys.SUBTITLE_RULES] ?: return@map SubtitleNumberRules.DEFAULT_RULES
            runCatching { Json.decodeFromString(ListSerializer(String.serializer()), raw) }
                .getOrElse { SubtitleNumberRules.DEFAULT_RULES }
                .map { rule ->
                    if (rule == SubtitleNumberRules.LEGACY_FLEXIBLE_RULE) {
                        SubtitleNumberRules.FLEXIBLE_RULE
                    } else {
                        rule
                    }
                }
        }

    suspend fun setSubtitleRules(rules: List<String>) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SUBTITLE_RULES] =
                Json.encodeToString(ListSerializer(String.serializer()), rules)
        }
    }

    /**
     * Whether exported videos and matched clips are renamed to `{number}_{timecode}`.
     *
     * On by default. It only changes the base name; the timecode is always kept. Subtitle sidecars
     * follow the video name either way.
     */
    val standardizeFileNamesFlow: Flow<Boolean> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { preferences ->
            preferences[PreferencesKeys.STANDARDIZE_EXPORT_NAMES] ?: true
        }

    suspend fun setStandardizeFileNames(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.STANDARDIZE_EXPORT_NAMES] = enabled
        }
    }

    /** Whether the editor monitor draws the selected subtitle. */
    val subtitleVisibleFlow: Flow<Boolean> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { preferences ->
            preferences[PreferencesKeys.SUBTITLE_VISIBLE] ?: true
        }

    suspend fun setSubtitleVisible(visible: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SUBTITLE_VISIBLE] = visible
        }
    }

    /** Monitor subtitle size in sp. */
    val subtitleFontSizeFlow: Flow<Int> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { preferences ->
            preferences[PreferencesKeys.SUBTITLE_FONT_SIZE] ?: DEFAULT_SUBTITLE_FONT_SIZE
        }

    suspend fun setSubtitleFontSize(size: Int) {
        require(size in MIN_SUBTITLE_FONT_SIZE..MAX_SUBTITLE_FONT_SIZE) {
            "Subtitle font size must be between $MIN_SUBTITLE_FONT_SIZE and $MAX_SUBTITLE_FONT_SIZE"
        }
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SUBTITLE_FONT_SIZE] = size
        }
    }

    /** Whether the monitor subtitle uses a synthesized bold face. */
    val subtitleBoldFlow: Flow<Boolean> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { preferences ->
            preferences[PreferencesKeys.SUBTITLE_BOLD] ?: false
        }

    suspend fun setSubtitleBold(bold: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SUBTITLE_BOLD] = bold
        }
    }

    /** Monitor subtitle shadow strength, 0 (off) to 100 (deep gray). */
    val subtitleShadowPercentFlow: Flow<Int> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { preferences ->
            preferences[PreferencesKeys.SUBTITLE_SHADOW_PERCENT] ?: DEFAULT_SUBTITLE_SHADOW_PERCENT
        }

    suspend fun setSubtitleShadowPercent(percent: Int) {
        require(percent in MIN_SUBTITLE_SHADOW_PERCENT..MAX_SUBTITLE_SHADOW_PERCENT) {
            "Subtitle shadow percent must be between $MIN_SUBTITLE_SHADOW_PERCENT and $MAX_SUBTITLE_SHADOW_PERCENT"
        }
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SUBTITLE_SHADOW_PERCENT] = percent
        }
    }

    companion object {
        private const val BYTES_PER_MIB = 1024L * 1024L
        const val ORIENTATION_PORTRAIT = "portrait"
        const val ORIENTATION_LANDSCAPE = "landscape"
        const val AUTO_FRAME_STEP = 0
        const val DEFAULT_FRAME_STEP = 5
        const val MIN_FRAME_STEP = 1
        const val MAX_FRAME_STEP = 30
        const val DEFAULT_CACHE_CAPACITY_MB = 1000
        const val MIN_CACHE_CAPACITY_MB = 50
        const val MAX_CACHE_CAPACITY_MB = 1000
        const val DEFAULT_CACHE_RETENTION_DAYS = 30
        const val MIN_CACHE_RETENTION_DAYS = 1
        const val MAX_CACHE_RETENTION_DAYS = 90
        const val DEFAULT_SUBTITLE_FONT_SIZE = 22
        const val MIN_SUBTITLE_FONT_SIZE = 10
        const val MAX_SUBTITLE_FONT_SIZE = 40
        const val DEFAULT_SUBTITLE_SHADOW_PERCENT = 100
        const val MIN_SUBTITLE_SHADOW_PERCENT = 0
        const val MAX_SUBTITLE_SHADOW_PERCENT = 100

        const val KEY_LANGUAGE = "language"
        const val LANGUAGE_SYSTEM = "system"
    }
}
