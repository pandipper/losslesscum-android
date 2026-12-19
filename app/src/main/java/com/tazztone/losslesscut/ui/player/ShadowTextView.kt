package com.tazztone.losslesscut.ui.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView

/**
 * TextView that draws two soft shadow layers behind the original fill, so the subtitle stays
 * readable on bright video without turning the text into an outline.
 */
class ShadowTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatTextView(context, attrs, defStyleAttr) {

    var shadowOpacity: Float = 0.85f

    override fun onDraw(canvas: Canvas) {
        val textLayout = layout ?: return
        val paint = paint
        val oldColor = paint.color
        val alpha = (shadowOpacity.coerceIn(0f, 1f) * 255).toInt()

        canvas.save()
        canvas.translate(compoundPaddingLeft.toFloat(), extendedPaddingTop.toFloat())

        if (alpha > 0) {
            paint.style = Paint.Style.FILL
            paint.color = Color.argb((alpha * 0.65f).toInt(), 0x33, 0x33, 0x33)
            paint.setShadowLayer(
                dp(6f),
                0f,
                dp(1.5f),
                Color.argb(alpha, 0x33, 0x33, 0x33)
            )
            textLayout.draw(canvas)

            paint.color = Color.argb((alpha * 0.9f).toInt(), 0x33, 0x33, 0x33)
            paint.setShadowLayer(
                dp(2f),
                dp(1.5f),
                dp(1.5f),
                Color.argb(alpha, 0x33, 0x33, 0x33)
            )
            textLayout.draw(canvas)
        }

        paint.style = Paint.Style.FILL
        paint.clearShadowLayer()
        paint.color = currentTextColor
        textLayout.draw(canvas)

        canvas.restore()
        paint.color = oldColor
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
