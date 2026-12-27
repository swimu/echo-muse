package jp.nuits.echomuse.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import jp.nuits.echomuse.service.TemperaturePoint
import java.text.NumberFormat
import java.time.Instant
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

internal class RoomTemperaturePlot(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val axisFormat = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
    private var samples = emptyList<TemperaturePoint>()
    private var start = Instant.EPOCH
    private var end = Instant.EPOCH

    fun show(points: List<TemperaturePoint>, from: Instant, until: Instant) {
        if (samples == points && start == from && end == until) return
        samples = points
        start = from
        end = until
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (samples.isEmpty()) return
        val horizontalSpan = (end.toEpochMilli() - start.toEpochMilli()).coerceAtLeast(1)
        val minimum = samples.minOf { it.celsius }
        val maximum = samples.maxOf { it.celsius }
        val bottomValue = floor(minimum * 2) / 2
        val step = max(0.5, ceil(maximum - bottomValue) / 2)
        val topValue = bottomValue + 2 * step
        val left = 58f
        val right = width - 5f
        val top = 8f
        val bottom = height - 8f
        fun y(celsius: Double): Float =
            top + (bottom - top) * ((topValue - celsius) / (2 * step)).toFloat()

        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.RIGHT
        paint.textSize = 13f
        paint.strokeWidth = 1f
        for (tick in 0..2) {
            val value = bottomValue + tick * step
            val lineY = y(value)
            paint.color = 0x708EBEFF
            canvas.drawLine(left, lineY, right, lineY, paint)
            paint.color = 0xFFE0EDFF.toInt()
            val label = axisFormat.format(value) + if (tick == 2) "°C" else ""
            canvas.drawText(label, left - 5f, lineY - (paint.ascent() + paint.descent()) / 2, paint)
        }

        path.rewind()
        var lastX = 0f
        var lastY = 0f
        samples.forEachIndexed { index, sample ->
            val fraction = (sample.time.toEpochMilli() - start.toEpochMilli()).toDouble() / horizontalSpan
            lastX = left + (right - left) * fraction.coerceIn(0.0, 1.0).toFloat()
            lastY = y(sample.celsius)
            if (index == 0) path.moveTo(lastX, lastY) else path.lineTo(lastX, lastY)
        }
        paint.color = 0xFF9AC7FF.toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.4f
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(lastX, lastY, 3.5f, paint)
    }
}
