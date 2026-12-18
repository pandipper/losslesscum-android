package com.tazztone.losslesscut.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the merge-group contract: grouping is a property of a segment, and it only changes how the
 * export splits into files.
 *
 * The risk this guards against is silent: a merge group that is ignored produces a perfectly valid
 * export with one file per cut, so nothing fails and the user just gets the wrong shape of output.
 */
internal class ExportPlanTest {

    private fun segment(start: Long, end: Long, group: Int? = null) = TrimSegment(
        startMs = start,
        endMs = end,
        action = SegmentAction.KEEP,
        mergeGroupId = group
    )

    private fun clip(segments: List<TrimSegment>, name: String = "a.mp4") = MediaClip(
        uri = "content://test/$name",
        fileName = name,
        durationMs = 10_000L,
        width = 1920,
        height = 1080,
        videoMime = "video/mp4",
        audioMime = "audio/aac",
        sampleRate = 44_100,
        channelCount = 2,
        fps = 30f,
        rotation = 0,
        isAudioOnly = false,
        segments = segments
    )

    @Test
    internal fun `ungrouped segments export one file each`() {
        val groups = ExportPlanner.plan(
            listOf(clip(listOf(segment(0, 100), segment(200, 300), segment(400, 500)))),
            mergeSegments = false
        )

        assertEquals(3, groups.size)
        assertTrue(groups.all { it.segments.size == 1 })
    }

    @Test
    internal fun `segments sharing a group become one file`() {
        val groups = ExportPlanner.plan(
            listOf(
                clip(
                    listOf(
                        segment(0, 100, group = 1),
                        segment(200, 300, group = 1),
                        segment(400, 500)
                    )
                )
            ),
            mergeSegments = false
        )

        // One file for the group plus one for the ungrouped segment.
        assertEquals(2, groups.size)
        val merged = groups.first { it.segments.size == 2 }
        // The group spans two 100 ms cuts, so the output is 200 ms long even though it runs from 0
        // to 300 on the source timeline. This is the number the dialog reports.
        assertEquals(200L, merged.durationMs)
        assertEquals(0L, merged.startMs)
        assertEquals(300L, merged.endMs)
    }

    @Test
    internal fun `two separate groups stay separate files`() {
        val groups = ExportPlanner.plan(
            listOf(
                clip(
                    listOf(
                        segment(0, 100, group = 1),
                        segment(200, 300, group = 2),
                        segment(400, 500, group = 1)
                    )
                )
            ),
            mergeSegments = false
        )

        assertEquals(2, groups.size)
        // Group 1 holds the first and third cuts, in timeline order.
        val group1 = groups.first { it.segments.size == 2 }
        assertEquals(listOf(0L, 400L), group1.segments.map { it.startMs })
    }

    @Test
    internal fun `combined mode ignores groups and writes a single file`() {
        val groups = ExportPlanner.plan(
            listOf(
                clip(listOf(segment(0, 100, group = 1), segment(200, 300))),
                clip(listOf(segment(0, 50, group = 7)), name = "b.mp4")
            ),
            mergeSegments = true
        )

        assertEquals(1, groups.size)
        assertEquals(3, groups.single().segments.size)
    }

    @Test
    internal fun `discarded segments never reach the plan`() {
        val discarded = TrimSegment(
            startMs = 0,
            endMs = 100,
            action = SegmentAction.DISCARD,
            mergeGroupId = 1
        )
        val groups = ExportPlanner.plan(
            listOf(clip(listOf(discarded, segment(200, 300, group = 1)))),
            mergeSegments = false
        )

        assertEquals(1, groups.size)
        assertEquals(1, groups.single().segments.size)
    }

    @Test
    internal fun `file count matches the number of planned groups`() {
        val clips = listOf(
            clip(listOf(segment(0, 100, group = 1), segment(200, 300, group = 1), segment(400, 500)))
        )

        assertEquals(
            ExportPlanner.plan(clips, mergeSegments = false).size,
            ExportPlanner.outputFileCount(clips, mergeSegments = false)
        )
        assertEquals(2, ExportPlanner.outputFileCount(clips, mergeSegments = false))
    }

    @Test
    internal fun `an empty playlist plans nothing`() {
        assertTrue(ExportPlanner.plan(emptyList(), mergeSegments = false).isEmpty())
        assertTrue(ExportPlanner.plan(emptyList(), mergeSegments = true).isEmpty())
    }

    @Test
    internal fun `exports with a subtitle go into the with_subtitle folder`() {
        assertEquals("with_subtitle", ExportPlanner.subFolderFor(withSubtitle = true))
        assertNull(ExportPlanner.subFolderFor(withSubtitle = false))
    }
}
