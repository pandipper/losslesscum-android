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
    public fun `normalization upper-cases and keeps the FC2 PPV marker`() {
        assertEquals("MIDA-014", SubtitleNumberExtractor.normalize("mida_014"))
        assertEquals("FC2-PPV-1234567", SubtitleNumberExtractor.normalize("fc2_ppv_1234567"))
    }

    @Test
    public fun `fc2 ppv rule wins over the plain fc2 fallback`() {
        val match = SubtitleNumberExtractor.extract("FC2-PPV 5101234 1080p", rules)
        assertEquals("FC2-PPV-5101234", match?.normalized)
    }

    @Test
    public fun `plain fc2 stays as a low priority fallback`() {
        val match = SubtitleNumberExtractor.extract("fc2 1234567", rules)
        assertEquals("FC2-1234567", match?.normalized)
    }

    @Test
    public fun `five letter rule takes priority over the flexible rule`() {
        val match = SubtitleNumberExtractor.extract("huntb 123", rules)
        assertEquals("HUNTB-123", match?.normalized)
    }

    @Test
    public fun `host prefix is skipped and the 4-6 letter code is used`() {
        val info = SubtitleNameParser.parse("hhd800.com@MIDA-123.com.mp4", rules)
        assertEquals("MIDA-123", info.normalizedKey)
        assertNull(info.timecodeRange)
    }

    @Test
    public fun `three letter prefixes are not treated as numbers`() {
        assertNull(SubtitleNameParser.parse("ABP-123.mp4", rules).normalizedKey)
    }

    @Test
    public fun `parser returns key and timecode together`() {
        val name = "RTX_mida-014_09m40s556ms-15m40s556ms.mp4"
        val info = SubtitleNameParser.parse(name, rules)
        assertEquals("MIDA-014", info.normalizedKey)
        assertEquals(SubtitleTimecode.find(name)?.range, info.timecodeRange)
        assertEquals(ClipTimeRange(580_556L, 940_556L), info.timeRange)
    }

    @Test
    public fun `duplicate keys keep one subtitle per key`() {
        val entries = listOf(
            entry("MIDA-014_09m40s556ms-15m40s556ms.mp4", WorkingDirectoryEntry.Kind.VIDEO),
            entry("RTX_mida-014_zh.srt", WorkingDirectoryEntry.Kind.SUBTITLE),
            entry("MIDA-014_zh.srt", WorkingDirectoryEntry.Kind.SUBTITLE)
        )

        val pairs = SubtitlePairing.pair(entries, rules)

        assertEquals(1, pairs.size)
        assertEquals("RTX_mida-014_zh.srt", pairs[0].subtitle.displayName)
    }

    @Test
    public fun `separators are ignored when normalizing`() {
        assertEquals("HUNTB-123", SubtitleNumberExtractor.normalize("huntb 123"))
        assertEquals("HUNTB-123", SubtitleNumberExtractor.normalize("HUNTB_123"))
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

    @Test
    public fun `standardized segment names use the number and the new timecode`() {
        assertEquals(
            "MIDA-014_00s-01s.mp4",
            ExportFileNaming.segmentFileName("RTX_mida-014_source.mp4", rules, "mp4", 0L, 1_000L, true)
        )
    }

    @Test
    public fun `segment names fall back to the original base without a number`() {
        assertEquals(
            "plain clip_00s-01s.mp4",
            ExportFileNaming.segmentFileName("plain clip.mp4", rules, "mp4", 0L, 1_000L, true)
        )
        assertEquals(
            "RTX_mida-014_source_00s-01s.mp4",
            ExportFileNaming.segmentFileName("RTX_mida-014_source.mp4", rules, "mp4", 0L, 1_000L, false)
        )
    }

    @Test
    public fun `merged names keep the merged marker`() {
        assertEquals(
            "MIDA-014_merged.mp4",
            ExportFileNaming.mergedFileName("RTX_mida-014_source.mp4", rules, "mp4", true)
        )
        assertEquals(
            "RTX_mida-014_source_merged.mp4",
            ExportFileNaming.mergedFileName("RTX_mida-014_source.mp4", rules, "mp4", false)
        )
    }

    @Test
    public fun `standardized clip names keep the timecode range`() {
        assertEquals(
            "MIDA-014_09m40s556ms-15m40s556ms.mp4",
            ExportFileNaming.standardizedClipFileName(
                "RTX_mida-014_09m40s556ms-15m40s556ms.mp4",
                rules,
                true
            )
        )
        assertEquals(
            "RTX_mida-014_09m40s556ms-15m40s556ms.mp4",
            ExportFileNaming.standardizedClipFileName(
                "RTX_mida-014_09m40s556ms-15m40s556ms.mp4",
                rules,
                false
            )
        )
    }

    @Test
    public fun `the number key ignores timecode digits`() {
        assertEquals(
            "MIDA-014",
            ExportFileNaming.numberKey("MIDA-014_09m40s556ms-15m40s556ms.mp4", rules)
        )
        assertNull(ExportFileNaming.numberKey("clip_09m40s556ms-15m40s556ms.mp4", rules))
    }

    @Test
    public fun `collision suffix goes before the extension`() {
        assertEquals("MIDA-014_1.mp4", ExportFileNaming.appendSuffix("MIDA-014.mp4", 1))
        assertEquals("MIDA-014_2", ExportFileNaming.appendSuffix("MIDA-014", 2))
    }

    @Test
    public fun `unique names append the first free suffix`() {
        assertEquals(
            "MIDA-014.mp4",
            ExportFileNaming.uniqueName("MIDA-014.mp4", emptyList())
        )
        assertEquals(
            "MIDA-014_1.mp4",
            ExportFileNaming.uniqueName("MIDA-014.mp4", listOf("mida-014.MP4"))
        )
        assertEquals(
            "MIDA-014_2.mp4",
            ExportFileNaming.uniqueName(
                "MIDA-014.mp4",
                listOf("MIDA-014.mp4", "MIDA-014_1.mp4")
            )
        )
    }

    @Test
    public fun `unique pair names also keep the subtitle name free`() {
        assertEquals(
            "MIDA-014.mp4",
            ExportFileNaming.uniquePairName("MIDA-014.mp4", emptyList())
        )
        assertEquals(
            "MIDA-014_1.mp4",
            ExportFileNaming.uniquePairName("MIDA-014.mp4", listOf("MIDA-014.srt"))
        )
        assertEquals(
            "MIDA-014_2.mp4",
            ExportFileNaming.uniquePairName(
                "MIDA-014.mp4",
                listOf("MIDA-014.mp4", "MIDA-014_1.srt")
            )
        )
    }

    private fun entry(name: String, kind: WorkingDirectoryEntry.Kind) =
        WorkingDirectoryEntry(uri = "content://test/$name", displayName = name, kind = kind)
}
