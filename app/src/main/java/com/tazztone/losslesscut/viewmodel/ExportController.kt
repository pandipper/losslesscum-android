package com.tazztone.losslesscut.viewmodel

import com.tazztone.losslesscut.domain.model.MediaClip
import com.tazztone.losslesscut.domain.usecase.ExportUseCase
import kotlinx.coroutines.flow.Flow

/**
 * Runs segment exports through [ExportUseCase].
 *
 * Snapshots used to live here too; that feature is gone, so this is now a thin pass-through that
 * maps the UI-level [ExportSettings] onto the use-case parameters.
 */
class ExportController(
    private val exportUseCase: ExportUseCase
) {

    fun exportSegments(
        clips: List<MediaClip>,
        selectedClipIndex: Int,
        settings: ExportSettings
    ): Flow<ExportUseCase.Result> {
        val params = ExportUseCase.Params(
            clips = clips,
            selectedClipIndex = selectedClipIndex,
            keepAudio = settings.keepAudio,
            keepVideo = settings.keepVideo,
            rotationOverride = settings.rotationOverride,
            mergeSegments = settings.mergeSegments,
            selectedTracks = settings.selectedTracks,
            deleteOriginalAfterExport = settings.deleteOriginalAfterExport,
            numberRules = settings.numberRules,
            standardizeFileNames = settings.standardizeFileNames,
            withSubtitle = settings.withSubtitle
        )
        return exportUseCase.execute(params)
    }
}
