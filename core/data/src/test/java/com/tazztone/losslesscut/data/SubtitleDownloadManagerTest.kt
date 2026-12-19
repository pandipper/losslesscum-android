package com.tazztone.losslesscut.data

import android.net.Uri
import com.tazztone.losslesscut.domain.model.SubtitleNumberRules
import com.tazztone.losslesscut.domain.model.WorkingDirectoryEntry
import com.tazztone.losslesscut.utils.StorageUtils
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SubtitleDownloadManagerTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val store = mockk<WorkingDirectoryStore>(relaxed = true)
    private val preferences = mockk<AppPreferences>(relaxed = true)
    private val storageUtils = mockk<StorageUtils>(relaxed = true)
    private val client = mockk<SubtitleCatClient>(relaxed = true)
    private val rules = SubtitleNumberRules.DEFAULT_RULES
    private val folder = "content://tree/root/document/folder"
    private val otherFolder = "content://tree/root/document/other"

    private lateinit var manager: SubtitleDownloadManager

    @Before
    fun setUp() {
        manager = SubtitleDownloadManager(
            workingDirectoryStore = store,
            preferences = preferences,
            storageUtils = storageUtils,
            subtitleCatClient = client,
            safLock = SafLock(),
            ioDispatcher = dispatcher
        )
        coEvery { preferences.subtitleRulesFlow } returns flowOf(rules)
        coEvery { store.listChildNames(any()) } returns emptyList()
        coEvery { client.downloadSimplifiedChinese(any(), any()) } returns SRT
        coEvery { storageUtils.writeSubtitleSidecarAtomically(any(), any(), any()) } returns
            Uri.parse("content://test/subtitle.srt")
    }

    @Test
    fun `downloads the subtitle without renaming the video`() = runTest {
        coEvery { store.scanEntriesRecursive() } returns listOf(
            video("hhd800.com@MIDA-014.com.mp4", folder)
        )

        manager.run()

        coVerify(exactly = 1) {
            storageUtils.writeSubtitleSidecarAtomically(
                fileName = "MIDA-014.srt",
                content = SRT,
                targetFolderUri = Uri.parse(folder)
            )
        }
        coVerify(exactly = 0) { store.renameDocument(any(), any()) }
        assertEquals(1, manager.state.value.added)
        assertEquals(1, manager.state.value.total)
        assertEquals(1, manager.state.value.completed)
        assertFalse(manager.state.value.running)
        assertTrue(manager.state.value.finished)
    }

    @Test
    fun `deduplicates the network lookup but writes one file per folder`() = runTest {
        coEvery { store.scanEntriesRecursive() } returns listOf(
            video("MIDA-014-a.mp4", folder),
            video("MIDA-014-b.mp4", otherFolder)
        )

        manager.run()

        coVerify(exactly = 1) { client.downloadSimplifiedChinese("MIDA-014", rules) }
        coVerify(exactly = 2) {
            storageUtils.writeSubtitleSidecarAtomically(
                fileName = "MIDA-014.srt",
                content = SRT,
                targetFolderUri = any()
            )
        }
        assertEquals(2, manager.state.value.added)
    }

    @Test
    fun `skips a video that already has a same-key subtitle`() = runTest {
        coEvery { store.scanEntriesRecursive() } returns listOf(
            video("MIDA-014.mp4", folder),
            subtitle("MIDA-014.srt", folder)
        )

        manager.run()

        coVerify(exactly = 0) { client.downloadSimplifiedChinese(any(), any()) }
        coVerify(exactly = 0) { storageUtils.writeSubtitleSidecarAtomically(any(), any(), any()) }
        assertEquals(0, manager.state.value.total)
        assertEquals(0, manager.state.value.added)
        assertTrue(manager.state.value.finished)
    }

    @Test
    fun `skips timecode output and unknown names`() = runTest {
        coEvery { store.scanEntriesRecursive() } returns listOf(
            video("MIDA-014_09m40s556ms-15m40s556ms.mp4", folder),
            video("MIDA-015.mp4", folder, insideOutput = true),
            video("plain-clip.mp4", folder)
        )

        manager.run()

        coVerify(exactly = 0) { client.downloadSimplifiedChinese(any(), any()) }
        assertEquals(0, manager.state.value.total)
    }

    @Test
    fun `no Simplified Chinese result counts as processed but adds nothing`() = runTest {
        coEvery { store.scanEntriesRecursive() } returns listOf(
            video("MIDA-014.mp4", folder)
        )
        coEvery { client.downloadSimplifiedChinese(any(), any()) } returns null

        manager.run()

        coVerify(exactly = 0) { storageUtils.writeSubtitleSidecarAtomically(any(), any(), any()) }
        assertEquals(1, manager.state.value.total)
        assertEquals(1, manager.state.value.completed)
        assertEquals(0, manager.state.value.added)
        assertTrue(manager.state.value.finished)
    }

    private fun video(
        name: String,
        parent: String,
        insideOutput: Boolean = false
    ) = WorkingDirectoryEntry(
        uri = "content://test/$parent/$name",
        displayName = name,
        kind = WorkingDirectoryEntry.Kind.VIDEO,
        parentUri = parent,
        insideOutput = insideOutput
    )

    private fun subtitle(name: String, parent: String) = WorkingDirectoryEntry(
        uri = "content://test/$parent/$name",
        displayName = name,
        kind = WorkingDirectoryEntry.Kind.SUBTITLE,
        parentUri = parent
    )

    private companion object {
        const val SRT = "1\n00:00:01,000 --> 00:00:02,000\nhi\n"
    }
}
