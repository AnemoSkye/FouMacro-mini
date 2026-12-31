package com.foumacro.mini.vk

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private enum class AppMode { WELCOME, SCAN, PAIRED, DEMO }

    private lateinit var rootLayout: FrameLayout
    private lateinit var surfaceView: VulkanWeatherSurfaceView
    private lateinit var glassSync: LiquidGlassSync

    // Home Lock Screen layers
    private lateinit var homeScroll: RubberBandScrollView
    private lateinit var lockCanvas: LinearLayout
    private lateinit var subtitleZone: FrameLayout
    private lateinit var subtitleText: VulkanOverlayTextView
    private lateinit var clockZone: FrameLayout
    private lateinit var heroClock: VulkanOverlayTextView
    private lateinit var clockResizeHandle: ClockResizeHandleView
    private lateinit var dashRow: LinearLayout
    private lateinit var widgetZone: FrameLayout
    private lateinit var widgetsView: TelemetryWidgetsView
    private lateinit var editHintPill: TextView
    private lateinit var editHintSpec: LiquidGlassSync.GlassSpec

    // Phase 4 screens & tabs
    private lateinit var farmTabView: FarmTabView
    private lateinit var settingsTabView: SettingsTabView
    private lateinit var welcomeOverlay: WelcomeOverlayView
    private lateinit var qrScannerView: QrScannerView

    // Chrome overlays
    private lateinit var pcPill: ExpandingPcPillView
    private lateinit var editHeader: LinearLayout
    private lateinit var resetPillSpec: LiquidGlassSync.GlassSpec
    private lateinit var morphFab: MorphingFabDockView
    private lateinit var floatingNav: FloatingNavbarView
    private lateinit var sheetHost: FrostedSheetHost

    // Fonts
    private lateinit var fontRegular: Typeface
    private lateinit var fontMedium: Typeface
    private lateinit var fontBold: Typeface
    private lateinit var fontClock: Typeface
    private lateinit var sfProTallMorpher: SfProTallMorpher

    // App State
    private var appMode = AppMode.WELCOME
    private var pair: PairConfig? = null
    private var online = false
    private var apiError = ""
    private var settings = SettingsPayload()
    private var lockCfg = LockScreenModel.DEFAULT_CONFIG
    private var status = LockScreenModel.demoStatus()
    private var preview = PreviewState()
    private var autoCloudRegime = "CIRRUS"
    private var activeTab = "home"
    private var editMode = false
    private var resizingClock = false
    private var selectedWidgetIdx: Int? = null
    private var currentTheme = BiomeTheme.forScene("NORMAL", "Daytime")
    private var topInsetPx = 0
    private var bottomInsetPx = 0
    private var pcPillDepth = 0f
    private var sheetDepth = 0f
    private var lastSubtitleStr = ""
    private var lastClockText = ""
    private var lastStatsLine = "Demo · Vulkan 1.1 Engine"
    private var weatherPreviewUnlocked = false
    private var weatherEffectsEnabled = true

    // Continuous 24h day/night cycle & Welcome real-world clock refresh
    private var cycleSolarDeg = 56f
    private var lastPushedCycleDeg = Float.NaN
    private var lastCyclePhase = ""
    private var welcomeClockAccumMs = 0L

    // Real-time monotonic anchors (anti-jump smoothing for durations & 5 min/s Sol's RNG clock)
    private var liveAnchorMs = 0L
    private var anchorRunningS = 0.0
    private var anchorWorkingS = 0.0
    private var anchorBiomeElapsedS = 0.0
    private var anchorBiomeRemainingS = 0.0
    private var anchorHasBiomeDuration = false
    private var anchorClockMins = Double.NaN
    private var clockRateMinsPerSec = SOLS_MINS_PER_REAL_S
    private var pendingClockMins = Double.NaN
    private var pendingClockAtMs = 0L
    private var lastDisplayedRunningS = -1L
    private var lastDisplayedWorkingS = -1L
    private var lastDisplayedBiomeElapsedS = -1L
    private var lastDisplayedBiomeRemainingS = -1L
    private var lastDisplayedClock = ""
    private var lastDisplayedPhase = ""
    private var lastStatsUpdateMs = 0L
    private var lastSolarPushMs = 0L

    // Springs
    private val editSpring = SpringValue.smooth(0f)
    private val clockHeightSpring = SpringValue.smooth(224f)
    private val depthSpring = SpringValue.smooth(0f)
    private val entranceSpring = SpringValue.smooth(0f)

    // Tickers
    private val statsBuf = FloatArray(5)
    private val uiHandler = Handler(Looper.getMainLooper())
    private var cloudRollCounter = 0

    private val density: Float get() = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()
    private fun dpf(v: Float): Float = v * density

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        qrScannerView.setPermissionGranted(granted)
    }

    private fun resolveSolarMinutes(st: MacroStatus): Double {
        val parsed = LockScreenModel.parseGameClockMinutes(st.gameClock)
        if (parsed != null) return parsed.toDouble()
        if (!st.solarDeg.isNaN() && st.solarDeg.isFinite()) {
            val unwrapped = if (st.solarPm) 180f - st.solarDeg else st.solarDeg
            val mins = ((unwrapped / 15.0) + 6.0) * 60.0
            return ((mins % 1440.0) + 1440.0) % 1440.0
        }
        return Double.NaN
    }

    private fun applyPolledStatus(st: MacroStatus) {
        val nowMs = SystemClock.elapsedRealtime()
        val prev = status
        val hadAnchor = liveAnchorMs > 0L
        val dtS = if (hadAnchor) ((nowMs - liveAnchorMs).coerceAtLeast(0L)) / 1000.0 else 0.0
        val sameRunning = hadAnchor && prev.state == "running" && st.state == "running"
        val sameBiome = sameRunning && prev.biome.equals(st.biome, ignoreCase = true)

        val nextRunning = if (sameRunning) {
            val live = anchorRunningS + dtS
            val srv = st.runningS.toDouble()
            if (kotlin.math.abs(srv - live) <= 2.5) kotlin.math.max(live, live + (srv - live) * 0.25) else srv
        } else {
            st.runningS.toDouble()
        }

        val nextWorking = if (sameRunning) {
            val live = anchorWorkingS + dtS
            val srv = st.report.workingS.toDouble()
            if (kotlin.math.abs(srv - live) <= 2.5) kotlin.math.max(live, live + (srv - live) * 0.25) else srv
        } else {
            st.report.workingS.toDouble()
        }

        val nextBiomeElapsed = if (sameBiome) {
            val live = anchorBiomeElapsedS + dtS
            val srv = st.biomeElapsedS.toDouble()
            if (kotlin.math.abs(srv - live) <= 2.5) kotlin.math.max(live, live + (srv - live) * 0.25) else srv
        } else {
            st.biomeElapsedS.toDouble()
        }

        val hasRem = st.biomeRemainingS > 0L
        val nextBiomeRemaining = if (sameBiome && anchorHasBiomeDuration && hasRem) {
            val live = (anchorBiomeRemainingS - dtS).coerceAtLeast(0.0)
            val srv = st.biomeRemainingS.toDouble()
            if (kotlin.math.abs(srv - live) <= 2.5) kotlin.math.min(live, live + (srv - live) * 0.25).coerceAtLeast(0.0) else srv
        } else {
            st.biomeRemainingS.toDouble()
        }

        val srvClockMins = resolveSolarMinutes(st)
        val nextClockMins = if (!srvClockMins.isNaN() && hadAnchor && !anchorClockMins.isNaN() &&
            prev.state != "terminated" && st.state != "terminated"
        ) {
            val liveMins = ((anchorClockMins + dtS * clockRateMinsPerSec) % 1440.0 + 1440.0) % 1440.0
            var dMins = srvClockMins - liveMins
            while (dMins > 720.0) dMins -= 1440.0
            while (dMins <= -720.0) dMins += 1440.0
            if (dMins in -45.0..45.0) {
                pendingClockMins = Double.NaN
                when {
                    dMins < -1.0 -> {
                        // Never reverse! Smoothly slow down so the game clock catches up.
                        clockRateMinsPerSec = (SOLS_MINS_PER_REAL_S + dMins * 0.12).coerceIn(2.2, SOLS_MINS_PER_REAL_S)
                        liveMins
                    }
                    dMins > 1.0 -> {
                        clockRateMinsPerSec = (SOLS_MINS_PER_REAL_S + dMins * 0.08).coerceIn(SOLS_MINS_PER_REAL_S, 6.5)
                        ((liveMins + dMins * 0.30) % 1440.0 + 1440.0) % 1440.0
                    }
                    else -> {
                        clockRateMinsPerSec = SOLS_MINS_PER_REAL_S
                        liveMins
                    }
                }
            } else {
                // Big jump (> 45m): require 2 consistent polls before resyncing (guards OCR glitches).
                if (!pendingClockMins.isNaN()) {
                    val pElapsedS = ((nowMs - pendingClockAtMs).coerceAtLeast(0L)) / 1000.0
                    val pExpected = ((pendingClockMins + pElapsedS * SOLS_MINS_PER_REAL_S) % 1440.0 + 1440.0) % 1440.0
                    var pDiff = srvClockMins - pExpected
                    while (pDiff > 720.0) pDiff -= 1440.0
                    while (pDiff <= -720.0) pDiff += 1440.0
                    if (kotlin.math.abs(pDiff) <= 20.0) {
                        clockRateMinsPerSec = SOLS_MINS_PER_REAL_S
                        pendingClockMins = Double.NaN
                        srvClockMins
                    } else {
                        pendingClockMins = srvClockMins
                        pendingClockAtMs = nowMs
                        liveMins
                    }
                } else {
                    pendingClockMins = srvClockMins
                    pendingClockAtMs = nowMs
                    liveMins
                }
            }
        } else {
            clockRateMinsPerSec = SOLS_MINS_PER_REAL_S
            pendingClockMins = Double.NaN
            srvClockMins
        }

        liveAnchorMs = nowMs
        anchorRunningS = nextRunning
        anchorWorkingS = nextWorking
        anchorBiomeElapsedS = nextBiomeElapsed
        anchorBiomeRemainingS = nextBiomeRemaining
        anchorHasBiomeDuration = hasRem
        anchorClockMins = nextClockMins

        val dispClock = if (!nextClockMins.isNaN()) {
            val m = nextClockMins.toInt() % 1440
            String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
        } else {
            st.gameClock
        }
        val dispPhase = if (!nextClockMins.isNaN()) {
            LockScreenModel.phaseForUnwrappedDeg(LockScreenModel.unwrappedDegFromExactMinutes(nextClockMins))
        } else {
            st.gameTime
        }

        status = st.copy(
            runningS = nextRunning.toLong(),
            biomeElapsedS = nextBiomeElapsed.toLong(),
            biomeRemainingS = nextBiomeRemaining.toLong(),
            gameClock = dispClock,
            gameTime = dispPhase,
            report = st.report.copy(workingS = nextWorking.toLong()),
        )
        lastDisplayedRunningS = status.runningS
        lastDisplayedWorkingS = status.report.workingS
        lastDisplayedBiomeElapsedS = status.biomeElapsedS
        lastDisplayedBiomeRemainingS = status.biomeRemainingS
        lastDisplayedClock = dispClock
        lastDisplayedPhase = dispPhase
    }

    private val liveTicker = object : Runnable {
        override fun run() {
            val nowMs = SystemClock.elapsedRealtime()
            if (appMode == AppMode.WELCOME) {
                if (nowMs - welcomeClockAccumMs >= 10_000L) {
                    welcomeClockAccumMs = nowMs
                    syncWeatherToVulkan()
                }
            }

            if (appMode == AppMode.PAIRED && online && liveAnchorMs > 0L) {
                val dtS = ((nowMs - liveAnchorMs).coerceAtLeast(0L)) / 1000.0
                val isRunning = status.state == "running"
                val nextRun = if (isRunning) (anchorRunningS + dtS).toLong() else status.runningS
                val nextWork = if (isRunning) (anchorWorkingS + dtS).toLong() else status.report.workingS
                val nextBiomeEl = if (isRunning) (anchorBiomeElapsedS + dtS).toLong() else status.biomeElapsedS
                val nextBiomeRem = if (isRunning && anchorHasBiomeDuration) {
                    (anchorBiomeRemainingS - dtS).coerceAtLeast(0.0).toLong()
                } else {
                    status.biomeRemainingS
                }
                var nextClock = status.gameClock
                var nextPhase = status.gameTime
                if (!anchorClockMins.isNaN() && !preview.enabled && status.state != "terminated") {
                    val liveMins = ((anchorClockMins + dtS * clockRateMinsPerSec) % 1440.0 + 1440.0) % 1440.0
                    val m = liveMins.toInt() % 1440
                    nextClock = String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
                    nextPhase = LockScreenModel.phaseForUnwrappedDeg(LockScreenModel.unwrappedDegFromExactMinutes(liveMins))
                }
                val secChanged = nextRun != lastDisplayedRunningS ||
                    nextWork != lastDisplayedWorkingS ||
                    nextBiomeEl != lastDisplayedBiomeElapsedS ||
                    nextBiomeRem != lastDisplayedBiomeRemainingS
                val timeChanged = nextClock != lastDisplayedClock || nextPhase != lastDisplayedPhase
                if (secChanged || timeChanged) {
                    status = status.copy(
                        runningS = nextRun,
                        biomeElapsedS = nextBiomeEl,
                        biomeRemainingS = nextBiomeRem,
                        gameClock = nextClock,
                        gameTime = nextPhase,
                        report = status.report.copy(workingS = nextWork),
                    )
                    lastDisplayedRunningS = nextRun
                    lastDisplayedWorkingS = nextWork
                    lastDisplayedBiomeElapsedS = nextBiomeEl
                    lastDisplayedBiomeRemainingS = nextBiomeRem
                    lastDisplayedClock = nextClock
                    lastDisplayedPhase = nextPhase
                    if (timeChanged || nowMs - lastSolarPushMs >= 500L) {
                        lastSolarPushMs = nowMs
                        syncWeatherToVulkan()
                    }
                    refreshLockScreenUi(rebuildWidgets = !editMode)
                }
            } else if (appMode == AppMode.DEMO && status.state == "running") {
                if (liveAnchorMs <= 0L) {
                    liveAnchorMs = nowMs
                    anchorRunningS = status.runningS.toDouble()
                    anchorWorkingS = status.report.workingS.toDouble()
                    anchorBiomeElapsedS = status.biomeElapsedS.toDouble()
                    anchorBiomeRemainingS = status.biomeRemainingS.toDouble()
                    anchorHasBiomeDuration = status.biomeRemainingS > 0L
                    anchorClockMins = (LockScreenModel.parseGameClockMinutes(status.gameClock) ?: (9 * 60 + 30)).toDouble()
                }
                val dtS = ((nowMs - liveAnchorMs).coerceAtLeast(0L)) / 1000.0
                val nextRun = (anchorRunningS + dtS).toLong()
                val nextWork = (anchorWorkingS + dtS).toLong()
                val nextBiomeEl = (anchorBiomeElapsedS + dtS).toLong()
                var nextClock = status.gameClock
                var nextPhase = status.gameTime
                if (!preview.enabled && !anchorClockMins.isNaN()) {
                    val liveMins = ((anchorClockMins + dtS * SOLS_MINS_PER_REAL_S) % 1440.0 + 1440.0) % 1440.0
                    val m = liveMins.toInt() % 1440
                    nextClock = String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
                    nextPhase = LockScreenModel.phaseForUnwrappedDeg(LockScreenModel.unwrappedDegFromExactMinutes(liveMins))
                }
                val changed = nextRun != lastDisplayedRunningS || nextClock != lastDisplayedClock || nextPhase != lastDisplayedPhase
                if (changed) {
                    status = status.copy(
                        runningS = nextRun,
                        biomeElapsedS = nextBiomeEl,
                        gameClock = nextClock,
                        gameTime = nextPhase,
                        report = status.report.copy(workingS = nextWork),
                    )
                    lastDisplayedRunningS = nextRun
                    lastDisplayedWorkingS = nextWork
                    lastDisplayedBiomeElapsedS = nextBiomeEl
                    lastDisplayedClock = nextClock
                    lastDisplayedPhase = nextPhase
                    cloudRollCounter++
                    if (cloudRollCounter >= 240 && !preview.enabled) {
                        cloudRollCounter = 0
                        autoCloudRegime = LockScreenModel.rollWeightedCloudRegime()
                    }
                    if (!preview.enabled) syncWeatherToVulkan()
                    refreshLockScreenUi(rebuildWidgets = !editMode)
                }
            }

            // Update live Vulkan stats inside expanded PC Pill header (1 Hz)
            if (nowMs - lastStatsUpdateMs >= 1000L) {
                lastStatsUpdateMs = nowMs
                VulkanWeatherEngine.getStats(statsBuf)
                val fps = statsBuf[0].toInt()
                val ms = statsBuf[1]
                val draws = statsBuf[2].toInt()
                val prefix = if (appMode == AppMode.DEMO) {
                    "Demo"
                } else if (FouMacroApi.isHttpsUrl(FouMacroApi.displayEndpoint(pair))) {
                    "HTTPS"
                } else {
                    "LAN"
                }
                lastStatsLine = String.format(
                    Locale.US, "%s · %d FPS · %.1fms · %d draws · %s",
                    prefix, fps, ms, draws, VulkanWeatherEngine.getGpuName(),
                )
                pcPill.setConnectionDetail(lastStatsLine)
            }

            uiHandler.postDelayed(this, 250L)
        }
    }

    private val statusPoller = object : Runnable {
        override fun run() {
            val activePair = pair
            if (appMode == AppMode.PAIRED && activePair != null) {
                FouMacroApi.fetchStatus(activePair) { res ->
                    if (appMode != AppMode.PAIRED || pair != activePair) return@fetchStatus
                    res.onSuccess { st ->
                        applyPolledStatus(st)
                        online = true
                        apiError = ""
                        syncWeatherToVulkan()
                        refreshLockScreenUi(rebuildWidgets = !editMode)
                        refreshSecondaryTabs()
                    }.onFailure { e ->
                        online = false
                        apiError = if (e is ApiException && e.httpStatus == 401) {
                            "Phone was unpaired on the PC. Tap Unpair in Settings."
                        } else {
                            e.message ?: "Cannot reach your PC."
                        }
                        refreshLockScreenUi(rebuildWidgets = false)
                        refreshSecondaryTabs()
                    }
                }
                uiHandler.postDelayed(this, 2500L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        window.attributes.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES

        loadFonts()
        lockCfg = LockScreenModel.loadConfig(this)
        clockHeightSpring.snap(lockCfg.clockHeightDp.coerceIn(120f, 345f))
        weatherPreviewUnlocked = getSharedPreferences("foumacro_dev_v1", MODE_PRIVATE)
            .getBoolean("weather_preview_unlocked", false)
        weatherEffectsEnabled = getSharedPreferences("foumacro_app_v1", MODE_PRIVATE)
            .getBoolean("weather_effects_enabled", true)

        VulkanWeatherEngine.initialize(this)
        VulkanWeatherEngine.setWeatherEffectsEnabled(weatherEffectsEnabled)

        rootLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0B1324"))
        }

        // Layer 0: Native Vulkan 1.1 SurfaceView (Weather + Compute Blur + Edge Blur + Clock + Glass)
        surfaceView = VulkanWeatherSurfaceView(this).apply {
            onSurfaceRecreated = {
                heroClock.invalidateMask()
                subtitleText.invalidateMask()
            }
        }
        rootLayout.addView(
            surfaceView,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )

        glassSync = LiquidGlassSync(rootLayout, maxSurfaces = 32)

        buildHomeLockScreen()
        buildFarmAndSettingsTabs()
        buildEditHeader()
        buildFabAndNavbar()
        buildPcPill()
        buildSheetHost()
        buildWelcomeAndScanner()

        // Safe-area insets (IME-aware for Welcome manual pairing inputs)
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            topInsetPx = bars.top + dp(10f)
            bottomInsetPx = bars.bottom

            pcPill.setTopInsetPx(topInsetPx)
            (editHeader.layoutParams as FrameLayout.LayoutParams).topMargin = topInsetPx
            lockCanvas.setPadding(dp(24f), topInsetPx + dp(68f), dp(24f), bars.bottom + dp(200f))
            (floatingNav.layoutParams as FrameLayout.LayoutParams).bottomMargin = bars.bottom + dp(14f)
            (morphFab.layoutParams as FrameLayout.LayoutParams).bottomMargin = bars.bottom + dp(94f)
            sheetHost.setBottomInsetPx(bars.bottom)
            farmTabView.setInsets(topInsetPx, bars.bottom)
            settingsTabView.setInsets(topInsetPx, bars.bottom)
            welcomeOverlay.setInsets(bars.top, maxOf(bars.bottom, ime.bottom))
            qrScannerView.setInsets(bars.top, bars.bottom)

            editHeader.requestLayout()
            lockCanvas.requestLayout()
            floatingNav.requestLayout()
            morphFab.requestLayout()
            insets
        }

        // Smart back navigation: Sheet -> PC Pill -> Scanner -> Customize Mode -> Exit
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    sheetHost.isOpen() -> sheetHost.dismiss()
                    pcPill.isExpanded() -> pcPill.collapse()
                    appMode == AppMode.SCAN -> setAppMode(if (pair != null) AppMode.PAIRED else AppMode.WELCOME)
                    editMode -> exitEditMode()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })

        // Drive all Apple springs + unified Vulkan depth blur every VSync frame
        glassSync.setOnFrameHook { dt ->
            val sDepth = sheetHost.stepAndSync(dt)
            sheetDepth = sDepth

            pcPill.setDepthFade((1f - sheetDepth * 1.95f).coerceIn(0f, 1f))
            pcPill.stepAndSync(dt)

            val targetDepth = maxOf(pcPillDepth, sheetDepth)
            depthSpring.target = targetDepth
            val curDepth = depthSpring.step(dt).coerceIn(0f, 1f)
            VulkanWeatherEngine.setDepthBlur(curDepth)

            val ent = entranceSpring.step(dt).coerceIn(0f, 1f)
            val editP = editSpring.step(dt).coerceIn(0f, 1f)
            val clkH = if (resizingClock) clockHeightSpring.target else clockHeightSpring.step(dt)
            val baseFade = (1f - curDepth * 1.85f).coerceIn(0f, 1f)

            // Smooth Hero Clock height (live 1:1 when dragging handle, spring otherwise)
            val targetClkHPx = dp(clkH).coerceAtLeast(dp(120f))
            if (clockZone.layoutParams.height != targetClkHPx) {
                clockZone.layoutParams = (clockZone.layoutParams as LinearLayout.LayoutParams).apply { height = targetClkHPx }
                clockZone.requestLayout()
            }

            // Combined recession scale: Depth Blur (0.955x) * Customize Mode (0.93x)
            val depthRecede = 1f - curDepth * 0.045f
            val editRecede = 1f - editP * 0.07f
            val canvasScale = depthRecede * editRecede
            homeScroll.alpha = ent * baseFade
            homeScroll.translationY = dpf(14f) * (1f - ent)
            farmTabView.alpha = baseFade
            settingsTabView.alpha = baseFade
            lockCanvas.scaleX = canvasScale
            lockCanvas.scaleY = canvasScale
            lockCanvas.translationY = dpf(10f) * editP

            // Customize header glides down cleanly as PC Pill slides up
            editHeader.alpha = editP * baseFade
            editHeader.translationY = -dpf(20f) * (1f - editP)
            editHeader.visibility = if (editP > 0.01f && (appMode == AppMode.DEMO || appMode == AppMode.PAIRED)) View.VISIBLE else View.GONE

            // Hint pill & resize handle fade softly in edit mode
            editHintPill.alpha = editP * baseFade
            editHintPill.visibility = if (editP > 0.01f && (appMode == AppMode.DEMO || appMode == AppMode.PAIRED)) View.VISIBLE else View.GONE
            clockResizeHandle.alpha = editP
            clockResizeHandle.visibility = if (editP > 0.01f) View.VISIBLE else View.GONE

            // Sync FAB & navbar slightly receding and fading behind depth blur
            val inApp = (appMode == AppMode.DEMO || appMode == AppMode.PAIRED)
            morphFab.setDepthAlpha(if (inApp) baseFade else 0f)
            floatingNav.setDepthAlpha(if (inApp) baseFade else 0f)
            morphFab.scaleX = 1f - curDepth * 0.03f
            morphFab.scaleY = 1f - curDepth * 0.03f
            floatingNav.scaleX = 1f - curDepth * 0.025f
            floatingNav.scaleY = 1f - curDepth * 0.025f

            if (inApp) {
                morphFab.stepAndSync(dt)
                floatingNav.stepAndSync(dt)
                widgetsView.stepAndSync(dt)
            } else if (appMode == AppMode.WELCOME) {
                welcomeOverlay.stepAndSync(dt)
            }

            // Live 24h cycle driver (1 in-game minute = 1 real second -> 0.25°/s) for Weather Preview
            val runningAutoCycle = inApp && preview.enabled && preview.autoCycle
            if (runningAutoCycle) {
                cycleSolarDeg = LockScreenModel.wrapSolarDeg(cycleSolarDeg + 0.25f * dt)
                if (lastPushedCycleDeg.isNaN() || kotlin.math.abs(cycleSolarDeg - lastPushedCycleDeg) >= 0.04f) {
                    lastPushedCycleDeg = cycleSolarDeg
                    val phase = LockScreenModel.phaseForUnwrappedDeg(cycleSolarDeg)
                    val b = currentContext().effectiveBiome
                    VulkanWeatherEngine.setWeatherState(b, phase, cycleSolarDeg, preview.cloudStyle)
                    if (phase != lastCyclePhase) {
                        lastCyclePhase = phase
                        syncWeatherToVulkan()
                        refreshLockScreenUi(rebuildWidgets = false)
                    }
                }
            }
        }

        setContentView(rootLayout)

        // Hydrate saved PC pairing if present
        val savedPair = FouMacroApi.loadPair(this)
        if (savedPair != null) {
            pair = savedPair
            setAppMode(AppMode.PAIRED)
        } else {
            setAppMode(AppMode.WELCOME)
        }
        syncWeatherToVulkan()
    }

    private fun buildHomeLockScreen() {
        homeScroll = RubberBandScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(36f))
            clipChildren = false
            clipToPadding = false
        }

        lockCanvas = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24f), dp(104f), dp(24f), dp(210f))
            clipChildren = false
            clipToPadding = false
            isLongClickable = true
            setOnLongClickListener {
                if (!editMode) enterEditMode()
                true
            }
        }

        // Zone 1: Customizable Top Subtitle (Vulkan Slot 1)
        subtitleZone = FrameLayout(this).apply {
            setPadding(dp(6f), dp(3f), dp(6f), dp(3f))
            setOnClickListener { if (editMode) openTopPicker() }
            setOnLongClickListener { if (!editMode) enterEditMode(); true }
        }
        SpringTouch.attach(subtitleZone, 0.96f)
        subtitleText = VulkanOverlayTextView(this, VulkanWeatherEngine.TEXT_SLOT_SUBTITLE).apply {
            typeface = fontMedium
            textSizeSp = 19f
            autoFitWidth = true
            edgeToEdge = false
            glassRim = false
            overlayStrength = 0.62f
            shadowStrength = 0.24f
        }
        subtitleZone.addView(subtitleText, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(30f), Gravity.CENTER))
        glassSync.addTextLayer(subtitleText)
        lockCanvas.addView(
            subtitleZone,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )

        // Zone 2: Navbar-Aligned Resizable Variable-Font Liquid Glass Hero Clock (Vulkan Slot 0)
        clockZone = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            setOnClickListener { if (editMode) openClockPicker() }
            setOnLongClickListener { if (!editMode) enterEditMode(); true }
        }
        SpringTouch.attach(clockZone, 0.97f)
        heroClock = VulkanOverlayTextView(this, VulkanWeatherEngine.TEXT_SLOT_CLOCK).apply {
            typeface = fontClock
            sfProTallMorpher = this@MainActivity.sfProTallMorpher
            textSizeSp = 210f
            autoFitWidth = true
            edgeToEdge = true
            glassRim = true
            tightClockKerning = true
            refractionStrength = 1.15f
            shadowStrength = 0.16f
        }
        clockZone.addView(heroClock, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        glassSync.addTextLayer(heroClock)

        // Iconic iOS 27 bottom-right corner drag handle to morph clock height cleanly
        clockResizeHandle = ClockResizeHandleView(this).apply {
            alpha = 0f
            visibility = View.GONE
            onResizeStart = {
                resizingClock = true
                heroClock.liveResizeMode = true
            }
            onResizeDeltaPx = { dyPx ->
                val dyDp = dyPx / density
                val nextH = (lockCfg.clockHeightDp + dyDp).coerceIn(120f, 345f)
                lockCfg = lockCfg.copy(clockHeightDp = nextH)
                clockHeightSpring.snap(nextH)
                heroClock.invalidateMask()
            }
            onResizeEnd = {
                resizingClock = false
                heroClock.liveResizeMode = false
                val snappedPreset = when {
                    lockCfg.clockHeightDp < 185f -> "compact"
                    lockCfg.clockHeightDp > 268f -> "tall"
                    else -> "standard"
                }
                lockCfg = lockCfg.copy(clockSize = snappedPreset)
                LockScreenModel.saveConfig(this@MainActivity, lockCfg)
            }
        }
        clockZone.addView(
            clockResizeHandle,
            FrameLayout.LayoutParams(dp(48f), dp(48f), Gravity.BOTTOM or Gravity.END).apply {
                marginEnd = -dp(6f)
                bottomMargin = -dp(6f)
            },
        )

        // Terminated double-dash bars matching stock iOS weather loading state
        dashRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        repeat(2) { i ->
            val bar = View(this).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dpf(8f)
                    setColor(Color.argb(185, 235, 245, 255))
                    setStroke(dp(1f), Color.argb(210, 255, 255, 255))
                }
            }
            dashRow.addView(bar, LinearLayout.LayoutParams(dp(78f), dp(16f)).apply { if (i == 1) marginStart = dp(26f) })
        }
        clockZone.addView(dashRow, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        // Fixed width aligned precisely with floatingNav (24dp parent pad + 6dp = 30dp each side!)
        val clockLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(lockCfg.clockHeightDp)).apply {
            marginStart = dp(6f)
            marginEnd = dp(6f)
            topMargin = dp(2f)
        }
        lockCanvas.addView(clockZone, clockLp)

        // Zone 3: Customizable 4-Unit Telemetry Widget Dock (17 widgets + Drag-and-Drop!)
        widgetZone = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(0, dp(4f), 0, dp(4f))
        }
        widgetsView = TelemetryWidgetsView(this, fontRegular, fontMedium, fontBold, glassSync).apply {
            onSelectEditSlot = { idx -> handleSelectEditSlot(idx) }
            onRemoveAt = { idx -> handleRemoveWidgetAt(idx) }
            onReorderWidgets = { nextIds ->
                lockCfg = lockCfg.copy(widgets = nextIds)
                LockScreenModel.saveConfig(this@MainActivity, lockCfg)
            }
            onOpenGallery = { openWidgetGallery() }
            onOpenHistory = { openWeatherHistory() }
            onOpenReport = { openSessionReport() }
        }
        widgetZone.addView(
            widgetsView,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL),
        )
        lockCanvas.addView(
            widgetZone,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8f)
            },
        )

        // Customize mode hint pill
        editHintPill = TextView(this).apply {
            text = "Drag widgets to reorder  ·  Drag clock corner to resize"
            typeface = fontMedium
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.argb(242, 255, 255, 255))
            gravity = Gravity.CENTER
            setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
            alpha = 0f
            visibility = View.GONE
        }
        lockCanvas.addView(
            editHintPill,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(14f)
            },
        )
        editHintSpec = glassSync.add(
            LiquidGlassSync.GlassSpec(
                view = editHintPill,
                cornerRadiusDp = 999f,
                tintColor = currentTheme.pillTint,
                borderColor = currentTheme.pillBorder,
                overlayAlpha = 0.08f,
                refractionStrength = 0f,
                specularStrength = 0.22f,
                chromaticAberration = 0f,
                shadowStrength = 0.16f,
                zLayer = 0,
            ),
        )

        homeScroll.addView(lockCanvas, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        rootLayout.addView(homeScroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    private fun buildFarmAndSettingsTabs() {
        farmTabView = FarmTabView(this, fontRegular, fontMedium, fontBold, glassSync).apply {
            visibility = View.GONE
            onToggle = { key, value -> handleSettingToggle(key, value) }
            onPreset = { preset -> handleApplyPreset(preset) }
        }
        rootLayout.addView(farmTabView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        settingsTabView = SettingsTabView(this, fontRegular, fontMedium, fontBold, glassSync).apply {
            visibility = View.GONE
            onToggle = { key, value -> handleSettingToggle(key, value) }
            onChangePreview = { next ->
                val turnedOnCycle = next.autoCycle && !preview.autoCycle
                preview = next
                if (turnedOnCycle) {
                    cycleSolarDeg = LockScreenModel.elevationForTimeMode(next.timeMode)
                    lastPushedCycleDeg = Float.NaN
                    lastCyclePhase = ""
                }
                syncWeatherToVulkan()
                refreshLockScreenUi(rebuildWidgets = true)
            }
            onRepair = { setAppMode(AppMode.SCAN) }
            onUnpair = { handleUnpair() }
            onUnlockWeatherPreview = {
                weatherPreviewUnlocked = true
                getSharedPreferences("foumacro_dev_v1", MODE_PRIVATE)
                    .edit()
                    .putBoolean("weather_preview_unlocked", true)
                    .apply()
                pcPill.setWeatherPreviewVisible(true)
            }
        }
        settingsTabView.onToggleWeatherEffects = { enabled ->
            weatherEffectsEnabled = enabled
            getSharedPreferences("foumacro_app_v1", MODE_PRIVATE)
                .edit()
                .putBoolean("weather_effects_enabled", enabled)
                .apply()
            VulkanWeatherEngine.setWeatherEffectsEnabled(enabled)
            syncWeatherToVulkan()
        }
        settingsTabView.setWeatherEffectsEnabled(weatherEffectsEnabled)
        settingsTabView.setWeatherPreviewUnlocked(weatherPreviewUnlocked)
        rootLayout.addView(settingsTabView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    private fun buildEditHeader() {
        editHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            alpha = 0f
            setPadding(dp(20f), 0, dp(20f), 0)
        }

        val resetBtn = TextView(this).apply {
            text = "Reset"
            typeface = fontBold
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(Color.WHITE)
            setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                updateLockCfg { LockScreenModel.DEFAULT_CONFIG }
                selectedWidgetIdx = null
            }
        }
        SpringTouch.attach(resetBtn, 0.93f)

        val titleTv = makeText("Customize", 17f, fontBold, Color.WHITE).apply {
            setShadowLayer(dpf(4f), 0f, dpf(1f), Color.argb(90, 6, 12, 24))
        }

        val doneBtn = TextView(this).apply {
            text = "Done"
            typeface = fontBold
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(Color.parseColor("#0A1020"))
            setPadding(dp(18f), dp(9f), dp(18f), dp(9f))
            background = GradientDrawable().apply {
                cornerRadius = dpf(999f)
                setColor(Color.WHITE)
            }
            elevation = dpf(4f)
            isClickable = true
            isFocusable = true
            setOnClickListener { exitEditMode() }
        }
        SpringTouch.attach(doneBtn, 0.93f)

        editHeader.addView(resetBtn)
        editHeader.addView(titleTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        editHeader.addView(doneBtn)

        rootLayout.addView(
            editHeader,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(48f), Gravity.TOP).apply {
                topMargin = dp(34f)
            },
        )
        resetPillSpec = glassSync.add(
            LiquidGlassSync.GlassSpec(
                view = resetBtn,
                cornerRadiusDp = 999f,
                tintColor = currentTheme.pillTint,
                borderColor = currentTheme.pillBorder,
                overlayAlpha = 0.08f,
                refractionStrength = 0f,
                specularStrength = 0.22f,
                chromaticAberration = 0f,
                shadowStrength = 0.16f,
                zLayer = 1,
            ),
        )
    }

    private fun buildFabAndNavbar() {
        morphFab = MorphingFabDockView(this, fontBold, rootLayout, glassSync).apply {
            setMacroState(MorphingFabDockView.MacroState.RUNNING)
            onStart = { handleMacroAction("start") }
            onPause = { handleMacroAction("stop") }
            onResume = { handleMacroAction("resume") }
            onTerminate = { handleMacroAction("terminate") }
        }
        rootLayout.addView(
            morphFab,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(44f), Gravity.BOTTOM).apply {
                marginStart = dp(36f)
                marginEnd = dp(36f)
                bottomMargin = dp(94f)
            },
        )

        floatingNav = FloatingNavbarView(this, fontMedium, fontBold, glassSync).apply {
            onSelectTab = { key ->
                activeTab = key
                applyTabVisibility()
            }
        }
        rootLayout.addView(
            floatingNav,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(60f), Gravity.BOTTOM).apply {
                marginStart = dp(30f)
                marginEnd = dp(30f)
                bottomMargin = dp(14f)
            },
        )
    }

    private fun buildPcPill() {
        pcPill = ExpandingPcPillView(this, fontRegular, fontMedium, fontBold, glassSync).apply {
            setPcInfo("Anemo Desktop", "Demo Mode", "Demo · Vulkan 1.1 Engine", BiomeTheme.ONLINE)
            onExpandChange = { _, prog -> pcPillDepth = prog }
            onAction = { key ->
                when (key) {
                    "customize" -> enterEditMode()
                    "reports" -> openSessionReport()
                    "preview" -> if (weatherPreviewUnlocked) openWeatherPreview()
                    "history" -> openWeatherHistory()
                    "pair_qr" -> setAppMode(AppMode.SCAN)
                    "pair_manual" -> {
                        setAppMode(AppMode.WELCOME)
                        welcomeOverlay.openManualExpanded()
                    }
                    "disconnect" -> {
                        val label = pair?.pc ?: "your PC"
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Disconnect from $label?")
                            .setMessage("You will need to scan a new QR code on $label to reconnect.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Disconnect") { _, _ -> handleUnpair() }
                            .show()
                    }
                }
            }
        }
        rootLayout.addView(
            pcPill,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
        pcPill.setWeatherPreviewVisible(weatherPreviewUnlocked)
    }

    private fun buildSheetHost() {
        sheetHost = FrostedSheetHost(this, fontRegular, fontMedium, fontBold, glassSync)
        rootLayout.addView(
            sheetHost,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
    }

    private fun buildWelcomeAndScanner() {
        welcomeOverlay = WelcomeOverlayView(this, fontRegular, fontMedium, fontBold, fontClock, glassSync).apply {
            visibility = View.GONE
            onOpenScanner = { setAppMode(AppMode.SCAN) }
            onPaired = { nextPair -> handlePaired(nextPair) }
        }
        rootLayout.addView(
            welcomeOverlay,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )

        qrScannerView = QrScannerView(this, fontRegular, fontMedium, fontBold).apply {
            visibility = View.GONE
            onDone = { nextPair -> handlePaired(nextPair) }
            onCancel = { setAppMode(if (pair != null) AppMode.PAIRED else AppMode.WELCOME) }
            onRequestPermission = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) }
        }
        rootLayout.addView(
            qrScannerView,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )
    }

    // ------------------------------------------------------------------------ Mode & Tab Routing
    private fun setAppMode(next: AppMode) {
        val prev = appMode
        appMode = next

        if (prev == AppMode.SCAN && next != AppMode.SCAN) {
            qrScannerView.stopCamera()
        }
        uiHandler.removeCallbacks(statusPoller)

        val inApp = (next == AppMode.PAIRED || next == AppMode.DEMO)
        welcomeOverlay.visibility = if (next == AppMode.WELCOME) View.VISIBLE else View.GONE
        qrScannerView.visibility = if (next == AppMode.SCAN) View.VISIBLE else View.GONE

        if (!inApp) {
            homeScroll.visibility = View.GONE
            farmTabView.visibility = View.GONE
            settingsTabView.visibility = View.GONE
            pcPill.setHidden(true)
            pcPill.visibility = View.GONE
            morphFab.setHidden(true)
            morphFab.visibility = View.GONE
            floatingNav.setHidden(true)
            floatingNav.visibility = View.GONE
            editHeader.visibility = View.GONE
            editHintPill.visibility = View.GONE
        } else {
            pcPill.visibility = View.VISIBLE
            morphFab.visibility = View.VISIBLE
            floatingNav.visibility = View.VISIBLE
            floatingNav.setHidden(false)
            entranceSpring.target = 1f
            applyTabVisibility()
        }

        // Pause Vulkan background when camera scanner is open
        VulkanWeatherEngine.setAppPaused(next == AppMode.SCAN)

        when (next) {
            AppMode.SCAN -> {
                val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                qrScannerView.setPermissionGranted(granted)
                qrScannerView.startCamera()
                if (!granted) cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
            AppMode.DEMO -> {
                pcPill.setConnectionMode(true)
                status = LockScreenModel.demoStatus()
                online = true
                apiError = ""
                activeTab = "home"
                floatingNav.setSelectedTab(0)
                applyTabVisibility()
                syncWeatherToVulkan()
                refreshLockScreenUi(rebuildWidgets = true)
                refreshSecondaryTabs()
            }
            AppMode.PAIRED -> {
                pcPill.setConnectionMode(false)
                activeTab = "home"
                floatingNav.setSelectedTab(0)
                applyTabVisibility()
                loadPairedAll()
                uiHandler.postDelayed(statusPoller, 2500L)
            }
            AppMode.WELCOME -> {
                exitEditMode()
                welcomeOverlay.playEntrance()
                syncWeatherToVulkan()
            }
        }
    }

    private fun applyTabVisibility() {
        if (appMode != AppMode.PAIRED && appMode != AppMode.DEMO) return
        val isHome = activeTab == "home"
        val isFarm = activeTab == "farm"
        val isSettings = activeTab == "settings"
        homeScroll.visibility = if (isHome) View.VISIBLE else View.GONE
        farmTabView.visibility = if (isFarm) View.VISIBLE else View.GONE
        settingsTabView.visibility = if (isSettings) View.VISIBLE else View.GONE
        pcPill.setHidden(!isHome || editMode)
        morphFab.setHidden(!isHome || editMode)
        if (!isHome && editMode) exitEditMode()
        if (!isHome) refreshSecondaryTabs()
    }

    private fun handlePaired(nextPair: PairConfig) {
        FouMacroApi.savePair(this, nextPair)
        pair = nextPair
        apiError = ""
        online = false
        setAppMode(AppMode.PAIRED)
    }

    private fun loadPairedAll() {
        val activePair = pair ?: return
        FouMacroApi.fetchStatus(activePair) { res ->
            if (pair != activePair) return@fetchStatus
            res.onSuccess { st ->
                applyPolledStatus(st)
                online = true
                apiError = ""
                syncWeatherToVulkan()
                refreshLockScreenUi(rebuildWidgets = true)
                refreshSecondaryTabs()
            }.onFailure { e ->
                online = false
                apiError = e.message ?: "Cannot reach your PC."
                refreshLockScreenUi(rebuildWidgets = false)
                refreshSecondaryTabs()
            }
        }
        FouMacroApi.fetchSettings(activePair) { res ->
            if (pair != activePair) return@fetchSettings
            res.onSuccess { cfg ->
                settings = cfg
                refreshSecondaryTabs()
            }
        }
    }

    private fun handleMacroAction(action: String) {
        if (appMode == AppMode.DEMO) {
            when (action) {
                "start" -> {
                    status = status.copy(state = "running", stateLabel = "Running", active = true, biome = "NORMAL", runningS = 0L)
                    morphFab.setMacroState(MorphingFabDockView.MacroState.RUNNING)
                }
                "stop" -> {
                    status = status.copy(state = "paused", stateLabel = "Paused", active = true)
                    morphFab.setMacroState(MorphingFabDockView.MacroState.PAUSED)
                }
                "resume" -> {
                    status = status.copy(state = "running", stateLabel = "Running", active = true)
                    morphFab.setMacroState(MorphingFabDockView.MacroState.RUNNING)
                }
                "terminate" -> {
                    status = status.copy(state = "terminated", stateLabel = "Terminated", active = false)
                    morphFab.setMacroState(MorphingFabDockView.MacroState.IDLE)
                }
            }
            syncWeatherToVulkan()
            refreshLockScreenUi(rebuildWidgets = true)
            return
        }
        val activePair = pair ?: return
        FouMacroApi.sendAction(activePair, action) { res ->
            res.onSuccess { loadPairedAll() }
                .onFailure { e ->
                    apiError = e.message ?: "Could not run $action."
                    refreshSecondaryTabs()
                }
        }
    }

    private fun handleSettingToggle(key: String, value: Any) {
        val prev = settings
        settings = settings.copy(values = settings.values + (key to value))
        refreshSecondaryTabs()
        if (appMode == AppMode.DEMO) return
        val activePair = pair ?: return
        FouMacroApi.updateSettings(activePair, mapOf(key to value)) { res ->
            res.onSuccess { next ->
                settings = next
                apiError = ""
                refreshSecondaryTabs()
            }.onFailure { e ->
                settings = prev
                apiError = e.message ?: "Could not update setting."
                refreshSecondaryTabs()
            }
        }
    }

    private fun handleApplyPreset(preset: String) {
        if (appMode == AppMode.DEMO) {
            settings = settings.copy(activePreset = preset)
            refreshSecondaryTabs()
            return
        }
        val activePair = pair ?: return
        FouMacroApi.applyPreset(activePair, preset) { res ->
            res.onSuccess { next ->
                settings = next
                apiError = ""
                refreshSecondaryTabs()
            }.onFailure { e ->
                apiError = e.message ?: "Could not apply preset."
                refreshSecondaryTabs()
            }
        }
    }

    private fun handleUnpair() {
        val activePair = pair
        if (activePair != null) {
            FouMacroApi.unpairFromPc(activePair) { /* forget locally either way */ }
        }
        FouMacroApi.clearPair(this)
        pair = null
        online = false
        apiError = ""
        setAppMode(AppMode.WELCOME)
    }

    private fun refreshSecondaryTabs() {
        farmTabView.render(settings, apiError)
        settingsTabView.render(pair, status, settings, online, appMode == AppMode.DEMO, preview)
    }

    // ------------------------------------------------------------------------ Customize Mode
    private fun enterEditMode() {
        if (activeTab != "home") return
        selectedWidgetIdx = null
        editMode = true
        editSpring.target = 1f
        pcPill.setHidden(true)
        morphFab.setHidden(true)
        floatingNav.setHidden(true)
        applyDashedZones(true)
        refreshLockScreenUi(rebuildWidgets = true)
    }

    private fun exitEditMode() {
        if (!editMode) return
        selectedWidgetIdx = null
        editMode = false
        resizingClock = false
        heroClock.liveResizeMode = false
        editSpring.target = 0f
        pcPill.setHidden(activeTab != "home")
        morphFab.setHidden(activeTab != "home")
        floatingNav.setHidden(false)
        applyDashedZones(false)
        refreshLockScreenUi(rebuildWidgets = true)
    }

    private fun applyDashedZones(enabled: Boolean) {
        if (enabled) {
            subtitleZone.background = makeDashedZone(14f)
            clockZone.background = makeDashedZone(24f)
            widgetZone.background = makeDashedZone(26f)
            widgetZone.setPadding(0, dp(10f), 0, dp(10f))
        } else {
            subtitleZone.background = null
            clockZone.background = null
            widgetZone.background = null
            widgetZone.setPadding(0, dp(4f), 0, dp(4f))
        }
    }

    private fun makeDashedZone(radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = dpf(radiusDp)
            setColor(Color.argb(18, 255, 255, 255))
            setStroke(dp(1.4f), Color.argb(192, 255, 255, 255), dpf(7f), dpf(5f))
        }
    }

    private fun handleSelectEditSlot(idx: Int) {
        val prev = selectedWidgetIdx
        if (prev == null) {
            selectedWidgetIdx = idx
        } else if (prev == idx) {
            selectedWidgetIdx = null
        } else {
            val next = ArrayList(lockCfg.widgets)
            if (prev in next.indices && idx in next.indices) {
                val tmp = next[prev]
                next[prev] = next[idx]
                next[idx] = tmp
                lockCfg = lockCfg.copy(widgets = next)
                LockScreenModel.saveConfig(this, lockCfg)
            }
            selectedWidgetIdx = null
        }
        refreshLockScreenUi(rebuildWidgets = true)
    }

    private fun handleRemoveWidgetAt(idx: Int) {
        if (idx !in lockCfg.widgets.indices) return
        val next = lockCfg.widgets.filterIndexed { i, _ -> i != idx }
        selectedWidgetIdx = null
        updateLockCfg { it.copy(widgets = next) }
    }

    private fun updateLockCfg(updater: (LockScreenConfig) -> LockScreenConfig) {
        val prevSize = lockCfg.clockSize
        lockCfg = updater(lockCfg)
        if (lockCfg.clockSize != prevSize) {
            val sizeOpt = LockScreenModel.CLOCK_SIZE_OPTIONS.firstOrNull { it.key == lockCfg.clockSize }
                ?: LockScreenModel.CLOCK_SIZE_OPTIONS[1]
            lockCfg = lockCfg.copy(clockHeightDp = sizeOpt.heightDp)
        }
        LockScreenModel.saveConfig(this, lockCfg)
        clockHeightSpring.target = lockCfg.clockHeightDp.coerceIn(120f, 345f)
        heroClock.invalidateMask()
        refreshLockScreenUi(rebuildWidgets = true)
    }

    // ------------------------------------------------------------------------ Sheets
    private fun currentContext(): LockScreenContext {
        val isTerm = (status.state == "terminated" || (!online && appMode == AppMode.PAIRED)) && !preview.enabled
        val effBiome = when {
            preview.enabled -> preview.biome
            isTerm -> "TERMINATED"
            else -> status.biome.ifEmpty { "NORMAL" }
        }
        val parsedDeg = LockScreenModel.parseGameClockToUnwrappedDeg(status.gameClock)
        val effTime = when {
            preview.enabled && preview.autoCycle -> LockScreenModel.phaseForUnwrappedDeg(cycleSolarDeg)
            preview.enabled -> preview.timeMode
            !isTerm && !parsedDeg.isNaN() -> LockScreenModel.phaseForUnwrappedDeg(parsedDeg)
            !isTerm && !status.solarDeg.isNaN() ->
                LockScreenModel.phaseForUnwrappedDeg(if (status.solarPm) 180f - status.solarDeg else status.solarDeg)
            else -> status.gameTime.ifEmpty { "Daytime" }
        }
        val effStatus = if (preview.enabled && preview.autoCycle) {
            status.copy(
                gameClock = LockScreenModel.formatClockFromUnwrappedDeg(cycleSolarDeg),
                gameTime = effTime,
            )
        } else {
            status
        }
        val label = when {
            preview.enabled -> "Preview"
            isTerm -> if (status.state == "terminated") "Terminated" else "Offline"
            else -> status.stateLabel
        }
        return LockScreenContext(effStatus, effBiome, effTime, isTerm, label, System.currentTimeMillis())
    }

    private fun openTopPicker() {
        sheetHost.openTopSlotPicker(lockCfg.topSlot, currentContext()) { slot ->
            updateLockCfg { it.copy(topSlot = slot) }
        }
    }

    private fun openClockPicker() {
        sheetHost.openClockPicker(
            lockCfg.clockMode,
            lockCfg.clockSize,
            currentContext(),
            onSelectMode = { mode -> updateLockCfg { it.copy(clockMode = mode) } },
            onSelectSize = { sz ->
                val opt = LockScreenModel.CLOCK_SIZE_OPTIONS.firstOrNull { it.key == sz }
                    ?: LockScreenModel.CLOCK_SIZE_OPTIONS[1]
                updateLockCfg { it.copy(clockSize = sz, clockHeightDp = opt.heightDp) }
            },
        )
    }

    private fun openWidgetGallery() {
        sheetHost.openWidgetGallery(lockCfg.widgets, currentContext()) { id ->
            val def = LockScreenModel.WIDGET_MAP[id]
            if (def == null || lockCfg.widgets.contains(id) ||
                LockScreenModel.totalWidgetUnits(lockCfg.widgets) + def.size > LockScreenModel.MAX_WIDGET_UNITS
            ) {
                false
            } else {
                updateLockCfg { it.copy(widgets = it.widgets + id) }
                true
            }
        }
    }

    private fun openSessionReport() = sheetHost.openSessionReport(status)
    private fun openWeatherHistory() = sheetHost.openWeatherHistory(status)
    private fun openWeatherPreview() {
        sheetHost.openWeatherPreview(preview) { next ->
            val turnedOnCycle = next.autoCycle && !preview.autoCycle
            preview = next
            if (turnedOnCycle) {
                cycleSolarDeg = LockScreenModel.elevationForTimeMode(next.timeMode)
                lastPushedCycleDeg = Float.NaN
                lastCyclePhase = ""
            }
            syncWeatherToVulkan()
            refreshLockScreenUi(rebuildWidgets = true)
            refreshSecondaryTabs()
        }
    }

    // ------------------------------------------------------------------------ Vulkan & UI Sync
    private fun syncWeatherToVulkan() {
        if (appMode == AppMode.WELCOME) {
            val realDeg = LockScreenModel.currentRealWorldSolarDeg()
            val realPhase = LockScreenModel.phaseForUnwrappedDeg(realDeg)
            VulkanWeatherEngine.setWeatherState(
                biome = "NORMAL",
                gameTime = realPhase,
                solarElevationOverride = realDeg,
                cloudRegime = "CIRRUS",
            )
            currentTheme = BiomeTheme.forScene("NORMAL", realPhase)
            val er = Color.red(currentTheme.edgeTint) / 255f
            val eg = Color.green(currentTheme.edgeTint) / 255f
            val eb = Color.blue(currentTheme.edgeTint) / 255f
            val ea = Color.alpha(currentTheme.edgeTint) / 255f
            VulkanWeatherEngine.setEdgeBlur(0.06f, 0.30f, 0.14f, 0.38f, er, eg, eb, ea * 0.48f)
            welcomeOverlay.setSkyPhase(realPhase)
            welcomeOverlay.applyTheme(currentTheme)
            return
        }

        val ctx = currentContext()
        val regime = if (preview.enabled) preview.cloudStyle else autoCloudRegime
        val elev = when {
            preview.enabled && preview.autoCycle -> cycleSolarDeg
            preview.enabled -> LockScreenModel.elevationForTimeMode(preview.timeMode)
            !ctx.isTerminated -> {
                if (!anchorClockMins.isNaN() && liveAnchorMs > 0L) {
                    val dtS = ((SystemClock.elapsedRealtime() - liveAnchorMs).coerceAtLeast(0L)) / 1000.0
                    val liveMins = ((anchorClockMins + dtS * clockRateMinsPerSec) % 1440.0 + 1440.0) % 1440.0
                    LockScreenModel.unwrappedDegFromExactMinutes(liveMins)
                } else {
                    val parsedClockDeg = LockScreenModel.parseGameClockToUnwrappedDeg(status.gameClock)
                    when {
                        !parsedClockDeg.isNaN() -> parsedClockDeg
                        !status.solarDeg.isNaN() ->
                            if (status.solarPm) 180f - status.solarDeg else status.solarDeg
                        else -> Float.NaN
                    }
                }
            }
            else -> 56f
        }

        VulkanWeatherEngine.setWeatherState(
            biome = ctx.effectiveBiome,
            gameTime = ctx.effectiveGameTime,
            solarElevationOverride = elev,
            cloudRegime = regime,
        )

        currentTheme = BiomeTheme.forScene(ctx.effectiveBiome, ctx.effectiveGameTime)
        val er = Color.red(currentTheme.edgeTint) / 255f
        val eg = Color.green(currentTheme.edgeTint) / 255f
        val eb = Color.blue(currentTheme.edgeTint) / 255f
        val ea = Color.alpha(currentTheme.edgeTint) / 255f
        VulkanWeatherEngine.setEdgeBlur(0.095f, 0.68f, 0.23f, 0.96f, er, eg, eb, ea)

        heroClock.tintColor = currentTheme.clockTint
        heroClock.overlayStrength = currentTheme.clockOverlayStrength
        subtitleText.tintColor = currentTheme.subtitleTint
        pcPill.applyTheme(currentTheme)
        morphFab.applyTheme(currentTheme)
        floatingNav.applyTheme(currentTheme)
        widgetsView.applyTheme(currentTheme)
        farmTabView.applyTheme(currentTheme)
        settingsTabView.applyTheme(currentTheme)
        welcomeOverlay.applyTheme(currentTheme)
        resetPillSpec.tintColor = currentTheme.pillTint
        resetPillSpec.borderColor = currentTheme.pillBorder
        editHintSpec.tintColor = currentTheme.pillTint
        editHintSpec.borderColor = currentTheme.pillBorder
    }

    private fun refreshLockScreenUi(rebuildWidgets: Boolean) {
        val ctx = currentContext()
        val newSub = LockScreenModel.evaluateTopSlot(lockCfg.topSlot, ctx)
        if (newSub != lastSubtitleStr) {
            lastSubtitleStr = newSub
            subtitleText.text = newSub
        }

        val clockInfo = LockScreenModel.evaluateClockDisplay(lockCfg.clockMode, ctx)
        if (clockInfo.isDash) {
            heroClock.visibility = View.GONE
            dashRow.visibility = View.VISIBLE
        } else {
            dashRow.visibility = View.GONE
            heroClock.visibility = View.VISIBLE
            if (clockInfo.text != lastClockText) {
                lastClockText = clockInfo.text
                heroClock.text = clockInfo.text
            }
        }

        editHintPill.text = if (selectedWidgetIdx != null) {
            "Tap another widget to swap  ·  Or drag directly"
        } else {
            "Drag widgets to reorder  ·  Drag clock corner to resize"
        }

        val dotCol = when {
            appMode == AppMode.DEMO -> BiomeTheme.ONLINE
            !online -> BiomeTheme.BAD
            status.state == "paused" -> BiomeTheme.WARN
            status.state == "terminated" -> BiomeTheme.BAD
            else -> BiomeTheme.ONLINE
        }
        val pcSub = when {
            preview.enabled -> "Preview Mode"
            appMode == AppMode.DEMO -> "Demo Mode"
            online -> "Online"
            else -> "Offline"
        }
        pcPill.setPcInfo(status.pc.ifEmpty { pair?.pc ?: "FouMacro PC" }, pcSub, lastStatsLine, dotCol)

        if (appMode == AppMode.PAIRED) {
            val targetFab = when {
                !status.active || status.state == "idle" || status.state == "terminated" -> MorphingFabDockView.MacroState.IDLE
                status.state == "paused" -> MorphingFabDockView.MacroState.PAUSED
                else -> MorphingFabDockView.MacroState.RUNNING
            }
            morphFab.setMacroState(targetFab)
        }

        if (rebuildWidgets) {
            widgetsView.render(lockCfg.widgets, ctx, editMode, selectedWidgetIdx)
        }
    }

    private fun loadFonts() {
        fontRegular = tryLoadFont("fonts/GoogleSans-Regular.ttf", Typeface.DEFAULT)
        fontMedium = tryLoadFont("fonts/GoogleSans-Medium.ttf", Typeface.DEFAULT)
        fontBold = tryLoadFont("fonts/GoogleSans-Bold.ttf", Typeface.DEFAULT_BOLD)
        fontClock = tryLoadFont("fonts/SFProTall.ttf", fontBold)
        sfProTallMorpher = SfProTallMorpher(assets)
    }

    private fun tryLoadFont(path: String, fallback: Typeface): Typeface {
        return try {
            Typeface.createFromAsset(assets, path)
        } catch (_: Exception) {
            fallback
        }
    }

    private fun makeText(label: String, sizeSp: Float, tf: Typeface, color: Int): TextView {
        return TextView(this).apply {
            text = label
            typeface = tf
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
    }

    override fun onResume() {
        super.onResume()
        VulkanWeatherEngine.setAppPaused(appMode == AppMode.SCAN)
        heroClock.invalidateMask()
        subtitleText.invalidateMask()
        if (appMode == AppMode.SCAN) qrScannerView.startCamera()
        glassSync.start()
        uiHandler.post(liveTicker)
        if (appMode == AppMode.PAIRED && pair != null) {
            uiHandler.postDelayed(statusPoller, 500L)
        }
    }

    override fun onPause() {
        uiHandler.removeCallbacks(liveTicker)
        uiHandler.removeCallbacks(statusPoller)
        glassSync.stop()
        if (appMode == AppMode.SCAN) qrScannerView.stopCamera()
        VulkanWeatherEngine.setAppPaused(true)
        super.onPause()
    }

    override fun onDestroy() {
        uiHandler.removeCallbacks(liveTicker)
        uiHandler.removeCallbacks(statusPoller)
        glassSync.stop()
        qrScannerView.stopCamera()
        VulkanWeatherEngine.destroy()
        super.onDestroy()
    }

    companion object {
        private const val SOLS_MINS_PER_REAL_S = 5.0
    }
}
