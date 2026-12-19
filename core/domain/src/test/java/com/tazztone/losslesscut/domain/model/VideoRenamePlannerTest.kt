package com.tazztone.losslesscut.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

public class VideoRenamePlannerTest {

    private val rules = SubtitleNumberRules.DEFAULT_RULES
    private val folder = "content://tree/root/document/folder"

    @Test
    public fun `plans the normalized name for a numbered video`() {
        val entries = listOf(
            entry("hhd800.com@MIDA-123.com.mp4"),
            entry("other.mp4")
        )

        val candidates = VideoRenamePlanner.plan(
            entries,
            rules,
            mapOf(folder to entries.map { it.displayName })
        )

        assertEquals(1, candidates.size)
        assertEquals("hhd800.com@MIDA-123.com.mp4", candidates[0].sourceName)
        assertEquals("MIDA-123.mp4", candidates[0].targetName)
        assertFalse(candidates[0].blocked)
    }

    @Test
    public fun `skips timecode output non-video and unknown names`() {
        val entries = listOf(
            entry("MIDA-014_09m40s556ms-15m40s556ms.mp4"),
            entry("MIDA-015.mp4", insideOutput = true),
            entry("MIDA-016.mp4", kind = WorkingDirectoryEntry.Kind.AUDIO),
            entry("MIDA-017.srt", kind = WorkingDirectoryEntry.Kind.SUBTITLE),
            entry("plain-clip.mp4")
        )

        val candidates = VideoRenamePlanner.plan(
            entries,
            rules,
            mapOf(folder to entries.map { it.displayName })
        )

        assertTrue(candidates.isEmpty())
    }

    @Test
    public fun `skips a video that already has the normalized name`() {
        val entries = listOf(entry("MIDA-014.mp4"))

        val candidates = VideoRenamePlanner.plan(
            entries,
            rules,
            mapOf(folder to entries.map { it.displayName })
        )

        assertTrue(candidates.isEmpty())
    }

    @Test
    public fun `allows a case-only rename but blocks another existing target`() {
        val entries = listOf(entry("mida-014.mp4"))

        val allowed = VideoRenamePlanner.plan(
            entries,
            rules,
            mapOf(folder to listOf("mida-014.mp4"))
        )
        assertEquals("MIDA-014.mp4", allowed.single().targetName)
        assertFalse(allowed.single().blocked)

        val blocked = VideoRenamePlanner.plan(
            entries,
            rules,
            mapOf(folder to listOf("mida-014.mp4", "MIDA-014.mp4"))
        )
        assertTrue(blocked.single().blocked)
    }

    @Test
    public fun `blocks every candidate that wants the same target in one folder`() {
        val entries = listOf(
            entry("MIDA-014-a.mp4"),
            entry("MIDA-014-b.mp4")
        )

        val candidates = VideoRenamePlanner.plan(
            entries,
            rules,
            mapOf(folder to entries.map { it.displayName })
        )

        assertEquals(2, candidates.size)
        assertTrue(candidates.all { it.targetName == "MIDA-014.mp4" })
        assertTrue(candidates.all { it.blocked })
    }

    @Test
    public fun `the same key in different folders does not collide`() {
        val otherFolder = "content://tree/root/document/other"
        val entries = listOf(
            entry("hhd800.com@MIDA-123.com.mp4", parent = folder),
            entry("MIDA-123_other.mp4", parent = otherFolder)
        )

        val candidates = VideoRenamePlanner.plan(
            entries,
            rules,
            mapOf(
                folder to listOf("hhd800.com@MIDA-123.com.mp4"),
                otherFolder to listOf("MIDA-123_other.mp4")
            )
        )

        assertEquals(2, candidates.size)
        assertTrue(candidates.none { it.blocked })
        assertEquals(setOf("MIDA-123.mp4"), candidates.map { it.targetName }.toSet())
    }

    private fun entry(
        name: String,
        kind: WorkingDirectoryEntry.Kind = WorkingDirectoryEntry.Kind.VIDEO,
        parent: String = folder,
        insideOutput: Boolean = false
    ) = WorkingDirectoryEntry(
        uri = "content://test/$parent/$name",
        displayName = name,
        kind = kind,
        parentUri = parent,
        insideOutput = insideOutput
    )
}
