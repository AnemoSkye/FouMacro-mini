package com.foumacro.mini.vk

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 3-tab floating iOS 27 Liquid Glass navbar ("Home", "Farm", "Settings")
 * with a spring-animated sliding frosted active indicator pill.
 */
class FloatingNavbarView(
    context: Context,
    private val fontMedium: Typeface,
    private val fontBold: Typeface,
    glassSync: LiquidGlassSync,
) : FrameLayout(context) {

    data class TabItem(val key: String, val label: String, val icon: String)

    val tabs = listOf(
        TabItem("home", "Home", "home"),
        TabItem("farm", "Farm", "bolt"),
        TabItem("settings", "Settings", "settings"),
    )

    var onSelectTab: ((String) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()
    private fun dpf(v: Float): Float = v * density

    private val activePill: View
    private val activePillBg: GradientDrawable
    private val slideSpring = SpringValue.snappy(0f)
    private val hideSpring = SpringValue.smooth(0f)
    private var selectedIndex = 0
    private var hiddenMode = false
    private var depthAlpha = 1f

    private val iconViews = ArrayList<TextView>(3)
    private val labelViews = ArrayList<TextView>(3)
    private val glassSpec: LiquidGlassSync.GlassSpec

    init {
        val theme = BiomeTheme.forScene("NORMAL", "Daytime")
        val padPx = dp(4.5f)
        setPadding(padPx, padPx, padPx, padPx)

        // Sliding active tab highlight pill
        activePillBg = GradientDrawable().apply {
            cornerRadius = dpf(25.5f)
            setColor(theme.navActivePill)
            setStroke(dp(1f), Color.argb(56, 255, 255, 255))
        }
        activePill = View(context).apply {
            background = activePillBg
        }
        addView(activePill, LayoutParams(dp(80f), LayoutParams.MATCH_PARENT))

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        tabs.forEachIndexed { idx, tab ->
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    setSelectedTab(idx)
                    onSelectTab?.invoke(tab.key)
                }
            }
            SpringTouch.attach(cell, 0.92f)
            val iconTv = MaterialIconFont.makeIconView(context, tab.icon, 20f, Color.WHITE)
            val labelTv = TextView(context).apply {
                text = tab.label
                typeface = if (idx == 0) fontBold else fontMedium
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                includeFontPadding = false
            }
            iconViews.add(iconTv)
            labelViews.add(labelTv)
            cell.addView(iconTv)
            cell.addView(labelTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(1f)
            })
            row.addView(cell, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        glassSpec = glassSync.add(
            LiquidGlassSync.GlassSpec(
                view = this,
                cornerRadiusDp = 30f,
                tintColor = theme.navTint,
                borderColor = theme.navBorder,
                overlayAlpha = 0.14f,
                refractionStrength = 0f,
                specularStrength = 0.28f,
                chromaticAberration = 0f,
                shadowStrength = 0.18f,
                zLayer = 1,
            ),
        )
        updateTabVisuals()
    }

    fun setSelectedTab(index: Int) {
        val clamped = index.coerceIn(0, tabs.size - 1)
        if (selectedIndex == clamped) return
        selectedIndex = clamped
        slideSpring.target = clamped.toFloat()
        updateTabVisuals()
    }

    private fun updateTabVisuals() {
        for (i in tabs.indices) {
            val active = (i == selectedIndex)
            iconViews[i].alpha = if (active) 1f else 0.72f
            labelViews[i].alpha = if (active) 1f else 0.76f
            labelViews[i].typeface = if (active) fontBold else fontMedium
        }
    }

    fun applyTheme(theme: BiomeGlassTheme) {
        glassSpec.tintColor = theme.navTint
        glassSpec.borderColor = theme.navBorder
        activePillBg.setColor(theme.navActivePill)
    }

    fun setHidden(hidden: Boolean) {
        hiddenMode = hidden
        hideSpring.target = if (hidden) 1f else 0f
        isEnabled = !hidden
    }

    fun setDepthAlpha(a: Float) {
        depthAlpha = a.coerceIn(0f, 1f)
    }

    fun stepAndSync(dtSec: Float) {
        val h = hideSpring.step(dtSec).coerceIn(0f, 1f)
        alpha = ((1f - h) * depthAlpha).coerceIn(0f, 1f)
        translationY = dpf(44f) * h
        visibility = if (h > 0.99f) GONE else VISIBLE

        val pos = slideSpring.step(dtSec)
        val innerW = (width - paddingLeft - paddingRight).coerceAtLeast(1)
        val tabW = innerW / tabs.size.toFloat()
        val targetW = tabW.toInt().coerceAtLeast(1)
        if (activePill.layoutParams.width != targetW) {
            activePill.layoutParams = (activePill.layoutParams as LayoutParams).apply { width = targetW }
        }
        activePill.translationX = pos * tabW
    }
}
