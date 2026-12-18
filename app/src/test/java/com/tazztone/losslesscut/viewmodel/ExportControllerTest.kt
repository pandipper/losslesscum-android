package com.tazztone.losslesscut.viewmodel

import com.tazztone.losslesscut.domain.model.MediaClip
import com.tazztone.losslesscut.domain.usecase.ExportUseCase
import io.mockk.*
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.UUID

class ExportControllerTest {

    private val mockExportUseCase = mockk<ExportUseCase>(relaxed = true)

    private lateinit var exportController: ExportController

    @Before
    fun setUp() {
        exportController = ExportController(mockExportUseCase)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun createMockClip(uri: String, durationMs: Long) = MediaClip(
        id = UUID.randomUUID(),
        uri = uri,
        fileName = "test.mp4",
        durationMs = durationMs,
        width = 1920,
        height = 1080,
        videoMime = "video/mp4",
        audioMime = "audio/aac",
        sampleRate = 44100,
        channelCount = 2,
        fps = 30f,
        rotation = 0,
        isAudioOnly = false
    )

    @Test
    fun testExportSegments_mapsParametersCorrectly() {
        val clip = createMockClip("content://mock/video.mp4", 1000L)
        val clips = listOf(clip)
        val selectedIndex = 0
        val settings = ExportSettings(
            keepAudio = true,
            keepVideo = false,
            rotationOverride = 90,
            mergeSegments = true,
            selectedTracks = listOf(1, 2),
            numberRules = listOf("abc"),
            standardizeFileNames = false,
            withSubtitle = true
        )

        exportController.exportSegments(clips, selectedIndex, settings)

        val paramsSlot = slot<ExportUseCase.Params>()
        verify { mockExportUseCase.execute(capture(paramsSlot)) }

        val capturedParams = paramsSlot.captured
        assertEquals(clips, capturedParams.clips)
        assertEquals(selectedIndex, capturedParams.selectedClipIndex)
        assertEquals(settings.keepAudio, capturedParams.keepAudio)
        assertEquals(settings.keepVideo, capturedParams.keepVideo)
        assertEquals(settings.rotationOverride, capturedParams.rotationOverride)
        assertEquals(settings.mergeSegments, capturedParams.mergeSegments)
        assertEquals(settings.selectedTracks, capturedParams.selectedTracks)
        assertEquals(settings.numberRules, capturedParams.numberRules)
        assertEquals(settings.standardizeFileNames, capturedParams.standardizeFileNames)
        assertEquals(settings.withSubtitle, capturedParams.withSubtitle)
    }
}
