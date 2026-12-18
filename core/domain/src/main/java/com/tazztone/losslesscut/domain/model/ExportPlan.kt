package com.tazztone.losslesscut.domain.model

/**
 * One output file: the segments written into it, in playback order.
 *
 * [clipIndex] points at the clip the segments came from, which is what names the file and supplies
 * the rotation fallback. A group never spans clips: the merge button groups segments of one clip,
 * and joining two different sources into one file is what the dialog's combined mode is for.
 */
public data class ExportGroup(
    val clipIndex: Int,
    val segments: List<TrimSegment>
) {
    val startMs: Long get() = segments.first().startMs
    val endMs: Long get() = segments.last().endMs
    val durationMs: Long get() = segments.sumOf { it.endMs - it.startMs }
}

/**
 * Turns the kept segments of a session into the list of files to write.
 *
 * Three modes, and the difference is what the user asked for rather than a formatting choice:
 *
 * - **Combined** ([mergeSegments] true): every kept segment of every clip goes into one file.
 * - **Per group** ([mergeSegments] false, segments carry [TrimSegment.mergeGroupId]): segments that
 *   share a group id become one file, ungrouped segments stay separate. This is the state the
 *   merge button leaves the timeline in.
 * - **Per segment** ([mergeSegments] false, no groups): one file per kept segment, as before.
 *
 * Grouping therefore survives the dialog. A user who grouped three cuts and then left the dialog on
 * its remembered "separate" setting still gets one file per group, not one file per cut.
 */
public object ExportPlanner {

    public fun plan(clips: List<MediaClip>, mergeSegments: Boolean): List<ExportGroup> {
        if (mergeSegments) {
            val all = clips.flatMapIndexed { index, clip ->
                clip.segments
                    .filter { it.action == SegmentAction.KEEP }
                    .map { index to it }
            }
            if (all.isEmpty()) return emptyList()
            // Merging across clips has always produced a single file, named after the clip that was
            // selected when the dialog opened; the caller passes that clip first.
            return listOf(ExportGroup(clipIndex = all.first().first, segments = all.map { it.second }))
        }

        val groups = mutableListOf<ExportGroup>()
        clips.forEachIndexed { index, clip ->
            val kept = clip.segments
                .filter { it.action == SegmentAction.KEEP }
                .sortedBy { it.startMs }
            // LinkedHashMap so the output order follows the timeline instead of the id value.
            val byGroup = LinkedHashMap<Int?, MutableList<TrimSegment>>()
            kept.forEach { segment ->
                byGroup.getOrPut(segment.mergeGroupId) { mutableListOf() }.add(segment)
            }
            byGroup.forEach { (groupId, segments) ->
                if (groupId == null) {
                    // Ungrouped segments are independent files, one each.
                    segments.forEach { groups += ExportGroup(index, listOf(it)) }
                } else {
                    groups += ExportGroup(index, segments)
                }
            }
        }
        return groups
    }

    /** How many files [plan] would produce, without building the groups. */
    public fun outputFileCount(clips: List<MediaClip>, mergeSegments: Boolean): Int =
        plan(clips, mergeSegments).size

    /**
     * The sub-folder an export belongs in: `with_subtitle` when a subtitle is attached to the
     * session, the plain output folder otherwise.
     */
    public fun subFolderFor(withSubtitle: Boolean): String? =
        if (withSubtitle) OutputFolders.WITH_SUBTITLE else null
}
