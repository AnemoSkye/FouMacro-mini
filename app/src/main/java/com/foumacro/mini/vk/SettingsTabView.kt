package com.foumacro.mini.vk

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Full native Settings tab matching SettingsTab.js with inline Weather & Biome Preview
 * (including Cloud Style parity), Paired PC card, Performance mode, General toggles,
 * Pair another PC, and Unpair confirmation.
 */
class SettingsTabView(
    context: Context,
    private val fontRegular: Typeface,
    private val fontMedium: Typeface,
    private val fontBold: Typeface,
    private val glassSync: LiquidGlassSync,
) : FrameLayout(context) {

    var onToggle: ((key: String, value: Any) -> Unit)? = null
    var onToggleWeatherEffects: ((Boolean) -> Unit)? = null
    var onChangePreview: ((PreviewState) -> Unit)? = null
    var onUnlockWeatherPreview: (() -> Unit)? = null
    var onRepair: (() -> Unit)? = null
    var onUnpair: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()
    private fun dpf(v: Float): Float = v * density

    private val scrollView: RubberBandScrollView
    private val contentCol: LinearLayout
    private val cardSpecs = ArrayList<LiquidGlassSync.GlassSpec>()
    private val dangerSpec: LiquidGlassSync.GlassSpec
    private val dangerBtn: FrameLayout

    // Preview controls (hidden until version label tapped 25 times)
    private val prevCard: LinearLayout
    private var previewUnlocked = false
    private var versionTapCount = 0
    private var activeToast: Toast? = null
    private val modeBtns = ArrayList<Pair<Boolean, FrameLayout>>()
    private val timeBtns = ArrayList<Pair<String, FrameLayout>>()
    private val cycleBtn: FrameLayout
    private val cycleTv: TextView
    private val cloudBtns = ArrayList<Pair<String, FrameLayout>>()
    private val biomeBtns = ArrayList<Pair<String, LinearLayout>>()
    private var curPreview = PreviewState()

    // Paired PC controls
    private val pcNameTv: TextView
    private val pcMetaTv: TextView
    private val statusPill: LinearLayout
    private val statusDot: View
    private val statusTv: TextView
    private val pairBtnTv: TextView
    private var pcLabelForDialog = "your PC"

    // Performance & General
    private val perfBtns = ArrayList<Pair<String, FrameLayout>>()
    private val generalSwitches = LinkedHashMap<String, IosSwitchView>()
    private val weatherEffectsSwitch: IosSwitchView

    private var theme = BiomeTheme.forScene("NORMAL", "Daytime")

    private val generalItems = listOf(
        FarmTabView.ToggleDef("input.dry_run", "Practice mode", "Logs steps without pressing keys"),
        FarmTabView.ToggleDef("server.auto_reconnect", "Auto-reconnect", "Rejoins your server after a disconnect"),
        FarmTabView.ToggleDef("alerts.enabled", "Discord alerts", "Sends notifications to your webhook"),
        FarmTabView.ToggleDef("snipe.enabled", "FouSnipe", "Watches posted servers for rare biomes"),
        FarmTabView.ToggleDef("input.smooth_cursor", "Smooth mouse movement"),
        FarmTabView.ToggleDef("watchdog.enabled", "Freeze watchdog", "Recovers automatically if Roblox freezes"),
    )

    init {
        scrollView = RubberBandScrollView(context).apply {
            alwaysFadeBottom = true
        }
        contentCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(42f), dp(20f), dp(124f))
        }

        contentCol.addView(makeText("Settings", 26f, fontBold, Color.WHITE).apply {
            setShadowLayer(dpf(5f), 0f, dpf(2f), Color.argb(85, 6, 12, 24))
        })

        // 1. Inline Weather & Biome Preview Card (hidden until unlocked via 25 taps on version)
        prevCard = makeGlassCard().apply {
            visibility = GONE
        }
        val prevHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        prevHeader.addView(makeKicker("WEATHER & BIOME PREVIEW"), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        listOf(false to "Live", true to "Preview").forEachIndexed { i, (isPrev, label) ->
            val btn = FrameLayout(context).apply {
                setPadding(dp(12f), dp(5f), dp(12f), dp(5f))
                isClickable = true
                isFocusable = true
                setOnClickListener { emitPreview(curPreview.copy(enabled = isPrev)) }
            }
            btn.addView(makeText(label, 11f, fontBold, Color.WHITE), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            modeBtns.add(isPrev to btn)
            prevHeader.addView(btn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                if (i > 0) marginStart = dp(6f)
            })
        }
        prevCard.addView(prevHeader)

        val timeHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        timeHeader.addView(makeSubKicker("Time of Day"), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        cycleTv = makeText("▶ 24h Cycle", 11f, fontBold, Color.WHITE)
        cycleBtn = FrameLayout(context).apply {
            setPadding(dp(10f), dp(4.5f), dp(10f), dp(4.5f))
            isClickable = true
            isFocusable = true
            setOnClickListener { emitPreview(curPreview.copy(enabled = true, autoCycle = !curPreview.autoCycle)) }
            addView(cycleTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        SpringTouch.attach(cycleBtn, 0.93f)
        timeHeader.addView(cycleBtn)
        prevCard.addView(timeHeader, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8f)
            bottomMargin = dp(6f)
        })

        val timeRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        LockScreenModel.TIME_MODES.forEachIndexed { i, t ->
            val btn = FrameLayout(context).apply {
                setPadding(dp(2f), dp(9f), dp(2f), dp(9f))
                isClickable = true
                isFocusable = true
                setOnClickListener { emitPreview(curPreview.copy(enabled = true, timeMode = t.key, autoCycle = false)) }
            }
            SpringTouch.attach(btn, 0.94f)
            btn.addView(makeText(t.label, 12f, fontBold, Color.WHITE), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            timeBtns.add(t.key to btn)
            timeRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = dp(6f)
            })
        }
        prevCard.addView(timeRow)

        prevCard.addView(makeSubKicker("Cloud Style"), subKickerLp(dp(12f)))
        val cloudRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        LockScreenModel.CLOUD_STYLES.forEachIndexed { i, cs ->
            val btn = FrameLayout(context).apply {
                setPadding(dp(2f), dp(9f), dp(2f), dp(9f))
                isClickable = true
                isFocusable = true
                setOnClickListener { emitPreview(curPreview.copy(enabled = true, cloudStyle = cs.key)) }
            }
            SpringTouch.attach(btn, 0.94f)
            btn.addView(makeText(cs.label, 11.5f, fontBold, Color.WHITE).apply { maxLines = 1 }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            cloudBtns.add(cs.key to btn)
            cloudRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = dp(6f)
            })
        }
        prevCard.addView(cloudRow)

        LockScreenModel.BIOME_GROUPS.forEach { grp ->
            prevCard.addView(makeSubKicker(grp.title), subKickerLp(dp(12f)))
            var row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            var inRow = 0
            grp.items.forEachIndexed { idx, item ->
                val chip = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { emitPreview(curPreview.copy(enabled = true, biome = item.key)) }
                }
                SpringTouch.attach(chip, 0.94f)
                chip.addView(View(context).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(item.color) }
                }, LinearLayout.LayoutParams(dp(8f), dp(8f)).apply { marginEnd = dp(6f) })
                chip.addView(makeText(item.label, 11.5f, fontMedium, Color.WHITE).apply { maxLines = 1 })
                biomeBtns.add(item.key to chip)

                row.addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (inRow > 0) marginStart = dp(6f)
                })
                inRow++
                if (inRow == 2 || idx == grp.items.lastIndex) {
                    if (inRow == 1) row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(6f) })
                    prevCard.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(6f)
                    })
                    row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    inRow = 0
                }
            }
        }
        contentCol.addView(prevCard, cardLp(dp(12f)))

        // 2. Paired PC card
        val pcCard = makeGlassCard()
        pcCard.addView(makeKicker("PAIRED PC"))
        val connRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pcTextCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        pcNameTv = makeText("Demo Mode", 18f, fontBold, Color.WHITE).apply {
            setShadowLayer(dpf(4f), 0f, dpf(1f), Color.argb(80, 6, 12, 24))
        }
        pcMetaTv = makeText("Tap Pair to a PC to connect", 12f, fontRegular, Color.argb(215, 224, 234, 248)).apply {
            maxLines = 1
        }
        pcTextCol.addView(pcNameTv)
        pcTextCol.addView(pcMetaTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2f) })

        statusDot = View(context).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(BiomeTheme.ONLINE) }
        }
        statusTv = makeText("Demo", 12f, fontBold, BiomeTheme.ONLINE)
        statusPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10f), dp(5f), dp(10f), dp(5f))
            addView(statusDot, LinearLayout.LayoutParams(dp(8f), dp(8f)).apply { marginEnd = dp(6f) })
            addView(statusTv)
        }
        connRow.addView(pcTextCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10f) })
        connRow.addView(statusPill)
        pcCard.addView(connRow)
        contentCol.addView(pcCard, cardLp(dp(14f)))

        // 3. PC Performance Mode card
        val perfCard = makeGlassCard()
        perfCard.addView(makeKicker("PC PERFORMANCE MODE"))
        val perfRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("light" to "Eco", "balanced" to "Balanced", "quick" to "Quick").forEachIndexed { i, (k, label) ->
            val btn = FrameLayout(context).apply {
                setPadding(0, dp(8.5f), 0, dp(8.5f))
                isClickable = true
                isFocusable = true
                setOnClickListener { onToggle?.invoke("performance.mode", k) }
            }
            SpringTouch.attach(btn, 0.94f)
            btn.addView(makeText(label, 13.5f, fontBold, Color.WHITE), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            perfBtns.add(k to btn)
            perfRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = dp(8f)
            })
        }
        perfCard.addView(perfRow)
        contentCol.addView(perfCard, cardLp(dp(14f)))

        // 3b. Display & Battery card (turn off weather shaders/particles to save battery & reduce heat)
        val dispCard = makeGlassCard()
        dispCard.addView(makeKicker("DISPLAY & BATTERY"))
        val fxRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4f), 0, dp(4f))
        }
        val fxCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fxCol.addView(makeText("Weather animations", 14.5f, fontMedium, Color.WHITE))
        fxCol.addView(makeText("Turn off to save battery and reduce heat", 11.5f, fontRegular, Color.argb(200, 224, 234, 248)))
        weatherEffectsSwitch = IosSwitchView(context).apply {
            setCheckedImmediate(true)
            onCheckedChange = { next -> onToggleWeatherEffects?.invoke(next) }
        }
        fxRow.addView(fxCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12f) })
        fxRow.addView(weatherEffectsSwitch)
        dispCard.addView(fxRow)
        contentCol.addView(dispCard, cardLp(dp(14f)))

        // 4. General toggles card
        val genCard = makeGlassCard()
        genCard.addView(makeKicker("GENERAL"))
        generalItems.forEachIndexed { idx, item ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8.5f), 0, dp(8.5f))
            }
            val txtCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            txtCol.addView(makeText(item.label, 14.5f, fontMedium, Color.WHITE))
            if (item.hint.isNotEmpty()) {
                txtCol.addView(makeText(item.hint, 11.5f, fontRegular, Color.argb(200, 224, 234, 248)))
            }
            val sw = IosSwitchView(context).apply {
                onCheckedChange = { next -> onToggle?.invoke(item.key, next) }
            }
            generalSwitches[item.key] = sw
            row.addView(txtCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12f) })
            row.addView(sw)
            genCard.addView(row)
            if (idx < generalItems.lastIndex) {
                val div = View(context).apply { setBackgroundColor(Color.argb(38, 255, 255, 255)) }
                genCard.addView(div, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(0.7f)))
            }
        }
        contentCol.addView(genCard, cardLp(dp(14f)))

        // 5. Pair / Unpair actions
        val pairBtn = FrameLayout(context).apply {
            setPadding(0, dp(14f), 0, dp(14f))
            isClickable = true
            isFocusable = true
            setOnClickListener { onRepair?.invoke() }
        }
        SpringTouch.attach(pairBtn, 0.96f)
        pairBtnTv = makeText("Pair to a PC", 15f, fontBold, Color.WHITE)
        pairBtn.addView(pairBtnTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        contentCol.addView(pairBtn, cardLp(dp(14f)))
        cardSpecs.add(
            glassSync.add(
                LiquidGlassSync.GlassSpec(
                    view = pairBtn,
                    clipView = scrollView,
                    cornerRadiusDp = 20f,
                    tintColor = theme.cardTint,
                    borderColor = theme.cardBorder,
                    overlayAlpha = 0.08f,
                    refractionStrength = 0f,
                    specularStrength = 0.22f,
                    chromaticAberration = 0f,
                    shadowStrength = 0.16f,
                    softBottomFade = true,
                ),
            ),
        )

        dangerBtn = FrameLayout(context).apply {
            setPadding(0, dp(14f), 0, dp(14f))
            isClickable = true
            isFocusable = true
            visibility = GONE
            setOnClickListener {
                AlertDialog.Builder(context)
                    .setTitle("Unpair from this PC?")
                    .setMessage("You will need to scan a new QR code on $pcLabelForDialog to reconnect.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Unpair") { _, _ -> onUnpair?.invoke() }
                    .show()
            }
        }
        SpringTouch.attach(dangerBtn, 0.96f)
        dangerBtn.addView(
            makeText("Unpair from PC", 15f, fontBold, Color.parseColor("#FFE3E3")),
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        contentCol.addView(dangerBtn, cardLp(dp(12f)))
        dangerSpec = glassSync.add(
            LiquidGlassSync.GlassSpec(
                view = dangerBtn,
                clipView = scrollView,
                cornerRadiusDp = 20f,
                tintColor = Color.argb(110, 165, 36, 44),
                borderColor = Color.argb(92, 255, 160, 165),
                overlayAlpha = 0.08f,
                refractionStrength = 0f,
                specularStrength = 0.20f,
                chromaticAberration = 0f,
                shadowStrength = 0.16f,
                softBottomFade = true,
            ),
        )

        val versionTv = makeText("FouMacro mini 1.2 - Vulkan 1.1", 12f, fontRegular, Color.argb(176, 255, 255, 255)).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                if (previewUnlocked) return@setOnClickListener
                versionTapCount++
                if (versionTapCount >= 25) {
                    previewUnlocked = true
                    prevCard.visibility = VISIBLE
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    showToast("Weather Preview unlocked")
                    onUnlockWeatherPreview?.invoke()
                    scrollView.smoothScrollTo(0, 0)
                } else if (versionTapCount >= 20) {
                    val left = 25 - versionTapCount
                    showToast("$left more ${if (left == 1) "tap" else "taps"}...")
                }
            }
        }
        contentCol.addView(
            versionTv,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(8f)
            },
        )

        scrollView.addView(contentCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun showToast(msg: String) {
        activeToast?.cancel()
        activeToast = Toast.makeText(context, msg, Toast.LENGTH_SHORT).also { it.show() }
    }

    fun setWeatherPreviewUnlocked(unlocked: Boolean) {
        previewUnlocked = unlocked
        prevCard.visibility = if (unlocked) VISIBLE else GONE
    }

    fun setWeatherEffectsEnabled(enabled: Boolean) {
        weatherEffectsSwitch.setCheckedImmediate(enabled)
    }

    private fun emitPreview(next: PreviewState) {
        curPreview = next
        refreshPreviewButtons()
        onChangePreview?.invoke(next)
    }

    private fun stylePill(v: View, active: Boolean, radiusDp: Float) {
        v.background = GradientDrawable().apply {
            cornerRadius = dpf(radiusDp)
            setColor(if (active) Color.WHITE else Color.argb(30, 255, 255, 255))
            setStroke(dp(1f), if (active) Color.WHITE else Color.argb(40, 255, 255, 255))
        }
    }

    private fun refreshPreviewButtons() {
        modeBtns.forEach { (isPrev, btn) ->
            val act = curPreview.enabled == isPrev
            stylePill(btn, act, 999f)
            (btn.getChildAt(0) as? TextView)?.setTextColor(if (act) Color.parseColor("#0A1020") else Color.WHITE)
        }
        timeBtns.forEach { (k, btn) ->
            val act = curPreview.enabled && !curPreview.autoCycle && curPreview.timeMode == k
            stylePill(btn, act, 12f)
            (btn.getChildAt(0) as? TextView)?.setTextColor(if (act) Color.parseColor("#0A1020") else Color.WHITE)
        }
        val cycling = curPreview.enabled && curPreview.autoCycle
        stylePill(cycleBtn, cycling, 999f)
        cycleTv.text = if (cycling) "❚❚ 24h Cycle" else "▶ 24h Cycle"
        cycleTv.setTextColor(if (cycling) Color.parseColor("#0A1020") else Color.WHITE)
        cloudBtns.forEach { (k, btn) ->
            val act = curPreview.enabled && curPreview.cloudStyle == k
            stylePill(btn, act, 12f)
            (btn.getChildAt(0) as? TextView)?.setTextColor(if (act) Color.parseColor("#0A1020") else Color.WHITE)
        }
        biomeBtns.forEach { (k, chip) ->
            val act = curPreview.enabled && curPreview.biome == k
            stylePill(chip, act, 999f)
            (chip.getChildAt(1) as? TextView)?.setTextColor(if (act) Color.parseColor("#0A1020") else Color.WHITE)
        }
    }

    fun render(
        pair: PairConfig?,
        status: MacroStatus,
        settings: SettingsPayload,
        online: Boolean,
        demoMode: Boolean,
        preview: PreviewState,
    ) {
        curPreview = preview
        refreshPreviewButtons()

        pcLabelForDialog = pair?.pc ?: "your PC"
        pcNameTv.text = if (demoMode) "Demo Mode" else status.pc.ifEmpty { pair?.pc ?: "FouMacro PC" }
        val endpoint = FouMacroApi.displayEndpoint(pair)
        pcMetaTv.text = if (demoMode) {
            "Tap Pair to a PC to connect"
        } else {
            val prefix = if (FouMacroApi.isHttpsUrl(endpoint)) "Anywhere (HTTPS) · " else "Local Wi-Fi · "
            "$prefix$endpoint"
        }

        val ok = online || demoMode
        val col = if (ok) BiomeTheme.ONLINE else BiomeTheme.BAD
        statusPill.background = GradientDrawable().apply {
            cornerRadius = dpf(999f)
            setStroke(dp(1f), col)
        }
        (statusDot.background as? GradientDrawable)?.setColor(col)
        statusTv.text = when {
            demoMode -> "Demo"
            online -> "Online"
            else -> "Offline"
        }
        statusTv.setTextColor(col)

        pairBtnTv.text = if (demoMode) "Pair to a PC" else "Pair another PC"
        dangerBtn.visibility = if (demoMode) GONE else VISIBLE

        val perf = settings.getString("performance.mode", "balanced")
        perfBtns.forEach { (k, btn) ->
            val act = k == perf
            stylePill(btn, act, 12f)
            (btn.getChildAt(0) as? TextView)?.setTextColor(if (act) Color.parseColor("#0A1020") else Color.WHITE)
        }
        generalSwitches.forEach { (k, sw) ->
            val target = settings.getBool(k)
            if (sw.checked != target) sw.setCheckedImmediate(target)
        }
    }

    fun applyTheme(newTheme: BiomeGlassTheme) {
        theme = newTheme
        cardSpecs.forEach {
            it.tintColor = newTheme.cardTint
            it.borderColor = newTheme.cardBorder
        }
    }

    fun setInsets(topPx: Int, bottomPx: Int) {
        (scrollView.layoutParams as LayoutParams).bottomMargin = 0
        scrollView.bottomFadeClearPx = bottomPx + dp(70f)
        scrollView.bottomFadeSpanPx = dp(96f)
        scrollView.requestLayout()
        contentCol.setPadding(dp(20f), topPx + dp(12f), dp(20f), bottomPx + dp(148f))
    }

    private fun makeGlassCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        }
        cardSpecs.add(
            glassSync.add(
                LiquidGlassSync.GlassSpec(
                    view = card,
                    clipView = scrollView,
                    cornerRadiusDp = 24f,
                    tintColor = theme.cardTint,
                    borderColor = theme.cardBorder,
                    overlayAlpha = 0.08f,
                    refractionStrength = 0f,
                    specularStrength = 0.22f,
                    chromaticAberration = 0f,
                    shadowStrength = 0.16f,
                    softBottomFade = true,
                ),
            ),
        )
        return card
    }

    private fun cardLp(topMarginPx: Int) =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = topMarginPx
        }

    private fun subKickerLp(topPx: Int) =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = topPx
            bottomMargin = dp(6f)
        }

    private fun makeKicker(label: String): TextView =
        makeText(label, 11f, fontBold, Color.argb(190, 255, 255, 255)).apply {
            letterSpacing = 0.11f
            setPadding(0, 0, 0, dp(6f))
        }

    private fun makeSubKicker(label: String): TextView =
        makeText(label, 12f, fontMedium, Color.argb(214, 255, 255, 255))

    private fun makeText(label: String, sizeSp: Float, tf: Typeface, color: Int): TextView {
        return TextView(context).apply {
            text = label
            typeface = tf
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            includeFontPadding = false
        }
    }
}
