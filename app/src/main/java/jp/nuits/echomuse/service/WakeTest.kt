package jp.nuits.echomuse.service

import jp.nuits.muse.wakeword.WakeSensitivity
import jp.nuits.muse.wakeword.WakeWordDetector

data class WakeTuning(
    val preset: WakeSensitivity = WakeSensitivity.DEFAULT,
    val thresholdPercent: Int? = null,
) {
    val threshold: Float? get() = thresholdPercent?.div(100f)

    fun reset(detector: WakeWordDetector) {
        val customThreshold = threshold
        if (customThreshold == null) detector.reset()
        else detector.resetWithThreshold(customThreshold)
    }
}

class WakeTestAttempt(val tuning: WakeTuning)

data class WakeTest(
    val tuning: WakeTuning,
    val attempt: WakeTestAttempt? = null,
    val samples: List<Float> = emptyList(),
    val peak: Float = 0f,
    val detected: Boolean = false,
    val finished: Boolean = false,
)
