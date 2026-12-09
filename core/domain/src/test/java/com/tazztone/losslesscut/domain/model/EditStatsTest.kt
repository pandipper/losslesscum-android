package com.tazztone.losslesscut.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

public class EditStatsTest {

    private fun record(
        durationMs: Long = 100_000L,
        clipCount: Int = 3,
        keptMs: Long = 50_000L,
        editingMs: Long = 60_000L
    ) = EditStatRecord(
        durationMs = durationMs,
        clipCount = clipCount,
        keptMs = keptMs,
        openedAtMs = 0L,
        exportedAtMs = editingMs
    )

    @Test
    public fun `empty records yield empty stats`() {
        val stats = EditStats.from(emptyList())
        assertEquals(0, stats.sessionCount)
        assertEquals(0.0, stats.averageSegments, 0.001)
    }

    @Test
    public fun `averages segments and editing time`() {
        val stats = EditStats.from(
            listOf(
                record(clipCount = 2, editingMs = 30_000L),
                record(clipCount = 6, editingMs = 90_000L)
            )
        )
        assertEquals(2, stats.sessionCount)
        assertEquals(4.0, stats.averageSegments, 0.001)
        assertEquals(60_000L, stats.averageEditingMs)
    }

    @Test
    public fun `kept ratio is clamped to one`() {
        // keptMs larger than durationMs should not push the ratio above 100%.
        val stats = EditStats.from(listOf(record(durationMs = 1000L, keptMs = 5000L)))
        assertEquals(1.0, stats.averageKeptRatio, 0.001)
    }

    @Test
    public fun `zero duration records do not divide by zero`() {
        val stats = EditStats.from(listOf(record(durationMs = 0L, keptMs = 0L)))
        assertEquals(0.0, stats.averageKeptRatio, 0.001)
    }

    @Test
    public fun `editing time is capped so a forgotten session cannot skew the average`() {
        val huge = EditStatRecord(
            durationMs = 1000L,
            clipCount = 1,
            keptMs = 500L,
            openedAtMs = 0L,
            exportedAtMs = 10 * 60 * 60 * 1000L
        )
        assertEquals(EditStatRecord.MAX_TRACKED_EDIT_MS, huge.editingMs)
    }

    @Test
    public fun `negative elapsed time clamps to zero`() {
        val weird = EditStatRecord(1000L, 1, 500L, openedAtMs = 5000L, exportedAtMs = 1000L)
        assertEquals(0L, weird.editingMs)
    }

    @Test
    public fun `histogram counts land in the right buckets`() {
        val stats = EditStats.from(
            listOf(
                record(durationMs = 100L, keptMs = 10L),   // 10% -> bucket 1
                record(durationMs = 100L, keptMs = 30L),   // 30% -> bucket 2
                record(durationMs = 100L, keptMs = 95L)    // 95% -> bucket 5
            )
        )
        assertEquals(EditStats.KEPT_RATIO_BUCKETS.size, stats.keptRatioHistogram.size)
        assertEquals(1, stats.keptRatioHistogram[0].second)
        assertEquals(1, stats.keptRatioHistogram[1].second)
        assertEquals(0, stats.keptRatioHistogram[2].second)
        assertEquals(0, stats.keptRatioHistogram[3].second)
        assertEquals(1, stats.keptRatioHistogram[4].second)
        // Buckets must account for every record exactly once.
        assertEquals(3, stats.keptRatioHistogram.sumOf { it.second })
    }

    @Test
    public fun `recent segment counts keep only the newest sessions in order`() {
        val records = (1..20).map { record(clipCount = it) }
        val stats = EditStats.from(records)

        assertEquals(EditStats.RECENT_TREND_POINTS, stats.recentSegmentCounts.size)
        // Records arrive in write order, so the tail is the newest and must stay in that order.
        assertEquals(listOf(9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20), stats.recentSegmentCounts)
    }

    @Test
    public fun `recent segment counts are untouched when fewer than the cap`() {
        val stats = EditStats.from(listOf(record(clipCount = 4), record(clipCount = 7)))
        assertEquals(listOf(4, 7), stats.recentSegmentCounts)
    }

    @Test
    public fun `totals sum every record`() {
        val stats = EditStats.from(
            listOf(
                record(durationMs = 1000L, keptMs = 400L, editingMs = 10_000L),
                record(durationMs = 3000L, keptMs = 600L, editingMs = 20_000L)
            )
        )
        assertEquals(4000L, stats.totalSourceMs)
        assertEquals(1000L, stats.totalKeptMs)
        assertEquals(30_000L, stats.totalEditingMs)
    }

    @Test
    public fun `empty stats expose zero totals and no trend points`() {
        val stats = EditStats.from(emptyList())
        assertEquals(0L, stats.totalSourceMs)
        assertEquals(0L, stats.totalKeptMs)
        assertEquals(0L, stats.totalEditingMs)
        assertTrue(stats.recentSegmentCounts.isEmpty())
    }

    @Test
    public fun `source length ranking buckets records and sorts longest first`() {
        val stats = EditStats.from(
            listOf(
                record(durationMs = 30_000L),        // 0.5 min -> <1m bucket
                record(durationMs = 3 * 60_000L),    // 3 min   -> 1-5m bucket
                record(durationMs = 10 * 60_000L),   // 10 min  -> 5-15m
                record(durationMs = 40 * 60_000L),   // 40 min  -> 15-60m
                record(durationMs = 120 * 60_000L)   // 2 h     -> >60m
            )
        )

        assertEquals(5, stats.sourceLengthRows.size)
        // Longest first, so the top row is the >60m bucket.
        assertTrue(stats.sourceLengthRows.first().bucketMinutesUpperBound > 60)
        assertEquals(1, stats.sourceLengthRows.first().count)
        // Every row accounts for exactly one record here.
        assertEquals(5, stats.sourceLengthRows.sumOf { it.count })
        // Descending order must hold across the whole list.
        val bounds = stats.sourceLengthRows.map { it.bucketMinutesUpperBound }
        assertEquals(bounds.sortedDescending(), bounds)
    }

    @Test
    public fun `source length buckets are exclusive on the lower edge`() {
        // Exactly 5 minutes belongs to 1-5m, not 5-15m; exactly 1 minute belongs to <1m.
        val stats = EditStats.from(
            listOf(
                record(durationMs = 60_000L),
                record(durationMs = 5 * 60_000L)
            )
        )
        val rows = stats.sourceLengthRows.associateBy { it.bucketMinutesUpperBound }
        assertEquals(1, rows[1]?.count)
        assertEquals(1, rows[5]?.count)
        assertEquals(2, stats.sourceLengthRows.sumOf { it.count })
    }

    @Test
    public fun `empty buckets are dropped from the ranking`() {
        val stats = EditStats.from(listOf(record(durationMs = 3 * 60_000L)))
        assertEquals(1, stats.sourceLengthRows.size)
        assertEquals(5, stats.sourceLengthRows.first().bucketMinutesUpperBound)
    }

    @Test
    public fun `hourly counts bucket exports by hour of day`() {
        // The helper sets openedAtMs = 0 and exportedAtMs = editingMs, so the absolute export time
        // is exactly the editing duration; the derived hour is that value modulo 24 h.
        val stats = EditStats.from(
            listOf(
                record(editingMs = 0L),               // hour 0
                record(editingMs = 3600_000L),        // hour 1
                record(editingMs = 3600_000L * 2)     // hour 2
            )
        )
        assertEquals(24, stats.hourlyExportCounts.size)
        assertEquals(3, stats.hourlyExportCounts.sum())
        assertEquals(1, stats.hourlyExportCounts[0])
        assertEquals(1, stats.hourlyExportCounts[1])
        assertEquals(1, stats.hourlyExportCounts[2])
    }

    @Test
    public fun `hourly counts wrap around a full day`() {
        val oneDay = 24L * 3600_000L
        // editingMs is capped at two hours for the *duration* metric, but the raw exportedAtMs is
        // not capped, so a 24 h offset still lands on hour 0.
        val stats = EditStats.from(
            listOf(record(editingMs = 0L), record(editingMs = oneDay))
        )
        assertEquals(2, stats.hourlyExportCounts[0])
        assertEquals(2, stats.hourlyExportCounts.sum())
    }
}
