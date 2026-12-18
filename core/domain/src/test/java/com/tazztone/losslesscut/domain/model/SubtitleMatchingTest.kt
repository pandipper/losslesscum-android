package com.tazztone.losslesscut.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

public class SubtitleMatchingTest {

    private val rules = SubtitleNumberRules.DEFAULT_RULES

    @Test
    public fun `timecode parses the exporter format with every unit present`() {
        val range = SubtitleTimecode.parse("MIDA-014_09m40s556ms-15m40s556ms.mp4")
        assertEquals(ClipTimeRange(580_556L, 940_556L), range)
    }

    @Test
    public fun `timecode parses omitted minute and millisecond parts`() {
        assertEquals(
            ClipTimeRange(45_000L, 90_000L),
            SubtitleTimecode.parse("clip_45s-01m30s.mp4")
        )
        assertEquals(
            ClipTimeRange(50L, 75_000L),
            SubtitleTimecode.parse("clip_00s050ms-01m15s.mp4")
        )
    }

    @Test
    public fun `timecode parses hours`() {
        assertEquals(
            ClipTimeRange(3_665_000L, 3_725_000L),
            SubtitleTimecode.parse("clip_01h01m05s-01h02m05s.mp4")
        )
    }

    @Test
    public fun `timecode rejects a reversed or missing range`() {
        assertNull(SubtitleTimecode.parse("clip_15m40s-09m40s.mp4"))
        assertNull(SubtitleTimecode.parse("clip_09m40s.mp4"))
    }

    @Test
    public fun `number extraction takes the first matching rule and ignores case`() {
        val match = SubtitleNumberExtractor.extract("RTX_mida_014_zh.srt", rules)
        assertEquals("MIDA-014", match?.normalized)
        assertEquals("mida_014", match?.raw)
    }

    @Test
    public fun `normalization upper-cases and removes ppv markers`() {
        assertEquals("MIDA-014", SubtitleNumberExtractor.normalize("mida_014"))
        assertEquals("FC2-1234567", SubtitleNumberExtractor.normalize("fc2_ppv_1234567"))
    }

    @Test
    public fun `pairing keeps only clips with a timecode and a number`() {
        val entries = listOf(
            entry("MIDA-014_09m40s556ms-15m40s556ms.mp4", WorkingDirectoryEntry.Kind.VIDEO),
            entry("no-timecode.mp4", WorkingDirectoryEntry.Kind.VIDEO),
            entry("RTX_mida-014_zh.srt", WorkingDirectoryEntry.Kind.SUBTITLE),
            entry("MIDA-014_09m40s556ms-15m40s556ms.srt", WorkingDirectoryEntry.Kind.SUBTITLE)
        )

        val pairs = SubtitlePairing.pair(entries, rules)

        assertEquals(1, pairs.size)
        assertEquals("MIDA-014_09m40s556ms-15m40s556ms.mp4", pairs[0].clip.displayName)
        assertEquals("RTX_mida-014_zh.srt", pairs[0].subtitle.displayName)
    }

    @Test
    public fun `one subtitle pairs with every matching clip`() {
        val entries = listOf(
            entry("MIDA-014_09m40s556ms-15m40s556ms.mp4", WorkingDirectoryEntry.Kind.VIDEO),
            entry("MIDA-014_55m40s556ms-58m40s556ms.mp4", WorkingDirectoryEntry.Kind.VIDEO),
            entry("RTX_mida-014_zh.srt", WorkingDirectoryEntry.Kind.SUBTITLE)
        )

        val pairs = SubtitlePairing.pair(entries, rules)

        assertEquals(2, pairs.size)
        assertEquals("MIDA-014_09m40s556ms-15m40s556ms.mp4", pairs[0].clip.displayName)
        assertEquals("MIDA-014_55m40s556ms-58m40s556ms.mp4", pairs[1].clip.displayName)
        assertEquals("RTX_mida-014_zh.srt", pairs[0].subtitle.displayName)
        assertEquals("RTX_mida-014_zh.srt", pairs[1].subtitle.displayName)
    }

    @Test
    public fun `the timecode is not fed to the number rules`() {
        val entries = listOf(
            entry("MIDA-014_09m40s556ms-15m40s556ms.mp4", WorkingDirectoryEntry.Kind.VIDEO)
        )

        val pairs = SubtitlePairing.pair(entries, listOf("""s\d{3}"""))

        assertEquals(0, pairs.size)
    }


    @Test
    public fun `the clip output keeps the video base name`() {
        val clip = SubtitlePairing.pair(
            listOf(
                entry("MIDA-014_09m40s556ms-15m40s556ms.mp4", WorkingDirectoryEntry.Kind.VIDEO),
                entry("RTX_mida-014_zh.srt", WorkingDirectoryEntry.Kind.SUBTITLE)
            ),
            rules
        ).single().clip

        assertEquals("MIDA-014_09m40s556ms-15m40s556ms.srt", clip.outputFileName)
        assertEquals(580_556L, clip.timeRange.startMs)
        assertEquals(940_556L, clip.timeRange.endMs)
    }

    private fun entry(name: String, kind: WorkingDirectoryEntry.Kind) =
        WorkingDirectoryEntry(uri = "content://test/$name", displayName = name, kind = kind)
}
