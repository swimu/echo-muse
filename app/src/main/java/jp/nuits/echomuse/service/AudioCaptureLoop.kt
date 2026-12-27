package jp.nuits.echomuse.service

import java.nio.ByteBuffer
import java.nio.ByteOrder
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import jp.nuits.muse.audio.AndroidMic24kCapture
import jp.nuits.muse.protocol.RealtimeVoiceCall
import jp.nuits.muse.wakeword.PreRollFrameBuffer
import jp.nuits.muse.wakeword.WakeWordBacklogException
import jp.nuits.muse.wakeword.WakeWordDetector
import java.util.concurrent.atomic.AtomicBoolean

internal class AudioCaptureLoop(
    private val scope: CoroutineScope,
    private val _state: MutableStateFlow<EchoMuseUiState>,
    private val preRollBuffer: PreRollFrameBuffer,
    private val detectorResetRequested: AtomicBoolean,
    private val isCallActive: () -> Boolean,
    private val canListen: () -> Boolean,
    private val onWake: () -> Unit,
    private val onOverflow: () -> Unit,
) {
    private var audioLoopJob: Job? = null

    fun restartAudioLoop() {
        val prev = audioLoopJob
        audioLoopJob = null
        ensureAudioLoop(waitForPrevious = prev)
    }

    fun ensureAudioLoop(waitForPrevious: Job? = null) {
        if (audioLoopJob?.isActive == true) return
        audioLoopJob = scope.launch {
            if (waitForPrevious != null) {
                try {
                    waitForPrevious.cancelAndJoin()
                } catch (_: Exception) {
                }
            }
            while (isActive) {
                if (!_state.value.hasMicPermission) {
                    _state.update { it.copy(wakeListeningActive = false) }
                    delay(2000L)
                    continue
                }
                var record: AndroidMic24kCapture? = null
                var detector: WakeWordDetector? = null
                var testDetector: WakeWordDetector? = null
                try {
                    val tuning = _state.value.wakeTuning
                    detector = WakeWordDetector(tuning.preset)
                    tuning.reset(detector)
                    record = AndroidMic24kCapture()

                    val frameShorts = ShortArray(RealtimeVoiceCall.FRAME_SAMPLES)
                    var silentSamples = 0
                    val muteSamples = RealtimeVoiceCall.SAMPLE_RATE * 600 / 1000
                    var currentAttempt: WakeTestAttempt? = null
                    var nextTestSampleMs = 0L

                    while (isActive && _state.value.hasMicPermission) {
                        val pcmBytes = record.nextFrame()
                        val nowElapsed = SystemClock.elapsedRealtime()
                        silentSamples = if (pcmBytes.all { it == 0.toByte() }) {
                            (silentSamples + pcmBytes.size / 2).coerceAtMost(muteSamples)
                        } else 0
                        val hwMuted = silentSamples >= muteSamples

                        val callActive = isCallActive()
                        if (callActive) {
                            try {
                                preRollBuffer.pushFrame(pcmBytes, nowElapsed)
                            } catch (_: WakeWordBacklogException) {
                                onOverflow()
                                continue
                            }
                        }

                        if (detectorResetRequested.compareAndSet(true, false)) {
                            tuning.reset(detector)
                        }

                        val inCooldown = nowElapsed < _state.value.postHangupGuardUntilElapsedMs
                        val curState = _state.value
                        val shouldDetect = !callActive && canListen() &&
                            !inCooldown &&
                            curState.wakeTest == null &&
                            curState.wakeWordEnabled &&
                            curState.suspendedVmId == null &&
                            curState.isPaired &&
                            curState.effectiveStage == ScreenStage.STANDBY &&
                            !hwMuted
                        val test = curState.wakeTest
                        val attempt = test?.attempt?.takeUnless { test.finished || callActive }
                        if (attempt !== currentAttempt) {
                            testDetector?.close()
                            testDetector = null
                            if (attempt != null) {
                                testDetector = WakeWordDetector(attempt.tuning.preset)
                                attempt.tuning.reset(testDetector)
                                nextTestSampleMs = nowElapsed
                            }
                            currentAttempt = attempt
                        }

                        var woke = false
                        if (shouldDetect || (attempt != null && !hwMuted)) {
                            val readTotal = pcmBytes.size / 2
                            ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
                                .asShortBuffer().get(frameShorts, 0, readTotal)
                            if (attempt == null) {
                                woke = detector.feed24k(frameShorts, readTotal)
                            } else {
                                val tester = checkNotNull(testDetector)
                                val detected = tester.feed24k(frameShorts, readTotal)
                                if (detected || nowElapsed >= nextTestSampleMs) {
                                    nextTestSampleMs = nowElapsed + 100L
                                    val score = tester.takePeakWindowMean()
                                    val peak = tester.takePeakScore()
                                    _state.update { s ->
                                        val activeTest = s.wakeTest
                                        if (activeTest?.attempt !== attempt || activeTest.finished) s
                                        else s.copy(wakeTest = activeTest.copy(
                                            samples = activeTest.samples + score,
                                            peak = maxOf(activeTest.peak, peak),
                                            detected = detected,
                                            finished = detected,
                                        ))
                                    }
                                }
                            }
                        }

                        val cur = _state.value
                        if (woke || cur.wakeListeningActive != shouldDetect || cur.hardwareMicMuted != hwMuted) {
                            val score = if (woke) detector.takePeakScore() else 0f
                            _state.update { s ->
                                s.copy(
                                    wakeListeningActive = shouldDetect,
                                    hardwareMicMuted = hwMuted,
                                    lastWakeScore = if (score > 0f) score else s.lastWakeScore,
                                )
                            }
                        }

                        if (woke && !isCallActive() && _state.value.wakeTest == null) {
                            tuning.reset(detector)
                            onWake()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("EchoMuse", "Audio capture loop restarting after error: ${e.message}")
                    _state.update { it.copy(wakeListeningActive = false) }
                    delay(1500L)
                } finally {
                    testDetector?.close()
                    try {
                        record?.close()
                    } catch (_: Exception) {
                    }
                    try {
                        detector?.close()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }
}
