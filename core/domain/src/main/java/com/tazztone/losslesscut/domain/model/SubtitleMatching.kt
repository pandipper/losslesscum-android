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
 *
 * Order is priority: FC2 PPV first, then exact 5-letter + 3-digit numbers, then the wider
 * 4-6-letter + 3-5-digit range, and finally a bare FC2 fallback without PPV. The wider rule
 * deliberately rejects 3-letter prefixes so a host prefix such as `hhd800.com@MIDA-123` is read
 * as `MIDA-123` instead of `HHD-800`.
 */
public object SubtitleNumberRules {
    public const val FC2_PPV_RULE: String =
        """(?<![a-z0-9])fc2[\s\-_]*ppv[\s\-_]*(\d{5,9})(?![a-z0-9])"""
    public const val FIVE_LETTER_RULE: String =
        """(?<![a-z0-9])([a-z]{5})[\s\-_]*(\d{3})(?![a-z0-9])"""
    public const val FLEXIBLE_RULE: String =
        """(?i)(?<![a-z0-9])([a-z]{4,6})[\s\-_]*(\d{3,5})(?![a-z0-9])"""
    public const val FC2_PLAIN_RULE: String =
        """(?<![a-z0-9])fc2[\s\-_]*(\d{5,9})(?![a-z0-9])"""

    /** The old 2-6-letter default, kept only to migrate rules saved by an earlier install. */
    public const val LEGACY_FLEXIBLE_RULE: String =
        """(?<![a-z0-9])([a-z]{2,6})[\s\-_]*(\d{3,5})(?![a-z0-9])"""

    public val DEFAULT_RULES: List<String> = listOf(
        FC2_PPV_RULE,
        FIVE_LETTER_RULE,
        FLEXIBLE_RULE,
        FC2_PLAIN_RULE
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

    /**
     * Produces the canonical pairing key from a raw rule match.
     *
     * FC2 with PPV always becomes `FC2-PPV-<digits>`; everything else becomes
     * `<UPPERCASE LETTERS>-<digits>`. Separators (spaces, underscores, hyphens) are dropped so
     * `huntb 123`, `HUNTB_123` and `HUNTB-123` all share one key.
     */
    public fun normalize(raw: String): String {
        val cleaned = raw.uppercase().trim()
        val fc2 = Regex("""FC2[\s\-_]*(PPV)?[\s\-_]*(\d+)""").find(cleaned)
        if (fc2 != null) {
            val digits = fc2.groupValues[2]
            return if (fc2.groupValues[1].isNotEmpty()) "FC2-PPV-$digits" else "FC2-$digits"
        }
        val standard = Regex("""([A-Z]+)[\s\-_]*(\d+)""").find(cleaned)
        if (standard != null) return "${standard.groupValues[1]}-${standard.groupValues[2]}"
        return cleaned.replace(Regex("""[\s\-_]+"""), "-")
    }

    public fun isValidPattern(pattern: String): Boolean =
        pattern.isNotBlank() && runCatching { Regex(pattern) }.isSuccess
}

/**
 * The parsed parts of one file name: the pairing key and the optional clip time range.
 *
 * [numberMatch] keeps the original character span so the UI can highlight the same characters
 * that produced [normalizedKey].
 */
public data class SubtitleNameInfo(
    public val normalizedKey: String?,
    public val timecodeRange: IntRange?,
    public val timeRange: ClipTimeRange?,
    public val numberMatch: SubtitleNumberMatch?
)

/**
 * The single entry point for turning a video or subtitle file name into its pairing key and
 * timecode. The timecode is masked before the number rules run, so its digits can never become
 * part of the key while the match indices still point at the original name.
 */
public object SubtitleNameParser {
    public fun parse(fileName: String, rules: List<String>): SubtitleNameInfo {
        val timecode = SubtitleTimecode.find(fileName)
        val searchable = if (timecode == null) {
            fileName
        } else {
            fileName.replaceRange(
                timecode.range,
                " ".repeat(timecode.range.last - timecode.range.first + 1)
            )
        }
        val number = SubtitleNumberExtractor.extract(searchable, rules)
        return SubtitleNameInfo(
            normalizedKey = number?.normalized,
            timecodeRange = timecode?.range,
            timeRange = timecode?.timeRange,
            numberMatch = number
        )
    }
}

/**
 * A video clip that carries both a time range and a recognizable number in its file name.
 */
public data class SubtitleClip(
    public val uri: String,
    public val displayName: String,
    public val timeRange: ClipTimeRange,
    public val numberMatch: SubtitleNumberMatch,
    public val parentUri: String? = null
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
 * Managed sub-folder names used by both export flows.
 */
public object OutputFolders {
    public const val ROOT: String = "output"
    public const val WITH_SUBTITLE: String = "with_subtitle"
}

/**
 * Builds exported file names from the detected number and the clip timecode.
 *
 * Both export flows use these helpers so a clip and its subtitle always end up with the same
 * base name. Without a detected number the original base name is kept.
 */
public object ExportFileNaming {
    /**
     * The normalized number of a file name, with the timecode masked so its digits can never be
     * mistaken for part of a number.
     */
    public fun numberKey(fileName: String, rules: List<String>): String? =
        SubtitleNameParser.parse(fileName, rules).normalizedKey

    /** `{normalizedKey}_{start}-{end}.{ext}`, falling back to the original base name. */
    public fun segmentFileName(
        sourceFileName: String,
        rules: List<String>,
        extension: String,
        startMs: Long,
        endMs: Long,
        standardize: Boolean
    ): String {
        val base = baseName(sourceFileName, rules, standardize)
        return "${base}_${TimeUtils.formatFilenameDuration(startMs)}-" +
            "${TimeUtils.formatFilenameDuration(endMs)}.$extension"
    }

    /** `{normalizedKey}_merged.{ext}`, falling back to the original base name. */
    public fun mergedFileName(
        sourceFileName: String,
        rules: List<String>,
        extension: String,
        standardize: Boolean
    ): String {
        val base = baseName(sourceFileName, rules, standardize)
        return "${base}_merged.$extension"
    }

    /**
     * Renames a matched clip from the number and the timecode already present in its name.
     * Without the switch, or without a number, the original name is returned unchanged.
     */
    public fun standardizedClipFileName(
        displayName: String,
        rules: List<String>,
        standardize: Boolean
    ): String {
        if (!standardize) return displayName
        val parsed = SubtitleNameParser.parse(displayName, rules)
        val key = parsed.normalizedKey ?: return displayName
        val extension = extensionOf(displayName)
        val suffix = if (extension.isEmpty()) "" else ".$extension"
        val timecodeRange = parsed.timecodeRange ?: return "$key$suffix"
        val timecodeText = displayName.substring(timecodeRange)
        return "${key}_$timecodeText$suffix"
    }

    /** Adds `_1`, `_2`, ... before the extension for collision handling. */
    public fun appendSuffix(fileName: String, index: Int): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) {
            "${fileName.substring(0, dot)}_$index${fileName.substring(dot)}"
        } else {
            "${fileName}_$index"
        }
    }

    /**
     * Returns [desired] when no existing name collides with it (case-insensitive), otherwise the
     * first free `_1`, `_2`, ... variant.
     */
    public fun uniqueName(desired: String, existing: Collection<String>): String {
        val taken = existing.map { it.lowercase() }.toSet()
        if (desired.lowercase() !in taken) return desired
        var index = 1
        while (true) {
            val candidate = appendSuffix(desired, index)
            if (candidate.lowercase() !in taken) return candidate
            index++
        }
    }

    /**
     * Like [uniqueName], but also keeps the matching `.srt` name free so a video and its subtitle
     * can share one base name without either overwriting an older file.
     */
    public fun uniquePairName(desired: String, existing: Collection<String>): String {
        val taken = existing.map { it.lowercase() }.toSet()
        fun free(candidate: String): Boolean {
            val sidecar = candidate.substringBeforeLast('.') + ".srt"
            return candidate.lowercase() !in taken && sidecar.lowercase() !in taken
        }
        if (free(desired)) return desired
        var index = 1
        while (true) {
            val candidate = appendSuffix(desired, index)
            if (free(candidate)) return candidate
            index++
        }
    }

    private fun baseName(sourceFileName: String, rules: List<String>, standardize: Boolean): String {
        val original = sourceFileName.substringBeforeLast('.')
        if (!standardize) return original
        return numberKey(sourceFileName, rules) ?: original
    }

    private fun extensionOf(displayName: String): String =
        displayName.substringAfterLast('.', "")
}

/**
 * Classifies scanned entries and pairs clips with source subtitles by normalized number.
 */
public object SubtitlePairing {
    public fun pair(
        entries: List<WorkingDirectoryEntry>,
        rules: List<String>
    ): List<SubtitlePair> {
        val parsed = entries.map { it to SubtitleNameParser.parse(it.displayName, rules) }
        val clips = parsed.mapNotNull { (entry, info) ->
            if (entry.kind != WorkingDirectoryEntry.Kind.VIDEO) return@mapNotNull null
            val timeRange = info.timeRange ?: return@mapNotNull null
            val number = info.numberMatch ?: return@mapNotNull null
            SubtitleClip(entry.uri, entry.displayName, timeRange, number, entry.parentUri)
        }

        val subtitles = parsed.mapNotNull { (entry, info) ->
            if (entry.kind != WorkingDirectoryEntry.Kind.SUBTITLE) return@mapNotNull null
            if (info.timecodeRange != null) return@mapNotNull null
            val number = info.numberMatch ?: return@mapNotNull null
            SubtitleSource(entry.uri, entry.displayName, number)
        }.distinctBy { it.numberMatch.normalized }

        return clips.flatMap { clip ->
            subtitles
                .filter { it.numberMatch.normalized == clip.numberMatch.normalized }
                .map { SubtitlePair(clip, it) }
        }
    }
}
