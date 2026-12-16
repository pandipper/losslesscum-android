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
    public val bytesSaved: Long = 0L,
    /**
     * Editing steps represented by the undo/redo history at export time.
     *
     * Taken from the existing history stacks rather than recorded per action: the stack is capped
     * by the undo-limit setting, so a very long session records at most that many steps. The
     * alternative — counting every action in a separate counter — would be accurate past the cap
     * but adds instrumentation to every edit path for a vanity number.
     *
     * Defaults to 0 so records written before the field existed deserialize and aggregate cleanly.
     */
    public val operationCount: Int = 0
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
 * Aggregates raw edit records into the numbers shown on the dashboard.
 *
 * The charts the card used to carry are gone: the kept-ratio histogram, the recent-segments trend,
 * the source-length ranking and the hourly strip all described the distribution of past sessions,
 * which is not what the card is for. What remains is the averages of the work itself plus the
 * lifetime totals — time and storage the cuts kept out of the output, and how many editing steps
 * went into them.
 */
public data class EditStats(
    public val sessionCount: Int = 0,
    /** Average exported segments per session. */
    public val averageSegments: Double = 0.0,
    /** Average active editing time, in milliseconds. */
    public val averageEditingMs: Long = 0L,
    /** Share of source duration that ended up exported, 0..1. */
    public val averageKeptRatio: Double = 0.0,
    /** Total source duration processed across all sessions, milliseconds. */
    public val totalSourceMs: Long = 0L,
    /** Total duration actually exported across all sessions, milliseconds. */
    public val totalKeptMs: Long = 0L,
    /** Sum of active editing time across all sessions, milliseconds. */
    public val totalEditingMs: Long = 0L,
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
    public val totalBytesSaved: Long = 0L,
    /**
     * Total editing steps across every session, taken from the undo/redo history depth at export.
     */
    public val totalOperations: Long = 0L
) {
    public companion object {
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

            return EditStats(
                sessionCount = records.size,
                averageSegments = avgSegments,
                averageEditingMs = avgEditing,
                averageKeptRatio = ratios.average(),
                totalSourceMs = records.sumOf { it.durationMs },
                totalKeptMs = records.sumOf { it.keptMs },
                totalEditingMs = records.sumOf { it.editingMs },
                // Clamped per record: a source shorter than what was written (a container with
                // heavier overhead, or a size the provider reported inconsistently) would otherwise
                // subtract from the total and understate every other session's saving.
                totalTrimmedMs = records.sumOf { (it.durationMs - it.keptMs).coerceAtLeast(0L) },
                totalBytesSaved = records.sumOf { it.bytesSaved.coerceAtLeast(0L) },
                totalOperations = records.sumOf { it.operationCount.coerceAtLeast(0).toLong() }
            )
        }
    }
}
