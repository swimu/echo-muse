package jp.nuits.echomuse.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.View

internal class WakeScoreChart(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dashes = DashPathEffect(floatArrayOf(11f, 7f), 0f)
    private var samples = emptyList<Float>()
    private var threshold: Float? = null

    fun update(samples: List<Float>, threshold: Float?) {
        this.samples = samples
        this.threshold = threshold
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bottom = height - 3f
        val ceiling = maxOf(0.3f, (samples.maxOrNull() ?: 0f) * 1.1f, (threshold ?: 0f) * 1.1f)
        fun y(score: Float) = bottom - (bottom - 3f) * (score / ceiling).coerceIn(0f, 1f)

        paint.color = 0xFF53627A.toInt()
        paint.strokeWidth = 2f
        for (division in 0..3) {
            val gridY = y(ceiling * division / 3f)
            canvas.drawLine(0f, gridY, width.toFloat(), gridY, paint)
        }
        threshold?.let {
            paint.color = 0xFFFFCE83.toInt()
            paint.strokeWidth = 3f
            paint.pathEffect = dashes
            canvas.drawLine(0f, y(it), width.toFloat(), y(it), paint)
            paint.pathEffect = null
        }
        paint.color = 0xFF9AF3E3.toInt()
        paint.strokeWidth = 4f
        val step = width / 49f
        samples.firstOrNull()?.let { canvas.drawPoint(0f, y(it), paint) }
        for (index in 1 until samples.size) {
            canvas.drawLine(
                (index - 1) * step, y(samples[index - 1]),
                index * step, y(samples[index]), paint,
            )
        }
    }
}
