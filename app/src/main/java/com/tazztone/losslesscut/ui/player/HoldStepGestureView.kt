package com.tazztone.losslesscut.ui.player

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/**
 * Transparent gesture layer over the video surface: while playback is paused, holding the left
 * half steps backwards and the right half steps forwards. Sliding sideways during the hold moves
 * through the signed step levels (-10s, -5s, -1s, +1s, +5s, +10s).
 *
 * Steps only seek — the player stays paused, so exactly one frame is decoded and shown per step.
 * The active step size is surfaced through the toolbar's 1s/5s/10s button rather than an on-video
 * overlay, keeping the picture clean.
 */
class HoldStepGestureView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val LONG_PRESS_DELAY_MS = 350L

        /** Signed step levels offered while holding, in seconds. */
        val STEP_LEVELS = intArrayOf(-10, -5, -1, 1, 5, 10)

        /**
         * Repeat interval per signed level. Bigger jumps decode more frames per seek, so they repeat
         * slower, which keeps the decoder from queueing seeks it cannot finish.
         */
        private val REPEAT_INTERVAL_MS = longArrayOf(520L, 340L, 220L, 220L, 340L, 520L)

        /**
         * Screen-edge dead zone. In landscape the system back gesture owns the left edge and the
         * system navigation gesture owns the right edge; claiming those touches made the editor
         * exit to the home screen mid-hold. Anything in the outer 8% is left to the platform.
         */
        private const val EDGE_DEAD_ZONE_RATIO = 0.08f

        /**
         * Width fraction that advances one step tier.
         *
         * Was 0.30, which on a phone meant ~120dp of travel per tier — more than a thumb can
         * comfortably cover during a hold, so 5s/10s rarely engaged. 0.12 puts the two higher
         * tiers within one comfortable swipe.
         */
        private const val TIER_TRAVEL_RATIO = 0.12f
    }

    /** Invoked for every step. [deltaMs] is signed: negative rewinds, positive advances. */
    var onStep: ((deltaMs: Long) -> Unit)? = null

    /** Invoked with the signed step when the active level changes, including at hold start. */
    var onStepSizeChanged: ((seconds: Int) -> Unit)? = null

    /** Invoked when a hold ends, so the host can restore the button's selected step. */
    var onHoldEnded: (() -> Unit)? = null

    /**
     * Supplies the tier the toolbar button currently has selected. The hold starts from this value
     * (left half negates it) and never writes the slid-to level back into it.
     */
    var initialStepSeconds: (() -> Int)? = null

    /** A tap that never became a hold; toggles playback. */
    var onTap: (() -> Unit)? = null

    /**
     * Double tap on the picture: toggles playback.
     *
     * Single tap is deliberately silent. It used to toggle too, which collided with the hold
     * gesture: the press that starts a 350 ms hold and the press that toggles playback are the same
     * press until the timer fires, so users pausing to fast-forward kept resuming instead. A single
     * tap now does nothing and the double tap is unambiguous.
     */
    var onDoubleTap: (() -> Unit)? = null

    /** Returns true when stepping is currently allowed (video loaded, not playing, not audio-only). */
    var isSteppingEnabled: (() -> Boolean)? = null

    private val touchSlopPx: Int by lazy {
        ViewConfiguration.get(context).scaledTouchSlop
    }

    private val doubleTapTimeoutMs: Long by lazy {
        ViewConfiguration.getDoubleTapTimeout().toLong()
    }

    private val doubleTapSlopPx: Int by lazy {
        ViewConfiguration.get(context).scaledDoubleTapSlop
    }

    private var downX = 0f
    private var downY = 0f
    private var stepIndex = 0
    private var holdStartIndex = 0
    private var holdActive = false
    private var movedBeforeHold = false
    private var startedInDeadZone = false

    /** Position and time of the previous completed tap, for the double-tap test. */
    private var lastTapX = 0f
    private var lastTapY = 0f
    private var lastTapAtMs = 0L
    private var hasLastTap = false

    /** X where the hold actually began; tier travel is measured from here. */
    private var holdAnchorX = Float.NaN

    /** Latest finger X reported by ACTION_MOVE, used to anchor the hold at its real start point. */
    private var lastMoveX = 0f

    /** Repeating is driven from the main thread; no drawing, so no invalidate anywhere. */
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    private val longPressRunnable = Runnable { beginHold() }

    private val repeatRunnable = object : Runnable {
        override fun run() {
            if (!holdActive) return
            emitStep()
            handler.postDelayed(this, REPEAT_INTERVAL_MS[stepIndex])
        }
    }

    init {
        isClickable = false
        isFocusable = false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Stepping is only possible while paused with a video loaded, but the tap tracking has to
        // run in every state: double tap is the only way to toggle playback now, so it must work
        // while playing too. The view therefore consumes the stream unconditionally (except in the
        // edge dead zone) and gates just the stepping on isSteppingEnabled.
        val stepping = isSteppingEnabled?.invoke() ?: true

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastMoveX = event.x
                holdAnchorX = Float.NaN
                startedInDeadZone = isInEdgeDeadZone(event.x)
                stepIndex = initialIndexFor(event.x)
                holdStartIndex = stepIndex
                holdActive = false
                movedBeforeHold = false
                if (stepping && !startedInDeadZone) {
                    handler.postDelayed(longPressRunnable, LONG_PRESS_DELAY_MS)
                }
                // A dead-zone gesture belongs to the system; pass it through untouched.
                return !startedInDeadZone
            }
            MotionEvent.ACTION_MOVE -> {
                if (startedInDeadZone) return false
                lastMoveX = event.x
                if (!holdActive) {
                    if (absDelta(event.x - downX) > touchSlopPx || absDelta(event.y - downY) > touchSlopPx) {
                        // Travel before the long press fired: this is a swipe, not a hold or a tap.
                        movedBeforeHold = true
                        cancelHold()
                    }
                    return true
                }
                updateStepIndexFromSlide(event.x)
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (startedInDeadZone) {
                    startedInDeadZone = false
                    return false
                }
                val wasHolding = holdActive
                cancelHold()
                if (!wasHolding && !movedBeforeHold && event.actionMasked == MotionEvent.ACTION_UP) {
                    // This layer consumed ACTION_DOWN, so the PlayerView below never sees the UP
                    // and cannot toggle playback itself; the double-tap test has to happen here.
                    registerTap(event.x, event.y, event.eventTime)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun absDelta(value: Float): Float = if (value < 0) -value else value

    /**
     * Runs the double-tap test against the previous tap and fires [onDoubleTap] on a match.
     *
     * Deliberately hand-rolled rather than delegating to `GestureDetector`: this view owns the whole
     * touch stream for the hold gesture (it consumes ACTION_DOWN and drives its own long-press
     * timer), and a GestureDetector fed the same events would run a second, competing tap/long-press
     * state machine — including a long-press timeout that fires independently of ours. Two taps in
     * the same place within the platform timeout is the entire rule we need.
     *
     * A tap that only completes a pair is consumed: the first tap of a pair stays silent, so a
     * single tap on the picture never changes playback.
     */
    private fun registerTap(x: Float, y: Float, eventTimeMs: Long) {
        val isPair = hasLastTap &&
            eventTimeMs - lastTapAtMs <= doubleTapTimeoutMs &&
            absDelta(x - lastTapX) <= doubleTapSlopPx &&
            absDelta(y - lastTapY) <= doubleTapSlopPx

        if (isPair) {
            // Clear so a third tap starts a fresh pair instead of chaining.
            hasLastTap = false
            onDoubleTap?.invoke()
            return
        }

        hasLastTap = true
        lastTapX = x
        lastTapY = y
        lastTapAtMs = eventTimeMs
        onTap?.invoke()
    }

    /**
     * Maps the button's selected tier and the press side onto a signed level index. An unknown or
     * missing value falls back to one second, which is the least surprising behaviour if the tier
     * is ever cleared.
     */
    private fun initialIndexFor(x: Float): Int {
        val selected = initialStepSeconds?.invoke() ?: 1
        val magnitude = when (selected) {
            1, 5, 10 -> selected
            else -> 1
        }
        val level = if (x < width / 2f) -magnitude else magnitude
        return STEP_LEVELS.indexOf(level).coerceAtLeast(0)
    }

    private fun isInEdgeDeadZone(x: Float): Boolean {
        if (width <= 0) return false
        val edge = width * EDGE_DEAD_ZONE_RATIO
        return x < edge || x > width - edge
    }

    private fun beginHold() {
        if (isSteppingEnabled?.invoke() == false) return
        holdActive = true
        holdAnchorX = lastMoveX
        stepIndex = initialIndexFor(lastMoveX)
        holdStartIndex = stepIndex
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onStepSizeChanged?.invoke(STEP_LEVELS[stepIndex])
        emitStep()
        handler.postDelayed(repeatRunnable, REPEAT_INTERVAL_MS[stepIndex])
    }

    private fun cancelHold() {
        handler.removeCallbacks(longPressRunnable)
        handler.removeCallbacks(repeatRunnable)
        val wasHolding = holdActive
        holdActive = false
        if (wasHolding) onHoldEnded?.invoke()
    }

    private fun updateStepIndexFromSlide(x: Float) {
        if (width <= 0) return
        val travel = width * TIER_TRAVEL_RATIO
        if (travel <= 0f) return
        // Measure travel from where the hold began, not from ACTION_DOWN: the press that started
        // the long press often drifts a little, and that drift was silently eating the first tier.
        val origin = if (holdAnchorX.isNaN()) downX else holdAnchorX
        val tiers = ((x - origin) / travel).toInt()
        val newIndex = (holdStartIndex + tiers).coerceIn(0, STEP_LEVELS.size - 1)
        if (newIndex == stepIndex) return
        stepIndex = newIndex
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        onStepSizeChanged?.invoke(STEP_LEVELS[stepIndex])
        handler.removeCallbacks(repeatRunnable)
        if (holdActive) {
            handler.postDelayed(repeatRunnable, REPEAT_INTERVAL_MS[stepIndex])
        }
    }

    private fun emitStep() {
        if (isSteppingEnabled?.invoke() == false) {
            cancelHold()
            return
        }
        onStep?.invoke(STEP_LEVELS[stepIndex] * 1000L)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null)
        holdActive = false
        super.onDetachedFromWindow()
    }
}
