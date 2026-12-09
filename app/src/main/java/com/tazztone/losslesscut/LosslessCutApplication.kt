package com.tazztone.losslesscut
import com.tazztone.losslesscut.di.*
import com.tazztone.losslesscut.customviews.*
import com.tazztone.losslesscut.R
import com.tazztone.losslesscut.data.*
import com.tazztone.losslesscut.ui.*
import com.tazztone.losslesscut.utils.*
import com.tazztone.losslesscut.viewmodel.*

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.google.android.material.color.DynamicColors
import com.tazztone.losslesscut.BuildConfig
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class LosslessCutApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
        applyPersistedLanguage()
        // Export failure reports live in :core:data, which cannot read :app's BuildConfig without
        // inverting the module graph. Seed the values here so the report shows the real version.
        BuildConfigVersion.provide(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
    }

    /**
     * Applies the saved app language before the first Activity inflates resources.
     *
     * `AppCompatDelegate` only restores the locale itself through `autoStoreLocales`, and that
     * path is deliberately limited to API < 33; on 33+ the platform keeps the locale in the
     * framework and a process death drops it back to the system default. Reading the mirrored
     * value here makes the choice survive on every supported API level.
     */
    private fun applyPersistedLanguage() {
        val tag = AppPreferences(this).getLanguageSync()
        val desired = if (tag == AppPreferences.LANGUAGE_SYSTEM) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(tag)
        }
        // Re-applying the same list still triggers a config change on some OEM builds,
        // so only touch it when it actually differs.
        if (AppCompatDelegate.getApplicationLocales() != desired) {
            AppCompatDelegate.setApplicationLocales(desired)
        }
    }
}
