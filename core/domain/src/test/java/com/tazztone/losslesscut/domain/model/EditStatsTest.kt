package com.tazztone.losslesscut.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

public class EditStatsTest {

    private fun record(
        durationMs: Long = 100_000L,
        clipCount: Int = 3,
        keptMs: Long = 50_000L,
        editingMs: Long = 60_000L,
        bytesSaved: Long = 0L,
        operationCount: Int = 0
    ) = EditStatRecord(
        durationMs = durationMs,
        clipCount = clipCount,
        keptMs = keptMs,
        openedAtMs = 0L,
        exportedAtMs = editingMs,
        bytesSaved = bytesSaved,
        operationCount = operationCount
    )

    @Test
    public fun `empty records yield empty stats`() {
        val stats = EditStats.from(emptyList())
        assertEquals(0, stats.sessionCount)
        assertEquals(0.0, stats.averageSegments, 0.001)
        assertEquals(0L, stats.totalOperations)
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
    public fun `empty stats expose zero totals`() {
        val stats = EditStats.from(emptyList())
        assertEquals(0L, stats.totalSourceMs)
        assertEquals(0L, stats.totalKeptMs)
        assertEquals(0L, stats.totalEditingMs)
        assertEquals(0L, stats.totalTrimmedMs)
        assertEquals(0L, stats.totalBytesSaved)
    }

    @Test
    public fun `trimmed duration is summed and clamped per record`() {
        val stats = EditStats.from(
            listOf(
                record(durationMs = 10_000L, keptMs = 4_000L),
                // A kept duration longer than the source must not subtract from another session.
                record(durationMs = 1_000L, keptMs = 5_000L)
            )
        )
        assertEquals(6_000L, stats.totalTrimmedMs)
    }

    @Test
    public fun `bytes saved ignores negative values`() {
        val stats = EditStats.from(
            listOf(
                record(bytesSaved = 5_000L),
                record(bytesSaved = -3_000L)
            )
        )
        assertEquals(5_000L, stats.totalBytesSaved)
    }

    @Test
    public fun `operation counts are summed across sessions`() {
        val stats = EditStats.from(
            listOf(
                record(operationCount = 7),
                record(operationCount = 12),
                record(operationCount = 3)
            )
        )
        assertEquals(22L, stats.totalOperations)
    }

    @Test
    public fun `operation counts ignore negative values`() {
        val stats = EditStats.from(listOf(record(operationCount = -4)))
        assertEquals(0L, stats.totalOperations)
    }

    @Test
    public fun `records without operation counts contribute zero`() {
        val stats = EditStats.from(listOf(record()))
        assertEquals(0L, stats.totalOperations)
    }

    @Test
    public fun `kept ratio averages across records`() {
        val stats = EditStats.from(
            listOf(
                record(durationMs = 100L, keptMs = 10L),
                record(durationMs = 100L, keptMs = 50L),
                record(durationMs = 100L, keptMs = 90L)
            )
        )
        // (0.1 + 0.5 + 0.9) / 3
        assertEquals(0.5, stats.averageKeptRatio, 0.001)
        assertTrue(stats.sessionCount == 3)
    }
}
