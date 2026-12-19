package com.tazztone.losslesscut.viewmodel

import com.tazztone.losslesscut.data.AppPreferences
import com.tazztone.losslesscut.data.WorkingDirectoryStore
import com.tazztone.losslesscut.domain.model.SubtitleNumberRules
import com.tazztone.losslesscut.domain.model.WorkingDirectoryEntry
import com.tazztone.losslesscut.utils.StorageUtils
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleMatchViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val store = mockk<WorkingDirectoryStore>(relaxed = true)
    private val preferences = mockk<AppPreferences>(relaxed = true)
    private val storageUtils = mockk<StorageUtils>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { store.getTreeUri() } returns null
        coEvery { preferences.subtitleRulesFlow } returns flowOf(SubtitleNumberRules.DEFAULT_RULES)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `scan only pairs locally and never writes a subtitle`() = runTest {
        coEvery { store.scanEntriesRecursive() } returns listOf(
            entry(
                "MIDA-014_09m40s556ms-15m40s556ms.mp4",
                WorkingDirectoryEntry.Kind.VIDEO
            ),
            entry("RTX_mida-014_zh.srt", WorkingDirectoryEntry.Kind.SUBTITLE)
        )
        val viewModel = SubtitleMatchViewModel(store, preferences, storageUtils, dispatcher)

        viewModel.startScanIfNeeded()

        val state = viewModel.state.value
        assertFalse(state.scanning)
        assertEquals(1, state.pairs.size)
        assertEquals(
            "MIDA-014_09m40s556ms-15m40s556ms.mp4",
            state.pairs[0].clip.displayName
        )
        coVerify(exactly = 1) { store.scanEntriesRecursive() }
        coVerify(exactly = 0) {
            storageUtils.writeSubtitleSidecar(any(), any(), any(), any())
        }
    }

    private fun entry(name: String, kind: WorkingDirectoryEntry.Kind) = WorkingDirectoryEntry(
        uri = "content://test/$name",
        displayName = name,
        kind = kind
    )
}
