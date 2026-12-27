package jp.nuits.echomuse.ui

internal enum class StandbyContext { CHECKLIST, PREP_NOTE, TEMPERATURE }

internal class StandbyContextRotation {
    private var memo: StandbyContext? = null
    private var preview: String? = null
    private var graph = false
    val nextContent: StandbyContext?
        get() = memo?.let { if (graph) it else StandbyContext.TEMPERATURE }

    fun advance() {
        if (memo != null) graph = !graph
    }

    fun content(hour: Int, active: Boolean, previewMode: String?): StandbyContext {
        val current = if (hour in 5..17) StandbyContext.CHECKLIST else StandbyContext.PREP_NOTE
        if (!active || current != memo || previewMode != preview) {
            memo = current
            preview = previewMode
            graph = false
        }
        return if (graph) StandbyContext.TEMPERATURE else current
    }
}
