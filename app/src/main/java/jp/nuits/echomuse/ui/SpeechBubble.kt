package jp.nuits.echomuse.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

internal class SpeechBubble(color: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val tail = Path()

    override fun onBoundsChange(bounds: Rect) {
        val right = bounds.right - 14f
        val middle = bounds.top + bounds.height() * .48f
        tail.reset()
        tail.moveTo(right - 4f, middle - 12f)
        tail.lineTo(bounds.right.toFloat(), middle)
        tail.lineTo(right - 4f, middle + 12f)
        tail.close()
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRoundRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right - 14f, bounds.bottom.toFloat(), 22f, 22f, paint)
        canvas.drawPath(tail, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
