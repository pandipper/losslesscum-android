package com.tazztone.losslesscut.ui.editor

import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView

/**
 * Shows short reminders at the top of the editor instead of the system Toast.
 *
 * A system Toast is drawn at the bottom of the screen, which is exactly where the timeline and the
 * editing buttons sit, so every reminder covered the surface the user was working on. This banner
 * lives under the toolbar in portrait and at the top of the root in landscape, fades in and out,
 * and never takes touch events.
 */
class TopMessagePresenter(private val view: TextView) {

    private val handler = Handler(Looper.getMainLooper())
    private val hideRunnable = Runnable { hideNow() }

    /** Replaces whatever banner is showing; successive calls do not queue up behind each other. */
    fun show(message: CharSequence, durationMs: Long = SHORT_DURATION_MS) {
        if (message.isBlank()) return
        handler.removeCallbacks(hideRunnable)
        view.animate().cancel()
        view.text = message
        view.visibility = View.VISIBLE
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(FADE_MS).start()
        handler.postDelayed(hideRunnable, durationMs)
    }

    fun hideNow() {
        handler.removeCallbacks(hideRunnable)
        view.animate().cancel()
        view.visibility = View.GONE
    }

    companion object {
        const val SHORT_DURATION_MS: Long = 1800L
        const val LONG_DURATION_MS: Long = 3200L
        private const val FADE_MS: Long = 150L
    }
}
