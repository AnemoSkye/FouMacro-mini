package com.foumacro.mini.vk

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import kotlin.math.abs

/**
 * Minimal, calm frosted-glass onboarding experience over the live real-world-time Vulkan sky.
 * Only 2 frosted surfaces: centered bottom brand capsule and thumb-zone Setup Dock that
 * smoothly expands/morphs into the Manual Pairing form (and quick-guide) with zero snap.
 */
class WelcomeOverlayView(
    context: Context,
    private val fontRegular: Typeface,
    private val fontMedium: Typeface,
    private val fontBold: Typeface,
    @Suppress("UNUSED_PARAMETER") private val fontClock: Typeface,
    glassSync: LiquidGlassSync,
) : FrameLayout(context) {

    var onOpenScanner: (() -> Unit)? = null
    var onPaired: ((PairConfig) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()
    private fun dpf(v: Float): Float = v * density

    private val scrollView: RubberBandScrollView
    private val rootCol: LinearLayout
    private val brandBar: FrameLayout
    private val brandIconSlot: FrameLayout
    private val heroBlock: LinearLayout
    private val setupDock: FrameLayout
    private val manualLinkTv: TextView

    private val hubPanel: LinearLayout
    private val guideBox: LinearLayout
    private val helpBtn: FrameLayout
    private val manualPanel: LinearLayout
    private val urlInput: EditText
    private val codeInput: EditText
    private val errorTv: TextView
    private val connectBtn: FrameLayout
    private val connectTv: TextView
    private val connectSpinner: ProgressBar

    private val brandSpec: LiquidGlassSync.GlassSpec
    private val dockSpec: LiquidGlassSync.GlassSpec

    private var currentSkyPhase = ""
    private var showManual = false
    private var showGuide = false
    private var busy = false

    // Staggered entrance springs
    private var entranceElapsed = 0f
    private var entranceActive = false
    private val springHero = SpringValue.smooth(1f)
    private val springDock = SpringValue.smooth(1f)
    private val springBrand = SpringValue.smooth(1f)

    // Container morph springs (Setup Dock <-> Manual Pairing / Guide)
    private val modeFadeSpring = SpringValue.smooth(0f) // 0 = hub, 1 = manual
    private val dockHeightSpring = SpringValue(0f, stiffness = 210f, damping = 23f)
    private var dockHeightInit = false
    private var lastDockHeightPx = -1

    init {
        val theme = BiomeTheme.forScene("NORMAL", "Daytime")

        scrollView = RubberBandScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
        }

        rootCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, dp(48f), 0, dp(18f))
        }

        // 1. Generous unobstructed live real-world sky stage
        rootCol.addView(
            View(context).apply { minimumHeight = dp(150f) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(150f), 1f),
        )

        // 2. Minimal Centered Editorial Hero
        heroBlock = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28f), 0, dp(28f), 0)
        }
        heroBlock.addView(
            makeText("Your PC macro,\nin your pocket.", 32f, fontBold, Color.WHITE, Gravity.CENTER).apply {
                letterSpacing = -0.025f
                setLineSpacing(0f, 1.06f)
                setShadowLayer(dpf(10f), 0f, dpf(3f), Color.argb(95, 6, 12, 24))
            },
        )
        heroBlock.addView(
            makeText(
                "Monitor biomes and control runs from anywhere.",
                14f, fontRegular, Color.argb(214, 245, 249, 255), Gravity.CENTER,
            ).apply {
                setShadowLayer(dpf(6f), 0f, dpf(1.5f), Color.argb(90, 6, 12, 24))
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8f)
            },
        )
        rootCol.addView(heroBlock, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // 3. Focused Bottom Frosted Setup Dock (smoothly morphs height for Manual Pairing & Guide)
        setupDock = FrameLayout(context).apply {
            setPadding(dp(18f), dp(18f), dp(18f), dp(18f))
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dpf(28f))
                }
            }
        }

        // State A: Connect Hub
        hubPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Clean minimal dock header with quick-guide '?' button
        val hubHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hubHeader.addView(
            makeText("Connect to your PC", 15.5f, fontBold, Color.WHITE, Gravity.START),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10f) },
        )
        helpBtn = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(34, 255, 255, 255))
                setStroke(dp(1f), Color.argb(52, 255, 255, 255))
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { toggleGuide() }
            addView(
                MaterialIconFont.makeIconView(context, "help-outline", 17f, Color.WHITE),
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
            )
        }
        SpringTouch.attach(helpBtn, 0.92f)
        hubHeader.addView(helpBtn, LinearLayout.LayoutParams(dp(32f), dp(32f)))
        hubPanel.addView(hubHeader)

        // Collapsible inline 3-step quick guide
        guideBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
            visibility = GONE
            background = GradientDrawable().apply {
                cornerRadius = dpf(16f)
                setColor(Color.argb(24, 255, 255, 255))
                setStroke(dp(1f), Color.argb(36, 255, 255, 255))
            }
        }
        listOf(
            "Open FouMacro on your Windows PC.",
            "Select Pair phone in the left sidebar.",
            "Enable pairing and scan the QR code.",
        ).forEachIndexed { idx, line ->
            val stepRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val numBadge = FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(48, 255, 255, 255))
                }
                addView(
                    makeText((idx + 1).toString(), 10.5f, fontBold, Color.WHITE),
                    LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
                )
            }
            stepRow.addView(numBadge, LinearLayout.LayoutParams(dp(20f), dp(20f)))
            stepRow.addView(
                makeText(line, 12f, fontRegular, Color.argb(232, 245, 249, 255), Gravity.START),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(9f) },
            )
            guideBox.addView(
                stepRow,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    if (idx > 0) topMargin = dp(7f)
                },
            )
        }
        hubPanel.addView(
            guideBox,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10f)
            },
        )

        // Primary Hero CTA: Scan QR Code
        val scanBtn = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dpf(18f)
                setColor(Color.WHITE)
            }
            elevation = dpf(8f)
            isClickable = true
            isFocusable = true
            setOnClickListener { onOpenScanner?.invoke() }
        }
        SpringTouch.attach(scanBtn, 0.96f)
        val scanInner = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(MaterialIconFont.makeIconView(context, "qr-code-scanner", 22f, Color.parseColor("#0A1020")))
            addView(
                makeText("Scan QR Code", 17f, fontBold, Color.parseColor("#0A1020")),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(10f)
                },
            )
        }
        scanBtn.addView(scanInner, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        hubPanel.addView(
            scanBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(58f)).apply {
                topMargin = dp(14f)
            },
        )
        setupDock.addView(hubPanel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // State B: Inline Manual Pairing Form
        manualPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = GONE
            alpha = 0f
        }
        val manHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val backBtn = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(38, 255, 255, 255))
                setStroke(dp(1f), Color.argb(54, 255, 255, 255))
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { setManualMode(false) }
            addView(
                MaterialIconFont.makeIconView(context, "arrow-back", 17f, Color.WHITE),
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
            )
        }
        SpringTouch.attach(backBtn, 0.92f)
        manHeader.addView(backBtn, LinearLayout.LayoutParams(dp(32f), dp(32f)))
        manHeader.addView(
            makeText("Manual Pairing", 16f, fontBold, Color.WHITE, Gravity.START),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10f) },
        )
        val protoBadge = makeText("HTTPS · LAN", 10f, fontBold, Color.argb(212, 232, 240, 255)).apply {
            letterSpacing = 0.06f
            setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
            background = GradientDrawable().apply {
                cornerRadius = dpf(999f)
                setColor(Color.argb(30, 255, 255, 255))
                setStroke(dp(1f), Color.argb(44, 255, 255, 255))
            }
        }
        manHeader.addView(protoBadge)
        manualPanel.addView(manHeader)

        manualPanel.addView(
            makeFieldLabel("Server URL or PC IP"),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(14f)
            },
        )
        val (urlBox, urlEdit) = makeIconInput(
            "wifi",
            "https://...trycloudflare.com or 192.168.1.42:8765",
            InputType.TYPE_TEXT_VARIATION_URI,
            0f,
        )
        urlInput = urlEdit
        manualPanel.addView(urlBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46f)))

        manualPanel.addView(
            makeFieldLabel("Pairing Code"),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10f)
            },
        )
        val (codeBox, codeEdit) = makeIconInput(
            "vpn-key",
            "A1B2C3D4",
            InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS,
            0.12f,
        )
        codeInput = codeEdit
        manualPanel.addView(codeBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46f)))

        errorTv = makeText("", 12f, fontMedium, Color.parseColor("#FFE8E8"), Gravity.START).apply {
            setPadding(dp(11f), dp(8f), dp(11f), dp(8f))
            background = GradientDrawable().apply {
                cornerRadius = dpf(12f)
                setColor(Color.argb(115, 180, 38, 48))
                setStroke(dp(1f), Color.argb(120, 255, 165, 175))
            }
            visibility = GONE
        }
        manualPanel.addView(
            errorTv,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10f)
            },
        )

        connectBtn = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dpf(16f)
                setColor(Color.WHITE)
            }
            elevation = dpf(4f)
            isClickable = true
            isFocusable = true
            setOnClickListener { submitManual() }
        }
        SpringTouch.attach(connectBtn, 0.96f)
        connectTv = makeText("Connect to PC", 15.5f, fontBold, Color.parseColor("#0A1020"))
        connectSpinner = ProgressBar(context).apply {
            isIndeterminate = true
            visibility = GONE
        }
        connectBtn.addView(connectTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        connectBtn.addView(connectSpinner, LayoutParams(dp(22f), dp(22f), Gravity.CENTER))
        manualPanel.addView(
            connectBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50f)).apply { topMargin = dp(14f) },
        )

        manualPanel.addView(
            makeText("Find your code in FouMacro PC → Pair phone", 11.5f, fontRegular, Color.argb(188, 232, 240, 255), Gravity.CENTER),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10f)
            },
        )

        setupDock.addView(manualPanel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        rootCol.addView(
            setupDock,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(18f)
                marginEnd = dp(18f)
                topMargin = dp(22f)
            },
        )
        dockSpec = glassSync.add(
            LiquidGlassSync.GlassSpec(
                view = setupDock,
                clipView = scrollView,
                cornerRadiusDp = 28f,
                tintColor = boostAlpha(theme.cardTint, 0.38f),
                borderColor = theme.cardBorder,
                overlayAlpha = 0.09f,
                refractionStrength = 0f,
                specularStrength = 0.24f,
                chromaticAberration = 0f,
                shadowStrength = 0.18f,
                zLayer = 1,
            ),
        )

        // 4. Quiet manual setup link
        manualLinkTv = makeText("Unable to scan QR code?", 13f, fontMedium, Color.argb(214, 245, 249, 255), Gravity.CENTER).apply {
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
            setShadowLayer(dpf(5f), 0f, dpf(1.5f), Color.argb(95, 6, 12, 24))
            isClickable = true
            isFocusable = true
            setOnClickListener { setManualMode(true) }
        }
        SpringTouch.attach(manualLinkTv, 0.95f)
        rootCol.addView(
            manualLinkTv,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10f)
            },
        )

        // 5. Bottom Centered Frosted Brand Capsule ("FouMacro mini")
        brandBar = FrameLayout(context)
        val brandPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(6.5f), dp(14f), dp(6.5f))
        }
        brandIconSlot = FrameLayout(context)
        brandPill.addView(brandIconSlot, LinearLayout.LayoutParams(dp(17f), dp(17f)))
        brandPill.addView(
            makeText("FouMacro", 13f, fontBold, Color.WHITE).apply {
                setShadowLayer(dpf(3f), 0f, dpf(1f), Color.argb(65, 6, 12, 24))
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(7f)
            },
        )
        brandPill.addView(
            makeText("mini", 13f, fontRegular, Color.argb(200, 235, 244, 255)),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(4f)
            },
        )
        setSkyPhase("Daytime")
        brandBar.addView(brandPill, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        rootCol.addView(
            brandBar,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10f)
            },
        )

        brandSpec = glassSync.add(
            LiquidGlassSync.GlassSpec(
                view = brandPill,
                clipView = scrollView,
                cornerRadiusDp = 999f,
                tintColor = theme.pillTint,
                borderColor = theme.pillBorder,
                overlayAlpha = 0.08f,
                refractionStrength = 0f,
                specularStrength = 0.22f,
                chromaticAberration = 0f,
                shadowStrength = 0.14f,
                zLayer = 1,
            ),
        )

        scrollView.addView(rootCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        setupDock.post { syncDockTargetHeight(snap = true) }
    }

    fun setSkyPhase(phase: String) {
        if (phase == currentSkyPhase) return
        currentSkyPhase = phase
        brandIconSlot.removeAllViews()
        brandIconSlot.addView(
            BiomeIconView.make(context, "NORMAL", phase, 16f, Color.WHITE),
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
    }

    private fun targetDockHeightPx(): Float {
        val innerW = (setupDock.width - setupDock.paddingLeft - setupDock.paddingRight).coerceAtLeast(dp(240f))
        val activePanel = if (showManual) manualPanel else hubPanel
        activePanel.measure(
            MeasureSpec.makeMeasureSpec(innerW, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        return (activePanel.measuredHeight + setupDock.paddingTop + setupDock.paddingBottom).toFloat()
    }

    private fun applyDockHeight(heightPx: Int) {
        val clamped = heightPx.coerceAtLeast(dp(100f))
        if (clamped != lastDockHeightPx) {
            lastDockHeightPx = clamped
            val lp = setupDock.layoutParams
            lp.height = clamped
            setupDock.layoutParams = lp
            setupDock.requestLayout()
        }
    }

    private fun syncDockTargetHeight(snap: Boolean = false) {
        if (setupDock.width <= 0) {
            setupDock.post { syncDockTargetHeight(snap = true) }
            return
        }
        val h = targetDockHeightPx()
        if (snap || !dockHeightInit) {
            dockHeightInit = true
            dockHeightSpring.snap(h)
            applyDockHeight(h.toInt())
        } else {
            dockHeightSpring.target = h
        }
    }

    private fun toggleGuide() {
        showGuide = !showGuide
        guideBox.visibility = if (showGuide) VISIBLE else GONE
        helpBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (showGuide) Color.WHITE else Color.argb(34, 255, 255, 255))
            setStroke(dp(1f), if (showGuide) Color.WHITE else Color.argb(52, 255, 255, 255))
        }
        (helpBtn.getChildAt(0) as? TextView)?.setTextColor(
            if (showGuide) Color.parseColor("#0A1020") else Color.WHITE,
        )
        syncDockTargetHeight(snap = false)
    }

    private fun setManualMode(enabled: Boolean) {
        showManual = enabled
        errorTv.visibility = GONE
        modeFadeSpring.target = if (enabled) 1f else 0f
        hubPanel.visibility = VISIBLE
        manualPanel.visibility = VISIBLE
        manualLinkTv.visibility = VISIBLE
        syncDockTargetHeight(snap = false)
    }

    fun playEntrance() {
        entranceElapsed = 0f
        entranceActive = true
        springHero.snap(0f); springHero.target = 0f
        springDock.snap(0f); springDock.target = 0f
        springBrand.snap(0f); springBrand.target = 0f
        applyEntranceTransforms(0f, 0f, 0f)
        syncDockTargetHeight(snap = true)
    }

    fun stepAndSync(dt: Float) {
        val entDock = if (entranceActive) {
            entranceElapsed += dt
            springHero.target = 1f
            if (entranceElapsed >= 0.06f) springDock.target = 1f
            if (entranceElapsed >= 0.12f) springBrand.target = 1f

            val p0 = springHero.step(dt).coerceIn(0f, 1f)
            val p1 = springDock.step(dt).coerceIn(0f, 1f)
            val p2 = springBrand.step(dt).coerceIn(0f, 1f)
            applyEntranceTransforms(p0, p1, p2)
            if (entranceElapsed > 1.2f && p0 > 0.999f && p1 > 0.999f && p2 > 0.999f) {
                entranceActive = false
            }
            p1
        } else {
            1f
        }

        // Smooth container height morph (Vulkan glass tracks setupDock 1:1 at 60 FPS)
        if (dockHeightInit) {
            val curH = dockHeightSpring.step(dt)
            if (abs(curH - lastDockHeightPx) >= 0.5f) {
                applyDockHeight(curH.toInt())
            }
        }

        // Smooth panel cross-fade inside the morphing dock
        val mp = modeFadeSpring.step(dt).coerceIn(0f, 1f)
        val hubA = (1f - mp * 2.2f).coerceIn(0f, 1f)
        hubPanel.alpha = hubA
        hubPanel.translationY = -dpf(10f) * mp
        hubPanel.visibility = if (hubA <= 0.01f && showManual) GONE else VISIBLE

        val manA = ((mp - 0.16f) / 0.84f).coerceIn(0f, 1f)
        manualPanel.alpha = manA
        manualPanel.translationY = dpf(14f) * (1f - manA)
        manualPanel.visibility = if (manA <= 0.01f && !showManual) GONE else VISIBLE

        val linkA = (1f - mp * 2.5f).coerceIn(0f, 1f)
        manualLinkTv.alpha = linkA * entDock
        manualLinkTv.visibility = if (linkA <= 0.01f && showManual) GONE else VISIBLE
    }

    private fun applyEntranceTransforms(p0: Float, p1: Float, p2: Float) {
        heroBlock.alpha = p0
        heroBlock.translationY = dpf(18f) * (1f - p0)

        setupDock.alpha = p1
        setupDock.translationY = dpf(28f) * (1f - p1)
        val sc = 0.97f + 0.03f * p1
        setupDock.scaleX = sc
        setupDock.scaleY = sc

        manualLinkTv.translationY = dpf(14f) * (1f - p1)

        brandBar.alpha = p2
        brandBar.translationY = dpf(14f) * (1f - p2)
    }

    private fun submitManual() {
        if (busy) return
        val u = urlInput.text?.toString()?.trim().orEmpty()
        val c = codeInput.text?.toString()?.trim().orEmpty()
        val hadErr = errorTv.visibility == VISIBLE
        errorTv.visibility = GONE
        if (hadErr) syncDockTargetHeight(snap = false)
        setBusy(true)
        FouMacroApi.pairWithPc(url = u, code = c) { res ->
            setBusy(false)
            res.onSuccess { pair -> onPaired?.invoke(pair) }
                .onFailure { e ->
                    errorTv.text = e.message ?: "Could not pair to your PC."
                    errorTv.visibility = VISIBLE
                    syncDockTargetHeight(snap = false)
                }
        }
    }

    private fun setBusy(b: Boolean) {
        busy = b
        connectBtn.isEnabled = !b
        connectBtn.alpha = if (b) 0.72f else 1f
        connectTv.visibility = if (b) GONE else VISIBLE
        connectSpinner.visibility = if (b) VISIBLE else GONE
    }

    fun applyTheme(theme: BiomeGlassTheme) {
        brandSpec.tintColor = theme.pillTint
        brandSpec.borderColor = theme.pillBorder
        dockSpec.tintColor = boostAlpha(theme.cardTint, 0.38f)
        dockSpec.borderColor = theme.cardBorder
    }

    fun setInsets(topPx: Int, bottomPx: Int) {
        rootCol.setPadding(0, topPx + dp(10f), 0, bottomPx + dp(16f))
    }

    fun openManualExpanded() {
        setManualMode(true)
    }

    private fun boostAlpha(color: Int, minAlpha: Float): Int {
        val minA = (minAlpha.coerceIn(0f, 1f) * 255f).toInt()
        val a = maxOf(Color.alpha(color), minA)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun makeFieldLabel(label: String): TextView =
        makeText(label, 12f, fontMedium, Color.argb(226, 255, 255, 255), Gravity.START).apply {
            setPadding(0, 0, 0, dp(5f))
        }

    private fun makeIconInput(iconName: String, hintText: String, type: Int, tracking: Float): Pair<LinearLayout, EditText> {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), 0, dp(12f), 0)
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(Color.argb(72, 0, 0, 0))
                setStroke(dp(1f), Color.argb(46, 255, 255, 255))
            }
        }
        box.addView(MaterialIconFont.makeIconView(context, iconName, 17f, Color.argb(184, 255, 255, 255)))
        val edit = EditText(context).apply {
            hint = hintText
            setHintTextColor(Color.argb(136, 255, 255, 255))
            setTextColor(Color.WHITE)
            typeface = fontRegular
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            letterSpacing = tracking
            inputType = type or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
            background = null
            setPadding(dp(9f), 0, 0, 0)
        }
        box.addView(edit, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        return box to edit
    }

    private fun makeText(
        label: String,
        sizeSp: Float,
        tf: Typeface,
        color: Int,
        grav: Int = Gravity.CENTER,
    ): TextView {
        return TextView(context).apply {
            text = label
            typeface = tf
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            gravity = grav
            includeFontPadding = false
        }
    }
}
