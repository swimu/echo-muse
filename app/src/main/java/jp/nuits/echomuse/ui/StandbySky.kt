package jp.nuits.echomuse.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal class StandbySky(context: Context) : View(context) {
    private enum class Period(val top: Int, val bottom: Int) {
        MORNING(0xFF3A718F.toInt(), 0xFF88A7B6.toInt()),
        DAY(0xFF115391.toInt(), 0xFF4F8AB7.toInt()),
        EVENING(0xFF313658.toInt(), 0xFF966E79.toInt()),
        NIGHT(0xFF050914.toInt(), 0xFF19283E.toInt()),
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var period = Period.MORNING
    private var gradient: Shader? = null

    fun showHour(hour: Int) {
        val next = when (hour) {
            in 5..9 -> Period.MORNING
            in 10..16 -> Period.DAY
            in 17..19 -> Period.EVENING
            else -> Period.NIGHT
        }
        if (next != period) {
            period = next
            gradient = null
        }
        if (isShown) invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        gradient = null
    }

    override fun onDraw(canvas: Canvas) {
        val phase = SystemClock.uptimeMillis() % 180_000 / 180_000.0 * 2 * PI
        val dx = (cos(phase) * 24).toFloat()
        val dy = (sin(phase) * 12).toFloat()
        if (gradient == null) {
            gradient = LinearGradient(0f, 0f, 0f, height.toFloat(), period.top, period.bottom, Shader.TileMode.CLAMP)
        }
        paint.color = Color.WHITE
        paint.shader = gradient
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        canvas.save()
        canvas.scale(width / 960f, height / 480f)
        canvas.translate(dx, dy)
        if (period == Period.NIGHT) {
            for (i in 0 until 84) {
                val x = (i * 143 % 960).toFloat()
                val y = (i * 71 % 322).toFloat()
                paint.color = Color.argb(79 + i % 6 * 18, 188, 211, 245)
                canvas.drawCircle(x, y, 1f + i % 4 * .46f, paint)
                if (i % 17 == 0) {
                    paint.strokeWidth = 1f
                    canvas.drawLine(x - 4, y, x + 4, y, paint)
                    canvas.drawLine(x, y - 4, x, y + 4, paint)
                }
            }
            paint.color = 0xFF7589A4.toInt()
            canvas.drawCircle(866f, 118f, 24f, paint)
            paint.color = 0xFF0B1529.toInt()
            canvas.drawCircle(878f, 108f, 21f, paint)
        } else {
            paint.color = if (period == Period.EVENING) 0x55FFD3BE else 0x42F3F8FF
            canvas.drawCircle(842f, if (period == Period.EVENING) 367f else 108f, 55f, paint)
            paint.color = 0x22F0F5FF
            canvas.drawOval(-80f, 272f, 630f, 316f, paint)
            canvas.drawOval(386f, 114f, 1060f, 156f, paint)
            canvas.drawOval(216f, 388f, 910f, 432f, paint)
        }
        canvas.restore()
        if (period == Period.NIGHT) {
            canvas.save()
            canvas.scale(width / 960f, height / 480f)
            drawCity(canvas, dx)
            canvas.restore()
        }
    }

    private fun drawCity(canvas: Canvas, drift: Float) {
        // The lit windows are stuck to their buildings, not the drifting stars.
        canvas.translate(drift * .42f, 0f)
        for (i in 0..25) {
            val x = i * 39f - 24f
            val roof = 408f - (i * 23 % 69)
            paint.color = if (i % 3 == 0) 0xFF101C30.toInt() else 0xFF0A1322.toInt()
            canvas.drawRect(x, roof, x + 35, 480f, paint)
            canvas.drawRect(x + 7, roof - 5, x + 28, roof + 1, paint)
            for (row in 0..6) {
                val top = roof + 12 + row * 12
                for (column in 0..2) {
                    if ((i * 7 + row * 3 + column) % 7 < 3) continue
                    val left = x + 5 + column * 9
                    paint.color = if ((row + column) % 4 == 0) 0x5088B8E0 else 0x82EBC389.toInt()
                    canvas.drawRect(left, top, left + 4, top + 5, paint)
                }
            }
        }
    }
}

internal fun isStandbyNight(hour: Int): Boolean = hour >= 20 || hour < 5

internal enum class WeatherGlyph {
    SUN, CLOUD, RAIN, SNOW, MOON;

    companion object {
        fun clearAt(hour: Int): WeatherGlyph = if (isStandbyNight(hour)) MOON else SUN
    }
}

internal class WeatherIcon(context: Context, glyph: WeatherGlyph) : View(context) {
    var glyph: WeatherGlyph = glyph
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val crescent = Path().apply {
        moveTo(29f, 7f)
        cubicTo(15f, 5f, 6f, 19f, 12f, 31f)
        cubicTo(18f, 43f, 34f, 44f, 41f, 29f)
        cubicTo(28f, 34f, 19f, 17f, 29f, 7f)
        close()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.scale(width / 48f, height / 48f)
        paint.color = 0xFFE5F2FF.toInt()
        when (glyph) {
            WeatherGlyph.SUN -> {
                paint.color = 0xFFFFE3A4.toInt()
                canvas.drawCircle(24f, 24f, 10f, paint)
                paint.strokeWidth = 2.8f
                paint.strokeCap = Paint.Cap.ROUND
                repeat(8) {
                    canvas.drawLine(24f, 6f, 24f, 10f, paint)
                    canvas.rotate(45f, 24f, 24f)
                }
            }
            WeatherGlyph.CLOUD, WeatherGlyph.RAIN, WeatherGlyph.SNOW -> {
                canvas.drawRoundRect(5f, 21f, 43f, 34f, 7f, 7f, paint)
                canvas.drawCircle(23f, 19f, 10f, paint)
                canvas.drawCircle(33f, 22f, 7f, paint)
                if (glyph == WeatherGlyph.RAIN) {
                    paint.color = 0xFF9ACAFF.toInt()
                    paint.strokeWidth = 2.5f
                    paint.strokeCap = Paint.Cap.ROUND
                    for (x in listOf(14f, 24f, 34f)) canvas.drawLine(x, 38f, x - 3f, 44f, paint)
                } else if (glyph == WeatherGlyph.SNOW) {
                    for (x in listOf(14f, 24f, 34f)) canvas.drawCircle(x, 41f, 2f, paint)
                }
            }
            WeatherGlyph.MOON -> {
                canvas.drawPath(crescent, paint)
            }
        }
        canvas.restore()
    }
}
