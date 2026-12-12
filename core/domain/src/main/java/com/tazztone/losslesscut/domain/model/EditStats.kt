package com.tazztone.losslesscut.domain.model

import kotlinx.serialization.Serializable

/**
 * One completed editing session, recorded when an export succeeds.
 *
 * Kept in a separate store from the session snapshots: those are deleted on a successful export,
 * so they cannot answer "how long do my edits usually take" — the record disappears at exactly the
 * moment the data becomes interesting.
 */
@Serializable
public data class EditStatRecord(
    /** Source media length. */
    public val durationMs: Long,
    /** How many KEEP segments were exported. */
    public val clipCount: Int,
    /** Total kept time across all exported segments. */
    public val keptMs: Long,
    public val openedAtMs: Long,
    public val exportedAtMs: Long,
    /**
     * Bytes freed on disk by this export: source size minus the size of everything written.
     *
     * Zero for records written before the field existed, and zero when the provider refused to
     * report a size. The dashboard treats a zero as "not measured" and leaves it out of the
     * average rather than counting it as "nothing was saved".
     */
    public val bytesSaved: Long = 0L
) {
    /**
     * Active editing time, capped at two hours.
     *
     * Wall-clock from open to export is the honest measure, but a session left open overnight would
     * dominate every average, so long tails are clipped rather than recorded raw.
     */
    public val editingMs: Long
        get() = (exportedAtMs - openedAtMs).coerceIn(0L, MAX_TRACKED_EDIT_MS)

    public companion object {
        public const val MAX_TRACKED_EDIT_MS: Long = 2 * 60 * 60 * 1000L
    }
}

/**
 * Aggregates raw edit records into the three headline numbers shown on the dashboard.
 */
public data class EditStats(
    public val sessionCount: Int = 0,
    /** Average exported segments per session. */
    public val averageSegments: Double = 0.0,
    /** Average active editing time, in milliseconds. */
    public val averageEditingMs: Long = 0L,
    /** Share of source duration that ended up exported, 0..1. */
    public val averageKeptRatio: Double = 0.0,
    /**
     * Retained-duration histogram over fixed buckets, used by the ratio chart.
     * Each entry is (bucketUpperBoundRatio, count).
     */
    public val keptRatioHistogram: List<Pair<Float, Int>> = emptyList(),
    /**
     * Average exported segments for the most recent sessions, oldest first.
     *
     * Feeds the trend line: the headline average hides whether output is getting more surgical or
     * looser. Capped so a long history does not turn the sparkline into noise.
     */
    public val recentSegmentCounts: List<Int> = emptyList(),
    /** Total source duration processed across all sessions, milliseconds. */
    public val totalSourceMs: Long = 0L,
    /** Total duration actually exported across all sessions, milliseconds. */
    public val totalKeptMs: Long = 0L,
    /** Sum of active editing time across all sessions, milliseconds. */
    public val totalEditingMs: Long = 0L,
    /**
     * Sessions bucketed by source length, longest first.
     *
     * Answers "what do I actually edit" without naming files: the user asked not to surface file
     * names, and source length is the property that changes how the work feels.
     */
    public val sourceLengthRows: List<SourceLengthRow> = emptyList(),
    /**
     * Export counts per hour of day, 0..23.
     *
     * Feeds the heat strip. Hour comes from the device clock at export time; it is stored as a
     * plain millisecond timestamp, so this is derived rather than recorded separately.
     */
    public val hourlyExportCounts: List<Int> = emptyList(),
    /**
     * Total media removed by cutting, across every session, in milliseconds.
     *
     * This is the headline the dashboard shows as "time saved": source duration minus exported
     * duration, summed. It is a duration of material that no longer has to be watched, scrubbed or
     * stored — not a claim about how long the user sat in front of the app, which
     * [totalEditingMs] already covers.
     */
    public val totalTrimmedMs: Long = 0L,
    /**
     * Total bytes not written to storage, across every session.
     *
     * Source size minus output size, summed over the sessions that reported both. Sessions with an
     * unmeasured size contribute nothing instead of a negative or invented number.
     */
    public val totalBytesSaved: Long = 0L
) {
    /** One bar of the source-length ranking. */
    public data class SourceLengthRow(
        /** Bucket label resource id is resolved in the UI layer; this is the ordinal. */
        public val bucketMinutesUpperBound: Int,
        public val count: Int
    ) {
        public companion object {
            /** Upper bounds, in minutes, of the length buckets. */
            public val BUCKET_MINUTES: List<Int> = listOf(1, 5, 15, 60, Int.MAX_VALUE)
        }
    }

    public companion object {
        /** Bucket edges for the kept-ratio chart: 0-20%, 20-40%, ... 80-100%. */
        public val KEPT_RATIO_BUCKETS: List<Float> =
            listOf(0.2f, 0.4f, 0.6f, 0.8f, 1.0f)

        /** How many of the newest sessions the trend line shows. */
        public const val RECENT_TREND_POINTS: Int = 12

        public fun from(records: List<EditStatRecord>): EditStats {
            if (records.isEmpty()) return EditStats()

            val avgSegments = records.map { it.clipCount }.average()
            val avgEditing = records.map { it.editingMs }.average().toLong()
            val ratios = records.map { record ->
                if (record.durationMs > 0L) {
                    (record.keptMs.toDouble() / record.durationMs).coerceIn(0.0, 1.0)
                } else {
                    0.0
                }
            }

            val histogram = KEPT_RATIO_BUCKETS.map { edge ->
                edge to ratios.count { it <= edge }
            }.let { cumulative ->
                // Convert the cumulative counts into per-bucket counts so the bars are readable.
                var previous = 0
                cumulative.map { (edge, cumulativeCount) ->
                    val count = cumulativeCount - previous
                    previous = cumulativeCount
                    edge to count
                }
            }

            // Records arrive in write order, so the tail is the newest sessions.
            val recentCounts = records
                .takeLast(RECENT_TREND_POINTS)
                .map { it.clipCount }

            // Rank source lengths longest-first so the biggest jobs are at the top of the list.
            // Compared in Long: the last bucket's bound is Int.MAX_VALUE and a video longer than
            // 2^31 minutes would otherwise overflow the multiplication.
            val lengthRows = SourceLengthRow.BUCKET_MINUTES.map { upper ->
                val upperMs = upper.toLong() * 60_000L
                val lowerMs = lowerBoundFor(upper).toLong() * 60_000L
                upper to records.count { record ->
                    record.durationMs <= upperMs && record.durationMs > lowerMs
                }
            }.filter { it.second > 0 }
                .map { (upper, count) -> SourceLengthRow(upper, count) }
                .sortedByDescending { it.bucketMinutesUpperBound }

            val hourly = IntArray(HOURS_PER_DAY)
            records.forEach { record ->
                val hour = ((record.exportedAtMs / MS_PER_HOUR) % HOURS_PER_DAY).toInt()
                if (hour in hourly.indices) hourly[hour]++
            }

            return EditStats(
                sessionCount = records.size,
                averageSegments = avgSegments,
                averageEditingMs = avgEditing,
                averageKeptRatio = ratios.average(),
                keptRatioHistogram = histogram,
                recentSegmentCounts = recentCounts,
                totalSourceMs = records.sumOf { it.durationMs },
                totalKeptMs = records.sumOf { it.keptMs },
                totalEditingMs = records.sumOf { it.editingMs },
                sourceLengthRows = lengthRows,
                hourlyExportCounts = hourly.toList(),
                // Clamped per record: a source shorter than what was written (a container with
                // heavier overhead, or a size the provider reported inconsistently) would otherwise
                // subtract from the total and understate every other session's saving.
                totalTrimmedMs = records.sumOf { (it.durationMs - it.keptMs).coerceAtLeast(0L) },
                totalBytesSaved = records.sumOf { it.bytesSaved.coerceAtLeast(0L) }
            )
        }

        private const val HOURS_PER_DAY = 24
        private const val MS_PER_HOUR = 60L * 60L * 1000L

        /** Exclusive lower bound for a bucket with upper bound [upper], i.e. the previous edge. */
        private fun lowerBoundFor(upper: Int): Int {
            val index = SourceLengthRow.BUCKET_MINUTES.indexOf(upper)
            return if (index > 0) SourceLengthRow.BUCKET_MINUTES[index - 1] else 0
        }
    }
}
