package com.tazztone.losslesscut.ui

import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.media3.ui.PlayerView

/**
 * Holds the rotation offset applied to exported media and reflects it on the control.
 *
 * The toolbar's rotate button no longer calls [rotate]: it flips the whole editor layout between
 * portrait and landscape (see `EditorFragment.toggleOrientation`). Rotation *metadata* is still
 * selectable in the export dialog, and [currentRotation] remains the offset passed there.
 *
 * The preview animation rotates [btnRotate] rather than its parent container. Rotating a parent
 * makes the child's hit rect drift away from where the finger expects it, which is why the button
 * used to feel unresponsive; keeping the transform on the leaf view leaves the tap target intact.
 */
class RotationManager(
    private val badgeRotate: TextView?,
    private val btnRotate: ImageButton,
    private val tvRotateEmoji: TextView,
    private val playerView: PlayerView
) {
    var currentRotation = 0
        private set

    fun rotate(degrees: Int) {
        currentRotation = (currentRotation + degrees) % 360
        if (currentRotation < 0) currentRotation += 360
        updateRotationPreview()
    }

    fun setRotation(rotation: Int, animate: Boolean = false) {
        currentRotation = rotation
        updateRotationPreview(animate)
    }

    fun updateRotationPreview(animate: Boolean = true) {
        badgeRotate?.visibility = View.GONE

        val isZero = currentRotation == 0
        btnRotate.visibility = if (isZero) View.VISIBLE else View.GONE
        tvRotateEmoji.visibility = if (isZero) View.GONE else View.VISIBLE

        if (animate) {
            btnRotate.animate()
                .rotation(currentRotation.toFloat())
                .setDuration(250)
                .start()
        } else {
            btnRotate.rotation = currentRotation.toFloat()
        }

        playerView.scaleX = 1f
        playerView.scaleY = 1f
        (playerView.parent as? View)?.requestLayout()
    }
}
