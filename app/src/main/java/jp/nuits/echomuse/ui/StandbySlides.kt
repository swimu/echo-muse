package jp.nuits.echomuse.ui

import android.os.SystemClock
import android.view.View

internal class StandbySlides(
    private val pages: List<View>,
    private val indicators: List<StandbyPageIndicator>,
) {
    private var selected = 0
    private var held = false
    private var next = 0L
    private var returnHome = false
    val isHome: Boolean get() = selected == 0

    init {
        pages.forEachIndexed { index, page -> page.visibility = if (index == 0) View.VISIBLE else View.GONE }
        indicators.forEachIndexed { index, indicator ->
            indicator.setOnClickListener {
                show(index, if (index < selected) -1 else 1)
                defer()
            }
        }
        updateIndicators()
    }

    fun touch(down: Boolean) {
        held = down
        defer()
    }

    fun swipe(direction: Int) {
        advance(direction)
        defer()
    }

    private fun defer() {
        returnHome = true
        next = SystemClock.uptimeMillis() + TOUCH_PAUSE_MS
    }

    fun tick(active: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (!active) {
            show(0, 0)
            held = false
            returnHome = false
            next = 0L
        } else if (next == 0L) {
            next = now + HOME_MS
        } else if (!held && now >= next) {
            if (returnHome) show(0, 1) else advance(1)
            returnHome = false
            next = now + if (isHome) HOME_MS else DETAIL_MS
        }
    }

    private fun advance(direction: Int) = show((selected + direction + pages.size) % pages.size, direction)

    private fun show(index: Int, direction: Int) {
        if (index == selected) return
        pages[selected].apply {
            animate().cancel()
            visibility = View.GONE
        }
        selected = index
        pages[selected].apply {
            translationX = 48f * direction
            alpha = if (direction == 0) 1f else 0f
            visibility = View.VISIBLE
            if (direction != 0) animate().translationX(0f).alpha(1f).setDuration(260).start()
        }
        updateIndicators()
    }

    private fun updateIndicators() {
        indicators.forEachIndexed { index, indicator ->
            indicator.isSelected = index == selected
        }
    }

    private companion object {
        const val HOME_MS = 180_000L
        const val DETAIL_MS = 30_000L
        const val TOUCH_PAUSE_MS = 180_000L
    }
}
