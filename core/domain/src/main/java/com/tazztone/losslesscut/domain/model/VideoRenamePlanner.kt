package com.tazztone.losslesscut.domain.model

/**
 * One video that can be renamed, with the name the user sees in the preview.
 *
 * [blocked] is true when the target name is already used by another entry in the same folder, or
 * when two candidates in that folder want the same target.
 */
public data class VideoRenameCandidate(
    public val uri: String,
    public val sourceName: String,
    public val targetName: String,
    public val parentUri: String,
    public val blocked: Boolean
)

/**
 * Builds the rename preview from scanned entries.
 *
 * Only source videos with a recognized number and no timecode are candidates. Videos already
 * named `{normalizedKey}.{ext}` are omitted. The collision check uses the current folder names,
 * ignores case, and excludes the candidate's own name so a case-only rename is still offered.
 */
public object VideoRenamePlanner {
    public fun plan(
        entries: List<WorkingDirectoryEntry>,
        rules: List<String>,
        namesByFolder: Map<String, Collection<String>>
    ): List<VideoRenameCandidate> {
        val candidates = entries.mapNotNull { entry ->
            if (entry.kind != WorkingDirectoryEntry.Kind.VIDEO) return@mapNotNull null
            if (entry.insideOutput) return@mapNotNull null
            val info = SubtitleNameParser.parse(entry.displayName, rules)
            if (info.timecodeRange != null) return@mapNotNull null
            val key = info.normalizedKey ?: return@mapNotNull null
            val extension = entry.displayName.substringAfterLast('.', "")
            val targetName = if (extension.isEmpty()) key else "$key.$extension"
            if (entry.displayName == targetName) return@mapNotNull null
            val parent = entry.parentUri ?: return@mapNotNull null
            val names = namesByFolder[parent] ?: emptyList()
            val others = names.toMutableList()
            val ownIndex = others.indexOf(entry.displayName)
            if (ownIndex >= 0) {
                others.removeAt(ownIndex)
            } else {
                val caseInsensitiveIndex = others.indexOfFirst {
                    it.equals(entry.displayName, ignoreCase = true)
                }
                if (caseInsensitiveIndex >= 0) others.removeAt(caseInsensitiveIndex)
            }
            val occupied = others.any { it.equals(targetName, ignoreCase = true) }
            VideoRenameCandidate(entry.uri, entry.displayName, targetName, parent, occupied)
        }

        val duplicateTargets = candidates
            .filterNot { it.blocked }
            .groupBy { it.parentUri to it.targetName.lowercase() }
            .filterValues { it.size > 1 }
            .keys

        return candidates.map { candidate ->
            if (!candidate.blocked && (candidate.parentUri to candidate.targetName.lowercase()) in duplicateTargets) {
                candidate.copy(blocked = true)
            } else {
                candidate
            }
        }
    }
}
