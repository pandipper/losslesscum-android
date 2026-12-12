package com.tazztone.losslesscut.viewmodel

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tazztone.losslesscut.R
import com.tazztone.losslesscut.data.AppPreferences
import com.tazztone.losslesscut.domain.model.MediaClip
import com.tazztone.losslesscut.domain.model.MediaTrack
import com.tazztone.losslesscut.domain.model.SegmentAction
import com.tazztone.losslesscut.domain.model.TrimSegment
import com.tazztone.losslesscut.domain.model.UiText
import com.tazztone.losslesscut.domain.repository.IVideoEditingRepository
import com.tazztone.losslesscut.domain.di.IoDispatcher
import com.tazztone.losslesscut.domain.usecase.ClipManagementUseCase
import com.tazztone.losslesscut.domain.usecase.ExportUseCase
import com.tazztone.losslesscut.domain.usecase.ExtractSnapshotUseCase
import com.tazztone.losslesscut.domain.model.FrameAnalysis
import com.tazztone.losslesscut.domain.model.VisualDetectionConfig
import com.tazztone.losslesscut.domain.model.VisualStrategy
import com.tazztone.losslesscut.domain.usecase.VisualSegmentFilter
import com.tazztone.losslesscut.domain.usecase.SessionUseCase
import com.tazztone.losslesscut.domain.usecase.SilenceDetectionUseCase
import com.tazztone.losslesscut.domain.usecase.SegmentDetectorUseCase
import com.tazztone.losslesscut.domain.usecase.VisualDetectionListener
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

@HiltViewModel
@Suppress("LargeClass")
class VideoEditingViewModel @Inject constructor(
    private val repository: IVideoEditingRepository,
    private val preferences: AppPreferences,
    private val useCases: VideoEditingUseCases,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : ViewModel() {

    /**
     * Subtitle writer, injected by the fragment because the ViewModel is built before the storage
     * utilities are available in unit tests. Null disables sidecar export.
     */
    var exportSidecarWriter: com.tazztone.losslesscut.utils.StorageUtils? = null

    /** Statistics sink, injected by the host so this ViewModel stays storage-agnostic. */
    var editStatsStore: com.tazztone.losslesscut.data.EditStatsStore? = null

    /**
     * Failure-report writer, injected by the host.
     *
     * Optional for the same reason as the two above: unit tests construct this ViewModel without a
     * Context, and a missing diagnostics sink must never turn a failed export into a crash.
     */
    var exportDiagnostics: com.tazztone.losslesscut.data.ExportDiagnostics? = null

    /** When the current editing session began, for the "time spent editing" statistic. */
    private var sessionOpenedAtMs: Long = System.currentTimeMillis()

    private val _uiState = MutableStateFlow<VideoEditingUiState>(VideoEditingUiState.Initial)
    val uiState: StateFlow<VideoEditingUiState> = _uiState.asStateFlow()


    private val _uiEvents = Channel<VideoEditingEvent>(Channel.BUFFERED)
    val uiEvents: Flow<VideoEditingEvent> = _uiEvents.receiveAsFlow()

    private val _isDirty = MutableStateFlow(false)
    val isDirty: StateFlow<Boolean> = _isDirty.asStateFlow()

    fun clearDirty() {
        _isDirty.value = false
    }

    private val _waveformData = MutableStateFlow<FloatArray?>(null)
    val waveformData: StateFlow<FloatArray?> = _waveformData.asStateFlow()

    /**
     * Whether the waveform should be read and drawn, mirrored from the persisted preference.
     *
     * Defaults to off, matching [AppPreferences.autoExtractWaveformsFlow]: a full-file decode is
     * proportional to duration and cannot be skipped, so it only runs when asked for.
     */
    private val _waveformEnabled = MutableStateFlow(false)
    val waveformEnabled: StateFlow<Boolean> = _waveformEnabled.asStateFlow()

    private val _detectionPreviewRanges = MutableStateFlow<List<LongRange>>(emptyList())
    val detectionPreviewRanges: StateFlow<List<LongRange>> = _detectionPreviewRanges.asStateFlow()

    /**
     * Whether the timeline is collecting segments into a merge group.
     *
     * The merge button is a mode, not an action: entering it makes timeline taps select segments
     * instead of seeking, and the second tap on the button closes the group. Exports then write one
     * file per group, so the instruction "these cuts go out as one video" survives into the export
     * without a dialog round-trip.
     */
    private val _mergeMode = MutableStateFlow(false)
    val mergeMode: StateFlow<Boolean> = _mergeMode.asStateFlow()

    /** Group the next timeline tap joins; allocated when merge mode is entered. */
    private var activeMergeGroupId: Int = 0
    private var nextMergeGroupId: Int = 1

    private val _visualDetectionProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val visualDetectionProgress: StateFlow<Pair<Int, Int>?> = _visualDetectionProgress.asStateFlow()
    val defaultVisualFrameStepFlow: Flow<Int> = preferences.defaultVisualFrameStepFlow

    private val _rawSilencePreviewRanges = MutableStateFlow<SilenceDetectionUseCase.DetectionResult?>(null)
    val rawSilencePreviewRanges: StateFlow<SilenceDetectionUseCase.DetectionResult?> =
        _rawSilencePreviewRanges.asStateFlow()

    private var hintsDismissed = false

    fun onUserInteraction() {
        if (hintsDismissed) return
        hintsDismissed = true
        viewModelScope.launch {
            _uiEvents.send(VideoEditingEvent.DismissHints)
        }
    }

    private val _sessionExists = MutableStateFlow(false)
    val sessionExists: StateFlow<Boolean> = _sessionExists.asStateFlow()

    private var currentPlaybackSpeed = 1.0f
    private var isPitchCorrectionEnabled = false

    private var editingSession: com.tazztone.losslesscut.domain.session.EditingSession =
        com.tazztone.losslesscut.domain.session.EditingSession()
    private var editingSessionId: String = ""
    private var sessionSaveJob: Job? = null

    private val currentClips get() = editingSession.currentSnapshot.clips
    private val selectedClipIndex get() = editingSession.currentSnapshot.selectedClipIndex
    private val selectedSegmentId get() = editingSession.currentSnapshot.selectedSegmentId
    private var currentKeyframes: List<Long> = emptyList()
    
    private val exportController = ExportController(
        useCases.exportUseCase, useCases.snapshotUseCase, preferences
    )
    private val waveformController = WaveformController(
        repository, useCases.silenceDetectionUseCase, ioDispatcher
    )
    val waveformMaxAmplitude: StateFlow<Float> = waveformController.maxAmplitude
    private val stateMutex = Mutex()
    private val isExporting = AtomicBoolean(false)
    private val visualRequestGeneration = AtomicLong(0L)
    @Volatile
    private var visualRequestClipId: UUID? = null
    
    private val keyframeCache = ConcurrentHashMap<String, List<Long>>()
    init {
        // Collect reactive state from controllers
        viewModelScope.launch {
            exportController.isSnapshotInProgress
                .collect {
                    updateStateInternal()
                }
        }
        viewModelScope.launch {
            waveformController.waveformData
                .collect { data ->
                    _waveformData.value = data
                    updateStateInternal()
                }
        }
        viewModelScope.launch {
            waveformController.silencePreviewRanges
                .collect { ranges ->
                    _detectionPreviewRanges.value = ranges
                    updateStateInternal()
                }
        }
        viewModelScope.launch {
            waveformController.rawSilencePreviewRanges
                .collect { rawResult ->
                    _rawSilencePreviewRanges.value = rawResult
                }
        }
        viewModelScope.launch {
            waveformController.activeTrackId
                .collect {
                    updateStateInternal()
                }
        }
    }

    // MIN_SEGMENT_DURATION_MS moved to ClipController

    fun setPlaybackParameters(speed: Float, pitchCorrection: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                currentPlaybackSpeed = speed
                isPitchCorrectionEnabled = pitchCorrection
                updateStateInternal()
            }
        }
    }

    fun initialize(uris: List<Uri>, sessionId: String = UUID.randomUUID().toString()) {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                try {
                    sessionSaveJob?.cancel()
                    sessionSaveJob = null
                    editingSessionId = sessionId
                    val undoLimit = preferences.undoLimitFlow.first()
                    editingSession = com.tazztone.losslesscut.domain.session.EditingSession(undoLimit)
                    resetInternal()
                    refreshExportChoiceCache()
                    preferences.applyAnalysisCachePolicy()
                    _uiState.value = VideoEditingUiState.Loading()
                    val result = useCases.clipManagementUseCase.createClips(uris.map { it.toString() })
                    result.fold(
                        onSuccess = { clips ->
                            editingSession.setClips(clips, 0)
                            sessionOpenedAtMs = System.currentTimeMillis()
                            loadClipDataInternal(selectedClipIndex)
                        },
                        onFailure = { e ->
                            _uiState.value = VideoEditingUiState.Error(
                                UiText.StringResource(R.string.error_load_video, e.message ?: "Unknown error")
                            )
                        }
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                    Log.e("VideoEditingViewModel", "initialize failed", e)
                    _uiState.value = VideoEditingUiState.Error(
                        UiText.StringResource(R.string.error_load_video, e.message ?: "Unknown error")
                    )
                }
            }
        }
    }

    private suspend fun loadClipDataInternal(index: Int) {
        val clip = currentClips.getOrNull(index) ?: return
        val cacheKey = clip.uri

        // Keyframe extraction walks the entire stream, which is the single slowest step of
        // importing a long video (tens of seconds on an 86-minute 4K source). It is needed only for
        // keyframe snapping, so show the timeline immediately with whatever is cached and fill the
        // keyframes in on a background pass.
        val cached = keyframeCache[cacheKey]
        currentKeyframes = cached ?: emptyList()

        extractWaveformInternal(clip)
        updateStateInternal()

        if (cached == null) {
            viewModelScope.launch(ioDispatcher) {
                val fetched = repository.getKeyframes(clip.uri)
                keyframeCache[cacheKey] = fetched
                stateMutex.withLock {
                    // Only publish if the user is still looking at this clip; a late result for a
                    // clip they already left would otherwise paint stale snap points on the new one.
                    if (currentClips.getOrNull(selectedClipIndex)?.uri == cacheKey) {
                        currentKeyframes = fetched
                        updateStateInternal()
                    }
                }
            }
        }
    }

    private fun extractWaveformInternal(clip: MediaClip) {
        viewModelScope.launch(ioDispatcher) {
            val autoExtract = preferences.autoExtractWaveformsFlow.firstOrNull() ?: false
            _waveformEnabled.value = autoExtract
            if (autoExtract) {
                waveformController.extractWaveform(viewModelScope, clip)
            }
        }
    }

    /**
     * Turns the waveform read on or off and persists the choice.
     *
     * Returns the new state so the caller can reflect it immediately; the actual extraction runs
     * through [extractWaveformInternal] so a cached result is reused rather than decoded again.
     */
    fun toggleWaveformEnabled(): Boolean {
        val next = !_waveformEnabled.value
        _waveformEnabled.value = next
        viewModelScope.launch(ioDispatcher) {
            preferences.setAutoExtractWaveforms(next)
            val clip = stateMutex.withLock { currentClips.getOrNull(selectedClipIndex) } ?: return@launch
            if (next) {
                waveformController.extractWaveform(viewModelScope, clip)
            } else {
                waveformController.clearWaveform()
            }
        }
        return next
    }

    fun selectClip(index: Int) {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                if (index == selectedClipIndex || index !in currentClips.indices) return@withLock
                invalidateVisualDetection()
                editingSession.selectClip(index)
                loadClipDataInternal(selectedClipIndex)
            }
        }
    }

    fun addClips(uris: List<Uri>) {
        viewModelScope.launch(ioDispatcher) {
            val result = useCases.clipManagementUseCase.createClips(uris.map { it.toString() })
            result.fold(
                onSuccess = { newClips ->
                    stateMutex.withLock {
                        val updated = currentClips + newClips
                        editingSession.updateClipsList(updated, selectedClipIndex)
                        markDirty()
                        updateStateInternal()
                    }
                },
                onFailure = { e ->
                    _uiEvents.send(VideoEditingEvent.ShowToast(
                        UiText.StringResource(R.string.error_load_video, e.message ?: "Unknown error")
                    ))
                }
            )
        }.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                // Handled by scope
            }
        }
    }

    fun removeClip(index: Int) {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                if (currentClips.size <= 1) {
                    _uiEvents.send(
                        VideoEditingEvent.ShowToast(
                            UiText.StringResource(R.string.error_cannot_delete_last)
                        )
                    )
                    return@withLock
                }
                if (index !in currentClips.indices) return@withLock
                invalidateVisualDetection()
                val newList = currentClips.toMutableList()
                newList.removeAt(index)
                val newIndex = when {
                    index < selectedClipIndex -> selectedClipIndex - 1
                    selectedClipIndex >= newList.size -> newList.size - 1
                    else -> selectedClipIndex
                }
                editingSession.updateClipsList(newList, newIndex)
                markDirty()
                loadClipDataInternal(selectedClipIndex)
            }
        }
    }

    fun onOriginalClipsDeleted(deletedUris: List<Uri>) {
        if (deletedUris.isEmpty()) return
        val deletedUriStrings = deletedUris.map { it.toString() }.toSet()
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                val remainingClips = currentClips.filterNot { it.uri in deletedUriStrings }
                if (remainingClips.isEmpty()) {
                    invalidateVisualDetection()
                    editingSession = com.tazztone.losslesscut.domain.session.EditingSession()
                    _uiState.value = VideoEditingUiState.Initial
                    _isDirty.value = false
                    _waveformData.value = null
                } else {
                    invalidateVisualDetection()
                    val newIndex = if (selectedClipIndex >= remainingClips.size) remainingClips.size - 1 else selectedClipIndex
                    editingSession.updateClipsList(remainingClips, newIndex)
                    markDirty()
                    loadClipDataInternal(newIndex)
                }
            }
        }
    }


    fun reorderClips(from: Int, to: Int) {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                val success = editingSession.reorderClips(from, to)
                if (success) {
                    markDirty()
                    updateStateInternal()
                }
            }
        }
    }

    fun selectSegment(id: UUID?) {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                editingSession.selectSegment(id)
                updateStateInternal()
            }
        }
    }

    fun splitSegmentAt(positionMs: Long) {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                // Distinguish "refused because locked" from "too small to split" so the toast
                // matches what the user can actually do about it.
                if (editingSession.currentSnapshot.selectedClip?.segments
                        ?.any { positionMs in it.startMs..it.endMs && it.isLocked } == true
                ) {
                    _uiEvents.send(VideoEditingEvent.ShowToast(UiText.StringResource(R.string.error_segment_locked)))
                    return@withLock
                }
                val success = editingSession.splitSegmentAt(positionMs)
                if (!success) {
                    _uiEvents.send(VideoEditingEvent.ShowToast(UiText.StringResource(R.string.error_segment_too_small_split))) 
                    return@withLock
                }
                markDirty()
                updateStateInternal()
            }
        }
    }

    fun markSegmentDiscarded(id: UUID) {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                val locked = editingSession.currentSnapshot.selectedClip?.segments
                    ?.any { it.id == id && it.isLocked } == true
                val success = editingSession.toggleSegmentDiscard(id)
                if (!success) {
                    val message = if (locked) {
                        UiText.StringResource(R.string.error_segment_locked)
                    } else {
                        UiText.StringResource(R.string.error_cannot_discard_last)
                    }
                    _uiEvents.send(VideoEditingEvent.ShowToast(message))
                    return@withLock
                }
                markDirty()
                updateStateInternal()
            }
        }
    }

    fun toggleSegmentLock(id: UUID) {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                if (!editingSession.toggleSegmentLock(id)) return@withLock
                markDirty()
                updateStateInternal()
            }
        }
    }

    /**
     * Enters or leaves merge-collection mode.
     *
     * Leaving the mode keeps the groups that were collected: the mode is a way of building the
     * grouping, and clearing it on exit would make the second tap of the button throw away the
     * selection the first tap started. [clearMergeGroups] is the explicit way to drop it.
     *
     * Returns the new state so the caller can update the button without waiting for the flow.
     */
    fun toggleMergeMode(): Boolean {
        val next = !_mergeMode.value
        _mergeMode.value = next
        if (next) {
            // A fresh group per entry, so a second merge session cannot silently absorb the
            // segments collected the first time.
            activeMergeGroupId = nextMergeGroupId++
        }
        viewModelScope.launch { updateStateInternal() }
        return next
    }

    fun clearMergeGroups() {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                if (!editingSession.clearMergeGroups()) return@withLock
                markDirty()
                updateStateInternal()
            }
        }
    }

    /** Adds or removes one segment from the group being collected. */
    fun toggleSegmentMergeGroup(id: UUID) {
        if (!_mergeMode.value) return
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                val groupId = activeMergeGroupId
                val nowGrouped = editingSession.toggleSegmentMergeGroup(id, groupId) ?: return@withLock
                markDirty()
                updateStateInternal()
                val message = if (nowGrouped) R.string.merge_group_added else R.string.merge_group_removed
                _uiEvents.send(VideoEditingEvent.ShowToast(UiText.StringResource(message)))
            }
        }
    }

    fun setInPoint(positionMs: Long) {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                val clip = editingSession.currentSnapshot.selectedClip ?: return@withLock
                // The export engine is lossless in every mode, so never allow a
                // boundary before the requested content to reintroduce pre-roll.
                val effectivePos = snapLosslessStart(positionMs).coerceIn(0L, clip.durationMs)

                val containingSeg = clip.segments.find { effectivePos >= it.startMs && effectivePos < it.endMs }
                if (containingSeg != null) {
                    if (containingSeg.isLocked) {
                        // A locked segment keeps both edges, but it must not freeze the surrounding
                        // empty space too. Trim the gap in front of it into its own segment instead
                        // of silently doing nothing.
                        if (!createSegmentBeforeLocked(clip, containingSeg, effectivePos)) return@withLock
                    } else {
                        editingSession.selectSegment(containingSeg.id)
                        editingSession.updateSegmentBounds(containingSeg.id, effectivePos, containingSeg.endMs)
                        editingSession.finishSegmentBoundsEdit()
                        markDirty()
                        updateStateInternal()
                        _uiEvents.send(VideoEditingEvent.SeekToPosition(effectivePos))
                    }
                } else {
                    val nextSeg = clip.segments.find { it.startMs > effectivePos }
                    if (nextSeg != null) {
                        editingSession.selectSegment(nextSeg.id)
                        editingSession.updateSegmentBounds(nextSeg.id, effectivePos, nextSeg.endMs)
                        editingSession.finishSegmentBoundsEdit()
                        markDirty()
                        updateStateInternal()
                        _uiEvents.send(VideoEditingEvent.SeekToPosition(effectivePos))
                    } else {
                        val minDurationMs = com.tazztone.losslesscut.domain.session.EditingSession.MIN_SEGMENT_DURATION_MS
                        if (clip.durationMs < minDurationMs || effectivePos > clip.durationMs - minDurationMs) {
                            _uiEvents.send(
                                VideoEditingEvent.ShowToast(
                                    UiText.StringResource(R.string.error_segment_too_small_split)
                                )
                            )
                            return@withLock
                        }

                        val futureKeyframes = currentKeyframes.filter { it > effectivePos }
                        val targetEndMs = when {
                            futureKeyframes.size >= NEW_SEGMENT_KEYFRAME_COUNT -> futureKeyframes[NEW_SEGMENT_KEYFRAME_INDEX]
                            futureKeyframes.isNotEmpty() -> futureKeyframes.last()
                            else -> effectivePos + DEFAULT_NEW_SEGMENT_DURATION_MS
                        }
                        val endMs = targetEndMs.coerceIn(
                            effectivePos + minDurationMs,
                            clip.durationMs
                        )
                        val newSegId = editingSession.addSegment(effectivePos, endMs)
                        if (newSegId != null) {
                            markDirty()
                            updateStateInternal()
                            _uiEvents.send(VideoEditingEvent.SeekToPosition(effectivePos))
                        } else {
                            _uiEvents.send(
                                VideoEditingEvent.ShowToast(
                                    UiText.StringResource(R.string.error_segment_too_small_split)
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    fun setOutPoint(positionMs: Long) {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                val clip = editingSession.currentSnapshot.selectedClip ?: return@withLock
                val effectivePos = snapLosslessEnd(positionMs)

                val containingSeg = clip.segments.find { effectivePos > it.startMs && effectivePos <= it.endMs }
                if (containingSeg != null) {
                    if (containingSeg.isLocked) {
                        if (!createSegmentAfterLocked(clip, containingSeg, effectivePos)) return@withLock
                    } else {
                        editingSession.selectSegment(containingSeg.id)
                        editingSession.updateSegmentBounds(containingSeg.id, containingSeg.startMs, effectivePos)
                        editingSession.finishSegmentBoundsEdit()
                        markDirty()
                        updateStateInternal()
                        _uiEvents.send(VideoEditingEvent.SeekToPosition(effectivePos))
                    }
                } else {
                    val prevSeg = clip.segments.filter { it.endMs < effectivePos }.maxByOrNull { it.endMs }
                    if (prevSeg != null) {
                        editingSession.selectSegment(prevSeg.id)
                        editingSession.updateSegmentBounds(prevSeg.id, prevSeg.startMs, effectivePos)
                        editingSession.finishSegmentBoundsEdit()
                        markDirty()
                        updateStateInternal()
                        _uiEvents.send(VideoEditingEvent.SeekToPosition(effectivePos))
                    } else {
                        val pastKeyframes = currentKeyframes.filter { it < effectivePos }
                        val targetStartMs = when {
                            pastKeyframes.size >= NEW_SEGMENT_KEYFRAME_COUNT ->
                                pastKeyframes[pastKeyframes.size - NEW_SEGMENT_KEYFRAME_COUNT]
                            pastKeyframes.isNotEmpty() -> pastKeyframes.first()
                            else -> effectivePos - DEFAULT_NEW_SEGMENT_DURATION_MS
                        }
                        val minDur = com.tazztone.losslesscut.domain.session.EditingSession.MIN_SEGMENT_DURATION_MS
                        val startMs = targetStartMs.coerceIn(
                            0L,
                            (effectivePos - minDur).coerceAtLeast(0L)
                        )
                        val newSegId = editingSession.addSegment(startMs, effectivePos)
                        if (newSegId != null) {
                            markDirty()
                            updateStateInternal()
                            _uiEvents.send(VideoEditingEvent.SeekToPosition(effectivePos))
                        } else {
                            _uiEvents.send(
                                VideoEditingEvent.ShowToast(
                                    UiText.StringResource(R.string.error_segment_too_small_split)
                                )
                            )
                        }
                    }
                }
            }
        }
    }



    /**
     * Carves the space in front of a locked segment into a new segment.
     *
     * The lock means "these two edges are final", not "this region is untouchable". Hitting a
     * locked segment with 切入 previously did nothing at all, which left no way to create a cut
     * before or between segments. The locked segment is never modified here.
     *
     * Returns true when something was created, so the caller can bail out of its own path.
     */
    private suspend fun createSegmentBeforeLocked(
        clip: MediaClip,
        locked: TrimSegment,
        endPos: Long
    ): Boolean {
        val minDurationMs = com.tazztone.losslesscut.domain.session.EditingSession.MIN_SEGMENT_DURATION_MS
        // Walk back to whatever boundary precedes the locked segment so the new piece never
        // overlaps a neighbour.
        val previousEnd = clip.segments
            .filter { it.id != locked.id && it.endMs <= locked.startMs }
            .maxOfOrNull { it.endMs }
            ?: 0L
        if (endPos - previousEnd < minDurationMs) {
            _uiEvents.send(
                VideoEditingEvent.ShowToast(UiText.StringResource(R.string.error_no_room_for_segment))
            )
            return false
        }
        val newId = editingSession.addSegment(previousEnd, endPos) ?: run {
            _uiEvents.send(
                VideoEditingEvent.ShowToast(UiText.StringResource(R.string.error_no_room_for_segment))
            )
            return false
        }
        editingSession.selectSegment(newId)
        markDirty()
        updateStateInternal()
        _uiEvents.send(VideoEditingEvent.SeekToPosition(endPos))
        return true
    }

    /**
     * Carves the space after a locked segment into a new segment. Mirror of
     * [createSegmentBeforeLocked]; the locked segment itself is left untouched.
     */
    private suspend fun createSegmentAfterLocked(
        clip: MediaClip,
        locked: TrimSegment,
        startPos: Long
    ): Boolean {
        val minDurationMs = com.tazztone.losslesscut.domain.session.EditingSession.MIN_SEGMENT_DURATION_MS
        val nextStart = clip.segments
            .filter { it.id != locked.id && it.startMs >= locked.endMs }
            .minOfOrNull { it.startMs }
            ?: clip.durationMs
        if (nextStart - startPos < minDurationMs) {
            _uiEvents.send(
                VideoEditingEvent.ShowToast(UiText.StringResource(R.string.error_no_room_for_segment))
            )
            return false
        }
        val newId = editingSession.addSegment(startPos, nextStart) ?: run {
            _uiEvents.send(
                VideoEditingEvent.ShowToast(UiText.StringResource(R.string.error_no_room_for_segment))
            )
            return false
        }
        editingSession.selectSegment(newId)
        markDirty()
        updateStateInternal()
        _uiEvents.send(VideoEditingEvent.SeekToPosition(startPos))
        return true
    }

    /**
     * Cached snapshots of the remembered export choices.
     *
     * The dialog asks for these synchronously while building its view, so they are mirrored from
     * DataStore at session start instead of blocking on a Flow there.
     */
    private var cachedMergeSegments: Boolean = true
    private var cachedDeleteOriginal: Boolean = false
    private var cachedArchiveAfterExport: Boolean = false

    /**
     * Mirrors the remembered export choices into memory.
     *
     * Failures are swallowed on purpose: these values only seed dialog defaults, and a preference
     * read must never be able to fail the import itself. `runCatching` also keeps hosts that do not
     * provide a preference store (tests, previews) working.
     */
    private suspend fun refreshExportChoiceCache() {
        cachedMergeSegments = runCatching { preferences.mergeSegmentsDefaultFlow.first() }
            .getOrDefault(true)
        cachedDeleteOriginal = runCatching { preferences.deleteOriginalAfterExportFlow.first() }
            .getOrDefault(false)
        cachedArchiveAfterExport = runCatching { preferences.archiveAfterExportFlow.first() }
            .getOrDefault(false)
    }

    fun mergeSegmentsDefault(): Boolean = cachedMergeSegments
    fun deleteOriginalDefault(): Boolean = cachedDeleteOriginal
    fun archiveAfterExportDefault(): Boolean = cachedArchiveAfterExport

    /** Persists the two dialog choices so the next export opens the same way. */
    fun rememberExportChoices(merge: Boolean, deleteOriginal: Boolean) {
        cachedMergeSegments = merge
        cachedDeleteOriginal = deleteOriginal
        viewModelScope.launch(ioDispatcher) {
            preferences.setMergeSegmentsDefault(merge)
            preferences.setDeleteOriginalAfterExport(deleteOriginal)
        }
    }

    fun rememberArchiveChoice(enabled: Boolean) {
        cachedArchiveAfterExport = enabled
        viewModelScope.launch(ioDispatcher) {
            preferences.setArchiveAfterExport(enabled)
        }
    }

    fun updateSegmentBounds(
        id: UUID,
        start: Long,
        end: Long,
        coalesceHistory: Boolean = false
    ) {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                editingSession.updateSegmentBounds(id, start, end, coalesceHistory = coalesceHistory)
                updateStateInternal()
            }
        }
    }

    fun commitSegmentBounds() {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                editingSession.finishSegmentBoundsEdit()
                markDirty()
                updateStateInternal()
            }
        }
    }

    fun undo() {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                if (editingSession.undo()) {
                    markDirty()
                    updateStateInternal()
                    loadClipDataInternal(selectedClipIndex)
                }
            }
        }
    }

    fun redo() {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                if (editingSession.redo()) {
                    markDirty()
                    updateStateInternal()
                    loadClipDataInternal(selectedClipIndex)
                }
            }
        }
    }

    fun resetClipSegments() {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                invalidateVisualDetection()
                if (editingSession.resetClipSegments()) {
                    markDirty()
                    updateStateInternal()
                }
            }
        }
    }

    fun reset() {
        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                resetInternal()
            }
        }
    }

    private fun invalidateVisualDetection() {
        visualRequestGeneration.incrementAndGet()
        visualRequestClipId = null
        useCases.segmentDetector.cancelVisual()
        _detectionPreviewRanges.value = emptyList()
        _visualDetectionProgress.value = null
    }

    private fun isCurrentVisualRequest(requestId: Long, clipId: UUID): Boolean {
        return visualRequestGeneration.get() == requestId && visualRequestClipId == clipId &&
            currentClips.getOrNull(selectedClipIndex)?.id == clipId
    }

    private fun resetInternal() {
        invalidateVisualDetection()
        _uiState.value = VideoEditingUiState.Initial
        editingSession.setClips(emptyList(), 0)
        _isDirty.value = false
        _waveformData.value = null
        _rawSilencePreviewRanges.value = null
        _sessionExists.value = false
        currentPlaybackSpeed = 1.0f
        isPitchCorrectionEnabled = false
        waveformController.clearInternal()
        useCases.segmentDetector.clearCache()
    }

    private fun updateStateInternal() {
        val snapshot = editingSession.currentSnapshot
        _uiState.value = VideoEditingStateMapper.mapToState(
            MapStateInput(
                currentClips = snapshot.clips,
                selectedClipIndex = snapshot.selectedClipIndex,
                currentKeyframes = currentKeyframes,
                selectedSegmentId = snapshot.selectedSegmentId,
                canUndo = snapshot.canUndo,
                canRedo = snapshot.canRedo,
                isSnapshotInProgress = exportController.isSnapshotInProgress.value,
                detectionPreviewRanges = _detectionPreviewRanges.value,
                selectedAudioTrackIndex = selectedAudioTrackOrdinal(snapshot.clips.getOrNull(snapshot.selectedClipIndex)),
                playbackSpeed = currentPlaybackSpeed,
                isPitchCorrectionEnabled = isPitchCorrectionEnabled,
                currentState = _uiState.value,
                isExporting = isExporting.get(),
                subtitleName = activeSubtitle?.displayName,
                mergeMode = _mergeMode.value,
                activeMergeGroupId = activeMergeGroupId
            )
        )
    }

    fun setSelectedAudioTrack(index: Int) {
        val clip = currentClips.getOrNull(selectedClipIndex) ?: return
        val audioTrack = clip.availableTracks.filter { it.isAudio }.getOrNull(index) ?: return
        waveformController.extractWaveform(viewModelScope, clip, audioTrack.id)
    }

    private fun selectedAudioTrackOrdinal(clip: MediaClip?): Int {
        val activeTrackId = waveformController.activeTrackId.value ?: return 0
        return clip?.availableTracks
            ?.filter { it.isAudio }
            ?.indexOfFirst { it.id == activeTrackId }
            ?.takeIf { it >= 0 }
            ?: 0
    }

    fun seekTo(positionMs: Long) {
        viewModelScope.launch {
            _uiEvents.send(VideoEditingEvent.SeekToPosition(positionMs))
        }
    }

    fun previewSilenceSegments(
        threshold: Float,
        minSilenceMs: Long,
        paddingStartMs: Long,
        paddingEndMs: Long,
        minSegmentMs: Long
    ) {
        if (_waveformData.value == null) {
            viewModelScope.launch {
                _uiEvents.send(VideoEditingEvent.ShowToast(UiText.StringResource(R.string.error_waveform_not_ready)))
            }
            return
        }
        viewModelScope.launch(ioDispatcher) {
            val clip = stateMutex.withLock { currentClips.getOrNull(selectedClipIndex) } ?: return@launch
            val params = WaveformController.SilenceDetectionParams(
                threshold, minSilenceMs, paddingStartMs, paddingEndMs, minSegmentMs, clip
            )
            waveformController.previewSilenceSegments(viewModelScope, params) {
                viewModelScope.launch {
                    stateMutex.withLock { updateStateInternal() }
                }
            }
        }
    }

    fun previewVisualSegments(config: VisualDetectionConfig) {
        detectVisualSegments(config, reportProgress = true, allowDecode = true)
    }

    fun filterVisualSegments(config: VisualDetectionConfig) {
        detectVisualSegments(config, reportProgress = false, allowDecode = false)
    }

    private fun detectVisualSegments(
        config: VisualDetectionConfig,
        reportProgress: Boolean,
        allowDecode: Boolean
    ) {
        val requestId = visualRequestGeneration.incrementAndGet()
        val targetClipId = currentClips.getOrNull(selectedClipIndex)?.id
        visualRequestClipId = targetClipId
        viewModelScope.launch(ioDispatcher) {
            val clip = stateMutex.withLock {
                currentClips.getOrNull(selectedClipIndex)?.takeIf {
                    it.id == targetClipId && visualRequestGeneration.get() == requestId
                }
            } ?: return@launch
            if (reportProgress) {
                _detectionPreviewRanges.value = emptyList()
                _visualDetectionProgress.value = null
            }

            useCases.segmentDetector.detectVisual(
                scope = viewModelScope,
                uri = clip.uri,
                config = config,
                listener = object : VisualDetectionListener {
                    override fun onProgress(progress: Pair<Int, Int>?) {
                        if (reportProgress) publishVisualProgress(requestId, clip.id, progress)
                    }

                    override fun onComplete(ranges: List<LongRange>) {
                        publishVisualRanges(requestId, clip.id, ranges)
                    }

                    override fun onError(error: Throwable) {
                        Log.e("VideoEditingViewModel", "Unexpected error in visual analysis: ${error.message}", error)
                        publishVisualError(requestId, clip.id)
                    }
                },
                clip = clip,
                allowDecode = allowDecode
            )
        }
    }

    private fun publishVisualProgress(requestId: Long, clipId: UUID, progress: Pair<Int, Int>?) {
        viewModelScope.launch {
            stateMutex.withLock {
                if (!isCurrentVisualRequest(requestId, clipId)) return@withLock
                _visualDetectionProgress.value = progress
                updateStateInternal()
            }
        }
    }

    private fun publishVisualRanges(requestId: Long, clipId: UUID, ranges: List<LongRange>) {
        viewModelScope.launch {
            stateMutex.withLock {
                if (!isCurrentVisualRequest(requestId, clipId)) return@withLock
                _detectionPreviewRanges.value = ranges
                _rawSilencePreviewRanges.value = null
                _visualDetectionProgress.value = null
                updateStateInternal()
            }
        }
    }

    private fun publishVisualError(requestId: Long, clipId: UUID) {
        viewModelScope.launch {
            stateMutex.withLock {
                if (!isCurrentVisualRequest(requestId, clipId)) return@launch
                _detectionPreviewRanges.value = emptyList()
                _visualDetectionProgress.value = null
                updateStateInternal()
            }
            _uiEvents.send(
                VideoEditingEvent.ShowToast(
                    UiText.StringResource(R.string.error_visual_detection_failed)
                )
            )
        }
    }

    fun cancelVisualDetection() {
        invalidateVisualDetection()
        viewModelScope.launch { updateStateInternal() }
    }

    fun hasCachedAnalysis(): Boolean {
        return useCases.segmentDetector.hasCachedAnalysis()
    }



    fun clearSilencePreview() {
        waveformController.clearSilencePreview(viewModelScope) {
            viewModelScope.launch {
                stateMutex.withLock { updateStateInternal() }
            }
        }
    }

    /**
     * Appends one record per successful export, capturing how long the session ran and how much of
     * the source survived the cut. Export use case results carry file counts but not kept duration,
     * so the kept time is summed from the segments that were actually exported.
     *
     * The byte saving is measured, not inferred: the source size and the size of every written file
     * are read back from the provider after the export succeeded. A provider that reports neither
     * yields 0, and the dashboard leaves that session out of the storage total instead of adding a
     * fabricated number.
     */
    private suspend fun recordEditStat(
        settings: ExportSettings,
        files: List<ExportUseCase.ExportedFile>
    ) {
        val store = editStatsStore ?: return
        val clip = currentClips.getOrNull(selectedClipIndex) ?: return
        val keptSegments = clip.segments.filter {
            it.action == com.tazztone.losslesscut.domain.model.SegmentAction.KEEP
        }
        if (keptSegments.isEmpty()) return

        val keptMs = keptSegments.sumOf { it.endMs - it.startMs }
        val sourceBytes = runCatching { repository.getFileSize(clip.uri) }.getOrDefault(0L)
        val outputBytes = files.sumOf { file ->
            runCatching { repository.getFileSize(file.uri) }.getOrDefault(0L)
        }
        // Only claim a saving when both sides were actually measured; otherwise the difference is
        // just the source size, which would read as "the export saved a whole video".
        val bytesSaved = if (sourceBytes > 0L && outputBytes > 0L) {
            (sourceBytes - outputBytes).coerceAtLeast(0L)
        } else {
            0L
        }

        store.record(
            com.tazztone.losslesscut.domain.model.EditStatRecord(
                durationMs = clip.durationMs,
                clipCount = keptSegments.size,
                keptMs = keptMs,
                openedAtMs = sessionOpenedAtMs,
                exportedAtMs = System.currentTimeMillis(),
                bytesSaved = bytesSaved
            )
        )
    }

    /**
     * Writes one subtitle sidecar per exported file, named after that file.
     *
     * The previous version wrote a single `<clip>_sub.srt` no matter how many files the export
     * produced, so a three-segment export left two clips without subtitles and the one sidecar
     * described a timeline only the merged output had. Each file now gets its own `.srt` beside it,
     * cut with exactly the ranges that went into that file, so name and content line up one to one.
     */
    private suspend fun writeSubtitleSidecars(files: List<ExportUseCase.ExportedFile>) {
        if (activeSubtitle == null) return
        val writer = exportSidecarWriter ?: return
        var written = 0
        for (file in files) {
            if (file.ranges.isEmpty()) continue
            val cues = com.tazztone.losslesscut.domain.model.SrtCodec.sliceToRanges(
                activeSubtitleCues, file.ranges
            )
            // An empty sidecar is still correct: that file simply has no dialogue. Writing it keeps
            // the one-to-one naming intact, which is what a player relies on to pair them up.
            val content = com.tazztone.losslesscut.domain.model.SrtCodec.serialize(cues)
            val sidecarName = file.fileName.substringBeforeLast('.') + ".srt"
            val uri = runCatching { writer.writeSubtitleSidecar(sidecarName, content) }.getOrNull()
            if (uri != null) written++
        }
        if (written > 0) {
            _uiEvents.send(
                VideoEditingEvent.ShowToast(
                    UiText.StringResource(R.string.subtitle_export_done_count, written)
                )
            )
        }
    }

    /** Subtitle chosen for the current session. Kept outside the editing-session snapshot so
     * undo/redo does not have to serialize cue text.
     */
    private var activeSubtitle: com.tazztone.losslesscut.domain.model.WorkingDirectoryEntry? = null
    private var activeSubtitleCues: List<com.tazztone.losslesscut.domain.model.SrtCue> = emptyList()

    fun setActiveSubtitle(
        entry: com.tazztone.losslesscut.domain.model.WorkingDirectoryEntry?,
        cues: List<com.tazztone.losslesscut.domain.model.SrtCue>
    ) {
        activeSubtitle = entry
        activeSubtitleCues = cues
        updateStateInternal()
    }

    fun activeSubtitleEntry(): com.tazztone.losslesscut.domain.model.WorkingDirectoryEntry? =
        activeSubtitle

    /**
     * Serializes the selected subtitle for the current kept ranges.
     *
     * Returns null when no subtitle is attached, so export can skip writing a sidecar.
     */
    fun buildSubtitleForExport(keptRanges: List<LongRange>): String? {
        val entry = activeSubtitle ?: return null
        if (activeSubtitleCues.isEmpty() || keptRanges.isEmpty()) {
            return com.tazztone.losslesscut.domain.model.SrtCodec.serialize(emptyList())
        }
        val sliced = com.tazztone.losslesscut.domain.model.SrtCodec.sliceToRanges(
            activeSubtitleCues, keptRanges
        )
        return com.tazztone.losslesscut.domain.model.SrtCodec.serialize(sliced)
    }

    fun activeSubtitleFileName(): String? = activeSubtitle?.baseName

    /**
     * Drops any previewed detection ranges without touching the clip's segments.
     *
     * Used when the sampling mode changes mid-panel: ranges produced under the old mode would
     * otherwise still be applicable after the scan settings changed underneath them.
     */
    fun clearDetectedPreview() {
        viewModelScope.launch {
            stateMutex.withLock {
                _detectionPreviewRanges.value = emptyList()
                updateStateInternal()
            }
        }
    }

    fun applyDetection(
        mode: SilenceDetectionUseCase.DetectionMode = SilenceDetectionUseCase.DetectionMode.DISCARD_RANGES,
        minKeepSegmentDurationMs: Long = 10L
    ) {
        val ranges = _detectionPreviewRanges.value.toList()
        val targetClipId = currentClips.getOrNull(selectedClipIndex)?.id
        if (ranges.isEmpty() || targetClipId == null) return

        viewModelScope.launch(ioDispatcher) {
            stateMutex.withLock {
                val clip = currentClips.getOrNull(selectedClipIndex)?.takeIf { it.id == targetClipId }
                    ?: return@withLock
                
                val updatedClip = useCases.silenceDetectionUseCase.applyDetectionRanges(
                    clip, snapDetectionRanges(ranges), minKeepSegmentDurationMs, mode
                )
                
                editingSession.applySegments(updatedClip.segments)
                
                visualRequestGeneration.incrementAndGet()
                visualRequestClipId = null
                _detectionPreviewRanges.value = emptyList()
                _rawSilencePreviewRanges.value = null
                markDirty()
                updateStateInternal()
            }
        }
    }

    private fun snapLosslessStart(positionMs: Long): Long {
        return currentKeyframes.firstOrNull { it >= positionMs } ?: positionMs
    }

    private fun snapLosslessEnd(positionMs: Long): Long {
        return currentKeyframes.lastOrNull { it <= positionMs } ?: positionMs
    }

    private fun snapDetectionRanges(ranges: List<LongRange>): List<LongRange> {
        if (currentKeyframes.isEmpty()) return ranges
        return ranges.mapNotNull { range ->
            val start = snapLosslessStart(range.first)
            val end = snapLosslessEnd(range.last)
            start.takeIf { it < end }?.rangeTo(end)
        }
    }

    fun exportSegments(settings: ExportSettings) {
        if (!isExporting.compareAndSet(false, true)) return

        viewModelScope.launch(ioDispatcher) {
            val startedAtMs = System.currentTimeMillis()
            try {
                val (clips, clipIndex) = stateMutex.withLock {
                    _uiState.value = VideoEditingUiState.Loading()
                    currentClips to selectedClipIndex
                }

                exportController.exportSegments(clips, clipIndex, settings).collect { result ->
                    when (result) {
                        is ExportUseCase.Result.Progress -> {
                            _uiState.value = VideoEditingUiState.Loading(
                                result.percentage,
                                result.phase.toUiText()
                            )
                        }
                        is ExportUseCase.Result.Success -> {
                            recordEditStat(settings, result.files)
                            writeSubtitleSidecars(result.files)
                            // One line, no path. The export destination is chosen once in Settings
                            // and has not changed since; repeating it after every export is noise,
                            // and the editor is left for the home screen right after this.
                            _uiEvents.send(
                                VideoEditingEvent.ShowToast(
                                    UiText.StringResource(R.string.export_done)
                                )
                            )
                            _uiEvents.send(
                                VideoEditingEvent.ExportComplete(
                                    success = true,
                                    count = result.count,
                                    outputUris = result.outputUris,
                                    isAudioOnly = !settings.keepVideo,
                                    deleteOriginalAfterExport = result.deleteOriginalAfterExport,
                                    sourceUris = result.sourceUris
                                )
                            )
                            _isDirty.value = false
                            if (editingSessionId.isNotEmpty()) {
                                useCases.sessionUseCase.deleteSession(editingSessionId)
                            }
                            stateMutex.withLock { updateStateInternal() }
                        }
                        is ExportUseCase.Result.Failure -> {
                            // The full chain goes to logcat; the toast gets the headline only, or a
                            // five-line cause trace would be unreadable on a phone.
                            Log.e(TAG, "Export failed:\n${result.error}")
                            val reportWritten = writeExportDiagnostics(result, settings, clips.getOrNull(clipIndex))
                            _uiEvents.send(
                                VideoEditingEvent.ShowToast(
                                    UiText.StringResource(R.string.error_export_failed, result.headline)
                                )
                            )
                            if (reportWritten) {
                                _uiEvents.send(
                                    VideoEditingEvent.ShowToast(
                                        UiText.StringResource(R.string.export_diagnostics_saved)
                                    )
                                )
                            }
                            _uiEvents.send(VideoEditingEvent.ExportComplete(false))
                            stateMutex.withLock { updateStateInternal() }
                        }
                    }
                }
            } finally {
                // Hold the overlay for a moment even when the export failed on the very first
                // segment. An export that dies in createMediaOutputUri finishes in a few
                // milliseconds, so the Loading state was published and replaced again before the
                // renderer drew a single frame — the user saw the editor come straight back with no
                // "segment 1 of N" and read it as "the export button did nothing". The delay is
                // only there to make an existing step visible; it never delays the real work.
                val elapsedMs = System.currentTimeMillis() - startedAtMs
                if (elapsedMs < MIN_EXPORT_OVERLAY_MS) {
                    delay(MIN_EXPORT_OVERLAY_MS - elapsedMs)
                }
                isExporting.set(false)
                if (currentCoroutineContext().isActive) {
                    stateMutex.withLock { updateStateInternal() }
                }
            }
        }
    }

    /**
     * Writes the failure report into the granted working directory, so the user can find it in
     * their file manager without adb.
     *
     * Best-effort by design: this runs on a path that has already failed, and a reporting problem
     * must never mask or replace the export error the user is about to see. Returns true only when
     * the file was actually written, so the UI does not promise a report that is not there.
     */
    private suspend fun writeExportDiagnostics(
        result: ExportUseCase.Result.Failure,
        settings: ExportSettings,
        clip: MediaClip?
    ): Boolean {
        val writer = exportDiagnostics ?: return false
        return runCatching {
            writer.writeReport(
                failure = result.error,
                settings = com.tazztone.losslesscut.data.ExportDiagnostics.ExportSettingsSnapshot(
                    keepVideo = settings.keepVideo,
                    keepAudio = settings.keepAudio,
                    mergeSegments = settings.mergeSegments,
                    rotationOverride = settings.rotationOverride,
                    selectedTracks = settings.selectedTracks,
                    deleteOriginalAfterExport = settings.deleteOriginalAfterExport,
                    segmentCount = clip?.segments
                        ?.count { it.action == com.tazztone.losslesscut.domain.model.SegmentAction.KEEP }
                        ?: 0
                ),
                clip = clip?.let {
                    com.tazztone.losslesscut.data.ExportDiagnostics.ClipSnapshot(
                        fileName = it.fileName,
                        durationMs = it.durationMs,
                        width = it.width,
                        height = it.height,
                        rotation = it.rotation,
                        fps = it.fps,
                        videoMime = it.videoMime,
                        audioMime = it.audioMime,
                        sampleRate = it.sampleRate,
                        channelCount = it.channelCount,
                        isAudioOnly = it.isAudioOnly
                    )
                }
            )
        }.getOrElse {
            Log.w(TAG, "Could not write the export failure report", it)
            null
        } != null
    }

    override fun onCleared() {
        super.onCleared()
        waveformController.cancelJobs()
    }

    fun extractSnapshot(positionMs: Long) {
        viewModelScope.launch(ioDispatcher) {
            val clip = stateMutex.withLock { 
                currentClips.getOrNull(selectedClipIndex) 
            }
            if (clip == null) {
                stateMutex.withLock { updateStateInternal() }
                return@launch
            }
            
            // Note: exportController.isSnapshotInProgress is observed to update UI state
            val result = exportController.extractSnapshot(clip, positionMs)
            
            when (result) {
                is ExtractSnapshotUseCase.Result.Success -> {
                    _uiEvents.send(VideoEditingEvent.ShowToast(UiText.StringResource(R.string.snapshot_saved, result.fileName)))
                }
                is ExtractSnapshotUseCase.Result.Failure -> {
                    // Carry the underlying reason through: "snapshot failed" alone gives the user
                    // nothing to act on, and the three failure points (no frame decoded, output
                    // folder not writable, write failed) need different fixes.
                    Log.w("VideoEditingViewModel", "Snapshot failed: ${result.error}")
                    _uiEvents.send(
                        VideoEditingEvent.ShowToast(
                            UiText.StringResource(R.string.snapshot_failed_reason, result.error)
                        )
                    )
                }
                null -> {} // already in progress
            }
            
            stateMutex.withLock { updateStateInternal() }
        }
    }

    fun saveSession() {
        sessionSaveJob?.cancel()
        sessionSaveJob = viewModelScope.launch(ioDispatcher) {
            persistSession()
        }
    }

    fun saveSessionIfDirty() {
        if (_isDirty.value) saveSession()
    }

    private fun markDirty() {
        _isDirty.value = true
        sessionSaveJob?.cancel()
        sessionSaveJob = viewModelScope.launch(ioDispatcher) {
            delay(SESSION_SAVE_DEBOUNCE_MS)
            persistSession()
        }
    }

    private suspend fun persistSession() {
        val (sessionId, clips) = stateMutex.withLock { editingSessionId to currentClips }
        if (sessionId.isEmpty() || clips.isEmpty()) return

        useCases.sessionUseCase.saveSession(sessionId, clips)
            .onSuccess {
                stateMutex.withLock {
                    if (editingSessionId == sessionId && currentClips == clips) {
                        _isDirty.value = false
                    }
                }
            }
            .onFailure { error ->
                _uiEvents.send(
                    VideoEditingEvent.ShowToast(
                        UiText.StringResource(R.string.session_save_failed, error.message ?: "Unknown error")
                    )
                )
            }
    }

    fun discardSession(onComplete: () -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            val sessionId = stateMutex.withLock { editingSessionId }
            if (sessionId.isNotEmpty()) useCases.sessionUseCase.deleteSession(sessionId)
            withContext(Dispatchers.Main.immediate) {
                clearDirty()
                onComplete()
            }
        }
    }

    fun checkSessionExists(sessionId: String) {
        viewModelScope.launch(ioDispatcher) {
            val exists = useCases.sessionUseCase.hasSavedSession(sessionId)
            stateMutex.withLock {
                _sessionExists.value = exists
            }
        }
    }

    fun restoreSession(sessionId: String) {
        viewModelScope.launch(ioDispatcher) {
            try {
                stateMutex.withLock {
                    sessionSaveJob?.cancel()
                    sessionSaveJob = null
                    editingSessionId = sessionId
                }
                _uiState.value = VideoEditingUiState.Loading()
                val restoreResult = useCases.sessionUseCase.restoreSession(sessionId)

                if (restoreResult == null || restoreResult.clips.isEmpty()) {
                    _uiEvents.send(VideoEditingEvent.ShowToast(
                        UiText.StringResource(R.string.error_restore_failed_files_missing)
                    ))
                    stateMutex.withLock { updateStateInternal() }
                    return@launch
                }

                stateMutex.withLock {
                    editingSession.setClips(restoreResult.clips, 0)
                    _isDirty.value = false
                    loadClipDataInternal(selectedClipIndex)
                }
                val restoredMessage = if (restoreResult.missingUris.isEmpty()) {
                    UiText.StringResource(R.string.session_restored)
                } else {
                    UiText.StringResource(
                        R.string.session_restored_missing_files,
                        restoreResult.missingUris.size
                    )
                }
                _uiEvents.send(VideoEditingEvent.ShowToast(restoredMessage))
                _uiEvents.send(VideoEditingEvent.SessionRestored)
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                Log.e("VideoEditingViewModel", "Failed to restore session", e)
                _uiEvents.send(VideoEditingEvent.ShowToast(
                    UiText.StringResource(R.string.error_restore_failed, e.message ?: "")
                ))
                stateMutex.withLock { updateStateInternal() }
            }
        }
    }

    private companion object {
        private const val TAG = "VideoEditingViewModel"
        private const val NEW_SEGMENT_KEYFRAME_COUNT = 3
        private const val NEW_SEGMENT_KEYFRAME_INDEX = 2
        private const val DEFAULT_NEW_SEGMENT_DURATION_MS = 3000L
        private const val SESSION_SAVE_DEBOUNCE_MS = 500L

        /**
         * Shortest time the export overlay stays up. Long enough for one frame to be drawn, short
         * enough that a fast export still feels instant.
         */
        private const val MIN_EXPORT_OVERLAY_MS = 450L
    }


/**
 * Maps an export phase onto a localizable string. Lives in the app module because the domain
 * module is pure JVM and cannot reference resources.
 */
private fun ExportUseCase.Result.Phase.toUiText(): UiText = when (this) {
    is ExportUseCase.Result.Phase.Preparing -> UiText.StringResource(R.string.export_preparing)
    is ExportUseCase.Result.Phase.Merging -> UiText.StringResource(R.string.export_merging)
    is ExportUseCase.Result.Phase.SavingSegment ->
        UiText.StringResource(R.string.export_saving_segment, index, total)
}}

data class VideoEditingUseCases @Inject constructor(
    val clipManagementUseCase: ClipManagementUseCase,
    val exportUseCase: ExportUseCase,
    val snapshotUseCase: ExtractSnapshotUseCase,
    val silenceDetectionUseCase: SilenceDetectionUseCase,
    val sessionUseCase: SessionUseCase,
    val segmentDetector: SegmentDetectorUseCase
)

data class ExportSettings(
    val keepAudio: Boolean,
    val keepVideo: Boolean,
    val rotationOverride: Int?,
    val mergeSegments: Boolean,
    val selectedTracks: List<Int>? = null,
    val deleteOriginalAfterExport: Boolean = false
)
