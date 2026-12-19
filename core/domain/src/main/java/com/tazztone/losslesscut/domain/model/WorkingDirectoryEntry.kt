package com.tazztone.losslesscut.domain.model

/**
 * One media file inside the user's working directory.
 *
 * The dashboard lists these as plain text rows instead of opening the system file picker, which
 * shows thumbnails and forces a full folder navigation every time.
 */
public data class WorkingDirectoryEntry(
    public val uri: String,
    public val displayName: String,
    public val kind: Kind,
    public val lastModifiedMs: Long = 0L,
    public val sizeBytes: Long = 0L,
    /** Tree-scoped URI of the folder holding this entry; needed to move a matched video. */
    public val parentUri: String? = null,
    /** True when the entry sits under the managed or custom output folder. */
    public val insideOutput: Boolean = false
) {
    public enum class Kind { VIDEO, AUDIO, SUBTITLE }

    /** Base name without extension, used to pair `clip.mp4` with `clip.srt`. */
    public val baseName: String get() = displayName.substringBeforeLast('.', displayName)

    /** Trailing `-001` style numeric suffix, if any. */
    public val numericSuffix: String?
        get() = Regex("-([0-9]+)$").find(baseName)?.groupValues?.getOrNull(1)
}

/**
 * Pairs a video with its subtitle file.
 *
 * Matching rules, most specific first:
 *  1. identical base name — `clip.mp4` with `clip.srt`
 *  2. identical trailing numeric suffix — `rec-001.mp4` with `subtitle-001.srt`, which is how
 *     recordings that get separate subtitle files are usually named
 *
 * A wrong pairing silently shifts every cue, so an ambiguous match (several subtitles sharing the
 * suffix) yields no automatic pick and the user chooses in the UI.
 */
public object SubtitleMatcher {

    public fun findMatch(
        video: WorkingDirectoryEntry,
        subtitles: List<WorkingDirectoryEntry>
    ): WorkingDirectoryEntry? {
        if (subtitles.isEmpty()) return null

        subtitles.firstOrNull { it.baseName.equals(video.baseName, ignoreCase = true) }
            ?.let { return it }

        val suffix = video.numericSuffix ?: return null
        val suffixMatches = subtitles.filter {
            it.numericSuffix != null && it.numericSuffix == suffix
        }
        return suffixMatches.singleOrNull()
    }
}
