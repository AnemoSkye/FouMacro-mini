package com.foumacro.mini.vk

import android.content.Context
import android.graphics.Color
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * State-adaptive iOS 27 Liquid Glass FAB Dock backed by true Vulkan SDF smooth-union:
 * - IDLE: single centered "▶ Start" glass pill
 * - RUNNING: splits smoothly with dual-tint liquid bridge into "⏸ Pause" + "⏹ Terminate"
 * - PAUSED: left pill smoothly morphs label/icon from "⏸ Pause" → "▶ Resume"
 * - TERMINATE: both pills glide inward and merge back into single "▶ Start" pill
 */
class MorphingFabDockView(
    context: Context,
    private val fontBold: Typeface,
    private val rootView: View,
    glassSync: LiquidGlassSync,
) : FrameLayout(context) {

    enum class MacroState { IDLE, RUNNING, PAUSED }

    var onStart: (() -> Unit)? = null
    var onPause: (() -> Unit)? = null
    var onResume: (() -> Unit)? = null
    var onTerminate: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()
    private fun dpf(v: Float): Float = v * density

    private val anchorRect = RectF()
    private val splitSpring = SpringValue.bouncy(0f)
    private val pausedSpring = SpringValue.snappy(0f)
    private val hideSpring = SpringValue.smooth(0f)

    private var state: MacroState = MacroState.IDLE
    private var hiddenMode: Boolean = false
    private var depthAlpha: Float = 1f
    private var theme: BiomeGlassTheme = BiomeTheme.forScene("NORMAL", "Daytime")

    private val glassSpec: LiquidGlassSync.GlassSpec
    private val startLayer: LinearLayout
    private val pauseLayer: LinearLayout
    private val resumeLayer: LinearLayout
    private val terminateLayer: LinearLayout

    private val leftTouch: FrameLayout
    private val rightTouch: FrameLayout
    private val startTouch: FrameLayout

    init {
        clipChildren = false
        clipToPadding = false

        // 1. Single Idle "▶ Start" touch zone + label
        startTouch = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { if (state == MacroState.IDLE) onStart?.invoke() }
        }
        startLayer = makePillContent("play-arrow", "Start", Color.WHITE, 18f, 14.5f)
        startTouch.addView(startLayer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(startTouch, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // 2. Left Split Pill ("⏸ Pause" <-> "▶ Resume")
        leftTouch = FrameLayout(context).apply {
            isClickable = false
            isFocusable = false
            isEnabled = false
            visibility = GONE
            setOnClickListener {
                when (state) {
                    MacroState.RUNNING -> onPause?.invoke()
                    MacroState.PAUSED -> onResume?.invoke()
                    MacroState.IDLE -> {}
                }
            }
        }
        pauseLayer = makePillContent("pause", "Pause", Color.WHITE, 17f, 14f)
        resumeLayer = makePillContent("play-arrow", "Resume", Color.WHITE, 18f, 14f).apply { alpha = 0f }
        leftTouch.addView(pauseLayer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        leftTouch.addView(resumeLayer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(leftTouch, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT, Gravity.START))

        // 3. Right Split Pill ("⏹ Terminate")
        rightTouch = FrameLayout(context).apply {
            isClickable = false
            isFocusable = false
            isEnabled = false
            visibility = GONE
            setOnClickListener {
                if (state != MacroState.IDLE) onTerminate?.invoke()
            }
        }
        terminateLayer = makePillContent("stop", "Terminate", Color.parseColor("#FFE8E8"), 17f, 14f)
        rightTouch.addView(terminateLayer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(rightTouch, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT, Gravity.END))

        // 4. Single Dual-Tint Vulkan SDF Liquid Glass surface
        glassSpec = glassSync.add(
            LiquidGlassSync.GlassSpec(
                view = null,
                cornerRadiusDp = 22f,
                cornerRadius2Dp = 22f,
                tintColor = theme.fabTint,
                borderColor = theme.fabBorder,
                tintColor2 = theme.fabTint,
                borderColor2 = theme.fabBorder,
                useDualTint = true,
                overlayAlpha = 0.09f,
                refractionStrength = 0f,
                specularStrength = 0.26f,
                chromaticAberration = 0f,
                smoothK = 24f,
                shadowStrength = 0.18f,
                zLayer = 1,
            ),
        )
    }

    private fun makePillContent(iconName: String, label: String, color: Int, iconSp: Float, textSp: Float): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val icon = MaterialIconFont.makeIconView(context, iconName, iconSp, color)
            val tv = TextView(context).apply {
                text = label
                typeface = fontBold
                setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
                setTextColor(color)
                includeFontPadding = false
                setShadowLayer(dpf(4f), 0f, dpf(1f), Color.argb(88, 6, 12, 24))
            }
            addView(icon)
            addView(tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(6f)
            })
        }
    }

    fun setMacroState(newState: MacroState) {
        state = newState
        val isSplit = (newState != MacroState.IDLE)
        splitSpring.target = if (isSplit) 1f else 0f
        pausedSpring.target = if (newState == MacroState.PAUSED) 1f else 0f
        syncTouchEnabled(isSplit)
    }

    fun getMacroState(): MacroState = state

    fun setHidden(hidden: Boolean) {
        hiddenMode = hidden
        hideSpring.target = if (hidden) 1f else 0f
        syncTouchEnabled(state != MacroState.IDLE)
    }

    private fun syncTouchEnabled(isSplit: Boolean) {
        val startActive = !isSplit && !hiddenMode
        val splitActive = isSplit && !hiddenMode
        startTouch.isEnabled = startActive
        startTouch.isClickable = startActive
        startTouch.isFocusable = startActive
        leftTouch.isEnabled = splitActive
        leftTouch.isClickable = splitActive
        leftTouch.isFocusable = splitActive
        rightTouch.isEnabled = splitActive
        rightTouch.isClickable = splitActive
        rightTouch.isFocusable = splitActive
    }

    fun applyTheme(newTheme: BiomeGlassTheme) {
        theme = newTheme
    }

    fun setDepthAlpha(a: Float) {
        depthAlpha = a.coerceIn(0f, 1f)
    }

    fun stepAndSync(dtSec: Float) {
        val sp = splitSpring.step(dtSec)
        val pp = pausedSpring.step(dtSec)
        val hp = hideSpring.step(dtSec)

        val pClamp = sp.coerceIn(0f, 1f)
        val pOvershoot = sp.coerceIn(0f, 1.12f)
        val hClamp = hp.coerceIn(0f, 1f)

        val visibleAlpha = (1f - hClamp).coerceIn(0f, 1f)
        val effAlpha = (visibleAlpha * depthAlpha).coerceIn(0f, 1f)
        alpha = effAlpha
        translationY = dpf(38f) * hClamp

        if (width <= 0 || height <= 0 || effAlpha <= 0.01f) {
            glassSpec.opacity = 0f
            return
        }

        LiquidGlassSync.computeTransformedBounds(this, rootView, anchorRect)
        val ax = anchorRect.left
        val ay = anchorRect.top
        val aw = anchorRect.width()
        val ah = anchorRect.height()

        val gap = dpf(10f)
        val singleW = (aw * 0.36f).coerceIn(dpf(112f), dpf(132f))
        val splitW = (aw - gap) * 0.5f
        val curW = singleW + (splitW - singleW) * pClamp

        val centerX = ax + aw * 0.5f
        val spread = (curW * 0.5f + gap * 0.5f) * pOvershoot

        val leftX = centerX - spread - curW * 0.5f
        val rightX = centerX + spread - curW * 0.5f

        glassSpec.x = leftX
        glassSpec.y = ay
        glassSpec.w = curW
        glassSpec.h = ah

        glassSpec.x2 = rightX
        glassSpec.y2 = ay
        glassSpec.w2 = curW
        glassSpec.h2 = ah

        // Gooey liquid metaball bridge peaks smoothly mid-split/merge, sharpens once separated
        val bridgePeak = (1f - abs(pClamp - 0.5f) * 2f).coerceIn(0f, 1f)
        glassSpec.smoothK = 26f * (1f - pClamp * 0.90f) + bridgePeak * 10f
        glassSpec.opacity = effAlpha

        glassSpec.tintColor = theme.fabTint
        glassSpec.borderColor = theme.fabBorder
        glassSpec.tintColor2 = BiomeTheme.argbLerp(theme.fabTint, theme.fabTerminateTint, pClamp)
        glassSpec.borderColor2 = BiomeTheme.argbLerp(theme.fabBorder, theme.fabTerminateBorder, pClamp)

        // Position touch zones & labels to match exact Vulkan pill centers
        val halfLayoutW = ((width - gap) * 0.5f).toInt().coerceAtLeast(1)
        if (leftTouch.layoutParams.width != halfLayoutW) {
            leftTouch.layoutParams = (leftTouch.layoutParams as LayoutParams).apply { width = halfLayoutW }
            rightTouch.layoutParams = (rightTouch.layoutParams as LayoutParams).apply { width = halfLayoutW }
        }
        val localLeftCenter = (width * 0.5f) - spread
        val localRightCenter = (width * 0.5f) + spread
        leftTouch.translationX = localLeftCenter - halfLayoutW * 0.5f
        rightTouch.translationX = localRightCenter - (width - halfLayoutW * 0.5f)

        // Crossfade Start <-> Split labels & hide inactive touch targets completely
        val startAlpha = (1f - pClamp * 2.25f).coerceIn(0f, 1f)
        val splitAlpha = ((pClamp - 0.36f) / 0.64f).coerceIn(0f, 1f)
        startLayer.alpha = startAlpha
        startLayer.scaleX = 1f + pClamp * 0.14f
        startLayer.scaleY = 1f - pClamp * 0.08f
        startTouch.visibility = if (startAlpha <= 0.01f) GONE else VISIBLE

        leftTouch.alpha = splitAlpha
        leftTouch.visibility = if (splitAlpha <= 0.01f) GONE else VISIBLE
        rightTouch.alpha = splitAlpha
        rightTouch.visibility = if (splitAlpha <= 0.01f) GONE else VISIBLE

        // Pause <-> Resume vertical micro-slide crossfade
        val pauseA = (1f - pp * 2.1f).coerceIn(0f, 1f)
        val resumeA = ((pp - 0.45f) / 0.55f).coerceIn(0f, 1f)
        pauseLayer.alpha = pauseA
        pauseLayer.translationY = -dpf(10f) * pp
        resumeLayer.alpha = resumeA
        resumeLayer.translationY = dpf(10f) * (1f - pp)
    }
}
