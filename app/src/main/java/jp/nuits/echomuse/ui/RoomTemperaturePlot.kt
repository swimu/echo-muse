package jp.nuits.echomuse.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import jp.nuits.echomuse.service.TemperaturePoint
import java.time.Instant
import kotlin.math.max

internal class RoomTemperaturePlot(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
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
        val midpoint = (minimum + maximum) / 2
        val verticalSpan = max(1.0, maximum - minimum) * 1.25
        val left = 4f
        val right = width - 4f

        paint.color = 0x416F9AC5
        paint.strokeWidth = 1f
        paint.style = Paint.Style.STROKE
        canvas.drawLine(left, 1f, right, 1f, paint)
        canvas.drawLine(left, height / 2f, right, height / 2f, paint)
        canvas.drawLine(left, height - 1f, right, height - 1f, paint)

        path.rewind()
        var lastX = 0f
        var lastY = 0f
        samples.forEachIndexed { index, sample ->
            val fraction = (sample.time.toEpochMilli() - start.toEpochMilli()).toDouble() / horizontalSpan
            lastX = left + (right - left) * fraction.coerceIn(0.0, 1.0).toFloat()
            lastY = (height * (.5 - (sample.celsius - midpoint) / verticalSpan)).toFloat()
            if (index == 0) path.moveTo(lastX, lastY) else path.lineTo(lastX, lastY)
        }
        paint.color = 0xFF9AC7FF.toInt()
        paint.strokeWidth = 2.4f
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(lastX, lastY, 3.5f, paint)
    }
}
