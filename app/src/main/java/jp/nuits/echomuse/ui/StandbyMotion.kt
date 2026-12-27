package jp.nuits.echomuse.ui

import android.os.SystemClock
import android.view.View

internal class StandbyMotion(
    private val driftViews: List<View>,
) {
    private var held = false
    private var nextShift = 0L
    private var drift = 0
    private val shifts = listOf(4f to -3f, -3f to 4f, 3f to 3f, -4f to -4f)

    fun touch(down: Boolean) {
        held = down
        if (down) driftViews.forEach { it.animate().cancel() }
    }

    fun stop() {
        driftViews.forEach { it.animate().cancel() }
        held = false
        nextShift = 0L
    }

    fun tick(active: Boolean) {
        if (!active) {
            stop()
            return
        }
        if (held) return
        val now = SystemClock.uptimeMillis()
        if (nextShift == 0L) {
            nextShift = now + SHIFT_INTERVAL_MS
        } else if (now >= nextShift) {
            val (x, y) = shifts[drift]
            drift = (drift + 1) % shifts.size
            driftViews.forEach { it.animate().translationX(x).translationY(y).setDuration(2000).start() }
            nextShift = now + SHIFT_INTERVAL_MS
        }
    }

    private companion object {
        const val SHIFT_INTERVAL_MS = 180_000L
    }
}
