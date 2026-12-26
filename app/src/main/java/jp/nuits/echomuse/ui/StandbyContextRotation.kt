package jp.nuits.echomuse.ui

internal enum class StandbyContext { CHECKLIST, PREP_NOTE, TEMPERATURE }

internal class StandbyContextRotation {
    private enum class Period(val primary: StandbyContext, val secondary: StandbyContext) {
        MORNING(StandbyContext.CHECKLIST, StandbyContext.TEMPERATURE),
        DAY(StandbyContext.TEMPERATURE, StandbyContext.PREP_NOTE),
        EVENING(StandbyContext.PREP_NOTE, StandbyContext.TEMPERATURE),
        LATE_NIGHT(StandbyContext.TEMPERATURE, StandbyContext.PREP_NOTE),
    }

    private var period: Period? = null
    private var preview: String? = null
    private var secondary = false
    private var next = 0L
    val nextContent: StandbyContext? get() = period?.let { if (secondary) it.primary else it.secondary }
    val canAdvance: Boolean get() = nextContent != null

    fun advance(uptime: Long) {
        if (!canAdvance) return
        secondary = !secondary
        next = uptime + INTERVAL_MS
    }

    fun content(hour: Int, active: Boolean, previewMode: String?, held: Boolean, uptime: Long): StandbyContext {
        val current = when (hour) {
            in 6..9 -> Period.MORNING
            in 10..17 -> Period.DAY
            in 18..22 -> Period.EVENING
            else -> Period.LATE_NIGHT
        }
        if (!active || current != period || previewMode != preview || next == 0L) {
            period = current
            preview = previewMode
            secondary = false
            next = if (active) uptime + INTERVAL_MS else 0L
        } else if (held) {
            next = uptime + INTERVAL_MS
        } else if (uptime >= next) {
            advance(uptime)
        }
        return if (secondary) current.secondary else current.primary
    }

    private companion object {
        const val INTERVAL_MS = 25_000L
    }
}
