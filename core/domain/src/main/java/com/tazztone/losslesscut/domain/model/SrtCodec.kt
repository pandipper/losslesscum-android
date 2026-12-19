package com.tazztone.losslesscut.domain.model

/**
 * One subtitle cue with millisecond timing.
 */
public data class SrtCue(
    public val startMs: Long,
    public val endMs: Long,
    public val text: String
)

/**
 * Parses and slices SubRip subtitles.
 *
 * The editor deals in millisecond ranges, so cues are converted to that unit up front. Parsing is
 * intentionally lenient: real-world SRT files carry BOMs, CRLF, stray blank lines and occasional
 * missing indices, and rejecting those would be worse than skipping a malformed block.
 */
public object SrtCodec {

    private val TIMING = Regex(
        """(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})"""
    )

    public fun parse(content: String): List<SrtCue> {
        val normalized = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val blocks = normalized.split(Regex("\n{2,}"))
        val cues = mutableListOf<SrtCue>()

        for (block in blocks) {
            val lines = block.trim('\n').lines()
            if (lines.isEmpty()) continue

            val timingIndex = lines.indexOfFirst { TIMING.containsMatchIn(it) }
            if (timingIndex < 0) continue

            val match = TIMING.find(lines[timingIndex]) ?: continue
            val groups = match.groupValues
            val startMs = toMillis(groups[1], groups[2], groups[3], groups[4])
            // A cue that ends before it starts is unusable; drop it rather than emit a negative span.
            val endMs = toMillis(groups[5], groups[6], groups[7], groups[8])
            if (endMs <= startMs) continue

            val text = lines.drop(timingIndex + 1).joinToString("\n").trim()
            cues += SrtCue(startMs = startMs, endMs = endMs, text = text)
        }
        return cues.sortedBy { it.startMs }
    }

    /**
     * Returns the cue active at [positionMs], or null when no cue covers it.
     *
     * Cues are sorted by start time, so this binary-searches the last start at or before the
     * position and then checks whether its end has not passed. Start is inclusive and end is
     * exclusive, matching how subtitle renderers switch at the boundary.
     */
    public fun cueAt(cues: List<SrtCue>, positionMs: Long): SrtCue? {
        var low = 0
        var high = cues.lastIndex
        var candidate: SrtCue? = null
        while (low <= high) {
            val mid = (low + high) ushr 1
            val cue = cues[mid]
            if (cue.startMs <= positionMs) {
                candidate = cue
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return candidate?.takeIf { positionMs < it.endMs }
    }

    /**
     * Slices [cues] to [ranges] and stitches the pieces onto a continuous timeline.
     *
     * Order matters: each kept range contributes its cues with the range's own start subtracted, then
     * the accumulated duration of every earlier range is added back. Simply subtracting the range
     * start would leave later pieces at their original offsets, so a merged export would drift further
     * out of sync with every additional segment.
     *
     * Cues straddling a cut are clipped to the range rather than dropped.
     */
    public fun sliceToRanges(cues: List<SrtCue>, ranges: List<LongRange>): List<SrtCue> {
        val out = mutableListOf<SrtCue>()
        var accumulatedMs = 0L

        for (range in ranges) {
            val rangeStart = range.first
            val rangeEnd = range.last

            for (cue in cues) {
                val overlapStart = maxOf(cue.startMs, rangeStart)
                val overlapEnd = minOf(cue.endMs, rangeEnd)
                if (overlapEnd <= overlapStart) continue

                val newStart = accumulatedMs + (overlapStart - rangeStart)
                val newEnd = accumulatedMs + (overlapEnd - rangeStart)
                out += SrtCue(startMs = newStart, endMs = newEnd, text = cue.text)
            }

            accumulatedMs += (rangeEnd - rangeStart)
        }
        return out
    }

    /**
     * Slices [cues] for one single-range output, rebasing the cue times onto that file's timeline.
     *
     * A per-segment export starts at 00:00 in the output file, so every cue has to lose the
     * segment's own start offset. This is the same arithmetic [sliceToRanges] does for a one-element
     * range list, kept separate because the per-file sidecar case is what the export now writes and
     * a single-range helper makes the intent at the call site unambiguous.
     */
    public fun sliceToRange(cues: List<SrtCue>, range: LongRange): List<SrtCue> =
        sliceToRanges(cues, listOf(range))

    public fun serialize(cues: List<SrtCue>): String {
        val builder = StringBuilder()
        cues.forEachIndexed { index, cue ->
            builder.append(index + 1).append('\n')
            builder.append(formatTimestamp(cue.startMs))
                .append(" --> ")
                .append(formatTimestamp(cue.endMs))
                .append('\n')
            builder.append(cue.text).append('\n')
            if (index != cues.lastIndex) builder.append('\n')
        }
        return builder.toString()
    }

    public fun formatTimestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val hours = clamped / 3_600_000L
        val minutes = (clamped % 3_600_000L) / 60_000L
        val seconds = (clamped % 60_000L) / 1000L
        val millis = clamped % 1000L
        return "%02d:%02d:%02d,%03d".format(hours, minutes, seconds, millis)
    }

    private fun toMillis(h: String, m: String, s: String, ms: String): Long {
        val millisPart = ms.padEnd(3, '0').take(3).toLong()
        return h.toLong() * 3_600_000L +
            m.toLong() * 60_000L +
            s.toLong() * 1000L +
            millisPart
    }
}
