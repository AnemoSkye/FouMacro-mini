package com.foumacro.mini.vk

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Apple Dynamic Island-style expanding "Anemo Desktop" frosted Connection Pill:
 * - Expands actual container bounds (width, height, cornerRadius) with dual springs (ZERO stretching).
 * - Shared-element glide: status dot, pulse ring, PC title/subtitle, and close orb glide smoothly
 *   from their compact positions into the expanded header and back on collapse.
 * - Inline Add / Switch / Disconnect PC bar right inside the pill — no trip to Settings needed!
 */
class ExpandingPcPillView(
    context: Context,
    private val fontRegular: Typeface,
    private val fontMedium: Typeface,
    private val fontBold: Typeface,
    glassSync: LiquidGlassSync,
) : FrameLayout(context) {

    var onExpandChange: ((expanded: Boolean, progress: Float) -> Unit)? = null
    var onAction: ((actionKey: String) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()
    private fun dpf(v: Float): Float = v * density

    private var expanded = false
    private var hiddenMode = false
    private var isDemoMode = true
    private var depthFade = 1f
    private var topInsetPx = dp(34f)
    private var pulsePhase = 0f

    // Dual Apple springs: width leads slightly, height unfolds gracefully right behind
    private val widthSpring = SpringValue(0f, stiffness = 240f, damping = 24f)
    private val heightSpring = SpringValue(0f, stiffness = 190f, damping = 21f)
    private val hideSpring = SpringValue.smooth(0f)

    // Animated hardware clip state on expandedCard (zero stretching!)
    private var clipLeft = 0
    private var clipRight = 0
    private var clipHeight = 0
    private var clipRadius = 0f
    private var lastClipKey = -1L

    private val compactPill: LinearLayout
    private val compactSpec: LiquidGlassSync.GlassSpec
    private val morphSpec: LiquidGlassSync.GlassSpec
    private val dotWrap: FrameLayout
    private val centerText: LinearLayout
    private val chevronView: TextView
    private val pulseDot: View
    private val statusDot: View
    private val dotBg: GradientDrawable
    private val expPulseDot: View
    private val expDotBg: GradientDrawable
    private val expDotWrap: FrameLayout
    private val expText: LinearLayout
    private val closeOrb: FrameLayout
    private val pcNameTv: TextView
    private val pcSubTv: TextView

    private val backdropScrim: View
    private val expandedCard: LinearLayout
    private val expHeader: LinearLayout
    private val expNameTv: TextView
    private val expSubTv: TextView
    private val dividerView: View
    private val connDivider: View
    private val connRow: LinearLayout
    private val connLeftIcon: TextView
    private val connLeftTv: TextView
    private val connRightBtn: LinearLayout
    private val connRightIcon: TextView
    private val connRightTv: TextView
    private val row1: LinearLayout
    private val row2: LinearLayout
    private val tileCustomize: View
    private val tileReports: View
    private val tilePreview: View
    private val tileHistory: View
    private val actionTiles = ArrayList<View>(4)
    private var showWeatherPreview = false

    private var theme = BiomeTheme.forScene("NORMAL", "Daytime")

    init {
        clipChildren = false
        clipToPadding = false

        backdropScrim = View(context).apply {
            visibility = GONE
            isClickable = true
            setOnClickListener { collapse() }
        }
        addView(backdropScrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // Compact sticky pill (zLayer = 1, crisp above edge blur gradient)
        compactPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), dp(7f), dp(12f), dp(7f))
            isClickable = true
            isFocusable = true
            setOnClickListener { if (!hiddenMode) expand() }
        }
        SpringTouch.attach(compactPill, 0.94f)

        dotWrap = FrameLayout(context)
        val pulseBg = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(BiomeTheme.ONLINE) }
        dotBg = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(BiomeTheme.ONLINE) }
        pulseDot = View(context).apply { background = pulseBg }
        statusDot = View(context).apply { background = dotBg }
        dotWrap.addView(pulseDot, LayoutParams(dp(9f), dp(9f), Gravity.CENTER))
        dotWrap.addView(statusDot, LayoutParams(dp(9f), dp(9f), Gravity.CENTER))
        compactPill.addView(dotWrap, LinearLayout.LayoutParams(dp(14f), dp(14f)))

        centerText = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        pcNameTv = TextView(context).apply {
            text = "Anemo Desktop"
            typeface = fontBold
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(Color.WHITE)
            includeFontPadding = false
            maxLines = 1
            setShadowLayer(dpf(4f), 0f, dpf(1f), Color.argb(86, 6, 12, 24))
        }
        pcSubTv = TextView(context).apply {
            text = "Demo Mode"
            typeface = fontMedium
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(Color.argb(226, 255, 255, 255))
            includeFontPadding = false
            maxLines = 1
        }
        centerText.addView(pcNameTv)
        centerText.addView(pcSubTv)
        compactPill.addView(
            centerText,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8f)
                marginEnd = dp(6f)
            },
        )
        chevronView = MaterialIconFont.makeIconView(context, "expand-more", 18f, Color.WHITE)
        compactPill.addView(chevronView)

        addView(
            compactPill,
            LayoutParams(dp(206f), dp(44f), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = topInsetPx
            },
        )

        compactSpec = glassSync.add(
            LiquidGlassSync.GlassSpec(
                view = compactPill,
                cornerRadiusDp = 22f,
                tintColor = theme.pillTint,
                borderColor = theme.pillBorder,
                overlayAlpha = 0.08f,
                refractionStrength = 0f,
                specularStrength = 0.24f,
                chromaticAberration = 0f,
                shadowStrength = 0.16f,
                zLayer = 1,
            ),
        )

        // Expanded container (ALWAYS 1:1 native scale, clipped dynamically by ViewOutlineProvider!)
        expandedCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(12f), dp(14f), dp(14f))
            visibility = GONE
            isClickable = true
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val l = clipLeft.coerceIn(0, view.width)
                    val r = clipRight.coerceIn(l + 1, view.width.coerceAtLeast(l + 1))
                    val b = clipHeight.coerceIn(1, view.height.coerceAtLeast(1))
                    val rad = clipRadius.coerceAtMost(minOf(r - l, b) * 0.5f)
                    outline.setRoundRect(l, 0, r, b, rad)
                }
            }
        }

        expHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), 0, dp(2f), dp(10f))
            isClickable = true
            setOnClickListener { collapse() }
        }

        expDotWrap = FrameLayout(context)
        val expPulseBg = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(BiomeTheme.ONLINE) }
        expDotBg = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(BiomeTheme.ONLINE) }
        expPulseDot = View(context).apply { background = expPulseBg }
        expDotWrap.addView(expPulseDot, LayoutParams(dp(9.5f), dp(9.5f), Gravity.CENTER))
        expDotWrap.addView(View(context).apply { background = expDotBg }, LayoutParams(dp(9.5f), dp(9.5f), Gravity.CENTER))
        expHeader.addView(expDotWrap, LinearLayout.LayoutParams(dp(16f), dp(16f)))

        expText = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            pivotX = 0f
        }
        expNameTv = TextView(context).apply {
            text = "Anemo Desktop"
            typeface = fontBold
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            setTextColor(Color.WHITE)
            includeFontPadding = false
            maxLines = 1
        }
        expSubTv = TextView(context).apply {
            text = "Demo Mode · Vulkan 1.1 Engine"
            typeface = fontRegular
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.argb(214, 240, 246, 255))
            includeFontPadding = false
            maxLines = 1
        }
        expText.addView(expNameTv)
        expText.addView(expSubTv)
        expHeader.addView(
            expText,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8f)
                marginEnd = dp(8f)
            },
        )

        closeOrb = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(44, 255, 255, 255))
                setStroke(dp(1f), Color.argb(66, 255, 255, 255))
            }
        }
        closeOrb.addView(
            MaterialIconFont.makeIconView(context, "close", 16f, Color.WHITE),
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        expHeader.addView(closeOrb, LinearLayout.LayoutParams(dp(30f), dp(30f)))
        expandedCard.addView(expHeader)

        dividerView = View(context).apply { setBackgroundColor(Color.argb(46, 255, 255, 255)) }
        expandedCard.addView(
            dividerView,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(0.75f)).apply {
                bottomMargin = dp(10f)
            },
        )

        row1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        tileCustomize = makeActionTile("customize", "Customize", "dashboard-customize", Color.argb(58, 130, 200, 255), Color.parseColor("#E4F3FF"))
        tileReports = makeActionTile("reports", "Reports", "assessment", Color.argb(54, 120, 238, 178), Color.parseColor("#E0FFF0"))
        tilePreview = makeActionTile("preview", "Weather Preview", "wb-sunny", Color.argb(58, 255, 224, 130), Color.parseColor("#FFF5D6"))
        tileHistory = makeActionTile("history", "Weather History", "history", Color.argb(58, 204, 172, 255), Color.parseColor("#F3E8FF"))

        expandedCard.addView(row1)
        expandedCard.addView(
            row2,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8f)
            },
        )

        // Direct Add / Switch / Disconnect PC bar right inside the Connection Pill
        connDivider = View(context).apply { setBackgroundColor(Color.argb(46, 255, 255, 255)) }
        expandedCard.addView(
            connDivider,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(0.75f)).apply {
                topMargin = dp(10f)
                bottomMargin = dp(10f)
            },
        )

        connRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

        val leftBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(10f), dp(9f), dp(10f), dp(9f))
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(Color.argb(38, 255, 255, 255))
                setStroke(dp(1f), Color.argb(56, 255, 255, 255))
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                collapse()
                onAction?.invoke("pair_qr")
            }
        }
        SpringTouch.attach(leftBtn, 0.94f)
        connLeftIcon = MaterialIconFont.makeIconView(context, "qr-code-scanner", 16f, Color.WHITE)
        connLeftTv = TextView(context).apply {
            text = "Pair PC"
            typeface = fontBold
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.WHITE)
            includeFontPadding = false
            maxLines = 1
        }
        leftBtn.addView(connLeftIcon)
        leftBtn.addView(connLeftTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })

        connRightBtn = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(10f), dp(9f), dp(10f), dp(9f))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                collapse()
                onAction?.invoke(if (isDemoMode) "pair_manual" else "disconnect")
            }
        }
        SpringTouch.attach(connRightBtn, 0.94f)
        connRightIcon = MaterialIconFont.makeIconView(context, "add-link", 16f, Color.WHITE)
        connRightTv = TextView(context).apply {
            text = "Manual Setup"
            typeface = fontBold
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.WHITE)
            includeFontPadding = false
            maxLines = 1
        }
        connRightBtn.addView(connRightIcon)
        connRightBtn.addView(connRightTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })

        connRow.addView(leftBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4f) })
        connRow.addView(connRightBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4f) })
        expandedCard.addView(connRow)

        val expW = (resources.displayMetrics.widthPixels - dp(32f)).coerceAtMost(dp(356f))
        addView(
            expandedCard,
            LayoutParams(expW, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = topInsetPx
            },
        )

        // Single container-morphing Vulkan GlassSpec (zLayer = 2, crisp above depth_scrim)
        morphSpec = glassSync.add(
            LiquidGlassSync.GlassSpec(
                view = null,
                cornerRadiusDp = 22f,
                tintColor = theme.pillTint,
                borderColor = theme.pillBorder,
                overlayAlpha = 0.07f,
                refractionStrength = 0f,
                specularStrength = 0.22f,
                chromaticAberration = 0f,
                shadowStrength = 0.22f,
                zLayer = 2,
                opacity = 0f,
            ),
        )

        setConnectionMode(true)
        setWeatherPreviewVisible(false)
    }

    fun setWeatherPreviewVisible(visible: Boolean) {
        showWeatherPreview = visible
        row1.removeAllViews()
        row2.removeAllViews()
        actionTiles.clear()
        if (visible) {
            row1.addView(tileCustomize, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4f) })
            row1.addView(tileReports, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4f) })
            row2.addView(tilePreview, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4f) })
            row2.addView(tileHistory, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4f) })
            row2.visibility = VISIBLE
            actionTiles.addAll(listOf(tileCustomize, tileReports, tilePreview, tileHistory))
        } else {
            row1.addView(tileCustomize, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4f) })
            row1.addView(tileReports, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4f); marginEnd = dp(4f) })
            row1.addView(tileHistory, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4f) })
            row2.visibility = GONE
            actionTiles.addAll(listOf(tileCustomize, tileReports, tileHistory))
        }
        expandedCard.requestLayout()
    }

    private fun makeActionTile(
        key: String,
        label: String,
        iconName: String,
        orbColor: Int,
        iconColor: Int,
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(11f), dp(8f), dp(11f))
            background = GradientDrawable().apply {
                cornerRadius = dpf(18f)
                setColor(Color.argb(22, 255, 255, 255))
                setStroke(dp(1f), Color.argb(34, 255, 255, 255))
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                collapse()
                onAction?.invoke(key)
            }
            SpringTouch.attach(this, 0.94f)

            val orb = FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(orbColor)
                    setStroke(dp(1f), Color.argb(60, 255, 255, 255))
                }
            }
            orb.addView(
                MaterialIconFont.makeIconView(context, iconName, 19f, iconColor),
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
            )
            addView(orb, LinearLayout.LayoutParams(dp(38f), dp(38f)))

            val tv = TextView(context).apply {
                text = label
                typeface = fontBold
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                maxLines = 1
                includeFontPadding = false
            }
            addView(
                tv,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(6f)
                },
            )
        }
    }

    fun setConnectionMode(isDemo: Boolean) {
        isDemoMode = isDemo
        if (isDemo) {
            connLeftIcon.text = MaterialIconFont.glyph("qr-code-scanner")
            connLeftTv.text = "Pair PC"
            connRightIcon.text = MaterialIconFont.glyph("add-link")
            connRightIcon.setTextColor(Color.WHITE)
            connRightTv.text = "Manual Setup"
            connRightTv.setTextColor(Color.WHITE)
            connRightBtn.background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(Color.argb(26, 255, 255, 255))
                setStroke(dp(1f), Color.argb(44, 255, 255, 255))
            }
        } else {
            connLeftIcon.text = MaterialIconFont.glyph("qr-code-scanner")
            connLeftTv.text = "Add / Switch PC"
            connRightIcon.text = MaterialIconFont.glyph("link-off")
            connRightIcon.setTextColor(Color.parseColor("#FFD2CE"))
            connRightTv.text = "Disconnect"
            connRightTv.setTextColor(Color.parseColor("#FFD2CE"))
            connRightBtn.background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(Color.argb(76, 215, 58, 66))
                setStroke(dp(1f), Color.argb(102, 255, 165, 165))
            }
        }
    }

    fun setTopInsetPx(px: Int) {
        topInsetPx = px
        (compactPill.layoutParams as LayoutParams).topMargin = px
        (expandedCard.layoutParams as LayoutParams).topMargin = px
        compactPill.requestLayout()
        expandedCard.requestLayout()
    }

    fun setPcInfo(name: String, subtitle: String, detail: String, dotColor: Int = BiomeTheme.ONLINE) {
        pcNameTv.text = name
        expNameTv.text = name
        pcSubTv.text = subtitle
        expSubTv.text = detail
        dotBg.setColor(dotColor)
        expDotBg.setColor(dotColor)
        (pulseDot.background as? GradientDrawable)?.setColor(dotColor)
        (expPulseDot.background as? GradientDrawable)?.setColor(dotColor)
    }

    fun setConnectionDetail(detail: String) {
        expSubTv.text = detail
    }

    fun setHidden(hidden: Boolean) {
        hiddenMode = hidden
        hideSpring.target = if (hidden) 1f else 0f
        if (hidden && expanded) collapse()
    }

    fun setDepthFade(fade: Float) {
        depthFade = fade.coerceIn(0f, 1f)
    }

    fun applyTheme(newTheme: BiomeGlassTheme) {
        theme = newTheme
        compactSpec.tintColor = newTheme.pillTint
        compactSpec.borderColor = newTheme.pillBorder
    }

    fun isExpanded(): Boolean = expanded

    fun expand() {
        if (expanded) return
        expanded = true
        widthSpring.stiffness = 250f
        widthSpring.damping = 24f
        heightSpring.stiffness = 195f
        heightSpring.damping = 21f
        widthSpring.target = 1f
        heightSpring.target = 1f
        backdropScrim.visibility = VISIBLE
        expandedCard.visibility = VISIBLE
    }

    fun collapse() {
        if (!expanded) return
        expanded = false
        heightSpring.stiffness = 290f
        heightSpring.damping = 27f
        widthSpring.stiffness = 215f
        widthSpring.damping = 24f
        widthSpring.target = 0f
        heightSpring.target = 0f
    }

    fun stepAndSync(dtSec: Float) {
        // Living pulse on both compact and expanded status dots
        pulsePhase = (pulsePhase + dtSec * 0.55f) % 1f
        val pScale = 1f + pulsePhase * 0.85f
        val pAlpha = (1f - pulsePhase) * 0.55f
        pulseDot.scaleX = pScale
        pulseDot.scaleY = pScale
        pulseDot.alpha = pAlpha
        expPulseDot.scaleX = pScale
        expPulseDot.scaleY = pScale
        expPulseDot.alpha = pAlpha

        val hHide = hideSpring.step(dtSec).coerceIn(0f, 1f)
        compactPill.translationY = -dpf(22f) * hHide

        val pW = widthSpring.step(dtSec)
        val pH = heightSpring.step(dtSec)
        val pWClamp = pW.coerceIn(0f, 1f)
        val pHClamp = pH.coerceIn(0f, 1f)
        val depthProg = maxOf(pWClamp, pHClamp)

        if (depthProg <= 0.004f) {
            expandedCard.visibility = GONE
            backdropScrim.visibility = GONE
            morphSpec.opacity = 0f
            centerText.translationX = 0f
            chevronView.rotation = 0f
            val compactVis = ((1f - hHide) * depthFade).coerceIn(0f, 1f)
            compactPill.alpha = compactVis
            compactSpec.opacity = compactVis
            compactPill.visibility = if (compactVis <= 0.01f) INVISIBLE else VISIBLE
            onExpandChange?.invoke(expanded, 0f)
            return
        }

        // Measure target card dimensions at true 1:1 scale whenever layout changed
        val targetW = expandedCard.width.takeIf { it > 0 }
            ?: (resources.displayMetrics.widthPixels - dp(32f)).coerceAtMost(dp(356f))
        val targetH = if (!expandedCard.isLayoutRequested && expandedCard.height > 0) {
            expandedCard.height
        } else {
            expandedCard.measure(
                MeasureSpec.makeMeasureSpec(targetW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            expandedCard.measuredHeight.coerceAtLeast(dp(190f))
        }

        val compactW = compactPill.width.toFloat().coerceAtLeast(dpf(206f))
        val compactH = compactPill.height.toFloat().coerceAtLeast(dpf(44f))

        // True container morph: animate width, height, and circular cornerRadius directly!
        val curW = (compactW + (targetW.toFloat() - compactW) * pW).coerceAtLeast(compactW * 0.85f)
        val curH = (compactH + (targetH.toFloat() - compactH) * pH).coerceAtLeast(compactH * 0.90f)
        val curR = 22f + 6f * pHClamp

        val centerX = width * 0.5f
        val curX = centerX - curW * 0.5f
        val curY = topInsetPx.toFloat()

        // Smooth header cross-fade between compactPill and expHeader (zero snap/teleport on collapse!)
        val headerBlend = (pWClamp / 0.30f).coerceIn(0f, 1f)
        val compactA = ((1f - headerBlend) * (1f - hHide) * depthFade).coerceIn(0f, 1f)
        compactSpec.opacity = 0f
        compactPill.alpha = compactA
        compactPill.visibility = if (compactA <= 0.01f) INVISIBLE else VISIBLE

        morphSpec.x = curX
        morphSpec.y = curY
        morphSpec.w = curW
        morphSpec.h = curH
        morphSpec.cornerRadiusDp = curR
        morphSpec.opacity = 1f
        morphSpec.tintColor = BiomeTheme.argbLerp(theme.pillTint, Color.argb(176, 13, 19, 34), pHClamp)
        morphSpec.borderColor = BiomeTheme.argbLerp(theme.pillBorder, Color.argb(70, 255, 255, 255), pHClamp)
        morphSpec.overlayAlpha = 0.08f - 0.02f * pHClamp

        // Clip expandedCard with hardware rounded outline (ZERO text/icon stretching!)
        expandedCard.visibility = VISIBLE
        backdropScrim.visibility = VISIBLE
        val newClipL = ((targetW.toFloat() - curW) * 0.5f).toInt()
        val newClipR = ((targetW.toFloat() + curW) * 0.5f).toInt()
        val newClipH = curH.toInt()
        val newClipRad = dpf(curR)
        val clipKey = (newClipL.toLong() shl 40) xor (newClipR.toLong() shl 20) xor newClipH.toLong()
        if (clipKey != lastClipKey) {
            lastClipKey = clipKey
            clipLeft = newClipL
            clipRight = newClipR
            clipHeight = newClipH
            clipRadius = newClipRad
            expandedCard.invalidateOutline()
        }

        // Exact X & Y shared-element glide between real compact & expanded positions
        expHeader.alpha = headerBlend
        val compactDotCx = compactPill.left + dotWrap.left + dotWrap.width * 0.5f
        val compactDotCy = compactPill.top + dotWrap.top + dotWrap.height * 0.5f
        val expDotCx = expandedCard.left + expHeader.left + expDotWrap.left + expDotWrap.width * 0.5f
        val expDotCy = expandedCard.top + expHeader.top + expDotWrap.top + expDotWrap.height * 0.5f
        expDotWrap.translationX = (compactDotCx - expDotCx) * (1f - pW)
        expDotWrap.translationY = (compactDotCy - expDotCy) * (1f - pW)

        val titleW = expNameTv.paint.measureText(expNameTv.text.toString()).coerceAtLeast(dpf(60f))
        val compactTitleCx = compactPill.left + centerText.left + centerText.width * 0.5f
        val compactTitleCy = compactPill.top + centerText.top + centerText.height * 0.5f
        val expTitleCx = expandedCard.left + expHeader.left + expText.left + titleW * 0.5f
        val expTitleCy = expandedCard.top + expHeader.top + expText.top + expText.height * 0.5f
        expText.pivotX = titleW * 0.5f
        expText.pivotY = expText.height * 0.5f
        expText.translationX = (compactTitleCx - expTitleCx) * (1f - pW)
        expText.translationY = (compactTitleCy - expTitleCy) * (1f - pW)
        val textScale = 0.875f + 0.125f * pWClamp
        expText.scaleX = textScale
        expText.scaleY = textScale

        // Fade out wide stats subtitle early so shrinking outline never clips it
        expSubTv.alpha = ((pWClamp - 0.22f) / 0.34f).coerceIn(0f, 1f)

        // Subtle counter-glide on compact text & chevron rotation during cross-fade
        centerText.translationX = (expTitleCx - compactTitleCx) * (headerBlend * 0.22f)
        chevronView.rotation = -90f * headerBlend

        val compactOffsetX = (targetW.toFloat() - compactW) * 0.5f
        closeOrb.translationX = -compactOffsetX * (1f - pW)
        closeOrb.rotation = (1f - pWClamp) * -90f
        closeOrb.alpha = ((pWClamp - 0.15f) / 0.55f).coerceIn(0f, 1f)

        dividerView.alpha = ((pHClamp - 0.20f) / 0.36f).coerceIn(0f, 1f)

        // Authentic Apple staggered reveal for the 4 action tiles
        for (i in 0 until actionTiles.size) {
            val tile = actionTiles[i]
            val startAt = 0.16f + i * 0.06f
            val t = ((pHClamp - startAt) / 0.42f).coerceIn(0f, 1f)
            val eased = 1f - (1f - t) * (1f - t) * (1f - t)
            tile.alpha = eased
            tile.translationY = dpf(12f) * (1f - eased)
            val sc = 0.93f + 0.07f * eased
            tile.scaleX = sc
            tile.scaleY = sc
        }

        // Reveal Add/Switch/Disconnect PC bar right after the tiles
        val cT = ((pHClamp - 0.38f) / 0.40f).coerceIn(0f, 1f)
        val cEased = 1f - (1f - cT) * (1f - cT) * (1f - cT)
        connDivider.alpha = cEased
        connRow.alpha = cEased
        connRow.translationY = dpf(10f) * (1f - cEased)

        onExpandChange?.invoke(expanded, pHClamp)
    }
}
