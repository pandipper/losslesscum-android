package com.tazztone.losslesscut.domain.session

import com.tazztone.losslesscut.domain.model.MediaClip
import com.tazztone.losslesscut.domain.model.SegmentAction
import com.tazztone.losslesscut.domain.model.TrimSegment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import kotlin.collections.ArrayDeque

public data class EditingSessionState(
    public val clips: List<MediaClip> = emptyList(),
    public val selectedClipIndex: Int = 0,
    public val selectedSegmentId: UUID? = null,
    public val isDirty: Boolean = false,
    public val canUndo: Boolean = false,
    public val canRedo: Boolean = false
) {
    public val selectedClip: MediaClip?
        get() = clips.getOrNull(selectedClipIndex)

    public val selectedSegment: TrimSegment?
        get() = selectedClip?.segments?.find { it.id == selectedSegmentId }
}

public class EditingSession(
    private val historyLimit: Int = DEFAULT_HISTORY_LIMIT
) {
    init {
        require(historyLimit > 0) { "historyLimit must be positive" }
    }
    private data class Snapshot(
        val clips: List<MediaClip>,
        val selectedClipIndex: Int,
        val selectedSegmentId: UUID?
    )

    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()
    private var activeBoundsEditSegmentId: UUID? = null

    private val _state = MutableStateFlow(EditingSessionState())
    public val state: StateFlow<EditingSessionState> = _state.asStateFlow()

    public val currentSnapshot: EditingSessionState
        get() = _state.value

    /**
     * Editing steps currently held in the undo/redo history.
     *
     * Undo and redo move an entry between the two stacks rather than deleting it, so their sum is
     * the number of distinct edits the session has made. Capped by [historyLimit]: older steps drop
     * off the front of the stack, which is accepted for a dashboard number.
     */
    public val historyDepth: Int
        get() = undoStack.size + redoStack.size

    public fun setClips(clips: List<MediaClip>, selectedIndex: Int = 0) {
        undoStack.clear()
        redoStack.clear()
        activeBoundsEditSegmentId = null
        val validIndex = if (clips.isEmpty()) 0 else selectedIndex.coerceIn(clips.indices)
        val firstSegmentId = clips.getOrNull(validIndex)?.segments?.firstOrNull()?.id

        _state.value = EditingSessionState(
            clips = clips,
            selectedClipIndex = validIndex,
            selectedSegmentId = firstSegmentId,
            isDirty = false,
            canUndo = false,
            canRedo = false
        )
    }

    public fun updateClipsList(clips: List<MediaClip>, selectedIndex: Int = _state.value.selectedClipIndex) {
        val current = _state.value
        pushHistory()
        val validIndex = if (clips.isEmpty()) 0 else selectedIndex.coerceIn(clips.indices)
        val newSelectedSegmentId = if (clips.getOrNull(validIndex)?.segments?.any { it.id == current.selectedSegmentId } == true) {
            current.selectedSegmentId
        } else {
            clips.getOrNull(validIndex)?.segments?.firstOrNull()?.id
        }
        _state.value = current.copy(
            clips = clips,
            selectedClipIndex = validIndex,
            selectedSegmentId = newSelectedSegmentId,
            isDirty = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
    }

    public fun selectClip(index: Int) {
        val current = _state.value
        if (current.clips.isEmpty() || index !in current.clips.indices) return
        val newSegmentId = current.clips[index].segments.firstOrNull()?.id
        _state.value = current.copy(
            selectedClipIndex = index,
            selectedSegmentId = newSegmentId
        )
    }

    public fun selectSegment(segmentId: UUID?) {
        val current = _state.value
        val clip = current.selectedClip ?: return
        if (segmentId != null && clip.segments.none { it.id == segmentId }) return
        _state.value = current.copy(selectedSegmentId = segmentId)
    }

    public fun splitSegmentAt(positionMs: Long, minDurationMs: Long = MIN_SEGMENT_DURATION_MS): Boolean {
        val current = _state.value
        val clip = current.selectedClip ?: return false

        val targetSegment = clip.segments.find { positionMs in it.startMs..it.endMs } ?: return false
        // A locked segment is pinned: splitting it would hand back two fresh draggable halves,
        // which is exactly what the lock is meant to prevent.
        if (targetSegment.isLocked) return false
        val canSplit = positionMs - targetSegment.startMs >= minDurationMs &&
                targetSegment.endMs - positionMs >= minDurationMs

        if (!canSplit) return false

        pushHistory()

        val newSegmentId = UUID.randomUUID()
        val updatedSegments = clip.segments.toMutableList()
        val index = updatedSegments.indexOf(targetSegment)
        updatedSegments.removeAt(index)
        updatedSegments.add(index, targetSegment.copy(endMs = positionMs))
        updatedSegments.add(index + 1, targetSegment.copy(id = newSegmentId, startMs = positionMs))

        val updatedClip = clip.copy(segments = updatedSegments)
        val updatedClips = current.clips.toMutableList().apply {
            this[current.selectedClipIndex] = updatedClip
        }

        _state.value = current.copy(
            clips = updatedClips,
            selectedSegmentId = newSegmentId,
            isDirty = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
        return true
    }

    public fun toggleSegmentDiscard(segmentId: UUID): Boolean {
        val current = _state.value
        val clip = current.selectedClip ?: return false
        val segment = clip.segments.find { it.id == segmentId } ?: return false

        // Dropping a locked segment would defeat the pin, so the lock has to come off first.
        if (segment.isLocked) return false

        val canDiscard = segment.action != SegmentAction.KEEP ||
                clip.segments.count { it.action == SegmentAction.KEEP } > 1

        if (!canDiscard) return false

        pushHistory()

        val newAction = if (segment.action == SegmentAction.KEEP) SegmentAction.DISCARD else SegmentAction.KEEP
        val updatedSegments = clip.segments.map {
            if (it.id == segmentId) it.copy(action = newAction) else it
        }
        val updatedClip = clip.copy(segments = updatedSegments)
        val updatedClips = current.clips.toMutableList().apply {
            this[current.selectedClipIndex] = updatedClip
        }

        _state.value = current.copy(
            clips = updatedClips,
            isDirty = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
        return true
    }

    public fun toggleSegmentLock(segmentId: UUID): Boolean {
        val current = _state.value
        val clip = current.selectedClip ?: return false
        val segment = clip.segments.find { it.id == segmentId } ?: return false

        // Deliberately outside the history stack. The lock is a property of the edit, not an edit:
        // undo/redo restore bounds from older snapshots, and those snapshots carry the pin state
        // that was current when they were taken. Pushing the toggle would let undo silently unlock
        // a segment the user pinned. Because snapshots now hold the lock flags at capture time,
        // undoing past a lock keeps the segment locked (see the merge in restoreSnapshot).
        val updatedSegments = clip.segments.map {
            if (it.id == segmentId) it.copy(isLocked = !it.isLocked) else it
        }
        val updatedClip = clip.copy(segments = updatedSegments)
        val updatedClips = current.clips.toMutableList().apply {
            this[current.selectedClipIndex] = updatedClip
        }

        _state.value = current.copy(
            clips = updatedClips,
            isDirty = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty()
        )
        return true
    }

    public fun resetClipSegments(): Boolean {
        val current = _state.value
        val clip = current.selectedClip ?: return false

        if (clip.segments.size == 1) {
            val single = clip.segments[0]
            if (single.action == SegmentAction.KEEP && single.startMs == 0L && single.endMs == clip.durationMs) {
                return false
            }
        }

        pushHistory()

        val newSegmentId = UUID.randomUUID()
        val resetSegment = TrimSegment(id = newSegmentId, startMs = 0L, endMs = clip.durationMs, action = SegmentAction.KEEP)
        val updatedClip = clip.copy(segments = listOf(resetSegment))
        val updatedClips = current.clips.toMutableList().apply {
            this[current.selectedClipIndex] = updatedClip
        }

        _state.value = current.copy(
            clips = updatedClips,
            selectedSegmentId = newSegmentId,
            isDirty = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
        return true
    }

    public fun updateSegmentBounds(
        segmentId: UUID,
        startMs: Long,
        endMs: Long,
        minDurationMs: Long = MIN_SEGMENT_DURATION_MS,
        coalesceHistory: Boolean = false
    ) {
        val current = _state.value
        val clip = current.selectedClip ?: return
        val target = clip.segments.find { it.id == segmentId } ?: return
        // Both edges of a locked segment are frozen, so a trim that would move either one is a
        // no-op. Returning early also skips the history push, so a rejected trim cannot leave a
        // phantom entry that undo would appear to act on.
        if (target.isLocked) return

        val bounds = com.tazztone.losslesscut.domain.model.SegmentBounds.coerce(
            clip.segments,
            segmentId,
            startMs,
            endMs,
            clip.durationMs,
            minDurationMs
        ) ?: return

        if (!coalesceHistory || activeBoundsEditSegmentId != segmentId) {
            pushHistory()
            activeBoundsEditSegmentId = if (coalesceHistory) segmentId else null
        }

        val updatedSegments = clip.segments.map {
            if (it.id == segmentId) it.copy(startMs = bounds.first, endMs = bounds.second) else it
        }
        val updatedClip = clip.copy(segments = updatedSegments)
        val updatedClips = current.clips.toMutableList().apply {
            this[current.selectedClipIndex] = updatedClip
        }

        _state.value = current.copy(
            clips = updatedClips,
            isDirty = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
    }

    public fun finishSegmentBoundsEdit() {
        activeBoundsEditSegmentId = null
    }

    public fun addSegment(
        startMs: Long,
        endMs: Long,
        minDurationMs: Long = MIN_SEGMENT_DURATION_MS
    ): UUID? {
        val current = _state.value
        val clip = current.selectedClip ?: return null

        val minimum = minDurationMs.coerceAtLeast(0L)
        if (startMs < 0L || endMs > clip.durationMs || endMs - startMs < minimum) {
            return null
        }

        val overlaps = clip.segments.any { seg ->
            !(endMs <= seg.startMs || startMs >= seg.endMs)
        }
        if (overlaps) return null

        pushHistory()

        val newSegmentId = UUID.randomUUID()
        val newSegment = TrimSegment(id = newSegmentId, startMs = startMs, endMs = endMs, action = SegmentAction.KEEP)
        val updatedSegments = (clip.segments + newSegment).sortedBy { it.startMs }
        val updatedClip = clip.copy(segments = updatedSegments)
        val updatedClips = current.clips.toMutableList().apply {
            this[current.selectedClipIndex] = updatedClip
        }

        _state.value = current.copy(
            clips = updatedClips,
            selectedSegmentId = newSegmentId,
            isDirty = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
        return newSegmentId
    }

    public fun applySegments(updatedSegments: List<TrimSegment>) {
        val current = _state.value
        val clip = current.selectedClip ?: return
        if (updatedSegments == clip.segments) return

        pushHistory()

        val updatedClip = clip.copy(segments = updatedSegments)
        val updatedClips = current.clips.toMutableList().apply {
            this[current.selectedClipIndex] = updatedClip
        }

        val newSelectedSegmentId = if (updatedSegments.any { it.id == current.selectedSegmentId }) {
            current.selectedSegmentId
        } else {
            updatedSegments.firstOrNull()?.id
        }

        _state.value = current.copy(
            clips = updatedClips,
            selectedSegmentId = newSelectedSegmentId,
            isDirty = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
    }

    /**
     * Adds or removes [segmentId] from the merge group of the selected clip.
     *
     * Merge groups are how the editor expresses "these cuts belong in one file". The button that
     * drives this is a mode toggle: tapping a segment while the mode is on adds it, tapping it
     * again removes it. Group ids are local to a clip and are only ever compared within it.
     *
     * Returns the new group membership, or null when the segment could not be toggled (not a keep
     * segment, or not found).
     */
    public fun toggleSegmentMergeGroup(segmentId: UUID, groupId: Int): Boolean? {
        val current = _state.value
        val clip = current.selectedClip ?: return null
        val segment = clip.segments.find { it.id == segmentId } ?: return null
        if (segment.action != SegmentAction.KEEP) return null

        pushHistory()

        val targetGroup = if (segment.mergeGroupId == groupId) null else groupId
        val updatedSegments = clip.segments.map {
            if (it.id == segmentId) it.copy(mergeGroupId = targetGroup) else it
        }
        val updatedClip = clip.copy(segments = updatedSegments)
        val updatedClips = current.clips.toMutableList().apply {
            this[current.selectedClipIndex] = updatedClip
        }

        _state.value = current.copy(
            clips = updatedClips,
            isDirty = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
        return targetGroup != null
    }

    /** Clears every merge group of the selected clip, leaving the cuts themselves untouched. */
    public fun clearMergeGroups(): Boolean {
        val current = _state.value
        val clip = current.selectedClip ?: return false
        if (clip.segments.none { it.mergeGroupId != null }) return false

        pushHistory()

        val updatedClip = clip.copy(segments = clip.segments.map { it.copy(mergeGroupId = null) })
        val updatedClips = current.clips.toMutableList().apply {
            this[current.selectedClipIndex] = updatedClip
        }

        _state.value = current.copy(
            clips = updatedClips,
            isDirty = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
        return true
    }

    /** Kept segments that belong to a merge group, in timeline order. */
    public fun mergeGroupMembers(groupId: Int): List<TrimSegment> {
        val clip = _state.value.selectedClip ?: return emptyList()
        return clip.segments
            .filter { it.mergeGroupId == groupId && it.action == SegmentAction.KEEP }
            .sortedBy { it.startMs }
    }

    public fun reorderClips(fromIndex: Int, toIndex: Int): Boolean {        val current = _state.value
        if (fromIndex !in current.clips.indices || toIndex !in current.clips.indices || fromIndex == toIndex) {
            return false
        }

        pushHistory()

        val updatedList = current.clips.toMutableList()
        val item = updatedList.removeAt(fromIndex)
        updatedList.add(toIndex, item)

        val newSelectedClipIndex = when (current.selectedClipIndex) {
            fromIndex -> toIndex
            in (fromIndex + 1)..toIndex -> current.selectedClipIndex - 1
            in toIndex..<fromIndex -> current.selectedClipIndex + 1
            else -> current.selectedClipIndex
        }.coerceIn(updatedList.indices)

        _state.value = current.copy(
            clips = updatedList,
            selectedClipIndex = newSelectedClipIndex,
            isDirty = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
        return true
    }

    public fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        activeBoundsEditSegmentId = null
        val current = _state.value
        redoStack.addLast(Snapshot(current.clips, current.selectedClipIndex, current.selectedSegmentId))

        val snapshot = undoStack.removeLast()
        _state.value = current.copy(
            clips = restoreLockState(snapshot.clips, current.clips),
            selectedClipIndex = snapshot.selectedClipIndex,
            selectedSegmentId = snapshot.selectedSegmentId,
            isDirty = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = true
        )
        return true
    }

    public fun redo(): Boolean {
        if (redoStack.isEmpty()) return false
        activeBoundsEditSegmentId = null
        val current = _state.value
        undoStack.addLast(Snapshot(current.clips, current.selectedClipIndex, current.selectedSegmentId))

        val snapshot = redoStack.removeLast()
        _state.value = current.copy(
            clips = restoreLockState(snapshot.clips, current.clips),
            selectedClipIndex = snapshot.selectedClipIndex,
            selectedSegmentId = snapshot.selectedSegmentId,
            isDirty = true,
            canUndo = true,
            canRedo = redoStack.isNotEmpty()
        )
        return true
    }

    /**
     * Reapplies the live pin state onto a snapshot being restored.
     *
     * The lock toggle stays off the history stack, so a snapshot's own `isLocked` flags are stale
     * by design. Segments are matched by id; a segment that exists in the snapshot but has since
     * been unlocked is left unlocked, and one the user pinned after the snapshot was taken comes
     * back pinned. That keeps the promise "only unlocking changes a lock" true across undo/redo.
     */
    private fun restoreLockState(
        snapshotClips: List<MediaClip>,
        liveClips: List<MediaClip>
    ): List<MediaClip> {
        val liveLocks = HashMap<UUID, Boolean>()
        liveClips.forEach { clip ->
            clip.segments.forEach { liveLocks[it.id] = it.isLocked }
        }
        if (liveLocks.isEmpty()) return snapshotClips
        return snapshotClips.map { clip ->
            clip.copy(
                segments = clip.segments.map { seg ->
                    val live = liveLocks[seg.id]
                    if (live == null || live == seg.isLocked) seg else seg.copy(isLocked = live)
                }
            )
        }
    }

    public fun clearDirty() {
        _state.value = _state.value.copy(isDirty = false)
    }

    public fun markDirty() {
        _state.value = _state.value.copy(isDirty = true)
    }

    private fun pushHistory() {
        activeBoundsEditSegmentId = null
        val current = _state.value
        if (undoStack.size >= historyLimit) {
            undoStack.removeFirst()
        }
        undoStack.addLast(Snapshot(current.clips, current.selectedClipIndex, current.selectedSegmentId))
        redoStack.clear()
    }

    public companion object {
        public const val DEFAULT_HISTORY_LIMIT: Int = 30
        public const val MIN_SEGMENT_DURATION_MS: Long = 100L
    }
}
