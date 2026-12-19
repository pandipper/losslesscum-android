package com.tazztone.losslesscut.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

public class SrtCodecTest {

    @Test
    public fun `parse handles standard cue blocks`() {
        val srt = """
            1
            00:00:01,000 --> 00:00:02,500
            Hello

            2
            00:00:03,000 --> 00:00:04,000
            World
        """.trimIndent()

        val cues = SrtCodec.parse(srt)

        assertEquals(2, cues.size)
        assertEquals(1000L, cues[0].startMs)
        assertEquals(2500L, cues[0].endMs)
        assertEquals("Hello", cues[0].text)
        assertEquals("World", cues[1].text)
    }

    @Test
    public fun `parse tolerates BOM CRLF and dot millisecond separators`() {
        val srt = "\uFEFF1\r\n00:00:00.500 --> 00:00:01.200\r\nText\r\n"

        val cues = SrtCodec.parse(srt)

        assertEquals(1, cues.size)
        assertEquals(500L, cues[0].startMs)
        assertEquals(1200L, cues[0].endMs)
    }

    @Test
    public fun `parse keeps multi line text`() {
        val srt = """
            1
            00:00:01,000 --> 00:00:02,000
            line one
            line two
        """.trimIndent()

        val cues = SrtCodec.parse(srt)

        assertEquals("line one\nline two", cues[0].text)
    }

    @Test
    public fun `parse drops cues that end before they start`() {
        val srt = """
            1
            00:00:05,000 --> 00:00:01,000
            broken
        """.trimIndent()

        assertEquals(0, SrtCodec.parse(srt).size)
    }

    @Test
    public fun `parse ignores blocks without timing`() {
        val srt = """
            garbage block

            1
            00:00:01,000 --> 00:00:02,000
            kept
        """.trimIndent()

        val cues = SrtCodec.parse(srt)

        assertEquals(1, cues.size)
        assertEquals("kept", cues[0].text)
    }

    @Test
    public fun `cueAt binary searches the active cue`() {
        val cues = listOf(
            SrtCue(1_000L, 2_000L, "first"),
            SrtCue(3_000L, 4_000L, "second"),
            SrtCue(5_000L, 6_000L, "third")
        )

        assertEquals("first", SrtCodec.cueAt(cues, 1_000L)?.text)
        assertEquals("first", SrtCodec.cueAt(cues, 1_999L)?.text)
        assertEquals(null, SrtCodec.cueAt(cues, 2_000L))
        assertEquals("second", SrtCodec.cueAt(cues, 3_500L)?.text)
        assertEquals(null, SrtCodec.cueAt(cues, 7_000L))
    }

    @Test
    public fun `cueAt returns null before the first cue`() {
        val cues = listOf(SrtCue(1_000L, 2_000L, "first"))

        assertEquals(null, SrtCodec.cueAt(cues, 999L))
        assertEquals(null, SrtCodec.cueAt(emptyList(), 0L))
    }

    @Test
    public fun `sliceToRanges rebases the first range to zero`() {
        val cues = listOf(SrtCue(10_000L, 12_000L, "a"))
        val sliced = SrtCodec.sliceToRanges(cues, listOf(10_000L..20_000L))

        assertEquals(1, sliced.size)
        assertEquals(0L, sliced[0].startMs)
        assertEquals(2_000L, sliced[0].endMs)
    }

    /**
     * The accumulating case: a second kept range must start where the first one ended, not at its
     * own original offset. Subtracting only the range start is the classic off-by-a-segment bug.
     */
    @Test
    public fun `sliceToRanges accumulates duration across multiple ranges`() {
        val cues = listOf(
            SrtCue(10_000L, 11_000L, "first"),
            SrtCue(30_000L, 31_000L, "second")
        )
        // Range one lasts 5s, range two lasts 2s.
        val ranges = listOf(10_000L..15_000L, 30_000L..32_000L)
        val sliced = SrtCodec.sliceToRanges(cues, ranges)

        assertEquals(2, sliced.size)
        // "first" sits at 0 because it starts with range one.
        assertEquals(0L, sliced[0].startMs)
        assertEquals(1_000L, sliced[0].endMs)
        // "second" is offset by range one's 5s, plus its own 0 offset inside range two.
        assertEquals(5_000L, sliced[1].startMs)
        assertEquals(6_000L, sliced[1].endMs)
    }

    @Test
    public fun `sliceToRanges clips cues straddling a cut`() {
        // Cue spans 8s..14s, range starts at 10s, so only the 10s..14s part survives.
        val cues = listOf(SrtCue(8_000L, 14_000L, "straddle"))
        val sliced = SrtCodec.sliceToRanges(cues, listOf(10_000L..20_000L))

        assertEquals(1, sliced.size)
        assertEquals(0L, sliced[0].startMs)
        assertEquals(4_000L, sliced[0].endMs)
    }

    @Test
    public fun `sliceToRanges drops cues outside every range`() {
        val cues = listOf(SrtCue(50_000L, 51_000L, "outside"))
        val sliced = SrtCodec.sliceToRanges(cues, listOf(0L..10_000L))

        assertEquals(0, sliced.size)
    }

    @Test
    public fun `serialize emits valid SRT with sequential indices`() {
        val cues = listOf(
            SrtCue(0L, 1_000L, "a"),
            SrtCue(5_000L, 6_500L, "b")
        )

        val text = SrtCodec.serialize(cues)

        assertEquals(
            """
            1
            00:00:00,000 --> 00:00:01,000
            a

            2
            00:00:05,000 --> 00:00:06,500
            b
            """.trimIndent(),
            text.trimEnd()
        )
    }

    @Test
    public fun `formatTimestamp pads and clamps negatives`() {
        assertEquals("00:00:00,000", SrtCodec.formatTimestamp(-5L))
        assertEquals("01:02:03,004", SrtCodec.formatTimestamp(3_723_004L))
    }
}
