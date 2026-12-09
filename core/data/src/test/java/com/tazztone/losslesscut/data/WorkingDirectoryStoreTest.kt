package com.tazztone.losslesscut.data

import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The working-folder grant is meant to be the *only* folder permission the user ever gives: the
 * output/ and archive/ sub-folders are created inside it and adopted as targets. These tests pin
 * that contract, because losing it silently reintroduces the two extra pickers.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WorkingDirectoryStoreTest {

    private val context = RuntimeEnvironment.getApplication()
    private val preferences = mockk<AppPreferences>(relaxed = true)
    private lateinit var store: WorkingDirectoryStore

    private val treeUri: Uri = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADCIM")

    @Before
    fun setUp() {
        mockkStatic(DocumentFile::class)
        store = WorkingDirectoryStore(context, preferences)
    }

    @After
    fun tearDown() {
        unmockkStatic(DocumentFile::class)
    }

    private fun directory(name: String?, uri: String): DocumentFile = mockk(relaxed = true) {
        every { this@mockk.name } returns name
        every { isDirectory } returns true
        every { this@mockk.uri } returns Uri.parse(uri)
    }

    @Test
    fun `provisioning creates both managed folders when the tree is empty`() = runTest {
        val root = directory("DCIM", "content://tree/root")
        val output = directory("output", "content://tree/root/output")
        val archive = directory("archive", "content://tree/root/archive")

        every { DocumentFile.fromTreeUri(any(), any()) } returns root
        every { root.listFiles() } returnsMany listOf(emptyArray(), emptyArray())
        every { root.createDirectory(WorkingDirectoryStore.OUTPUT_DIR_NAME) } returns output
        every { root.createDirectory(WorkingDirectoryStore.ARCHIVE_DIR_NAME) } returns archive

        val result = store.provisionManagedFolders(treeUri)

        assertTrue(result.isComplete)
        assertEquals(Uri.parse("content://tree/root/output"), result.outputUri)
        assertEquals(Uri.parse("content://tree/root/archive"), result.archiveUri)
        assertEquals("output", result.outputName)
        assertEquals("archive", result.archiveName)
    }

    @Test
    fun `provisioning reuses an existing folder instead of creating a duplicate`() = runTest {
        val root = directory("DCIM", "content://tree/root")
        val existingOutput = directory("output", "content://tree/root/output")
        val existingArchive = directory("archive", "content://tree/root/archive")

        every { DocumentFile.fromTreeUri(any(), any()) } returns root
        every { root.listFiles() } returns arrayOf(existingOutput, existingArchive)

        val result = store.provisionManagedFolders(treeUri)

        assertTrue(result.isComplete)
        assertEquals(Uri.parse("content://tree/root/output"), result.outputUri)
        // Re-granting the same directory must not fork it into "archive (1)".
        verify(exactly = 0) { root.createDirectory(any()) }
    }

    @Test
    fun `provisioning reports a partial result when one folder cannot be created`() = runTest {
        val root = directory("DCIM", "content://tree/root")
        val output = directory("output", "content://tree/root/output")

        every { DocumentFile.fromTreeUri(any(), any()) } returns root
        every { root.listFiles() } returnsMany listOf(emptyArray(), emptyArray())
        every { root.createDirectory(WorkingDirectoryStore.OUTPUT_DIR_NAME) } returns output
        every { root.createDirectory(WorkingDirectoryStore.ARCHIVE_DIR_NAME) } returns null

        val result = store.provisionManagedFolders(treeUri)

        assertFalse(result.isComplete)
        assertEquals(Uri.parse("content://tree/root/output"), result.outputUri)
        assertNull(result.archiveUri)
    }

    @Test
    fun `provisioning degrades to nothing when the tree cannot be opened`() = runTest {
        every { DocumentFile.fromTreeUri(any(), any()) } returns null

        val result = store.provisionManagedFolders(treeUri)

        assertFalse(result.isComplete)
        assertNull(result.outputUri)
        assertNull(result.archiveUri)
    }

    @Test
    fun `adopting the archive folder stores the sub-folder uri and its display name`() {
        val archiveUri = Uri.parse("content://tree/root/archive")

        store.adoptArchiveFolder(archiveUri, "archive")

        // Read back through the same store: the value must survive as the archive target, because
        // archiveFile() resolves getArchiveTreeUri() and would silently stop working otherwise.
        assertEquals(archiveUri, store.getArchiveTreeUri())
        assertEquals("archive", store.getArchiveDisplayName())
    }

    @Test
    fun `adopting the output folder writes the preference the export path reads`() = runTest {
        val outputUri = Uri.parse("content://tree/root/output")

        store.adoptOutputFolder(outputUri)

        coVerify(exactly = 1) { preferences.setCustomOutputUri(outputUri.toString()) }
    }
}
