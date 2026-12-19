package com.tazztone.losslesscut.ui

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.tazztone.losslesscut.viewmodel.*

@OptIn(UnstableApi::class)
class PlayerManager(
    private val context: Context,
    private val playerView: androidx.media3.ui.PlayerView,
    private val viewModel: VideoEditingViewModel,
    onStateChanged: (Int) -> Unit = {},
    onMediaTransition: (Int) -> Unit = {},
    onIsPlayingChanged: (Boolean) -> Unit = {},
    onPlaybackParametersChanged: (Float, Boolean) -> Unit = { _, _ -> }
) {
    private val onStateChangedCallback = onStateChanged
    private val onMediaTransitionCallback = onMediaTransition
    private val onIsPlayingChangedCallback = onIsPlayingChanged
    private val onPlaybackParametersChangedCallback = onPlaybackParametersChanged
    private var onFrameStepRequestedCallback: (Long) -> Unit = {}
    private var onHoldStepSizeChangedCallback: ((Int) -> Unit)? = null

    // ponytail: input-rate limiting is the initial ceiling; add decoder-aware
    // coalescing only if device profiling proves it necessary.
    private var pendingFrameIndex: Long? = null

    var player: ExoPlayer? = null
        private set

    val playbackSpeeds = listOf(0.25f, 0.5f, 1.0f, 2.0f, 4.0f)
    var currentPlaybackSpeed = 1.0f
        private set

    var isPitchCorrectionEnabled = false

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            pendingFrameIndex = null
            val index = currentMediaItemIndex
            viewModel.selectClip(index)
            onMediaTransitionCallback(index)
        }

        override fun onPlaybackStateChanged(state: Int) {
            onStateChangedCallback(state)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) pendingFrameIndex = null
            onIsPlayingChangedCallback(isPlaying)
        }
    }

    fun initialize() {
        player = ExoPlayer.Builder(context).build().apply {
            playerView.player = this
            addListener(playerListener)
            // Preview is deliberately silent: this app is for lossless cutting, and muting the
            // preview removes audio/video sync work from every seek and step. Audio is untouched
            // on export — the muxer copies the original samples regardless of playback volume.
            volume = 0f
        }
    }

    /**
     * Steps the playhead by [deltaMs] while staying paused.
     *
     * Unlike [seekToFrame] this is a time-based jump, not a frame-index jump: the caller wants
     * coarse 1s/5s/10s hops. Position is clamped into the media and the player is kept paused so
     * only one frame gets decoded and rendered per step.
     */
    fun stepBy(deltaMs: Long): Boolean {
        val player = player ?: return false
        if (deltaMs == 0L) return false
        val duration = player.duration
        val target = (player.currentPosition + deltaMs).let { pos ->
            if (duration > 0L) pos.coerceIn(0L, duration) else pos.coerceAtLeast(0L)
        }
        if (target == player.currentPosition) return false
        pendingFrameIndex = null
        if (player.isPlaying) player.pause()
        player.seekTo(target)
        onFrameStepRequestedCallback(target)
        return true
    }

    fun setOnFrameStepRequested(callback: (Long) -> Unit) {
        onFrameStepRequestedCallback = callback
    }

    fun release() {
        pendingFrameIndex = null
        player?.apply {
            removeListener(playerListener)
            release()
        }
        player = null
    }

    /**
     * Jumps to the adjacent cut boundary rather than the adjacent keyframe.
     *
     * `seekToKeyframe` walks the keyframe list, which on a long recording is dense and lands
     * mid-shot. The user wants the next place they actually cut, so this uses segment edges plus
     * the clip bounds.
     */
    fun seekToCutPoint(direction: Int): Boolean {
        val player = player ?: return false
        val state = viewModel.uiState.value as? VideoEditingUiState.Success ?: return false
        val currentPos = player.currentPosition

        val boundaries = mutableSetOf<Long>()
        state.segments.forEach { segment ->
            boundaries += segment.startMs
            boundaries += segment.endMs
        }
        boundaries += 0L
        if (player.duration > 0L) boundaries += player.duration

        val target = if (direction > 0) {
            // Strictly ahead so repeated taps do not stick on the point already under the playhead.
            boundaries.filter { it > currentPos + CUT_POINT_EPSILON_MS }.minOrNull()
        } else {
            boundaries.filter { it < currentPos - CUT_POINT_EPSILON_MS }.maxOrNull()
        } ?: return false

        pendingFrameIndex = null
        if (player.isPlaying) player.pause()
        player.seekTo(target)
        onFrameStepRequestedCallback(target)
        return true
    }

    fun seekToKeyframe(direction: Int) {
        pendingFrameIndex = null
        val currentPos = currentPosition
        val state = viewModel.uiState.value as? VideoEditingUiState.Success
        val keyframes = state?.keyframes ?: emptyList()

        val target = if (direction > 0) {
            keyframes.firstOrNull { it > currentPos + 10 }
        } else {
            keyframes.lastOrNull { it < currentPos - 10 }
        }

        if (target != null) {
            seekTo(target)
        }
    }

    fun seekToFrame(direction: Int): Boolean {
        val player = player ?: return false
        val state = viewModel.uiState.value as? VideoEditingUiState.Success
        if (state?.isAudioOnly == true) return false

        val fps = (state?.videoFps ?: 30f).takeIf { it > 0f } ?: 30f
        val currentPos = player.currentPosition
        val currentFrameIndex = pendingFrameIndex
            ?: Math.round(currentPos * fps / 1000.0)
        val targetFrameIndex = (currentFrameIndex + direction).coerceAtLeast(0)
        val unboundedTargetMs = Math.round(targetFrameIndex * 1000.0 / fps)
        val targetMs = if (player.duration > 0L) {
            unboundedTargetMs.coerceAtMost(player.duration)
        } else {
            unboundedTargetMs
        }
        val effectiveFrameIndex = Math.round(targetMs * fps / 1000.0)
        val currentLogicalPosition = pendingFrameIndex?.let {
            Math.round(it * 1000.0 / fps)
        } ?: currentPos

        if (targetMs == currentLogicalPosition) return false

        pendingFrameIndex = effectiveFrameIndex
        if (player.isPlaying) player.pause()
        onFrameStepRequestedCallback(targetMs)
        player.seekTo(targetMs)
        return true
    }

    fun selectAudioTrack(trackIndex: Int) {
        val player = player ?: return
        val (trackGroup, subIndex) = findAudioTrackTarget(player, trackIndex) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(
                androidx.media3.common.TrackSelectionOverride(
                    trackGroup,
                    listOf(subIndex)
                )
            )
            .build()
    }

    private fun findAudioTrackTarget(
        player: Player,
        targetOrdinal: Int
    ): Pair<androidx.media3.common.TrackGroup, Int>? {
        var ordinal = 0
        for (group in player.currentTracks.groups) {
            if (group.type != androidx.media3.common.C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) {
                if (ordinal++ == targetOrdinal) {
                    return group.mediaTrackGroup to i
                }
            }
        }
        return null
    }

    fun setMediaItems(uris: List<Uri>, initialIndex: Int = 0, initialPosition: Long = 0, playWhenReady: Boolean = false) {
        pendingFrameIndex = null
        val mediaItems = uris.map { MediaItem.fromUri(it) }
        player?.apply {
            setMediaItems(mediaItems)
            prepare()
            this.playWhenReady = playWhenReady
            seekTo(initialIndex, initialPosition)
        }
    }

    fun togglePlayback() {
        player?.let {
            if (it.playbackState == Player.STATE_ENDED) {
                pendingFrameIndex = null
                it.seekTo(0)
                it.play()
            } else {
                if (it.isPlaying) {
                    it.pause()
                } else {
                    pendingFrameIndex = null
                    it.play()
                }
            }
        }
    }

    fun performNudge(direction: Int) {
        pendingFrameIndex = null
        player?.let {
            val delta = 100L * direction // 100ms nudge
            it.seekTo(it.currentPosition + delta)
        }
    }

    fun seekTo(positionMs: Long) {
        pendingFrameIndex = null
        player?.seekTo(positionMs)
    }

    fun seekTo(index: Int, positionMs: Long) {
        pendingFrameIndex = null
        player?.seekTo(index, positionMs)
    }

    fun updatePlaybackSpeed(speed: Float, isPitchCorrectionEnabled: Boolean) {
        this.currentPlaybackSpeed = speed
        this.isPitchCorrectionEnabled = isPitchCorrectionEnabled
        val params = androidx.media3.common.PlaybackParameters(speed, if (isPitchCorrectionEnabled) 1.0f else speed)
        player?.playbackParameters = params
        onPlaybackParametersChangedCallback(speed, isPitchCorrectionEnabled)
    }

    fun cyclePlaybackSpeed() {
        val nextIdx = (playbackSpeeds.indexOf(currentPlaybackSpeed) + 1) % playbackSpeeds.size
        updatePlaybackSpeed(playbackSpeeds[nextIdx], isPitchCorrectionEnabled)
    }

    /**
     * The 1s/5s/10s tier selected by the toolbar button. The hold-to-step gesture reads this as
     * its starting tier (the left half negates it) but never writes a slid-to level back, so
     * releasing a hold leaves the button's selection unchanged.
     *
     * The gesture only ever changed its own private index, so the button used to display a size the
     * gesture was not actually using. Keeping the tier here gives the button one source of truth.
     */
    @Volatile
    var currentHoldStepSeconds: Int = HOLD_STEP_SECONDS[0]
        private set

    /** Advances the tier 1s -> 5s -> 10s -> 1s and returns the new value. */
    fun cycleHoldStepSize(): Int {
        val nextIdx = (HOLD_STEP_SECONDS.indexOf(currentHoldStepSeconds) + 1) % HOLD_STEP_SECONDS.size
        currentHoldStepSeconds = HOLD_STEP_SECONDS[nextIdx]
        onHoldStepSizeChangedCallback?.invoke(currentHoldStepSeconds)
        return currentHoldStepSeconds
    }

    fun setHoldStepSize(seconds: Int) {
        if (seconds !in HOLD_STEP_SECONDS || seconds == currentHoldStepSeconds) return
        currentHoldStepSeconds = seconds
        onHoldStepSizeChangedCallback?.invoke(seconds)
    }

    fun setOnHoldStepSizeChanged(callback: (Int) -> Unit) {
        onHoldStepSizeChangedCallback = callback
    }

    fun togglePitchCorrection(): Boolean {
        isPitchCorrectionEnabled = !isPitchCorrectionEnabled
        updatePlaybackSpeed(currentPlaybackSpeed, isPitchCorrectionEnabled)
        return isPitchCorrectionEnabled
    }

    fun setSeekParameters(params: androidx.media3.exoplayer.SeekParameters) {
        player?.setSeekParameters(params)
    }

    fun moveMediaItem(from: Int, to: Int) {
        pendingFrameIndex = null
        player?.moveMediaItem(from, to)
    }

    fun removeMediaItem(index: Int) {
        pendingFrameIndex = null
        player?.removeMediaItem(index)
    }

    fun seekToPrevious() {
        pendingFrameIndex = null
        player?.seekToPrevious()
    }

    fun seekToNext() {
        pendingFrameIndex = null
        player?.seekToNext()
    }

    fun pause() {
        player?.pause()
    }

    fun play() {
        pendingFrameIndex = null
        player?.play()
    }

    val isPlaying: Boolean get() = player?.isPlaying ?: false
    val duration: Long get() = player?.duration ?: 0L
    val currentPosition: Long get() = player?.currentPosition ?: 0L
    val currentMediaItemIndex: Int get() = player?.currentMediaItemIndex ?: 0

    companion object {
        /** Ignore boundaries within this distance of the playhead so a tap always advances. */
        private const val CUT_POINT_EPSILON_MS = 10L

        /** Step sizes offered by the toolbar button and the hold gesture, in seconds. */
        val HOLD_STEP_SECONDS = intArrayOf(1, 5, 10)
    }
}
