package com.tazztone.losslesscut.domain.model

/**
 * The start/end pair encoded in an exported clip's file name.
 */
public data class ClipTimeRange(
    public val startMs: Long,
    public val endMs: Long
) {
    public val durationMs: Long get() = endMs - startMs
}

/**
 * One number match inside a file name, with the exact character span for highlighting.
 */
public data class SubtitleNumberMatch(
    public val startIndex: Int,
    public val endIndexExclusive: Int,
    public val raw: String,
    public val normalized: String
)

/**
 * A timecode range found in a file name and the character span it occupies.
 */
public data class TimecodeMatch(
    public val range: IntRange,
    public val timeRange: ClipTimeRange
)

/**
 * Parses the `09m40s556ms-15m40s556ms` style range written into exported clip names.
 *
 * The format is deliberately the same as [TimeUtils.formatFilenameDuration], including the
 * optional hour, minute and millisecond parts. Units are parsed independently so `45s`, `01m15s`
 * and `01h01m05s` all work.
 */
public object SubtitleTimecode {
    public val RANGE_REGEX: Regex = Regex(
        """(?<![a-z0-9])((?:\d{2}h)?(?:\d{2,3}m)?\d{2}s(?:\d{3}ms)?)-((?:\d{2}h)?(?:\d{2,3}m)?\d{2}s(?:\d{3}ms)?)(?![a-z0-9])""",
        RegexOption.IGNORE_CASE
    )

    private val TOKEN_REGEX = Regex(
        """(?:(\d{2})h)?(?:(\d{2,3})m)?(\d{2})s(?:(\d{3})ms)?""",
        RegexOption.IGNORE_CASE
    )

    public fun find(name: String): TimecodeMatch? {
        val match = RANGE_REGEX.find(name) ?: return null
        val start = parseToken(match.groupValues[1]) ?: return null
        val end = parseToken(match.groupValues[2]) ?: return null
        if (end <= start) return null
        return TimecodeMatch(match.range, ClipTimeRange(start, end))
    }

    public fun parse(name: String): ClipTimeRange? = find(name)?.timeRange

    private fun parseToken(token: String): Long? {
        val match = TOKEN_REGEX.matchEntire(token.trim()) ?: return null
        val hours = match.groupValues[1].toLongOrNull() ?: 0L
        val minutes = match.groupValues[2].toLongOrNull() ?: 0L
        val seconds = match.groupValues[3].toLongOrNull() ?: return null
        val millis = match.groupValues[4].toLongOrNull() ?: 0L
        return hours * 3_600_000L + minutes * 60_000L + seconds * 1000L + millis
    }
}

/**
 * The built-in number extraction rules. Users may edit the list; the timeline regex is not
 * editable because the exporter owns that format.
 */
public object SubtitleNumberRules {
    public val DEFAULT_RULES: List<String> = listOf(
        """(?<![a-z0-9])fc2[-_]?(?:ppv[-_]?)?\d{5,8}(?!\d)""",
        """(?<![a-z0-9])(?:t28|[a-z]{2,6})[-_]?\d{3,5}(?!\d)""",
        """(?<![a-z0-9])(?:\d{6}[-_]\d{2,3}|(?:1pondo|carib|heyzo)[-_]?\d{4,7})(?!\d)"""
    )
}

/**
 * Applies the user-editable number rules in order and normalizes the first hit.
 */
public object SubtitleNumberExtractor {
    public fun extract(name: String, rules: List<String>): SubtitleNumberMatch? {
        for (rule in rules) {
            val regex = runCatching { Regex(rule, RegexOption.IGNORE_CASE) }.getOrNull() ?: continue
            val match = regex.find(name) ?: continue
            return SubtitleNumberMatch(
                startIndex = match.range.first,
                endIndexExclusive = match.range.last + 1,
                raw = match.value,
                normalized = normalize(match.value)
            )
        }
        return null
    }

    public fun normalize(raw: String): String {
        return raw.uppercase()
            .replace('_', '-')
            .replace(Regex("[-_]?PPV[-_]?"), "-")
            .replace(Regex("-+"), "-")
            .trim('-')
    }

    public fun isValidPattern(pattern: String): Boolean =
        pattern.isNotBlank() && runCatching { Regex(pattern) }.isSuccess
}

/**
 * A video clip that carries both a time range and a recognizable number in its file name.
 */
public data class SubtitleClip(
    public val uri: String,
    public val displayName: String,
    public val timeRange: ClipTimeRange,
    public val numberMatch: SubtitleNumberMatch
) {
    public val outputFileName: String
        get() = displayName.substringBeforeLast('.') + ".srt"
}

/**
 * A source subtitle that is not itself a previously split clip.
 */
public data class SubtitleSource(
    public val uri: String,
    public val displayName: String,
    public val numberMatch: SubtitleNumberMatch
)

/**
 * One clip/subtitle pair shown in the confirmation list.
 */
public data class SubtitlePair(
    public val clip: SubtitleClip,
    public val subtitle: SubtitleSource
)

/**
 * Classifies scanned entries and pairs clips with source subtitles by normalized number.
 */
public object SubtitlePairing {
    public fun pair(
        entries: List<WorkingDirectoryEntry>,
        rules: List<String>
    ): List<SubtitlePair> {
        val clips = entries.mapNotNull { entry ->
            if (entry.kind != WorkingDirectoryEntry.Kind.VIDEO) return@mapNotNull null
            val timecode = SubtitleTimecode.find(entry.displayName) ?: return@mapNotNull null
            // Mask the time range with spaces instead of deleting it: the number rules then
            // cannot pick digits out of the timecode, while every match index still points at
            // the original file name for the red highlight.
            val searchable = entry.displayName.replaceRange(
                timecode.range,
                " ".repeat(timecode.range.last - timecode.range.first + 1)
            )
            val number = SubtitleNumberExtractor.extract(searchable, rules) ?: return@mapNotNull null
            SubtitleClip(entry.uri, entry.displayName, timecode.timeRange, number)
        }

        val subtitles = entries.mapNotNull { entry ->
            if (entry.kind != WorkingDirectoryEntry.Kind.SUBTITLE) return@mapNotNull null
            if (SubtitleTimecode.find(entry.displayName) != null) return@mapNotNull null
            val number = SubtitleNumberExtractor.extract(entry.displayName, rules) ?: return@mapNotNull null
            SubtitleSource(entry.uri, entry.displayName, number)
        }

        return clips.flatMap { clip ->
            subtitles
                .filter { it.numberMatch.normalized == clip.numberMatch.normalized }
                .map { SubtitlePair(clip, it) }
        }
    }
}
