package com.tazztone.losslesscut.ui.player

import android.os.Looper
import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HoldStepGestureViewTest {

    private fun newView(): HoldStepGestureView =
        HoldStepGestureView(RuntimeEnvironment.getApplication()).apply {
            // Robolectric lays nothing out, so give the view a real size for the half-screen split
            // and the tier-travel maths.
            layout(0, 0, 1000, 500)
        }

    private fun motion(
        view: HoldStepGestureView,
        action: Int,
        x: Float,
        y: Float = 250f,
        eventTimeMs: Long = 0L
    ): Boolean {
        val event = MotionEvent.obtain(0L, eventTimeMs, action, x, y, 0)
        val handled = view.onTouchEvent(event)
        event.recycle()
        return handled
    }

    private fun tap(view: HoldStepGestureView, x: Float, eventTimeMs: Long) {
        motion(view, MotionEvent.ACTION_DOWN, x, eventTimeMs = eventTimeMs)
        motion(view, MotionEvent.ACTION_UP, x, eventTimeMs = eventTimeMs)
    }

    @Test
    fun `hold uses the tier supplied by the shared state`() {
        val view = newView()
        val steps = mutableListOf<Long>()
        view.isSteppingEnabled = { true }
        view.onStep = { steps += it }
        view.initialStepSeconds = { 10 }

        // Press and release without sliding: the long-press runnable never fires here, so drive a
        // hold by pressing and then letting the gesture start from the shared tier on ACTION_DOWN.
        motion(view, MotionEvent.ACTION_DOWN, 800f)
        motion(view, MotionEvent.ACTION_UP, 800f)

        // A plain tap must not step; this guards the tier seeding against firing on every touch.
        assertTrue(steps.isEmpty())
        assertEquals(10, view.let { readStepIndex(it) }.let { HoldStepGestureView.STEP_LEVELS[it] })
    }

    @Test
    fun `unknown shared tier falls back to one second`() {
        val view = newView()
        view.isSteppingEnabled = { true }
        view.initialStepSeconds = { 7 }

        motion(view, MotionEvent.ACTION_DOWN, 800f)
        assertEquals(1, view.let { readStepIndex(it) }.let { HoldStepGestureView.STEP_LEVELS[it] })
        motion(view, MotionEvent.ACTION_UP, 800f)
    }

    @Test
    fun `left half starts from the negated selected tier`() {
        val view = newView()
        view.isSteppingEnabled = { true }
        view.initialStepSeconds = { 5 }

        motion(view, MotionEvent.ACTION_DOWN, 200f)

        assertEquals(-5, view.let { readStepIndex(it) }.let { HoldStepGestureView.STEP_LEVELS[it] })
        motion(view, MotionEvent.ACTION_UP, 200f)
    }

    @Test
    fun `a single tap does nothing and a double tap toggles playback`() {
        val view = newView()
        var taps = 0
        var doubleTaps = 0
        view.isSteppingEnabled = { true }
        view.onTap = { taps++ }
        view.onDoubleTap = { doubleTaps++ }

        tap(view, 500f, eventTimeMs = 1000L)
        assertEquals("a single tap must not toggle playback", 0, doubleTaps)
        // onTap is still delivered so a host can use it; the editor leaves it unset, which is what
        // makes a single tap silent in the app.
        assertEquals(1, taps)

        // Second tap inside the platform timeout and in the same place completes the pair.
        tap(view, 505f, eventTimeMs = 1100L)
        assertEquals(1, doubleTaps)
    }

    @Test
    fun `taps further apart than the timeout are two singles`() {
        val view = newView()
        var doubleTaps = 0
        view.isSteppingEnabled = { true }
        view.onDoubleTap = { doubleTaps++ }

        tap(view, 500f, eventTimeMs = 1000L)
        tap(view, 500f, eventTimeMs = 1000L + 1000L)

        assertEquals(0, doubleTaps)
    }

    @Test
    fun `taps too far apart in space are two singles`() {
        val view = newView()
        var doubleTaps = 0
        view.isSteppingEnabled = { true }
        view.onDoubleTap = { doubleTaps++ }

        tap(view, 200f, eventTimeMs = 1000L)
        tap(view, 900f, eventTimeMs = 1100L)

        assertEquals(0, doubleTaps)
    }

    @Test
    fun `a third tap starts a new pair instead of chaining`() {
        val view = newView()
        var doubleTaps = 0
        view.isSteppingEnabled = { true }
        view.onDoubleTap = { doubleTaps++ }

        tap(view, 500f, eventTimeMs = 1000L)
        tap(view, 500f, eventTimeMs = 1100L)
        assertEquals(1, doubleTaps)

        tap(view, 500f, eventTimeMs = 1200L)
        assertEquals("the tap after a pair must not count as another double tap", 1, doubleTaps)

        tap(view, 500f, eventTimeMs = 1300L)
        assertEquals(2, doubleTaps)
    }

    @Test
    fun `double tap works while playing`() {
        val view = newView()
        var doubleTaps = 0
        // Stepping disabled == playing. The double tap must still be delivered, because it is now
        // the only way to pause from the picture.
        view.isSteppingEnabled = { false }
        view.onDoubleTap = { doubleTaps++ }

        tap(view, 500f, eventTimeMs = 1000L)
        tap(view, 500f, eventTimeMs = 1100L)

        assertEquals(1, doubleTaps)
    }

    @Test
    fun `a dead-zone touch is passed through and never counts as a tap`() {
        val view = newView()
        var doubleTaps = 0
        view.isSteppingEnabled = { true }
        view.onDoubleTap = { doubleTaps++ }

        // Outer 8% belongs to the system back/nav gesture, so the layer must not consume it.
        assertTrue(!motion(view, MotionEvent.ACTION_DOWN, 10f))
        motion(view, MotionEvent.ACTION_UP, 10f)

        tap(view, 500f, eventTimeMs = 1000L)
        tap(view, 500f, eventTimeMs = 1100L)

        assertEquals(1, doubleTaps)
    }

    @Test
    fun `hold starts from the selected tier and press side`() {
        val view = newView()
        val steps = mutableListOf<Long>()
        val levels = mutableListOf<Int>()
        view.isSteppingEnabled = { true }
        view.onStep = { steps += it }
        view.onStepSizeChanged = { levels += it }
        view.initialStepSeconds = { 5 }

        motion(view, MotionEvent.ACTION_DOWN, 200f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))

        assertEquals(listOf(-5), levels)
        assertEquals(listOf(-5_000L), steps)
        motion(view, MotionEvent.ACTION_UP, 200f)
    }

    @Test
    fun `sliding walks the signed step levels`() {
        val view = newView()
        val levels = mutableListOf<Int>()
        val steps = mutableListOf<Long>()
        view.isSteppingEnabled = { true }
        view.onStep = { steps += it }
        view.onStepSizeChanged = { levels += it }
        view.initialStepSeconds = { 5 }

        motion(view, MotionEvent.ACTION_DOWN, 800f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        motion(view, MotionEvent.ACTION_MOVE, 920f)
        motion(view, MotionEvent.ACTION_MOVE, 800f)
        motion(view, MotionEvent.ACTION_MOVE, 680f)
        motion(view, MotionEvent.ACTION_MOVE, 560f)
        motion(view, MotionEvent.ACTION_MOVE, 440f)
        motion(view, MotionEvent.ACTION_MOVE, 320f)
        motion(view, MotionEvent.ACTION_MOVE, 200f)

        assertEquals(listOf(5, 10, 5, 1, -1, -5, -10), levels)
        assertEquals(listOf(5_000L), steps)
        motion(view, MotionEvent.ACTION_UP, 200f)
    }

    @Test
    fun `hold end callback fires on release`() {
        val view = newView()
        var ended = 0
        view.isSteppingEnabled = { true }
        view.initialStepSeconds = { 5 }
        view.onHoldEnded = { ended++ }

        motion(view, MotionEvent.ACTION_DOWN, 800f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        motion(view, MotionEvent.ACTION_UP, 800f)

        assertEquals(1, ended)
    }

    private fun readStepIndex(view: HoldStepGestureView): Int =
        HoldStepGestureView::class.java.getDeclaredField("stepIndex").apply {
            isAccessible = true
        }.getInt(view)
}
