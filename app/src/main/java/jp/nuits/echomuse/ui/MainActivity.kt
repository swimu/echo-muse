package jp.nuits.echomuse.ui

import android.Manifest
import jp.nuits.echomuse.R
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.IOException
import jp.nuits.echomuse.service.DimMode
import jp.nuits.echomuse.service.ChatAction
import jp.nuits.echomuse.service.ChatTargets
import jp.nuits.muse.protocol.CommandFailure
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import jp.nuits.echomuse.service.CallPhase
import jp.nuits.echomuse.service.CommandPermissions
import jp.nuits.echomuse.service.EchoMuseRuntime
import jp.nuits.echomuse.service.EchoMuseService
import jp.nuits.echomuse.service.EchoMuseUiState
import jp.nuits.echomuse.service.ErrorSeverity
import jp.nuits.echomuse.service.MediaAccessService
import jp.nuits.echomuse.service.ScreenStage
import jp.nuits.muse.protocol.AvatarAssets
import jp.nuits.muse.protocol.GadgetStateStore
import jp.nuits.muse.wakeword.WakeSensitivity
import jp.nuits.echomuse.service.WakeTest
import jp.nuits.echomuse.service.WakeTestAttempt
import jp.nuits.echomuse.service.WakeTuning
import jp.nuits.echomuse.service.standbyZone
import jp.nuits.echomuse.service.standbyDate
import jp.nuits.echomuse.service.showsOsakaWeather
import jp.nuits.echomuse.service.WeatherLocation
import jp.nuits.echomuse.service.StandbyEvent
import jp.nuits.echomuse.service.StandbyClimate
import jp.nuits.echomuse.service.StandbyTemperatureHistory
import jp.nuits.echomuse.service.TemperaturePoint
import jp.nuits.echomuse.service.CurrentWeather
import jp.nuits.echomuse.service.DailyWeather
import jp.nuits.echomuse.service.HourlyWeather
import jp.nuits.echomuse.service.LocalWeather
import jp.nuits.echomuse.service.OpenMeteo
import jp.nuits.echomuse.service.ClimateMode
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Instant
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

class PerimeterFrameView(context: android.content.Context) : View(context) {
    enum class SignalMode {
        OFF,
        CONNECTING,
        LISTENING,
        THINKING,
        SPEAKING,
        WARNING,
        ERROR,
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val rect = RectF()
    private val strokeWidthPx = dp(9f)
    private var mode: SignalMode = SignalMode.OFF
    private var dimFactor: Float = 1f
    private var countdownEnd = 0L
    private val border = Path()
    private val remainingBorder = Path()
    private val measure = PathMeasure()
    private var phaseStartMs = System.currentTimeMillis()

    fun setCountdown(seconds: Int) {
        if (seconds == 0 && countdownEnd == 0L) return
        if (seconds > 0 && countdownEnd != 0L) return
        countdownEnd = if (seconds == 0) 0L else android.os.SystemClock.uptimeMillis() + seconds * 1000L
        invalidate()
    }

    fun setSignal(newMode: SignalMode, nightDim: Boolean) {
        val changed = mode != newMode || dimFactor != (if (nightDim) 0.55f else 1f)
        mode = newMode
        dimFactor = if (nightDim) 0.55f else 1f
        if (changed) {
            phaseStartMs = System.currentTimeMillis()
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (mode == SignalMode.OFF) return

        val now = System.currentTimeMillis()
        val t = (now - phaseStartMs) / 1000.0
        val half = strokeWidthPx / 2f
        rect.set(half, half, width - half, height - half)

        val baseColor = when (mode) {
            SignalMode.OFF -> return
            SignalMode.CONNECTING -> 0xFF38BDF8.toInt()
            SignalMode.LISTENING -> 0xFF00D4FF.toInt()
            SignalMode.THINKING -> 0xFFA78BFA.toInt()
            SignalMode.SPEAKING -> 0xFF34D399.toInt()
            SignalMode.WARNING -> 0xFFF59E0B.toInt()
            SignalMode.ERROR -> 0xFFEF4444.toInt()
        }

        val pulse = when (mode) {
            SignalMode.CONNECTING -> (0.45 + 0.55 * (0.5 + 0.5 * sin(t * 2 * PI / 1.4))).toFloat()
            SignalMode.SPEAKING -> (0.65 + 0.35 * (0.5 + 0.5 * sin(t * 2 * PI / 0.9))).toFloat()
            SignalMode.THINKING -> 0.55f
            else -> 0.95f
        }
        val alpha = (255 * pulse * dimFactor).toInt().coerceIn(40, 255)
        strokePaint.strokeWidth = strokeWidthPx
        strokePaint.color = (baseColor and 0x00FFFFFF) or (alpha shl 24)
        if (countdownEnd != 0L && mode == SignalMode.LISTENING) {
            val fraction = ((countdownEnd - android.os.SystemClock.uptimeMillis()) / 5000f).coerceIn(0f, 1f)
            border.rewind()
            border.addRoundRect(rect, dp(10f), dp(10f), Path.Direction.CW)
            measure.setPath(border, true)
            remainingBorder.rewind()
            measure.getSegment(0f, measure.length * fraction, remainingBorder, true)
            strokePaint.color = 0x40FFD38A
            canvas.drawPath(border, strokePaint)
            strokePaint.color = 0xFFFFD38A.toInt()
            canvas.drawPath(remainingBorder, strokePaint)
            if (fraction > 0f) postInvalidateDelayed(33L)
            return
        }
        canvas.drawRoundRect(rect, dp(10f), dp(10f), strokePaint)

        if (mode == SignalMode.THINKING) {
            val cycle = ((t % 1.2) / 1.2).toFloat()
            val pos = if (cycle < 0.5f) cycle * 2f else (1f - cycle) * 2f
            val bandW = width * 0.28f
            val left = pos * (width - bandW)
            sweepPaint.color = (0xFFC4B5FD.toInt() and 0x00FFFFFF) or ((240 * dimFactor).toInt() shl 24)
            canvas.drawRoundRect(left, 0f, left + bandW, strokeWidthPx * 1.15f, dp(4f), dp(4f), sweepPaint)
        }

        if (mode == SignalMode.CONNECTING || mode == SignalMode.THINKING || mode == SignalMode.SPEAKING) {
            postInvalidateDelayed(33L)
        }
    }

    private fun dp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
}

class StageVisualizerView(context: android.content.Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var phase: CallPhase = CallPhase.LISTENING
    private var smoothedLevel = 0.15f

    fun updateState(callPhase: CallPhase, micRms: Int) {
        phase = callPhase
        val norm = (micRms / 1800f).coerceIn(0.08f, 1.0f)
        smoothedLevel = smoothedLevel * 0.55f + norm * 0.45f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val t = System.currentTimeMillis() / 1000.0

        when (phase) {
            CallPhase.LISTENING -> {
                paint.color = Color.WHITE
                val barW = dp(9f)
                val gap = dp(9f)
                val maxH = dp(112f).coerceAtMost(height * 0.78f)
                val minH = dp(22f)
                val weights = floatArrayOf(0.55f, 0.85f, 1.0f, 0.82f, 0.52f)
                val totalW = weights.size * barW + (weights.size - 1) * gap
                var x = cx - totalW / 2f
                for (i in weights.indices) {
                    val wave = (0.85 + 0.15 * sin(t * 7.0 + i * 0.9)).toFloat()
                    val h = (minH + (maxH - minH) * smoothedLevel * weights[i] * wave).coerceIn(minH, maxH)
                    canvas.drawRoundRect(x, cy - h / 2f, x + barW, cy + h / 2f, barW / 2f, barW / 2f, paint)
                    x += barW + gap
                }
                postInvalidateDelayed(40L)
            }
            CallPhase.THINKING -> {
                val r = dp(12f)
                val gap = dp(34f)
                for (i in -1..1) {
                    val pulse = (0.35 + 0.65 * (0.5 + 0.5 * sin(t * 5.0 - i * 0.85))).toFloat()
                    val alpha = (255 * pulse).toInt().coerceIn(60, 255)
                    paint.color = (0xFFA78BFA.toInt() and 0x00FFFFFF) or (alpha shl 24)
                    val radius = r * (0.8f + 0.3f * pulse)
                    canvas.drawCircle(cx + i * gap, cy, radius, paint)
                }
                postInvalidateDelayed(40L)
            }
            else -> {
                val r = dp(24f)
                val pulse = (0.45 + 0.55 * (0.5 + 0.5 * sin(t * 4.0))).toFloat()
                paint.color = (0xFF38BDF8.toInt() and 0x00FFFFFF) or ((220 * pulse).toInt() shl 24)
                canvas.drawCircle(cx, cy, r * (0.85f + 0.2f * pulse), paint)
                postInvalidateDelayed(40L)
            }
        }
    }

    private fun dp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
}

class MainActivity : Activity() {
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var clockJob: Job? = null

    private lateinit var rootFrame: FrameLayout
    private var commandBanner: TextView? = null
    private lateinit var perimeterView: PerimeterFrameView
    private lateinit var dimScrimView: View

    private lateinit var standbyContainer: FrameLayout
    private lateinit var suspendedPanel: FrameLayout
    private lateinit var callContainer: FrameLayout
    private lateinit var setupContainer: FrameLayout
    private lateinit var settingsOverlay: FrameLayout

    private lateinit var micState: TextView
    private lateinit var standbySky: StandbySky
    private lateinit var standbyNightTint: View
    private lateinit var slides: StandbySlides
    private lateinit var todayAgenda: LinearLayout
    private lateinit var tomorrowAgenda: LinearLayout
    private lateinit var todayAgendaHeading: TextView
    private lateinit var tomorrowAgendaHeading: TextView
    private lateinit var weeklyWeather: FrameLayout
    private lateinit var noWeeklyWeather: TextView
    private var standbyTouchStart: Pair<Float, Float>? = null
    private var standbySwipe = false
    private lateinit var hourlyWeather: FrameLayout
    private lateinit var hourlyHeading: TextView
    private lateinit var weeklyHeading: TextView
    private lateinit var refreshWeatherButton: TextView
    private var liveWeather: LocalWeather? = null
    private var weatherFetchFailed = false
    private var weatherRefreshing = false
    private var nextWeatherRefresh = 0L
    private var osakaWeather: LocalWeather? = null
    private var nextOsakaWeatherRefresh = 0L
    private var sampleWeatherHour: LocalDateTime? = null
    private var sampleWeather: LocalWeather? = null
    private lateinit var noHourlyWeather: TextView
    private lateinit var homeWeatherIcon: WeatherIcon
    private lateinit var homeForecast: FrameLayout
    private lateinit var osakaSummary: FrameLayout
    private lateinit var osakaIcon: WeatherIcon
    private lateinit var osakaTemperature: TextView
    private lateinit var osakaDetail: TextView
    private lateinit var homeTemperature: TextView
    private lateinit var walk: StandbyMotion
    private lateinit var clockTextView: TextView
    private lateinit var dateTextView: TextView
    private lateinit var pinnedNoticeView: TextView
    private lateinit var homeWeather: TextView
    private lateinit var agendaHeading: TextView
    private lateinit var nextAgenda: TextView
    private lateinit var secondAgenda: TextView
    private lateinit var nextAgendaColor: View
    private lateinit var secondAgendaColor: View
    private lateinit var climateLabel: TextView
    private lateinit var contextHeading: TextView
    private lateinit var contextSwitch: TextView
    private lateinit var contextContent: FrameLayout
    private val contextRotation = StandbyContextRotation()
    private var displayedContext: StandbyContext? = null
    private lateinit var contextMemo: TextView
    private lateinit var contextMemoScroll: ScrollView
    private lateinit var temperaturePlot: RoomTemperaturePlot
    private lateinit var temperatureStats: TextView
    private lateinit var temperatureStart: TextView
    private lateinit var temperatureEnd: TextView
    private var previewTemperaturePoints: List<TemperaturePoint> = emptyList()
    private lateinit var standbyNightBtn: TextView
    private lateinit var standbyPrimaryCard: FrameLayout
    private lateinit var standbyAvatarImage: ImageView
    private lateinit var standbyAvatarVideo: TextureView
    private lateinit var standbyPrimaryTitle: TextView

    private lateinit var callHeaderText: TextView
    private lateinit var callLiveVideoView: TextureView
    private lateinit var callLiveVideoCover: View
    private lateinit var callAvatarImage: ImageView
    private lateinit var stageVisualizer: StageVisualizerView
    private lateinit var captionScrollView: ScrollView
    private lateinit var captionTextView: TextView
    private lateinit var jumpLatestBtn: TextView
    private lateinit var bargeInBtn: TextView
    private lateinit var callName: TextView
    private lateinit var callMode: TextView

    private var loadedStillKey: String? = null
    private var loadedStillBitmap: Bitmap? = null
    private lateinit var callAvatarVideo: TextureView
    private var clipPlayer: MediaPlayer? = null
    private var clipTarget: TextureView? = null
    private var playingClip: File? = null
    private var playingAssets: AvatarAssets? = null
    private var resumed = false
    private var callLiveSurface: Surface? = null
    private var lastLiveVideoW: Int = 0
    private var lastLiveVideoH: Int = 0

    private lateinit var setupStepHeader: TextView
    private lateinit var setupCloseBtn: TextView
    private lateinit var setupTitle: TextView
    private lateinit var setupStatus: TextView
    private lateinit var setupPrimaryBtn: TextView
    private lateinit var setupSecondaryBtn: TextView
    private lateinit var setupHelpTitle: TextView
    private lateinit var setupHelp: TextView

    private lateinit var tokenStatus: TextView
    private lateinit var pairStatus: TextView
    private lateinit var wakeSwitch: android.widget.Switch
    private lateinit var chatButton: TextView
    private lateinit var chatLabel: TextView
    private var chatDialog: AlertDialog? = null
    private lateinit var modeButtons: List<TextView>
    private lateinit var sensitivityButton: TextView
    private var wakeTestPage: FrameLayout? = null
    private var wakeTestTimeout: Job? = null

    private var userScrolledUp = false
    private var lastAutoScrollResetJob: Job? = null
    private var lastRenderedTranscript = ""

    companion object {
        private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
        private const val REQ_PERMISSIONS = 2001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ensureScreenUnlockedAndAwake()

        EchoMuseRuntime.initialize(this)
        EchoMuseService.start(this)

        buildLayout()
        applyImmersiveFullscreen()
        window.decorView.post { applyImmersiveFullscreen() }
        requestRuntimePermissionsIfNeeded()

        uiScope.launch {
            val dimChanges = EchoMuseRuntime.nightDisplay.state
                .map { it.settings to it.nightActive }.distinctUntilChanged()
            EchoMuseRuntime.state.combine(dimChanges) { st, _ -> st }.collect { st ->
                renderState(st)
            }
        }
        clockJob = uiScope.launch {
            while (isActive) {
                refreshWeatherIfDue()
                refreshOsakaWeatherIfDue()
                updateClockText()
                val active = standbyContainer.isShown && hasWindowFocus() && settingsOverlay.visibility != View.VISIBLE
                slides.tick(active)
                walk.tick(active)
                delay(1000L)
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        ensureScreenUnlockedAndAwake()
        applyImmersiveFullscreen()
    }

    private fun ensureScreenUnlockedAndAwake() {
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        renderState(EchoMuseRuntime.state.value)
        applyImmersiveFullscreen()
        EchoMuseRuntime.refreshPermissions()
        val permissions = EchoMuseRuntime.commandPermissions
        permissions.openSettings = ::openCommandSettings
        val command = permissions.takeOnReturn() ?: return
        uiScope.launch {
            val message = withContext(Dispatchers.IO) {
                command.retry(SystemClock.elapsedRealtime(), this@MainActivity) { name, params, owner ->
                    EchoMuseRuntime.executeDeviceCommand(name, params, owner)
                }
            }
            showCommandResult(message)
        }
    }

    private fun openCommandSettings(command: CommandPermissions.Pending): Boolean {
        val intent = if (command.brightness) {
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
        } else {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(this, MediaAccessService::class.java).flattenToString(),
            )
        }
        return try {
            startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun showCommandResult(message: String) {
        commandBanner?.let { rootFrame.removeView(it) }
        val banner = label(message, 23, true).apply {
            setTextColor(ink)
            background = roundedBg(mint, 25f)
            setPadding(24, 12, 24, 12)
            maxWidth = 864
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        commandBanner = banner
        val layout = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        layout.bottomMargin = 32
        rootFrame.addView(banner, layout)
        banner.postDelayed({
            if (commandBanner === banner) {
                rootFrame.removeView(banner)
                commandBanner = null
            }
        }, 5_000L)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyImmersiveFullscreen()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveFullscreen()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (wakeTestPage != null) {
            closeWakeTest()
            return
        }
        if (::settingsOverlay.isInitialized && settingsOverlay.visibility == View.VISIBLE) {
            settingsOverlay.visibility = View.GONE
            return
        }
        val st = EchoMuseRuntime.state.value
        when (st.effectiveStage) {
            ScreenStage.CALL -> {
                EchoMuseRuntime.hangupCall("back_button")
                return
            }
            ScreenStage.SETUP -> {
                if (st.setupOverrideStep != null && st.hasSdkToken && st.isPaired) {
                    EchoMuseRuntime.openSetupStep(null)
                    return
                }
            }
            ScreenStage.STANDBY -> {
                // Ignore Back on STANDBY so the resident display never leaves the screen.
                return
            }
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onPause() {
        closeWakeTest()
        EchoMuseRuntime.commandPermissions.openSettings = null
        resumed = false
        super.onPause()
        walk.stop()
        releaseClip()
    }

    override fun onDestroy() {
        releaseClip()
        EchoMuseRuntime.attachVideoSurface(null)
        callLiveSurface?.release()
        callLiveSurface = null
        clockJob?.cancel()
        chatDialog?.dismiss()
        uiScope.cancel()
        super.onDestroy()
    }

    private fun applyImmersiveFullscreen() {
        window.insetsController?.let { ctrl ->
            ctrl.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            ctrl.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun requestRuntimePermissionsIfNeeded() {
        val required = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_ADVERTISE)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }
        val needed = required.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

        if (needed.isNotEmpty()) {
            requestPermissions(needed.toTypedArray(), REQ_PERMISSIONS)
        } else {
            EchoMuseRuntime.refreshPermissions()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        EchoMuseRuntime.refreshPermissions()
    }

    private fun buildLayout() {
        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(0xFF11172E.toInt())
        }

        standbyContainer = buildStandbyLayout()
        callContainer = buildCallLayout()
        setupContainer = buildSetupLayout()
        suspendedPanel = buildSuspendedLayout()
        settingsOverlay = buildSettingsOverlay()

        perimeterView = PerimeterFrameView(this)
        dimScrimView = View(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            isClickable = false
        }

        rootFrame.addView(standbyContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(callContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(setupContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(suspendedPanel, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(settingsOverlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(perimeterView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        rootFrame.addView(dimScrimView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        setContentView(rootFrame)
        updateClockText()
    }

    private val briefingBlue = 0xFFC7E1FF.toInt()
    private val skyPanelTint = 0x1FFFFFFF
    private val skyInsetTint = 0x08FFFFFF
    private val mint = 0xFF9AF4E3.toInt()
    private val ink = 0xFF072E36.toInt()

    private fun label(value: String, size: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size.toFloat())
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        includeFontPadding = false
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun skyLabel(value: String, size: Int, bold: Boolean = false) = label(value, size, bold).apply {
        setShadowLayer(2.5f, 0f, 1.4f, 0xC7101C2F.toInt())
    }

    private fun briefingLabel(size: Int, bold: Boolean = false) = skyLabel("", size, bold).apply {
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun TextView.icon(id: Int, size: Int, color: Int = Color.WHITE) {
        val image = getDrawable(id)!!.mutate()
        image.setTint(color)
        image.setBounds(0, 0, size, size)
        compoundDrawablePadding = 10
        setCompoundDrawables(image, null, null, null)
    }

    // Pixel coordinates match the fixed 960x480 Echo Show panel.
    private fun FrameLayout.place(view: View, x: Int, y: Int, w: Int, h: Int) {
        addView(view, FrameLayout.LayoutParams(w, h).apply { leftMargin = x; topMargin = y })
    }

    private fun roundButton(id: Int, description: String, action: () -> Unit) = label("", 1).apply {
        background = roundedBg(0x12FFFFFF, 27f, 0x2BFFFFFF, 1)
        icon(id, 26)
        setPadding(14, 0, 14, 0)
        contentDescription = description
        setOnClickListener { action() }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                standbySwipe = false
                if (standbyContainer.isShown && settingsOverlay.visibility != View.VISIBLE) {
                    standbyTouchStart = event.x to event.y
                    walk.touch(true)
                    slides.touch(true)
                }
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                standbyTouchStart?.let { (startX, startY) ->
                    val dx = event.x - startX
                    val dy = event.y - startY
                    if (!standbySwipe && kotlin.math.abs(dx) >= 64f && kotlin.math.abs(dx) > 1.5f * kotlin.math.abs(dy)) {
                        val cancel = MotionEvent.obtain(event)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                        standbySwipe = true
                        slides.swipe(if (dx < 0) 1 else -1)
                    }
                }
            }
        }
        val handled = standbySwipe || super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (standbyTouchStart != null) {
                walk.touch(false)
                slides.touch(false)
            }
            standbyTouchStart = null
            standbySwipe = false
        }
        return handled
    }

    private fun buildSuspendedLayout() = FrameLayout(this).apply {
        visibility = View.GONE
        addView(ImageView(context).apply {
            setImageResource(R.drawable.lake)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }, MATCH_PARENT, MATCH_PARENT)
        addView(View(context).apply { setBackgroundColor(0xB509152D.toInt()) }, MATCH_PARENT, MATCH_PARENT)
        place(label(getString(R.string.app_name), 24, true).apply {
            icon(R.drawable.ic_wave, 34, mint)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            maxLines = 1
        }, 36, 24, 240, 54)
        place(roundButton(R.drawable.ic_gear, getString(R.string.cd_settings)) {
            renderSettings(EchoMuseRuntime.state.value)
            settingsOverlay.visibility = View.VISIBLE
        }, 866, 24, 54, 54)
        place(label(getString(R.string.suspended_title), 46, true), 0, 91, 960, 66)
        place(label(getString(R.string.suspended_subtitle), 30), 0, 170, 960, 54)
        place(label("muse.ai", 88, true).apply { setTextColor(mint) }, 0, 230, 960, 114)
        place(label(getString(R.string.suspended_footer), 24), 0, 383, 960, 48)
    }

    private fun buildStandbyLayout() = FrameLayout(this).apply {
        standbySky = StandbySky(context)
        addView(standbySky, MATCH_PARENT, MATCH_PARENT)
        val homePage = FrameLayout(context)
        addView(homePage, MATCH_PARENT, MATCH_PARENT)
        val panel = FrameLayout(context).apply { clipChildren = false }
        homePage.addView(panel, MATCH_PARENT, MATCH_PARENT)
        val header = FrameLayout(context)
        clockTextView = briefingLabel(47, true).apply { letterSpacing = -0.045f }
        dateTextView = briefingLabel(25)
        header.place(clockTextView, 16, 0, 145, 56)
        header.place(dateTextView, 169, 0, 340, 56)
        val brand = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            chatLabel = skyLabel(getString(R.string.app_name), 24, true).apply {
                icon(R.drawable.ic_wave, 34, briefingBlue)
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            addView(chatLabel, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            micState = skyLabel("", 17, true).apply { setPadding(12, 0, 0, 0) }
            addView(micState)
        }
        header.place(brand, 535, 1, 222, 54)
        standbyNightBtn = roundButton(R.drawable.ic_dim_auto, getString(R.string.cd_auto_dim)) { cycleDimMode() }
        header.place(standbyNightBtn, 768, 1, 54, 54)
        val gear = roundButton(R.drawable.ic_gear, getString(R.string.cd_settings)) {
            walk.stop()
            renderSettings(EchoMuseRuntime.state.value)
            settingsOverlay.visibility = View.VISIBLE
        }
        header.place(gear, 828, 1, 54, 54)
        val weatherCard = briefingPanel().apply {
            val heading = briefingLabel(25, true).apply { text = getString(R.string.briefing_weather_heading) }
            place(heading, 21, 16, 398, 38)
            val divider = View(context).apply { setBackgroundColor(0x408EBEFF) }
            place(divider, 21, 180, 398, 1)
            homeWeatherIcon = WeatherIcon(context, WeatherGlyph.SUN)
            place(homeWeatherIcon, 21, 52, 35, 35)
            homeTemperature = briefingLabel(25, true)
            place(homeTemperature, 21, 86, 119, 35)
            homeWeather = briefingLabel(17).apply { maxLines = 3 }
            place(homeWeather, 21, 122, 119, 54)
            homeForecast = FrameLayout(context).apply {
                background = roundedBg(skyInsetTint, 14f)
            }
            place(homeForecast, 145, 48, 280, 128)
            osakaSummary = FrameLayout(context).apply {
                background = roundedBg(skyInsetTint, 14f)
                visibility = View.GONE
                osakaIcon = WeatherIcon(context, WeatherGlyph.CLOUD)
                osakaTemperature = briefingLabel(32, true)
                osakaDetail = briefingLabel(17).apply { maxLines = 2 }
                place(osakaIcon, 14, 10, 48, 48)
                place(osakaTemperature, 72, 10, 194, 48)
                place(osakaDetail, 15, 61, 250, 58)
            }
            place(osakaSummary, 145, 48, 280, 128)
            climateLabel = briefingLabel(19, true).apply { setTextColor(briefingBlue) }
            place(climateLabel, 21, 184, 398, 32)
            place(standbyContextPanel(), 14, 220, 412, 126)
        }
        panel.place(weatherCard, 35, 74, 440, 358)

        val portrait = briefingPanel()
        panel.place(portrait, 500, 74, 432, 358)
        agendaHeading = briefingLabel(22, true).apply { setTextColor(briefingBlue) }
        portrait.place(agendaHeading, 20, 12, 392, 32)
        nextAgenda = briefingLabel(30, true).apply { maxLines = 2 }
        nextAgendaColor = View(context)
        portrait.place(nextAgendaColor, 20, 72, 5, 65)
        portrait.place(nextAgenda, 36, 59, 376, 91)
        secondAgenda = briefingLabel(21)
        secondAgendaColor = View(context)
        portrait.place(secondAgendaColor, 20, 165, 5, 25)
        portrait.place(secondAgenda, 36, 157, 376, 41)

        val ring = View(context).apply { background = roundedBg(0x184D97FF, 59f, 0x509AC7FF, 1) }
        portrait.place(ring, 297, 226, 118, 118)
        standbyPrimaryCard = FrameLayout(context).apply {
            background = roundedBg(Color.WHITE, 55f)
            outlineProvider = roundedOutline(55f)
            clipToOutline = true
            contentDescription = getString(R.string.cd_talk_with_muse)
        }
        portrait.place(standbyPrimaryCard, 301, 230, 110, 110)
        standbyAvatarImage = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        standbyPrimaryCard.addView(standbyAvatarImage, MATCH_PARENT, MATCH_PARENT)
        standbyAvatarVideo = avatarVideo()
        standbyPrimaryCard.addView(standbyAvatarVideo, MATCH_PARENT, MATCH_PARENT)
        standbyPrimaryTitle = label("", 17, true).apply {
            setTextColor(ink)
            setPadding(11, 0, 11, 0)
            maxLines = 5
            ellipsize = TextUtils.TruncateAt.END
        }
        standbyPrimaryCard.addView(standbyPrimaryTitle, MATCH_PARENT, MATCH_PARENT)
        pinnedNoticeView = briefingLabel(17)
        portrait.place(noteScroll(pinnedNoticeView).apply {
            background = SpeechBubble(0xFF263C59.toInt())
            setPadding(12, 5, 20, 5)
        }, 18, 226, 279, 118)
        val weatherPage = standbyWeatherPage()
        val agendaPage = standbyAgendaPage()
        addView(weatherPage, MATCH_PARENT, MATCH_PARENT)
        addView(agendaPage, MATCH_PARENT, MATCH_PARENT)
        place(header, 35, 8, 890, 56)
        val navigation = LinearLayout(context).apply {
            gravity = Gravity.CENTER
        }
        place(navigation, 414, 442, 132, 32)
        val indicators = listOf(R.string.briefing_home_page, R.string.briefing_weather_page, R.string.briefing_agenda_slide)
            .map { title ->
                StandbyPageIndicator(context).apply {
                    contentDescription = getString(title)
                    navigation.addView(this, LinearLayout.LayoutParams(40, MATCH_PARENT))
                }
            }
        slides = StandbySlides(listOf(homePage, weatherPage, agendaPage), indicators)

        standbyNightTint = View(context).apply {
            setBackgroundColor(0x30000000)
            visibility = View.GONE
        }
        addView(standbyNightTint, MATCH_PARENT, MATCH_PARENT)
        val detailPanels = listOf(weatherPage, agendaPage).flatMap { page ->
            List(page.childCount) { page.getChildAt(it) }
        }
        walk = StandbyMotion(listOf(panel, header, navigation) + detailPanels)
    }

    private fun standbyWeatherPage() = FrameLayout(this).apply {
        val hourly = briefingPanel()
        val weekly = briefingPanel()
        place(hourly, 35, 74, 890, 163)
        place(weekly, 35, 247, 890, 185)
        hourlyHeading = briefingLabel(25, true)
        hourly.place(hourlyHeading, 18, 6, 554, 36)
        val attribution = skyLabel("Open-Meteo", 14)
        hourly.place(attribution, 583, 6, 100, 36)
        refreshWeatherButton = skyLabel(getString(R.string.briefing_weather_refresh), 18, true).apply {
            background = roundedBg(skyPanelTint, 14f)
            visibility = View.INVISIBLE
            setOnClickListener { refreshWeatherIfDue(force = true) }
        }
        hourly.place(refreshWeatherButton, 704, 6, 168, 36)
        weeklyHeading = briefingLabel(25, true)
        weekly.place(weeklyHeading, 18, 6, 854, 36)
        hourlyWeather = FrameLayout(context)
        weeklyWeather = FrameLayout(context)
        hourly.place(hourlyWeather, 20, 44, 850, 112)
        weekly.place(weeklyWeather, 18, 47, 854, 122)
        noHourlyWeather = briefingLabel(22)
        noWeeklyWeather = briefingLabel(22)
        hourly.place(noHourlyWeather, 20, 44, 850, 112)
        weekly.place(noWeeklyWeather, 20, 47, 850, 122)
    }

    private fun standbyAgendaPage() = FrameLayout(this).apply {
        val today = briefingPanel()
        val tomorrow = briefingPanel()
        place(today, 35, 74, 439, 358)
        place(tomorrow, 486, 74, 439, 358)
        todayAgendaHeading = briefingLabel(25, true)
        tomorrowAgendaHeading = briefingLabel(25, true)
        today.place(todayAgendaHeading, 18, 12, 403, 42)
        tomorrow.place(tomorrowAgendaHeading, 18, 12, 403, 42)
        todayAgenda = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        tomorrowAgenda = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        today.place(agendaScroll(todayAgenda), 18, 64, 403, 281)
        tomorrow.place(agendaScroll(tomorrowAgenda), 18, 64, 403, 281)
    }

    private fun agendaScroll(rows: LinearLayout) = ScrollView(this).apply {
        addView(rows, MATCH_PARENT, WRAP_CONTENT)
    }

    private fun briefingPanel() = FrameLayout(this).apply {
        background = roundedBg(skyPanelTint, 21f)
    }

    private fun standbyContextPanel() = object : FrameLayout(this) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var tap = false
        private var downX = 0f
        private var downY = 0f

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    isClickable = contextRotation.nextContent != null
                    tap = isClickable
                    downX = event.x
                    downY = event.y
                }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    if (kotlin.math.abs(event.x - downX) > slop || kotlin.math.abs(event.y - downY) > slop) tap = false
                    if (event.actionMasked == MotionEvent.ACTION_UP && tap) {
                        tap = false
                        val cancel = MotionEvent.obtain(event)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                        advanceStandbyContext()
                        return true
                    }
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> tap = false
            }
            return super.dispatchTouchEvent(event)
        }
    }.apply {
        background = roundedBg(skyInsetTint, 13f)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        contextContent = FrameLayout(context).apply {
            contextHeading = briefingLabel(19, true)
            place(contextHeading, 12, 4, 248, 23)
            contextSwitch = skyLabel("", 16, true).apply {
                setTextColor(briefingBlue)
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                maxLines = 1
                setOnClickListener { advanceStandbyContext() }
            }
            place(contextSwitch, 268, 1, 132, 31)
            contextMemo = briefingLabel(19)
            contextMemoScroll = noteScroll(contextMemo).apply { isFillViewport = true }
            place(contextMemoScroll, 12, 32, 388, 84)
            temperatureStats = briefingLabel(16)
            place(temperatureStats, 12, 30, 388, 21)
            temperaturePlot = RoomTemperaturePlot(context)
            place(temperaturePlot, 12, 53, 388, 50)
            temperatureStart = briefingLabel(13)
            temperatureEnd = skyLabel("", 13).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
            place(temperatureStart, 70, 104, 85, 17)
            place(temperatureEnd, 312, 104, 85, 17)
        }
        addView(contextContent, MATCH_PARENT, MATCH_PARENT)
    }

    private fun advanceStandbyContext() {
        contextRotation.advance()
        updateClockText()
    }

    private fun noteScroll(note: TextView) = ScrollView(this).apply {
        note.maxLines = Int.MAX_VALUE
        note.ellipsize = null
        note.gravity = Gravity.TOP or Gravity.START
        addView(note, MATCH_PARENT, WRAP_CONTENT)
    }

    private fun buildCallLayout() = FrameLayout(this).apply {
        visibility = View.GONE
        setBackgroundColor(0xFF11172E.toInt())
        callName = label("", 24, true).apply {
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            icon(R.drawable.ic_wave, 34, mint)
        }
        place(callName, 484, 28, 236, 54)
        callMode = label("", 18).apply {
            setTextColor(0xFFB4C1DF.toInt())
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxLines = 1
        }
        place(callMode, 724, 28, 196, 54)
        val orb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = 396f
            setGradientCenter(.65f, .28f)
            colors = intArrayOf(0xFFD3FFF7.toInt(), 0xFF47C9D6.toInt(), 0xFF6158C7.toInt(), 0xFFFFABAF.toInt())
        }
        val callBodyFrame = FrameLayout(context).apply {
            outlineProvider = roundedOutline(210f)
            clipToOutline = true
        }
        place(callBodyFrame, 30, 30, 420, 420)
        callLiveVideoView = TextureView(context).apply {
            visibility = View.GONE
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                    callLiveSurface?.release()
                    val surf = Surface(st)
                    callLiveSurface = surf
                    EchoMuseRuntime.attachVideoSurface(surf)
                    if (lastLiveVideoW > 0 && lastLiveVideoH > 0) {
                        applyAspectFitMatrix(callLiveVideoView, lastLiveVideoW, lastLiveVideoH)
                    }
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                    if (lastLiveVideoW > 0 && lastLiveVideoH > 0) {
                        applyAspectFitMatrix(callLiveVideoView, lastLiveVideoW, lastLiveVideoH)
                    }
                }

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    EchoMuseRuntime.attachVideoSurface(null)
                    callLiveSurface?.release()
                    callLiveSurface = null
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
        }
        val videoBackdrop = View(context).apply { setBackgroundColor(Color.WHITE) }
        callBodyFrame.addView(videoBackdrop, MATCH_PARENT, MATCH_PARENT)
        callBodyFrame.place(callLiveVideoView, 35, 35, 350, 350)
        callLiveVideoCover = View(context).apply { setBackgroundColor(Color.WHITE) }
        callBodyFrame.addView(callLiveVideoCover, MATCH_PARENT, MATCH_PARENT)
        callAvatarImage = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.WHITE)
        }
        callBodyFrame.place(callAvatarImage, 19, 38, 382, 382)
        callAvatarVideo = avatarVideo()
        callBodyFrame.place(callAvatarVideo, 19, 38, 382, 382)
        stageVisualizer = StageVisualizerView(context).apply { background = orb }
        callBodyFrame.addView(stageVisualizer, MATCH_PARENT, MATCH_PARENT)
        callHeaderText = label("", 23, true).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(mint)
        }
        place(callHeaderText, 484, 88, 436, 58)
        captionScrollView = ScrollView(context).apply {
            setPadding(0, 6, 0, 6)
            isVerticalScrollBarEnabled = true
            setOnTouchListener { _, ev ->
                if (ev.action == MotionEvent.ACTION_MOVE || ev.action == MotionEvent.ACTION_DOWN) {
                    userScrolledUp = true
                    jumpLatestBtn.visibility = View.VISIBLE
                    scheduleAutoScrollResume()
                }
                false
            }
            captionTextView = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                setLineSpacing(dp(6).toFloat(), 1.15f)
                setTextColor(0xFFFFFFFF.toInt())
            }
            addView(captionTextView, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        place(captionScrollView, 484, 146, 436, 220)
        jumpLatestBtn = TextView(context).apply {
            text = getString(R.string.call_jump_latest)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF0B0E14.toInt())
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = roundedBg(0xFF38BDF8.toInt(), dp(20).toFloat())
            visibility = View.GONE
            setOnClickListener {
                userScrolledUp = false
                visibility = View.GONE
                captionScrollView.post { captionScrollView.fullScroll(View.FOCUS_DOWN) }
            }
        }
        place(jumpLatestBtn, 739, 308, 176, 54)
        bargeInBtn = label(getString(R.string.call_barge_in), 22, true).apply {
            setTextColor(ink)
            background = roundedBg(mint, 32f)
            setOnClickListener {
                if (EchoMuseRuntime.state.value.callPhase == CallPhase.SPEAKING) EchoMuseRuntime.bargeInCall()
            }
        }
        place(bargeInBtn, 484, 382, 190, 64)
        val hangup = label(getString(R.string.call_hangup), 23, true).apply {
            background = roundedBg(0xFFFA686D.toInt(), 32f)
            setTextColor(0xFF240D14.toInt())
            icon(R.drawable.ic_phone, 26, 0xFF240D14.toInt())
            setPadding(30, 0, 30, 0)
            setOnClickListener { EchoMuseRuntime.hangupCall() }
        }
        place(hangup, 766, 382, 154, 64)
    }

    private fun buildSetupLayout() = FrameLayout(this).apply {
        visibility = View.GONE
        setupStepHeader = label("", 30, true).apply { gravity = Gravity.CENTER_VERTICAL }
        place(setupStepHeader, 40, 28, 750, 54)
        setupCloseBtn = roundButton(R.drawable.ic_close, getString(R.string.cd_back_to_standby)) { EchoMuseRuntime.openSetupStep(null) }
        place(setupCloseBtn, 866, 28, 54, 54)
        setupTitle = label("", 26, true)
        place(setupTitle, 40, 94, 880, 44)
        setupStatus = label("", 20).apply { setTextColor(mint) }
        place(setupStatus, 40, 140, 880, 74)
        setupHelpTitle = label("", 20, true)
        place(setupHelpTitle, 40, 218, 880, 36)
        setupHelp = label("", 19).apply {
            setTextColor(0xFFD4DAEF.toInt())
            setLineSpacing(6f, 1f)
        }
        place(setupHelp, 40, 256, 880, 108)
        val actions = LinearLayout(context).apply { gravity = Gravity.CENTER }
        setupSecondaryBtn = label("", 20, true).apply {
            background = roundedBg(0x12FFFFFF, 30f, 0x2BFFFFFF, 1)
            setPadding(26, 0, 26, 0)
        }
        actions.addView(setupSecondaryBtn, LinearLayout.LayoutParams(WRAP_CONTENT, 60).apply { marginEnd = 16 })
        setupPrimaryBtn = label("", 20, true).apply {
            setTextColor(ink)
            setPadding(30, 0, 30, 0)
        }
        actions.addView(setupPrimaryBtn, WRAP_CONTENT, 60)
        place(actions, 40, 380, 880, 60)
    }

    private fun buildSettingsOverlay() = FrameLayout(this).apply {
        val overlay = this
        setBackgroundColor(0xFF11172E.toInt())
        visibility = View.GONE
        isClickable = true
        place(label(getString(R.string.settings_title), 30, true).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }, 40, 28, 400, 54)
        place(roundButton(R.drawable.ic_close, getString(R.string.cd_close)) { overlay.visibility = View.GONE }, 866, 28, 54, 54)
        fun row(title: String, y: Int): LinearLayout {
            val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            line.addView(label(title, 22).apply { gravity = Gravity.CENTER_VERTICAL }, LinearLayout.LayoutParams(0, 62, 1f))
            place(line, 40, y, 880, 64)
            if (y > 82) place(View(context).apply { setBackgroundColor(0x21FFFFFF) }, 40, y, 880, 1)
            return line
        }
        fun LinearLayout.option(name: String, action: () -> Unit): TextView {
            val button = label(name, 19, true).apply {
                setPadding(24, 0, 24, 0)
                background = roundedBg(0x12FFFFFF, 24f, 0x2BFFFFFF, 1)
                setOnClickListener { action() }
            }
            addView(button, LinearLayout.LayoutParams(WRAP_CONTENT, 48).apply { marginStart = 14 })
            return button
        }
        chatButton = row(getString(R.string.settings_row_chat), 82).option("") { showChatPicker() }.apply {
            maxWidth = 590
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val modes = row(getString(R.string.settings_row_call_mode), 146)
        modeButtons = listOf(getString(R.string.settings_mode_voice), getString(R.string.settings_mode_video)).mapIndexed { index, name ->
            modes.option(name) {
                if (EchoMuseRuntime.state.value.videoCallEnabled != (index == 1)) EchoMuseRuntime.toggleVideoCallMode()
            }
        }
        wakeSwitch = android.widget.Switch(context).apply {
            contentDescription = getString(R.string.cd_wake_listening)
            thumbTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(mint, Color.LTGRAY))
            switchMinWidth = 70
            setOnClickListener { EchoMuseRuntime.setWakeWordEnabled(isChecked) }
        }
        row(getString(R.string.settings_row_wake), 210).addView(wakeSwitch, 80, 60)
        val sensitivity = row(getString(R.string.settings_row_sensitivity), 274).apply {
            setOnClickListener { openWakeTest() }
        }
        sensitivityButton = sensitivity.option("") { openWakeTest() }
        val pairing = row(getString(R.string.settings_row_pairing), 338)
        pairStatus = label("", 17).apply { setTextColor(0xFFB4C1DF.toInt()) }
        pairing.addView(pairStatus)
        pairing.option(getString(R.string.settings_action_repair)) {
            overlay.visibility = View.GONE
            EchoMuseRuntime.openSetupStep(2)
        }
        val token = row(getString(R.string.settings_row_token), 402)
        tokenStatus = label("", 17).apply { setTextColor(0xFFB4C1DF.toInt()) }
        token.addView(tokenStatus)
        token.option(getString(R.string.settings_action_change)) {
            overlay.visibility = View.GONE
            showTokenInputDialog()
        }
    }

    private fun wakePresetLabel(preset: WakeSensitivity) = when (preset) {
        WakeSensitivity.LOW -> R.string.settings_sensitivity_low
        WakeSensitivity.DEFAULT -> R.string.settings_sensitivity_default
        WakeSensitivity.HIGH -> R.string.settings_sensitivity_high
    }

    private fun wakeThresholdLabel(percent: Int) = "%.2f".format(percent / 100f)

    private fun closeWakeTest() {
        val page = wakeTestPage ?: return
        wakeTestPage = null
        wakeTestTimeout?.cancel()
        wakeTestTimeout = null
        rootFrame.removeView(page)
        EchoMuseRuntime.setWakeTest(null)
    }

    private fun openWakeTest() {
        if (wakeTestPage != null) return
        var draft = EchoMuseRuntime.state.value.wakeTuning
        val page = FrameLayout(this).apply {
            setBackgroundColor(0xFF0D1426.toInt())
            isClickable = true
        }
        wakeTestPage = page
        EchoMuseRuntime.setWakeTest(WakeTest(draft))

        val panelColor = 0xFF243451.toInt()
        val amber = 0xFFFFCE83.toInt()
        fun FrameLayout.panel(x: Int, y: Int, w: Int, h: Int) = FrameLayout(context).also {
            it.background = roundedBg(panelColor, 22f)
            place(it, x, y, w, h)
        }
        fun caption(value: String, size: Int, color: Int = Color.WHITE) = label(value, size).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(color)
        }
        fun action(value: String, primary: Boolean = false, click: () -> Unit) = label(value, 20, true).apply {
            background = if (primary) roundedBg(mint, 26f) else roundedBg(0xFF405573.toInt(), 24f)
            if (primary) setTextColor(ink)
            setOnClickListener { click() }
        }

        page.place(action("‹") { closeWakeTest() }.apply {
            contentDescription = getString(R.string.cd_close)
        }, 40, 12, 54, 52)
        page.place(caption(getString(R.string.wake_test_title), 30).apply {
            typeface = Typeface.DEFAULT_BOLD
        }, 112, 12, 660, 52)
        page.place(action(getString(R.string.wake_test_save), primary = true) {
            EchoMuseRuntime.saveWakeTuning(draft)
            closeWakeTest()
        }, 808, 12, 112, 52)

        val trial = page.panel(20, 76, 376, 236)
        val status = caption("", 24, mint)
        trial.place(status, 20, 18, 336, 50)
        trial.place(caption(getString(R.string.wake_test_no_call), 17), 20, 77, 336, 40)
        val retry = action(getString(R.string.wake_test_start)) {
            wakeTestTimeout?.cancel()
            val attempt = WakeTestAttempt(draft)
            EchoMuseRuntime.setWakeTest(WakeTest(draft, attempt = attempt))
            wakeTestTimeout = uiScope.launch {
                delay(5_000L)
                EchoMuseRuntime.finishWakeTest(attempt)
            }
        }
        trial.place(retry, 78, 149, 220, 58)

        val scores = page.panel(408, 76, 532, 236)
        val score = caption("", 20, mint)
        val peak = label("", 17)
        val chart = WakeScoreChart(this)
        scores.place(score, 20, 8, 278, 46)
        val line = label("", 18).apply { setTextColor(amber); gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        scores.place(line, 275, 8, 237, 46)
        scores.place(chart, 25, 62, 482, 118)
        scores.place(peak, 20, 188, 492, 34)

        val controls = page.panel(20, 324, 920, 136)
        val value = label("", 24, true)
        fun change(next: WakeTuning) {
            if (next == draft) return
            draft = next
            wakeTestTimeout?.cancel()
            EchoMuseRuntime.setWakeTest(WakeTest(draft))
        }
        controls.place(caption(getString(R.string.wake_test_preset), 22, mint), 20, 18, 120, 54)
        val presets = WakeSensitivity.entries.associateWith { preset ->
            action(getString(wakePresetLabel(preset))) { change(WakeTuning(preset)) }.also {
                controls.place(it, 144 + preset.ordinal * 108, 20, 96, 52)
            }
        }
        controls.place(caption(getString(R.string.wake_test_threshold), 20, mint), 506, 18, 170, 54)
        for ((step, x) in listOf(-1 to 684, 1 to 844)) {
            controls.place(action(if (step < 0) "−" else "+") {
                val threshold = ((draft.thresholdPercent ?: 22) + step).coerceIn(1, 99)
                change(draft.copy(thresholdPercent = threshold))
            }.apply {
                contentDescription = getString(if (step < 0) R.string.wake_test_lower else R.string.wake_test_raise)
            }, x, 18, 56, 56)
        }
        controls.place(value, 740, 18, 104, 56)
        controls.place(caption(getString(R.string.wake_test_hint), 17), 20, 82, 880, 42)

        val renderJob = uiScope.launch {
            EchoMuseRuntime.state.collect { state ->
                val test = state.wakeTest ?: return@collect
                val statusText = when {
                    !state.hasMicPermission -> R.string.wake_test_no_permission
                    state.hardwareMicMuted -> R.string.wake_test_muted
                    test.detected -> R.string.wake_test_detected
                    test.finished -> R.string.wake_test_not_detected
                    test.attempt != null -> R.string.wake_test_listening
                    else -> R.string.wake_test_ready
                }
                status.setText(statusText)
                status.setTextColor(if (test.detected || !test.finished) mint else amber)
                retry.isEnabled = state.hasMicPermission && (test.attempt == null || test.finished)
                retry.alpha = if (retry.isEnabled) 1f else 0.5f
                retry.setText(if (test.finished) R.string.wake_test_retry else R.string.wake_test_start)
                val thresholdText = draft.thresholdPercent?.let(::wakeThresholdLabel)
                    ?: getString(R.string.wake_test_auto)
                value.text = thresholdText
                line.text = getString(R.string.wake_test_threshold_value, thresholdText)
                score.text = getString(R.string.wake_test_score, test.samples.maxOrNull() ?: 0f)
                peak.text = getString(R.string.wake_test_peak, test.peak)
                chart.update(test.samples, draft.threshold)
                presets.forEach { (preset, button) ->
                    val selected = draft.preset == preset && draft.thresholdPercent == null
                    if (button.isSelected != selected) {
                        button.isSelected = selected
                        button.background = roundedBg(if (selected) mint else 0xFF405573.toInt(), 24f)
                        button.setTextColor(if (selected) ink else Color.WHITE)
                    }
                }
            }
        }
        page.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) = renderJob.cancel()
        })
        rootFrame.addView(page, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private fun AlertDialog.Builder.showChatDialog() {
        chatDialog = show().apply {
            getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(mint)
            getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(Color.WHITE)
            getButton(AlertDialog.BUTTON_NEUTRAL).setTextColor(mint)
            setOnDismissListener { if (chatDialog === it) chatDialog = null }
        }
    }

    private fun showChatPicker() {
        val state = EchoMuseRuntime.state.value
        val chats = state.chats ?: return
        val keys = listOf(ChatTargets.MAIN) + chats.threads.keys
        val mainLabel = getString(R.string.chat_main)
        val labels = (listOf(mainLabel) + chats.threads.keys.map {
            if (it == mainLabel) "$it (${getString(R.string.chat_side_label)})" else it
        }).toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.dialog_chat_picker_title))
            .setSingleChoiceItems(labels, keys.indexOf(chats.selected)) { dialog, index ->
                dialog.dismiss()
                applyChat(state.pairedOwnerKey, keys[index])
            }
            .setNeutralButton(getString(R.string.dialog_chat_new_button)) { _, _ -> showNewChat(state.pairedOwnerKey) }
            .setNegativeButton(getString(R.string.dialog_cancel), null)
            .showChatDialog()
    }

    private fun showNewChat(owner: String) {
        val input = EditText(this).apply {
            hint = getString(R.string.dialog_new_chat_hint)
            setSingleLine()
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.dialog_new_chat_title))
            .setMessage(getString(R.string.dialog_new_chat_message, getString(R.string.chat_first_message)))
            .setView(FrameLayout(this).apply {
                setPadding(24, 8, 24, 0)
                addView(input, MATCH_PARENT, WRAP_CONTENT)
            })
            .setPositiveButton(getString(R.string.dialog_new_chat_confirm)) { _, _ -> applyChat(owner, input.text.toString(), ChatAction.CREATE_AND_SELECT) }
            .setNegativeButton(getString(R.string.dialog_cancel), null)
            .showChatDialog()
    }

    private fun applyChat(owner: String, name: String, action: ChatAction = ChatAction.SELECT) {
        uiScope.launch {
            try {
                EchoMuseRuntime.changeChat(owner, name, action)
            } catch (e: CommandFailure) {
                Toast.makeText(this@MainActivity, e.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showTokenInputDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(6))
        }
        val counterText = TextView(this).apply {
            text = getString(R.string.dialog_token_counter_initial)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(0xFF94A3B8.toInt())
        }
        val input = EditText(this).apply {
            hint = "mgst_..."
            setText("mgst_")
            setSelection(text.length)
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
            setSingleLine(true)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val str = s?.toString()?.trim() ?: ""
                    val ok = GadgetStateStore.isValidSdkToken(str)
                    counterText.text = getString(
                        if (ok) R.string.dialog_token_counter_valid else R.string.dialog_token_counter_progress,
                        str.length,
                    )
                    counterText.setTextColor(if (ok) 0xFF34D399.toInt() else 0xFF94A3B8.toInt())
                }
            })
        }
        container.addView(counterText)
        container.addView(input)

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.dialog_token_title))
            .setView(container)
            .setPositiveButton(getString(R.string.dialog_save)) { _, _ ->
                val res = EchoMuseRuntime.setSdkToken(input.text.toString())
                if (res.isFailure) {
                    val errMsg = when (val ex = res.exceptionOrNull()) {
                        is IllegalArgumentException, null -> getString(R.string.dialog_token_error_fallback)
                        else -> ex.message ?: getString(R.string.dialog_token_error_fallback)
                    }
                    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle(getString(R.string.dialog_token_error_title))
                        .setMessage(errMsg)
                        .setPositiveButton(getString(R.string.dialog_retry_input)) { _, _ -> showTokenInputDialog() }
                        .setNegativeButton(getString(R.string.dialog_cancel), null)
                        .show()
                }
            }
            .setNegativeButton(getString(R.string.dialog_cancel), null)
            .show()
    }

    private fun updateClockText() {
        if (!::clockTextView.isInitialized) return
        val now = ZonedDateTime.now(standbyZone)
        val st = EchoMuseRuntime.state.value
        val preview = st.standbyPreview
        val displayTime = when (preview) {
            "standby-morning" -> now.with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY)).with(LocalTime.of(7, 35))
            "standby-day" -> now.with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY)).with(LocalTime.of(11, 5))
            "standby-weekend" -> now.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY)).with(LocalTime.of(10, 5))
            "standby-evening" -> now.with(LocalTime.of(18, 35))
            "standby-night" -> now.with(LocalTime.of(22, 10))
            "standby-late-night" -> now.with(LocalTime.of(1, 10))
            else -> now
        }
        val timeText = TIME_FMT.format(displayTime)
        val dateText = DateTimeFormatter.ofPattern(getString(R.string.standby_date_pattern), Locale.getDefault())
            .format(standbyDate(displayTime))
        if (clockTextView.text.toString() != timeText) {
            clockTextView.text = timeText
        }
        if (dateTextView.text.toString() != dateText) {
            dateTextView.text = dateText
        }
        standbySky.showHour(displayTime.hour)
        standbyNightTint.visibility = if (isStandbyNight(displayTime.hour)) View.VISIBLE else View.GONE
        renderBriefing(st, displayTime, preview != null)
    }

    private fun renderBriefing(st: EchoMuseUiState, now: ZonedDateTime, preview: Boolean) {
        val today = standbyDate(now)
        val tomorrow = today.plusDays(1)
        val nowInstant = now.toInstant()
        val todayEvents = st.standbyAgenda?.eventsOn(today, nowInstant)
        val tomorrowEvents = st.standbyAgenda?.eventsOn(tomorrow, nowInstant)

        val sampleToday = getString(R.string.briefing_sample_events).lines()
        val sampleTomorrow = getString(R.string.briefing_sample_tomorrow_events).lines()
        todayAgendaHeading.showText(agendaHeadingFor(today))
        tomorrowAgendaHeading.showText(agendaHeadingFor(tomorrow))
        todayAgenda.renderAgendaRows(if (preview) sampleRows(sampleToday) else agendaRows(todayEvents))
        tomorrowAgenda.renderAgendaRows(if (preview) sampleRows(sampleTomorrow) else agendaRows(tomorrowEvents))

        val nowText = TIME_FMT.format(now)
        val upcomingToday = todayEvents.orEmpty().filter { !it.allDay && it.end > nowInstant }.take(2)
        val upcomingTomorrow = tomorrowEvents.orEmpty()
            .filter { !it.allDay && it.end > nowInstant && it !in upcomingToday }.take(2)
        fun upcomingTitle(event: StandbyEvent) =
            if (event.start <= nowInstant) "${getString(R.string.briefing_in_progress)}  ${event.title}" else agendaRow(event)
        val todayTitles = if (preview) sampleToday.filter { it.take(5) >= nowText }.take(2) else upcomingToday.map(::upcomingTitle)
        val tomorrowTitles = if (preview) sampleTomorrow.take(2) else upcomingTomorrow.map(::upcomingTitle)
        val nextIsTomorrow = todayTitles.isEmpty() && tomorrowTitles.isNotEmpty()
        val nextTitle = getString(if (nextIsTomorrow) R.string.briefing_next_tomorrow else R.string.briefing_next_event)
        agendaHeading.showText(if (preview) getString(R.string.briefing_preview, nextTitle) else nextTitle)
        val upcoming = (todayTitles + tomorrowTitles).take(2)
        nextAgenda.showText(upcoming.firstOrNull() ?: getString(
            if (todayEvents == null || tomorrowEvents == null) R.string.briefing_no_data else R.string.briefing_no_events,
        ))
        val secondTitle = upcoming.getOrNull(1).orEmpty()
        secondAgenda.showText(if (todayTitles.size == 1 && secondTitle.isNotEmpty()) {
            getString(R.string.briefing_tomorrow_item, secondTitle)
        } else secondTitle)
        val colors = if (preview) sampleRows(upcoming).map { it.color }
            else (upcomingToday + upcomingTomorrow).take(2).map { it.displayColor() }
        nextAgendaColor.showAgendaColor(colors.getOrNull(0))
        secondAgendaColor.showAgendaColor(colors.getOrNull(1))

        val note = if (preview) getString(R.string.briefing_sample_note) else st.pinnedNotice.ifEmpty {
            if (!st.linkConnected) st.linkStatusText else ""
        }
        pinnedNoticeView.showText(note)
        (pinnedNoticeView.parent as View).visibility = if (note.isEmpty()) View.INVISIBLE else View.VISIBLE

        // After midnight, the next daylight period is already today's forecast.
        val showTomorrowWeather = now.hour >= 20
        val weatherDate = now.toLocalDate()
        val forecastStart = if (isStandbyNight(now.hour)) {
            val daylightDate = if (showTomorrowWeather) weatherDate.plusDays(1) else weatherDate
            daylightDate.atTime(6, 0)
        } else now.toLocalDateTime().truncatedTo(ChronoUnit.HOURS).plusHours(1)
        val forecastDate = forecastStart.toLocalDate()
        val kobe = if (preview) previewWeather(now.toLocalDateTime()) else liveWeather
        renderWeatherSummary(
            if (showTomorrowWeather) R.string.briefing_kobe_tomorrow else R.string.briefing_kobe,
            kobe, now.toLocalDateTime(), forecastDate.takeIf { showTomorrowWeather },
            homeWeatherIcon, homeTemperature, homeWeather,
        )
        val hourly = forecastHours(kobe, forecastStart)
        val weekly = kobe?.daily.orEmpty().filter { it.date >= forecastDate }.take(7)
        val osaka = if (showsOsakaWeather(now.toLocalDateTime())) {
            if (preview) kobe?.copy(current = CurrentWeather(11.0, 3, true)) else osakaWeather
        } else null
        osakaSummary.visibility = if (osaka == null) View.GONE else View.VISIBLE
        homeForecast.visibility = if (osaka == null) View.VISIBLE else View.GONE
        if (osaka == null) {
            renderHomeForecast(hourly.take(4), weekly.drop(1).take(2), showTomorrowWeather)
        } else {
            renderWeatherSummary(
                R.string.briefing_osaka, osaka, now.toLocalDateTime(), null,
                osakaIcon, osakaTemperature, osakaDetail,
            )
        }
        val climate = if (preview) StandbyClimate(nowInstant, 20.0, ClimateMode.HEAT, 22.0)
            else st.standbyClimate?.takeIf { it.isFresh(nowInstant) }
        climateLabel.showText(climateText(climate))
        renderStandbyContext(st, now, climate, preview)
        hourlyHeading.showText(getString(
            if (showTomorrowWeather) R.string.briefing_hourly_tomorrow else R.string.briefing_hourly,
        ))
        weeklyHeading.showText(getString(R.string.briefing_weekly))
        renderHourlyWeather(hourly)
        renderWeeklyWeather(weekly)
        refreshWeatherButton.visibility =
            if (!preview && !weatherRefreshing && weatherFetchFailed) View.VISIBLE else View.INVISIBLE
    }

    private fun agendaRow(event: StandbyEvent): String =
        if (event.allDay) getString(R.string.briefing_all_day, event.title)
        else "${TIME_FMT.format(event.start.atZone(standbyZone))}  ${event.title}"

    private data class AgendaRow(val text: String, val color: Int? = null)

    private fun StandbyEvent.displayColor(): Int = color?.let(Color::parseColor) ?: briefingBlue

    private fun View.showAgendaColor(color: Int?) {
        if (visibility == View.VISIBLE && color != null && tag == color) return
        visibility = if (color == null) View.INVISIBLE else View.VISIBLE
        if (color != null) {
            tag = color
            background = roundedBg(color, 3f)
        }
    }

    private fun agendaHeadingFor(date: LocalDate): String {
        val format = DateTimeFormatter.ofPattern(getString(R.string.briefing_agenda_date_pattern), Locale.getDefault())
        return getString(R.string.briefing_agenda_date_heading, format.format(date))
    }

    private fun agendaRows(events: List<StandbyEvent>?): List<AgendaRow> = when {
        events == null -> listOf(AgendaRow(getString(R.string.briefing_no_data)))
        events.isEmpty() -> listOf(AgendaRow(getString(R.string.briefing_day_empty)))
        else -> events.map { AgendaRow(agendaRow(it), it.displayColor()) }
    }

    private fun sampleRows(titles: List<String>): List<AgendaRow> {
        val colors = listOf(0xFF7986CB.toInt(), 0xFF33B679.toInt(), 0xFFE67C73.toInt(), 0xFFF6BF26.toInt())
        return titles.mapIndexed { index, title -> AgendaRow(title, colors[index % colors.size]) }
    }

    private fun LinearLayout.renderAgendaRows(rows: List<AgendaRow>) {
        if (tag == rows) return
        tag = rows
        removeAllViews()
        for (row in rows) {
            val line = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val color = row.color
            if (color != null) {
                val marker = View(context).apply { background = roundedBg(color, 3f) }
                line.addView(marker, LinearLayout.LayoutParams(5, 25).apply { marginEnd = 11 })
            }
            val title = briefingLabel(22).apply {
                text = row.text
                maxLines = Int.MAX_VALUE
                ellipsize = null
                setPadding(0, 6, 0, 6)
            }
            line.addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(line, MATCH_PARENT, WRAP_CONTENT)
        }
    }

    private fun climateText(climate: StandbyClimate?): String {
        if (climate == null) return ""
        val number = NumberFormat.getNumberInstance(Locale.getDefault()).apply { maximumFractionDigits = 1 }
        val room = climate.roomC?.let { getString(R.string.briefing_room_c, number.format(it)) }
        val mode = when (climate.mode) {
            ClimateMode.HEAT -> R.string.briefing_heat
            ClimateMode.COOL -> R.string.briefing_cool
            ClimateMode.AUTO -> R.string.briefing_auto_ac
            ClimateMode.DRY -> R.string.briefing_dry
            ClimateMode.FAN -> R.string.briefing_fan
            ClimateMode.OFF, null -> null
        }
        val ac = mode?.let {
            val modeText = getString(it)
            climate.setpointC?.let { setpoint ->
                getString(R.string.briefing_ac_setpoint, modeText, number.format(setpoint))
            } ?: modeText
        }
        return listOfNotNull(room, ac).joinToString("  ·  ")
    }

    private fun renderStandbyContext(
        state: EchoMuseUiState,
        now: ZonedDateTime,
        climate: StandbyClimate?,
        preview: Boolean,
    ) {
        val active = standbyContainer.isShown && hasWindowFocus() && slides.isHome &&
            settingsOverlay.visibility != View.VISIBLE
        val content = contextRotation.content(now.hour, active, state.standbyPreview)
        val nextLabel = contextRotation.nextContent?.let {
            getString(when (it) {
                StandbyContext.CHECKLIST -> R.string.briefing_switch_checklist
                StandbyContext.PREP_NOTE -> R.string.briefing_switch_prep
                StandbyContext.TEMPERATURE -> R.string.briefing_switch_temperature
            })
        }
        val switchText = nextLabel?.let { "$it ›" }.orEmpty()
        if (contextSwitch.text.toString() != switchText) {
            contextSwitch.showText(switchText)
            contextSwitch.contentDescription = nextLabel?.let { getString(R.string.briefing_switch_context, it) }
        }
        if (content != displayedContext) {
            if (active && displayedContext != null) {
                contextContent.animate().cancel()
                contextContent.translationX = 24f
                contextContent.alpha = 0.65f
                contextContent.animate().translationX(0f).alpha(1f).setDuration(240).start()
            }
            displayedContext = content
        }
        val graph = content == StandbyContext.TEMPERATURE
        val date = standbyDate(now)
        contextMemoScroll.visibility = if (graph) View.GONE else View.VISIBLE
        contextHeading.showText(getString(when (content) {
            StandbyContext.CHECKLIST -> R.string.briefing_checklist
            StandbyContext.PREP_NOTE -> R.string.briefing_prep_note
            StandbyContext.TEMPERATURE -> R.string.briefing_temperature_chart
        }))
        if (!graph) {
            temperaturePlot.visibility = View.GONE
            temperatureStats.showText("")
            temperatureStart.showText("")
            temperatureEnd.showText("")
            val checklist = content == StandbyContext.CHECKLIST
            val targetDate = if (checklist) date else date.plusDays(1)
            val memo = if (checklist) state.standbyChecklist else state.standbyPrepNote
            val text = when {
                preview && checklist -> getString(R.string.briefing_sample_checklist)
                preview -> getString(R.string.briefing_sample_prep_note)
                else -> memo?.takeIf { it.date == targetDate }?.text.orEmpty()
            }
            if (text != contextMemo.text.toString()) contextMemoScroll.scrollTo(0, 0)
            contextMemo.showText(text.ifEmpty { getString(R.string.briefing_no_memo) })
            return
        }

        val instant = now.toInstant()
        val from = instant.minus(StandbyTemperatureHistory.window)
        val points = if (preview) sampleTemperatures(instant) else
            state.standbyTemperatureHistory?.points.orEmpty().filter { it.time in from..instant }
        val latest = points.lastOrNull()
        val room = climate?.roomC?.takeIf { latest == null || climate.observedAt >= latest.time }
            ?: latest?.celsius
        val format = NumberFormat.getNumberInstance(Locale.getDefault()).apply { maximumFractionDigits = 1 }
        val current = room?.let {
            val resource = if (climate?.roomC == null && latest != null && latest.time.plusSeconds(7200) <= instant) {
                R.string.briefing_last_temperature
            } else R.string.briefing_current_temperature
            getString(resource, format.format(it))
        }
        val summary = if (points.isEmpty()) getString(R.string.briefing_no_history) else getString(
            R.string.briefing_temperature_extremes,
            format.format(points.maxOf { it.celsius }),
            format.format(points.minOf { it.celsius }),
        )
        temperatureStats.showText(listOfNotNull(current, summary).joinToString("  ·  "))
        temperaturePlot.visibility = if (points.isEmpty()) View.GONE else View.VISIBLE
        if (points.isNotEmpty()) temperaturePlot.show(points, from, instant)
        temperatureStart.showText(if (points.isEmpty()) "" else TIME_FMT.format(from.atZone(standbyZone)))
        temperatureEnd.showText(if (points.isEmpty()) "" else TIME_FMT.format(now))
    }

    private fun sampleTemperatures(now: Instant): List<TemperaturePoint> {
        val end = now.truncatedTo(ChronoUnit.HOURS)
        if (previewTemperaturePoints.lastOrNull()?.time != end) {
            val temperatures = listOf(18.0, 18.1, 17.6, 17.8, 18.5, 19.6, 21.3, 21.8, 20.9, 20.4, 19.7, 20.0)
            previewTemperaturePoints = temperatures.mapIndexed { index, value ->
                TemperaturePoint(end.minus((temperatures.lastIndex - index).toLong(), ChronoUnit.HOURS), value)
            }
        }
        return previewTemperaturePoints
    }

    private fun refreshWeatherIfDue(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (weatherRefreshing || (!force && now < nextWeatherRefresh)) return
        weatherRefreshing = true
        nextWeatherRefresh = now + 30 * 60_000L
        refreshWeatherButton.visibility = View.INVISIBLE
        uiScope.launch {
            try {
                liveWeather = OpenMeteo.fetch(WeatherLocation.KOBE)
                weatherFetchFailed = liveWeather == null
            } finally {
                weatherRefreshing = false
            }
            updateClockText()
        }
    }

    private fun refreshOsakaWeatherIfDue() {
        if (!showsOsakaWeather(ZonedDateTime.now(standbyZone).toLocalDateTime())) {
            osakaWeather = null
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now < nextOsakaWeatherRefresh) return
        nextOsakaWeatherRefresh = now + 30 * 60_000L
        uiScope.launch {
            osakaWeather = OpenMeteo.fetch(WeatherLocation.OSAKA)
            updateClockText()
        }
    }

    private fun weatherUnavailable(): String = getString(
        if (weatherFetchFailed && !weatherRefreshing) R.string.briefing_weather_failed else R.string.briefing_weather_loading,
    )

    private fun weatherCondition(code: Int): Int = when (code) {
        0, 1 -> R.string.briefing_sunny
        2, 3 -> R.string.briefing_cloudy
        45, 48 -> R.string.briefing_fog
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> R.string.briefing_rain
        71, 73, 75, 77, 85, 86 -> R.string.briefing_snow
        95, 96, 97, 99 -> R.string.briefing_thunder
        else -> R.string.briefing_weather_unknown
    }

    private fun weatherGlyph(code: Int, isDay: Boolean = true): WeatherGlyph = when (weatherCondition(code)) {
        R.string.briefing_sunny -> if (isDay) WeatherGlyph.SUN else WeatherGlyph.MOON
        R.string.briefing_rain, R.string.briefing_thunder -> WeatherGlyph.RAIN
        R.string.briefing_snow -> WeatherGlyph.SNOW
        else -> WeatherGlyph.CLOUD
    }

    private fun renderWeatherSummary(
        city: Int,
        weather: LocalWeather?,
        now: LocalDateTime,
        forecastDate: LocalDate?,
        icon: WeatherIcon,
        temperature: TextView,
        detail: TextView,
    ) {
        val daily = weather?.daily?.firstOrNull { it.date == forecastDate }
        if (weather == null || (forecastDate != null && daily == null)) {
            icon.visibility = View.INVISIBLE
            temperature.showText("")
            detail.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f)
            detail.showText("${getString(city)}\n${weatherUnavailable()}")
            return
        }

        val current = weather.current
        val code = daily?.code ?: current.code
        val chance = if (daily != null) daily.rainChance
            else weather.hourly.firstOrNull { it.time > now }?.rainChance
        icon.glyph = weatherGlyph(code, daily != null || current.isDay)
        icon.visibility = View.VISIBLE
        temperature.showText(if (daily == null) "${current.temperature.roundToInt()}°" else daily.temperatures())
        detail.setTextSize(TypedValue.COMPLEX_UNIT_PX, 17f)
        detail.showText(getString(
            R.string.briefing_weather_summary, getString(city), getString(weatherCondition(code)), rainPercent(chance),
        ))
    }

    private fun DailyWeather.temperatures() = "${high.roundToInt()}° / ${low.roundToInt()}°"

    private fun rainPercent(chance: Int?): String = chance?.let { "$it%" } ?: "—"

    private fun forecastHours(weather: LocalWeather?, start: LocalDateTime): List<HourlyWeather> =
        weather?.hourly.orEmpty().asSequence()
            .filter { it.time >= start && ChronoUnit.HOURS.between(start, it.time) % 2L == 0L }
            .take(8)
            .toList()

    private fun previewWeather(time: LocalDateTime): LocalWeather {
        val hour = time.truncatedTo(ChronoUnit.HOURS)
        if (sampleWeatherHour == hour) sampleWeather?.let { return it }
        val date = time.toLocalDate()
        val preview = LocalWeather(
            CurrentWeather(12.0, 0, !isStandbyNight(time.hour)),
            List(8 * 24) { index ->
                val sampleTime = date.atStartOfDay().plusHours(index.toLong())
                when (sampleTime.hour) {
                    in 6..10 -> HourlyWeather(sampleTime, sampleTime.hour.toDouble(), 0, 0)
                    in 11..14 -> HourlyWeather(sampleTime, 12.0, 3, 20)
                    in 15..18 -> HourlyWeather(sampleTime, 9.0, 61, 70)
                    else -> HourlyWeather(sampleTime, 5.0, 0, 0)
                }
            },
            List(8) { index ->
                val codes = listOf(0, 3, 61)
                val rain = listOf(0, 20, 70)
                DailyWeather(date.plusDays(index.toLong()), (12 - index % 4).toDouble(), (5 - index % 3).toDouble(),
                    codes[index % 3], rain[index % 3])
            },
        )
        sampleWeather = preview
        sampleWeatherHour = hour
        return preview
    }

    private fun renderHomeForecast(hours: List<HourlyWeather>, days: List<DailyWeather>, tomorrow: Boolean) {
        val message = if (hours.isEmpty()) weatherUnavailable() else ""
        val key = listOf(hours, days, tomorrow, message)
        if (homeForecast.tag == key) return
        homeForecast.tag = key
        homeForecast.removeAllViews()
        val heading = if (tomorrow) R.string.briefing_compact_tomorrow else R.string.briefing_compact_hourly
        homeForecast.place(briefingLabel(15, true).apply { text = getString(heading) }, 9, 5, 262, 22)
        if (hours.isEmpty()) {
            val empty = briefingLabel(16).apply {
                maxLines = 2
                text = message
            }
            homeForecast.place(empty, 9, 31, 262, 76)
        }
        hours.forEachIndexed { index, hour ->
            val time = TIME_FMT.format(hour.time)
            val temp = "${hour.temperature.roundToInt()}°"
            val rain = rainPercent(hour.rainChance)
            val slot = forecastSlot(time, hour.code, temp, rain)
            homeForecast.place(slot, 8 + index * 66, 29, 66, 65)
            slot.place(forecastLabel(time, 14), 0, 0, 66, 16)
            slot.place(WeatherIcon(this, weatherGlyph(hour.code, !isStandbyNight(hour.time.hour))), 19, 19, 26, 26)
            slot.place(forecastLabel("$temp $rain", 14), 0, 47, 66, 18)
        }
        days.forEachIndexed { index, daily ->
            val date = "${daily.date.monthValue}/${daily.date.dayOfMonth}"
            val temp = daily.temperatures()
            val rain = rainPercent(daily.rainChance)
            val slot = forecastSlot(date, daily.code, temp, rain)
            homeForecast.place(slot, 9 + index * 132, 99, 130, 23)
            slot.place(WeatherIcon(this, weatherGlyph(daily.code)), 0, 1, 21, 21)
            slot.place(briefingLabel(14).apply {
                text = "$date  $temp"
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, 25, 0, 105, 23)
        }
    }

    private fun forecastSlot(time: String, code: Int, temperature: String, rain: String) = FrameLayout(this).apply {
        contentDescription = getString(
            R.string.briefing_forecast_accessible, time, getString(weatherCondition(code)), temperature, rain,
        )
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private fun forecastLabel(value: String, size: Int, bold: Boolean = false) = skyLabel(value, size, bold).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun renderWeeklyWeather(days: List<DailyWeather>) {
        noWeeklyWeather.showText(if (days.isEmpty()) weatherUnavailable() else "")
        if (weeklyWeather.tag == days) return
        weeklyWeather.tag = days
        weeklyWeather.removeAllViews()
        val weekdays = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
        days.forEachIndexed { index, day ->
            val date = "${day.date.monthValue}/${day.date.dayOfMonth} ${weekdays.format(day.date)}"
            val temp = day.temperatures()
            val rain = rainPercent(day.rainChance)
            val slot = forecastSlot(date, day.code, temp, rain)
            weeklyWeather.place(slot, index * 122, 0, 122, 122)
            slot.place(forecastLabel(date, 19), 0, 0, 122, 25)
            slot.place(WeatherIcon(this, weatherGlyph(day.code)), 39, 26, 44, 44)
            slot.place(forecastLabel(temp, 22, true), 0, 71, 122, 27)
            slot.place(forecastLabel(rain, 16), 0, 99, 122, 20)
        }
    }

    private fun renderHourlyWeather(hours: List<HourlyWeather>) {
        noHourlyWeather.showText(if (hours.isEmpty()) weatherUnavailable() else "")
        if (hourlyWeather.tag == hours) return
        hourlyWeather.tag = hours
        hourlyWeather.removeAllViews()
        hours.forEachIndexed { index, hour ->
            val time = TIME_FMT.format(hour.time)
            val temp = "${hour.temperature.roundToInt()}°"
            val rain = rainPercent(hour.rainChance)
            val slot = forecastSlot(time, hour.code, temp, rain)
            hourlyWeather.place(slot, index * 106, 0, 106, 112)
            slot.place(forecastLabel(time, 17), 0, 0, 106, 22)
            slot.place(WeatherIcon(this, weatherGlyph(hour.code, !isStandbyNight(hour.time.hour))), 32, 23, 42, 42)
            slot.place(forecastLabel(temp, 21, true), 0, 66, 106, 24)
            slot.place(forecastLabel(rain, 15), 0, 90, 106, 19)
        }
    }

    private fun TextView.showText(value: String) {
        if (text.toString() != value) text = value
        visibility = if (value.isEmpty()) View.INVISIBLE else View.VISIBLE
    }

    private fun scheduleAutoScrollResume() {
        lastAutoScrollResetJob?.cancel()
        lastAutoScrollResetJob = uiScope.launch {
            delay(4000L)
            userScrolledUp = false
            jumpLatestBtn.visibility = View.GONE
            captionScrollView.post { captionScrollView.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun dimModeLabel(mode: DimMode) = getString(when (mode) {
        DimMode.AUTO -> R.string.cd_auto_dim
        DimMode.NIGHT -> R.string.cd_night_mode
        DimMode.DAY -> R.string.cd_normal_brightness
    })

    private fun cycleDimMode() {
        standbyNightBtn.isEnabled = false
        uiScope.launch {
            val message = try {
                val updated = withContext(Dispatchers.IO) { EchoMuseRuntime.nightDisplay.cycle() }
                dimModeLabel(updated.settings.mode)
            } catch (_: IOException) {
                getString(R.string.dim_save_error)
            } catch (_: SecurityException) {
                getString(R.string.dim_save_error)
            } finally {
                standbyNightBtn.isEnabled = true
            }
            Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show()
        }
    }

    private var lastRenderedStage: ScreenStage? = null

    private fun renderState(st: EchoMuseUiState) {
        val stage = st.effectiveStage
        if (stage != ScreenStage.STANDBY) closeWakeTest()
        if (stage != ScreenStage.STANDBY || !st.isPaired) chatDialog?.dismiss()
        if (stage != lastRenderedStage) {
            lastRenderedStage = stage
            applyImmersiveFullscreen()
            if (stage == ScreenStage.CALL) {
                settingsOverlay.visibility = View.GONE
                userScrolledUp = false
                jumpLatestBtn.visibility = View.GONE
                lastLiveVideoW = 0
                lastLiveVideoH = 0
            }
        }
        val dim = EchoMuseRuntime.nightDisplay.state.value
        val levels = dim.levels(stage == ScreenStage.CALL)
        dimScrimView.alpha = levels.opacity
        dimScrimView.visibility = if (levels.opacity > 0f) View.VISIBLE else View.GONE
        val lp = window.attributes
        if (lp.screenBrightness != levels.brightness) {
            lp.screenBrightness = levels.brightness
            window.attributes = lp
        }

        val sig = when {
            st.callPhase == CallPhase.CONNECTING || st.callPhase == CallPhase.WAKING_VM ->
                PerimeterFrameView.SignalMode.CONNECTING
            st.callPhase == CallPhase.LISTENING -> PerimeterFrameView.SignalMode.LISTENING
            st.callPhase == CallPhase.THINKING -> PerimeterFrameView.SignalMode.THINKING
            st.callPhase == CallPhase.SPEAKING -> PerimeterFrameView.SignalMode.SPEAKING
            st.errorSeverity == ErrorSeverity.AUTH_REQUIRED -> PerimeterFrameView.SignalMode.ERROR
            st.errorSeverity == ErrorSeverity.NETWORK_WARNING -> PerimeterFrameView.SignalMode.WARNING
            else -> PerimeterFrameView.SignalMode.OFF
        }
        perimeterView.setSignal(sig, levels.opacity > 0f)
        perimeterView.setCountdown(if (sig == PerimeterFrameView.SignalMode.LISTENING) st.hangupSeconds else 0)

        val showSuspended = stage == ScreenStage.STANDBY && st.suspendedVmId != null
        suspendedPanel.visibility = if (showSuspended) View.VISIBLE else View.GONE
        standbyContainer.visibility = if (stage == ScreenStage.STANDBY && !showSuspended) View.VISIBLE else View.GONE
        callContainer.visibility = if (stage == ScreenStage.CALL) View.VISIBLE else View.GONE
        setupContainer.visibility = if (stage == ScreenStage.SETUP) View.VISIBLE else View.GONE

        if (stage != ScreenStage.STANDBY || showSuspended) walk.stop()
        // Live H.264 and avatar clips share the hardware decoder, so release the clip first.
        if (stage == ScreenStage.SETUP || (stage == ScreenStage.CALL && st.videoCallEnabled)) releaseClip()
        ensureStillBitmapLoaded(st.avatarAssets)

        when (stage) {
            ScreenStage.STANDBY -> if (!showSuspended) renderStandby(st) else releaseClip()
            ScreenStage.CALL -> renderCall(st)
            ScreenStage.SETUP -> renderSetup(st)
        }
        if (settingsOverlay.visibility == View.VISIBLE) renderSettings(st)
    }

    private fun renderStandby(st: EchoMuseUiState) {
        val label = when (val selected = st.chats?.selected) {
            ChatTargets.MAIN -> getString(R.string.app_name)
            null -> getString(R.string.standby_chat_load_error)
            else -> selected
        }
        if (chatLabel.text != label) chatLabel.text = label
        val muted = st.hardwareMicMuted
        val blocked = muted && st.errorSeverity == ErrorSeverity.NONE
        standbyPrimaryCard.isEnabled = !blocked
        standbyPrimaryCard.contentDescription = when (st.errorSeverity) {
            ErrorSeverity.AUTH_REQUIRED -> getString(R.string.standby_action_repair)
            ErrorSeverity.NETWORK_WARNING -> getString(R.string.standby_action_reconnect)
            else -> getString(if (blocked) R.string.standby_action_unmute_top else R.string.cd_talk_with_muse)
        }
        if (micState.tag != muted) {
            micState.tag = muted
            micState.text = if (muted) getString(R.string.standby_mic_off) else ""
            micState.contentDescription = if (muted) getString(R.string.cd_mic_off) else getString(R.string.cd_mic_on)
            micState.setTextColor(0xFFFF949A.toInt())
            micState.icon(if (muted) R.drawable.ic_muted else R.drawable.ic_mic, 25,
                if (muted) 0xFFFF949A.toInt() else briefingBlue)
        }
        val mode = EchoMuseRuntime.nightDisplay.state.value.settings.mode
        if (standbyNightBtn.tag != mode) {
            standbyNightBtn.tag = mode
            standbyNightBtn.icon(when (mode) {
                DimMode.AUTO -> R.drawable.ic_dim_auto
                DimMode.NIGHT -> R.drawable.ic_moon
                DimMode.DAY -> R.drawable.ic_sun
            }, 26)
            standbyNightBtn.contentDescription = dimModeLabel(mode)
        }
        updateClockText()
        val hasAvatar = st.errorSeverity == ErrorSeverity.NONE && st.avatarAssets.hasAnyMedia
        standbyPrimaryTitle.visibility = if (hasAvatar) View.GONE else View.VISIBLE
        if (hasAvatar) {
            if (loadedStillBitmap != null) {
                standbyAvatarImage.setImageBitmap(loadedStillBitmap)
                standbyAvatarImage.visibility = View.VISIBLE
            } else {
                standbyAvatarImage.visibility = View.GONE
            }
            showClip(standbyAvatarVideo, st.avatarAssets.idleClip, st.avatarAssets)
            standbyPrimaryCard.setOnClickListener {
                EchoMuseRuntime.startVoiceCall()
            }
            standbyPrimaryCard.setOnLongClickListener(null)
        } else {
            releaseClip()
            standbyAvatarVideo.visibility = View.GONE
            standbyAvatarImage.visibility = View.GONE
            standbyPrimaryTitle.text = st.errorMessage.ifEmpty { st.museName } +
                if (st.errorSeverity == ErrorSeverity.NETWORK_WARNING) "\n" + getString(R.string.standby_long_press_wifi) else ""
            standbyPrimaryCard.setOnClickListener {
                when (st.errorSeverity) {
                    ErrorSeverity.AUTH_REQUIRED -> EchoMuseRuntime.openSetupStep(2)
                    ErrorSeverity.NETWORK_WARNING -> EchoMuseRuntime.reconnectNow()
                    else -> EchoMuseRuntime.startVoiceCall()
                }
            }
            standbyPrimaryCard.setOnLongClickListener(null)
            if (st.errorSeverity == ErrorSeverity.NETWORK_WARNING) {
                standbyPrimaryCard.setOnLongClickListener {
                    startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                    true
                }
            }
        }
    }

    private fun renderCall(st: EchoMuseUiState) {
        callName.text = st.museName
        callMode.text = when {
            !st.videoCallEnabled -> getString(R.string.call_mode_voice)
            st.liveVideoActive -> getString(R.string.call_mode_video_live)
            else -> getString(R.string.call_mode_video)
        }
        val countdown = st.callPhase == CallPhase.LISTENING && st.hangupSeconds > 0
        callHeaderText.setTextColor(if (countdown) 0xFFFFD38A.toInt() else mint)
        callHeaderText.text = when (st.callPhase) {
            CallPhase.CONNECTING -> getString(R.string.call_phase_connecting)
            CallPhase.WAKING_VM -> getString(R.string.call_phase_waking)
            CallPhase.LISTENING -> if (countdown) getString(R.string.call_phase_countdown, st.hangupSeconds) else getString(R.string.call_phase_listening)
            CallPhase.THINKING -> getString(R.string.call_phase_thinking)
            CallPhase.SPEAKING -> getString(R.string.call_phase_speaking, st.museName)
            CallPhase.IDLE -> ""
        }
        // TextureView only creates its surface while VISIBLE, so a cover hides it until live video starts.
        val live = st.videoCallEnabled && st.liveVideoActive
        callLiveVideoView.visibility = if (st.videoCallEnabled) View.VISIBLE else View.GONE
        callLiveVideoCover.visibility = if (live) View.GONE else View.VISIBLE
        if (live && st.liveVideoWidth > 0 && st.liveVideoHeight > 0 &&
            (st.liveVideoWidth != lastLiveVideoW || st.liveVideoHeight != lastLiveVideoH)) {
            lastLiveVideoW = st.liveVideoWidth
            lastLiveVideoH = st.liveVideoHeight
            applyAspectFitMatrix(callLiveVideoView, lastLiveVideoW, lastLiveVideoH)
        }
        val assets = st.avatarAssets
        val clip = if (st.videoCallEnabled) null else when (st.callPhase) {
            CallPhase.CONNECTING, CallPhase.WAKING_VM -> assets.wakingClip
            CallPhase.THINKING -> assets.workingClip
            else -> assets.idleClip
        }
        showClip(callAvatarVideo, clip, assets)
        val still = !live && loadedStillBitmap != null
        if (still) callAvatarImage.setImageBitmap(loadedStillBitmap)
        callAvatarImage.visibility = if (still) View.VISIBLE else View.GONE
        val visualize = !live && !still && clip == null
        stageVisualizer.visibility = if (visualize) View.VISIBLE else View.GONE
        if (visualize) stageVisualizer.updateState(st.callPhase, st.micRms)
        val transcript = st.transcriptText.ifBlank {
            if (st.callPhase == CallPhase.LISTENING) getString(R.string.call_prompt_speak) else ""
        }
        if (transcript != lastRenderedTranscript) {
            lastRenderedTranscript = transcript
            captionTextView.text = transcript
            if (!userScrolledUp) captionScrollView.post { captionScrollView.fullScroll(View.FOCUS_DOWN) }
        }
        bargeInBtn.visibility = if (st.callPhase == CallPhase.SPEAKING) View.VISIBLE else View.GONE
    }

    private fun renderSetup(st: EchoMuseUiState) {
        val step = st.effectiveSetupStep
        setupCloseBtn.visibility = if (st.hasSdkToken && st.isPaired) View.VISIBLE else View.GONE

        setupPrimaryBtn.background = roundedBg(if (step == 2 && st.pairingWindowOpen) 0xFFF59E0B.toInt() else mint, 30f)
        when (step) {
            1 -> {
                setupStepHeader.text = getString(R.string.setup_step1_header)
                setupTitle.text = getString(R.string.setup_step1_title)
                setupStatus.text = if (st.hasSdkToken) {
                    getString(R.string.setup_step1_registered, st.sdkTokenMasked, st.sdkTokenFingerprint)
                } else {
                    getString(R.string.setup_step1_prompt)
                }
                if (st.hasSdkToken) {
                    setupPrimaryBtn.text = getString(R.string.setup_step1_next)
                    setupPrimaryBtn.setOnClickListener { EchoMuseRuntime.openSetupStep(2) }
                    setupSecondaryBtn.visibility = View.VISIBLE
                    setupSecondaryBtn.text = getString(R.string.settings_action_change)
                    setupSecondaryBtn.setOnClickListener { showTokenInputDialog() }
                } else {
                    setupPrimaryBtn.text = getString(R.string.setup_step1_enter_on_screen)
                    setupPrimaryBtn.setOnClickListener { showTokenInputDialog() }
                    setupSecondaryBtn.visibility = View.GONE
                }

                setupHelpTitle.text = getString(R.string.setup_step1_help_title)
                setupHelp.text = getString(R.string.setup_step1_help_body)
            }
            2 -> {
                setupStepHeader.text = getString(R.string.setup_step2_header)
                setupTitle.text = "${st.bleName}"
                if (st.pairingWindowOpen) {
                    val mm = st.pairingRemainingSec / 60
                    val ss = st.pairingRemainingSec % 60
                    setupStatus.text = getString(R.string.setup_step2_open_status, mm, ss, st.pairingStatusText)
                    setupPrimaryBtn.text = getString(R.string.setup_step2_stop)

                    setupPrimaryBtn.setOnClickListener { EchoMuseRuntime.stopBlePairing() }
                } else {
                    setupStatus.text = st.pairingStatusText.ifEmpty {
                        if (st.needsPairingRepair) getString(R.string.setup_step2_repair_notice)
                        else getString(R.string.setup_step2_idle_notice)
                    }
                    setupPrimaryBtn.text = getString(
                        if (st.isPaired || st.needsPairingRepair) R.string.setup_step2_start_repair else R.string.setup_step2_start,
                    )
                    setupPrimaryBtn.setOnClickListener { EchoMuseRuntime.startBlePairing(force = st.isPaired) }
                }
                setupSecondaryBtn.visibility = View.VISIBLE
                setupSecondaryBtn.text = getString(R.string.setup_step2_back_token)
                setupSecondaryBtn.setOnClickListener {
                    EchoMuseRuntime.stopBlePairing()
                    EchoMuseRuntime.openSetupStep(1)
                }

                setupHelpTitle.text = getString(R.string.setup_step2_help_title)
                setupHelp.text = getString(R.string.setup_step2_help_body)
            }
            else -> {
                setupStepHeader.text = getString(R.string.setup_step3_header)
                setupTitle.text = getString(R.string.setup_step3_title, st.museName)
                setupStatus.text = getString(R.string.setup_step3_status, st.nodeId, st.linkStatusText)
                setupPrimaryBtn.text = getString(R.string.setup_step3_start)

                setupPrimaryBtn.setOnClickListener { EchoMuseRuntime.openSetupStep(null) }
                setupSecondaryBtn.visibility = View.GONE

                setupHelpTitle.text = getString(R.string.setup_step3_help_title)
                setupHelp.text = getString(R.string.setup_step3_help_body)
            }
        }
    }

    private fun renderSettings(st: EchoMuseUiState) {
        fun TextView.selectOption(selected: Boolean) {
            if (tag == selected) return
            tag = selected
            isSelected = selected
            setTextColor(if (selected) ink else Color.WHITE)
            background = if (selected) roundedBg(mint, 24f) else roundedBg(0x12FFFFFF, 24f, 0x2BFFFFFF, 1)
        }
        val selectedChat = st.chats?.selected
        chatButton.text = when (selectedChat) {
            null -> getString(R.string.settings_chat_load_error)
            ChatTargets.MAIN -> getString(R.string.chat_main) + "  ▾"
            else -> selectedChat + "  ▾"
        }
        chatButton.isEnabled = st.isPaired && st.chats != null
        wakeSwitch.isChecked = st.wakeWordEnabled
        sensitivityButton.text = (st.wakeTuning.thresholdPercent?.let { wakeThresholdLabel(it) }
            ?: getString(wakePresetLabel(st.wakeTuning.preset))) + "  ›"
        modeButtons.forEachIndexed { i, button -> button.selectOption((i == 1) == st.videoCallEnabled) }
        tokenStatus.text = if (st.hasSdkToken) getString(R.string.settings_token_registered) else getString(R.string.settings_token_unregistered)
        pairStatus.text = st.bleName + " • " + if (st.isPaired) st.linkStatusText else getString(R.string.settings_pair_disconnected)
    }

    private fun stillCacheKey(assets: AvatarAssets): String? {
        val file = assets.stillFile?.takeIf { it.isFile } ?: return null
        return "${assets.ownerKey}|${file.absolutePath}|${assets.revision}|${assets.stillVersion}|${file.lastModified()}|${file.length()}"
    }

    private fun ensureStillBitmapLoaded(assets: AvatarAssets) {
        val key = stillCacheKey(assets)
        if (key == loadedStillKey) return
        loadedStillKey = key
        val path = assets.stillFile?.takeIf { it.isFile }?.absolutePath
        loadedStillBitmap = if (path != null) {
            try {
                BitmapFactory.decodeFile(path)
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
    }

    private fun avatarVideo() = TextureView(this).apply {
        visibility = View.GONE
        isOpaque = false
        val view = this
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                if (resumed && view.isShown) renderState(EchoMuseRuntime.state.value)
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                if (view === clipTarget) clipPlayer?.let { applyAspectFitMatrix(view, it.videoWidth, it.videoHeight) }
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                if (view === clipTarget) releaseClip()
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    private fun showClip(view: TextureView, file: File?, assets: AvatarAssets) {
        view.visibility = if (file == null) View.GONE else View.VISIBLE
        if (view === clipTarget && playingClip == file && playingAssets == assets) return
        releaseClip()
        if (!resumed || file == null) return
        val texture = view.surfaceTexture ?: return
        val player = MediaPlayer()
        clipPlayer = player
        clipTarget = view
        playingClip = file
        playingAssets = assets
        try {
            player.setDataSource(file.absolutePath)
            val surface = Surface(texture)
            try {
                player.setSurface(surface)
            } finally {
                surface.release()
            }
            player.setVolume(0f, 0f)
            player.isLooping = true
            player.setOnVideoSizeChangedListener { mp, w, h ->
                if (mp === clipPlayer) applyAspectFitMatrix(view, w, h)
            }
            player.setOnPreparedListener { if (it === clipPlayer) it.start() }
            player.setOnErrorListener { mp, _, _ ->
                if (mp === clipPlayer) releaseClip()
                true
            }
            player.prepareAsync()
        } catch (_: Exception) {
            releaseClip()
        }
    }

    private fun releaseClip() {
        val player = clipPlayer
        clipPlayer = null
        clipTarget = null
        playingClip = null
        playingAssets = null
        player?.release()
    }

    private fun applyAspectFitMatrix(view: TextureView, videoW: Int, videoH: Int) {
        val vw = view.width.toFloat()
        val vh = view.height.toFloat()
        if (vw <= 0f || vh <= 0f || videoW <= 0 || videoH <= 0) return
        val videoAspect = videoW.toFloat() / videoH.toFloat()
        val viewAspect = vw / vh
        val scaleX: Float
        val scaleY: Float
        if (videoAspect > viewAspect) {
            scaleX = 1f
            scaleY = viewAspect / videoAspect
        } else {
            scaleX = videoAspect / viewAspect
            scaleY = 1f
        }
        val m = Matrix()
        m.setScale(scaleX, scaleY, vw / 2f, vh / 2f)
        view.setTransform(m)
    }

    private fun roundedOutline(radiusPx: Float): ViewOutlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }

    private fun roundedBg(
        fillColor: Int,
        radiusPx: Float,
        strokeColor: Int = 0,
        strokeWidthPx: Int = 0,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(fillColor)
        if (strokeWidthPx > 0) setStroke(strokeWidthPx, strokeColor)
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
}
