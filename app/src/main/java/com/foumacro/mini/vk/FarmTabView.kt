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
import android.widget.ScrollView
import android.widget.TextView

/**
 * Full native Farm tab matching FarmingTab.js with frosted Vulkan glass cards,
 * quick presets, and all 24 desktop-synced macro toggles.
 */
class FarmTabView(
    context: Context,
    private val fontRegular: Typeface,
    private val fontMedium: Typeface,
    private val fontBold: Typeface,
    private val glassSync: LiquidGlassSync,
) : FrameLayout(context) {

    data class ToggleDef(val key: String, val label: String, val hint: String = "")
    data class SectionDef(val title: String, val items: List<ToggleDef>)

    var onToggle: ((key: String, value: Boolean) -> Unit)? = null
    var onPreset: ((preset: String) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()
    private fun dpf(v: Float): Float = v * density

    private val scrollView: RubberBandScrollView
    private val contentCol: LinearLayout
    private val errorCard: TextView
    private val errorSpec: LiquidGlassSync.GlassSpec
    private val presetRow: LinearLayout
    private val presetSpecs = ArrayList<LiquidGlassSync.GlassSpec>()
    private val cardSpecs = ArrayList<LiquidGlassSync.GlassSpec>()
    private val switches = LinkedHashMap<String, IosSwitchView>()
    private var renderedPresets: List<String> = emptyList()
    private val presetButtons = ArrayList<Pair<String, FrameLayout>>()
    private var theme = BiomeTheme.forScene("NORMAL", "Daytime")

    private val sections = listOf(
        SectionDef(
            "Core",
            listOf(
                ToggleDef("anti_afk.enabled", "Stay in the game (Anti-AFK)", "Jumps periodically to prevent disconnect"),
                ToggleDef("auto_roll.enabled", "Keep rolling", "Turns Auto Roll back on if it turns off"),
                ToggleDef("biome_watch.enabled", "Follow the biome", "Tracks biomes for stats and alerts"),
            ),
        ),
        SectionDef(
            "Fishing",
            listOf(
                ToggleDef("fishing.enabled", "Fishing", "Walks to the water and catches fish"),
                ToggleDef("fishing.vip", "VIP pass", "Adjusts walking route speed for VIP"),
                ToggleDef("fishing.full_bag_check", "Sell when bag is full"),
                ToggleDef("fishing.sell_all", "Sell everything"),
                ToggleDef("fishing.shop_enabled", "Flarg's shop", "Spends fish points on restock"),
            ),
        ),
        SectionDef(
            "Biomes & Items",
            listOf(
                ToggleDef("items.sc_br_enabled", "Change the biome", "Uses SC and BR when ready"),
                ToggleDef("items.sc_enabled", "Use Strange Controller"),
                ToggleDef("items.br_enabled", "Use Biome Randomizer"),
                ToggleDef("items.selector_enabled", "Biome Selector"),
                ToggleDef("items.pop_enabled", "Potions for a biome"),
                ToggleDef("chalice.enabled", "Chalice boost"),
            ),
        ),
        SectionDef(
            "Merchants & Crafting",
            listOf(
                ToggleDef("merchant.enabled", "Watch for merchants", "Alerts when Mari, Jester, or Rin appears"),
                ToggleDef("merchant.collect_enabled", "Visit & buy from merchants"),
                ToggleDef("crafting.enabled", "Crafting", "Uses Stella's cauldron"),
                ToggleDef("crafting.heavenly_enabled", "Start with Heavenly Potion"),
            ),
        ),
        SectionDef(
            "Extras",
            listOf(
                ToggleDef("aura.keep_enabled", "Keep my aura on"),
                ToggleDef("aura.clip_enabled", "Record rare rolls"),
                ToggleDef("eden.enabled", "Look for Eden"),
                ToggleDef("eden.walk", "Walk to Eden"),
                ToggleDef("quests.enabled", "Quest Board"),
                ToggleDef("memory.enabled", "Memory Match"),
                ToggleDef("fischl.enabled", "Fischl's daily shop"),
            ),
        ),
    )

    init {
        scrollView = RubberBandScrollView(context).apply {
            alwaysFadeBottom = true
        }
        contentCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(42f), dp(20f), dp(124f))
        }

        contentCol.addView(makeText("Farm", 26f, fontBold, Color.WHITE).apply {
            setShadowLayer(dpf(5f), 0f, dpf(2f), Color.argb(85, 6, 12, 24))
        })
        contentCol.addView(
            makeText("Changes apply directly to FouMacro on your PC.", 13f, fontRegular, Color.argb(226, 232, 240, 255)).apply {
                setShadowLayer(dpf(4f), 0f, dpf(1f), Color.argb(72, 6, 12, 24))
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2f)
                bottomMargin = dp(14f)
            },
        )

        errorCard = makeText("", 13f, fontMedium, Color.parseColor("#FFE3E3")).apply {
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            visibility = GONE
        }
        contentCol.addView(
            errorCard,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14f)
            },
        )
        errorSpec = glassSync.add(
            LiquidGlassSync.GlassSpec(
                view = errorCard,
                clipView = scrollView,
                cornerRadiusDp = 18f,
                tintColor = Color.argb(128, 185, 42, 46),
                borderColor = Color.argb(92, 255, 165, 165),
                overlayAlpha = 0.08f,
                refractionStrength = 0f,
                specularStrength = 0.20f,
                chromaticAberration = 0f,
                shadowStrength = 0.16f,
            ),
        )

        // Quick Presets card
        val presetCard = makeGlassCard()
        presetCard.addView(makeKicker("QUICK PRESETS"))
        presetRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        presetCard.addView(presetRow)
        contentCol.addView(
            presetCard,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14f)
            },
        )

        // 5 Toggle Sections
        sections.forEach { sec ->
            val card = makeGlassCard()
            card.addView(makeKicker(sec.title.uppercase()))
            sec.items.forEachIndexed { idx, item ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(8.5f), 0, dp(8.5f))
                }
                val txtCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                txtCol.addView(makeText(item.label, 14.5f, fontMedium, Color.WHITE).apply {
                    setShadowLayer(dpf(3f), 0f, dpf(1f), Color.argb(72, 6, 12, 24))
                })
                if (item.hint.isNotEmpty()) {
                    txtCol.addView(
                        makeText(item.hint, 11.5f, fontRegular, Color.argb(200, 224, 234, 248)),
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            topMargin = dp(2f)
                        },
                    )
                }
                val sw = IosSwitchView(context).apply {
                    onCheckedChange = { next -> onToggle?.invoke(item.key, next) }
                }
                switches[item.key] = sw
                row.addView(txtCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12f) })
                row.addView(sw)
                card.addView(row)

                if (idx < sec.items.lastIndex) {
                    val div = View(context).apply { setBackgroundColor(Color.argb(38, 255, 255, 255)) }
                    card.addView(div, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(0.7f)))
                }
            }
            contentCol.addView(
                card,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(12f)
                },
            )
        }

        scrollView.addView(contentCol, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun makeGlassCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(12f))
        }
        val spec = glassSync.add(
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
        )
        cardSpecs.add(spec)
        return card
    }

    fun render(settings: SettingsPayload, error: String) {
        if (error.isNotBlank()) {
            errorCard.text = error
            errorCard.visibility = VISIBLE
        } else {
            errorCard.visibility = GONE
        }

        if (settings.presets != renderedPresets) {
            renderedPresets = settings.presets
            presetRow.removeAllViews()
            presetButtons.clear()
            settings.presets.forEachIndexed { i, p ->
                val btn = FrameLayout(context).apply {
                    setPadding(0, dp(11f), 0, dp(11f))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { onPreset?.invoke(p) }
                }
                SpringTouch.attach(btn, 0.94f)
                btn.addView(makeText(p, 14f, fontBold, Color.WHITE), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                presetButtons.add(p to btn)
                presetRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = dp(10f)
                })
            }
        }
        presetButtons.forEach { (p, btn) ->
            val act = p == settings.activePreset
            btn.background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(if (act) Color.WHITE else Color.argb(30, 255, 255, 255))
                setStroke(dp(1f), if (act) Color.WHITE else Color.argb(42, 255, 255, 255))
            }
            (btn.getChildAt(0) as? TextView)?.setTextColor(if (act) Color.parseColor("#0A1020") else Color.WHITE)
        }

        switches.forEach { (key, sw) ->
            val target = settings.getBool(key)
            if (sw.checked != target) sw.setCheckedImmediate(target)
        }
    }

    fun applyTheme(newTheme: BiomeGlassTheme) {
        theme = newTheme
        cardSpecs.forEach {
            it.tintColor = newTheme.cardTint
            it.borderColor = newTheme.cardBorder
        }
        presetSpecs.forEach {
            it.tintColor = newTheme.pillTint
            it.borderColor = newTheme.pillBorder
        }
    }

    fun setInsets(topPx: Int, bottomPx: Int) {
        (scrollView.layoutParams as LayoutParams).bottomMargin = 0
        scrollView.bottomFadeClearPx = bottomPx + dp(70f)
        scrollView.bottomFadeSpanPx = dp(96f)
        scrollView.requestLayout()
        contentCol.setPadding(dp(20f), topPx + dp(12f), dp(20f), bottomPx + dp(148f))
    }

    private fun makeKicker(label: String): TextView =
        makeText(label, 11f, fontBold, Color.argb(190, 255, 255, 255)).apply {
            letterSpacing = 0.11f
            setPadding(0, 0, 0, dp(8f))
        }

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
