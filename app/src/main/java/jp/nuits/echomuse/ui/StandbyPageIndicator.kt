package jp.nuits.echomuse.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.widget.Button

internal class StandbyPageIndicator(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    override fun setSelected(selected: Boolean) {
        super.setSelected(selected)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val halfWidth = if (isSelected) 17f else 7f
        val centerX = width / 2f
        val centerY = height / 2f
        paint.color = if (isSelected) 0xFFF0F7FF.toInt() else 0x99BCD0E7.toInt()
        canvas.drawRoundRect(centerX - halfWidth, centerY - 2.5f, centerX + halfWidth, centerY + 2.5f, 2.5f, 2.5f, paint)
    }
}
