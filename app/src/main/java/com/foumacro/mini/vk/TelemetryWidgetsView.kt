package com.foumacro.mini.vk

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.max
import kotlin.math.sin

/**
 * Responsive 4-unit Lock Screen Telemetry Widget Dock supporting all 17 report-backed widgets,
 * Vulkan Liquid Glass rain-splash colliders, authentic Apple Customize Mode jiggle + remove badges,
 * and tap-to-swap reordering.
 */
class TelemetryWidgetsView(
    context: Context,
    private val fontRegular: Typeface,
    private val fontMedium: Typeface,
    private val fontBold: Typeface,
    private val glassSync: LiquidGlassSync,
) : LinearLayout(context) {

    var onSelectEditSlot: ((Int) -> Unit)? = null
    var onRemoveAt: ((Int) -> Unit)? = null
    var onReorderWidgets: ((List<String>) -> Unit)? = null
    var onOpenGallery: (() -> Unit)? = null
    var onOpenHistory: (() -> Unit)? = null
    var onOpenReport: (() -> Unit)? = null

    private data class BuiltContent(
        val view: View,
        val primaryTv: TextView? = null,
        val secondaryTv: TextView? = null,
    )

    private data class TileHolder(
        val idx: Int,
        val def: WidgetDef,
        val outer: FrameLayout,
        val cardView: FrameLayout,
        var contentView: View,
        val primaryTv: TextView?,
        val secondaryTv: TextView?,
        val badgeView: FrameLayout,
        val spec: LiquidGlassSync.GlassSpec,
        val mountSpring: SpringValue,
        val selectSpring: SpringValue,
        val badgeSpring: SpringValue,
        val offsetXSpring: SpringValue,
        val offsetYSpring: SpringValue,
        val phaseOffset: Float,
        var lastDataSignature: Int,
    )

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()
    private fun dpf(v: Float): Float = v * density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val tiles = ArrayList<TileHolder>()
    private var currentIds: List<String> = emptyList()
    private var editMode = false
    private var selectedIdx: Int? = null
    private var jiggleTime = 0f
    private var theme = BiomeTheme.forScene("NORMAL", "Daytime")
    private var lastCtx: LockScreenContext? = null

    // Drag-and-drop state
    private var downTileIdx = -1
    private var draggingIdx = -1
    private var downRawX = 0f
    private var downRawY = 0f
    private var dragStartCenterX = 0f
    private var dragStartCenterY = 0f
    private var dragCenterX = 0f
    private var dragCenterY = 0f
    private var dragTx = 0f
    private var dragTy = 0f
    private var lastSwapMs = 0L

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        clipChildren = false
        clipToPadding = false
    }

    fun applyTheme(newTheme: BiomeGlassTheme) {
        theme = newTheme
        tiles.forEach { t ->
            val sel = editMode && selectedIdx == t.idx
            t.spec.tintColor = if (sel) Color.argb(72, 255, 255, 255) else newTheme.cardTint
            t.spec.borderColor = if (sel) Color.WHITE else newTheme.cardBorder
        }
    }

    fun render(
        widgetIds: List<String>,
        ctx: LockScreenContext,
        isEditMode: Boolean,
        selIdx: Int?,
    ) {
        if (draggingIdx != -1 && isEditMode && widgetIds == currentIds) {
            // Do not interrupt an active drag with a redundant render
            return
        }
        val sameStructure = tiles.isNotEmpty() && widgetIds == currentIds && isEditMode == editMode
        if (sameStructure) {
            selectedIdx = selIdx
            lastCtx = ctx
            for (t in tiles) {
                val sel = editMode && selIdx == t.idx
                t.spec.tintColor = if (sel) Color.argb(72, 255, 255, 255) else theme.cardTint
                t.spec.borderColor = if (sel) Color.WHITE else theme.cardBorder
                t.spec.overlayAlpha = if (sel) 0.14f else 0.08f
                t.selectSpring.target = if (sel) 1f else 0f

                val data = LockScreenModel.evaluateWidget(t.def.id, ctx)
                val sig = data.hashCode()
                if (sig != t.lastDataSignature) {
                    t.lastDataSignature = sig
                    if (data is WidgetData.Simple && t.primaryTv != null && t.secondaryTv != null) {
                        t.primaryTv.text = data.value
                        t.primaryTv.setTextColor(data.accentColor ?: Color.WHITE)
                        t.secondaryTv.text = data.subtitle
                    } else {
                        val nextView = when (data) {
                            is WidgetData.Simple -> if (t.def.size == 1) buildCircle(t.def, data, t.cardView.width.coerceAtLeast(dp(60f))).view else buildRect(t.def, data).view
                            is WidgetData.Timeline -> buildTimeline(data)
                            is WidgetData.Recent -> buildRecent(data)
                            is WidgetData.Summary -> buildSummary(data)
                        }
                        t.cardView.removeAllViews()
                        t.cardView.addView(nextView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                        t.contentView = nextView
                    }
                }
            }
            return
        }

        val prevIds = currentIds.toSet()
        rebuildInternal(widgetIds, ctx, isEditMode, selIdx, prevIds, emptyMap())
    }

    private fun rebuildInternal(
        widgetIds: List<String>,
        ctx: LockScreenContext,
        isEditMode: Boolean,
        selIdx: Int?,
        prevIds: Set<String>,
        oldVisualPos: Map<String, Pair<Float, Float>>,
    ) {
        currentIds = widgetIds
        editMode = isEditMode
        selectedIdx = selIdx
        lastCtx = ctx

        // Clear old glass specs cleanly before rebuilding
        glassSync.removeAll(tiles.map { it.spec })
        tiles.clear()
        removeAllViews()

        val screenW = resources.displayMetrics.widthPixels
        val dockW = (screenW - dp(48f)).coerceAtLeast(dp(260f))
        val gap = dp(11f)
        val unitW = ((dockW - gap * 3) / 4f).toInt().coerceAtLeast(dp(60f))
        val rectW = unitW * 2 + gap
        val rows = LockScreenModel.layoutWidgetRows(widgetIds)
        val usedUnits = LockScreenModel.totalWidgetUnits(widgetIds)
        val canAdd = usedUnits < LockScreenModel.MAX_WIDGET_UNITS

        var runningIdx = 0
        var lastRowLayout: LinearLayout? = null
        var lastRowUsed = 0
        rows.forEachIndexed { rIdx, row ->
            val rowLayout = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = if (isEditMode) (Gravity.START or Gravity.CENTER_VERTICAL) else Gravity.CENTER
                clipChildren = false
                clipToPadding = false
            }
            lastRowLayout = rowLayout
            lastRowUsed = row.used
            val rowLp = LayoutParams(dockW, LayoutParams.WRAP_CONTENT).apply {
                if (rIdx > 0) topMargin = gap
            }

            row.items.forEachIndexed { iIdx, def ->
                val idx = runningIdx++
                val data = LockScreenModel.evaluateWidget(def.id, ctx)
                val isSelected = isEditMode && selIdx == idx
                val wPx = when (def.size) { 1 -> unitW; 2 -> rectW; else -> dockW }
                val hPx = if (def.size == 4) unitW + dp(14f) else unitW
                val radDp = when (def.size) { 1 -> (unitW / density) * 0.5f; 2 -> 24f; else -> 24f }

                val outer = FrameLayout(context).apply {
                    clipChildren = false
                    clipToPadding = false
                }
                val cardView = FrameLayout(context).apply {
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        if (editMode) {
                            onSelectEditSlot?.invoke(idx)
                        } else if (def.id == "recent_biomes_wide") {
                            onOpenHistory?.invoke()
                        } else {
                            onOpenReport?.invoke()
                        }
                    }
                }
                SpringTouch.attach(cardView, 0.945f)

                val built = when (data) {
                    is WidgetData.Simple -> if (def.size == 1) buildCircle(def, data, unitW) else buildRect(def, data)
                    is WidgetData.Timeline -> BuiltContent(buildTimeline(data))
                    is WidgetData.Recent -> BuiltContent(buildRecent(data))
                    is WidgetData.Summary -> BuiltContent(buildSummary(data))
                }
                val content = built.view
                cardView.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                outer.addView(cardView, FrameLayout.LayoutParams(wPx, hPx))

                // Authentic white iOS edit-mode remove badge (−)
                val badge = FrameLayout(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.WHITE)
                    }
                    elevation = dpf(5f)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { onRemoveAt?.invoke(idx) }
                    alpha = if (isEditMode) 1f else 0f
                    scaleX = if (isEditMode) 1f else 0f
                    scaleY = if (isEditMode) 1f else 0f
                    visibility = if (isEditMode) VISIBLE else GONE
                }
                badge.addView(
                    MaterialIconFont.makeIconView(context, "remove", 14f, Color.parseColor("#0A1020")),
                    FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
                )
                outer.addView(
                    badge,
                    FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.TOP or Gravity.START).apply {
                        topMargin = -dp(5f)
                        marginStart = -dp(5f)
                    },
                )

                val lp = LayoutParams(wPx, hPx)
                if (iIdx > 0) lp.marginStart = gap
                rowLayout.addView(outer, lp)

                val spec = glassSync.add(
                    LiquidGlassSync.GlassSpec(
                        view = cardView,
                        cornerRadiusDp = radDp,
                        tintColor = if (isSelected) Color.argb(72, 255, 255, 255) else theme.cardTint,
                        borderColor = if (isSelected) Color.WHITE else theme.cardBorder,
                        overlayAlpha = if (isSelected) 0.14f else 0.08f,
                        refractionStrength = 0f,
                        specularStrength = 0.22f,
                        chromaticAberration = 0f,
                        shadowStrength = 0.15f,
                        collidesRain = true,
                        zLayer = 0,
                    ),
                )

                tiles.add(
                    TileHolder(
                        idx = idx,
                        def = def,
                        outer = outer,
                        cardView = cardView,
                        contentView = content,
                        primaryTv = built.primaryTv,
                        secondaryTv = built.secondaryTv,
                        badgeView = badge,
                        spec = spec,
                        mountSpring = SpringValue(if (prevIds.contains(def.id)) 1f else 0.92f, stiffness = 220f, damping = 18f).apply { target = 1f },
                        selectSpring = SpringValue.bouncy(if (isSelected) 1f else 0f),
                        badgeSpring = SpringValue.bouncy(if (isEditMode) 1f else 0f),
                        offsetXSpring = SpringValue(0f, stiffness = 260f, damping = 24f),
                        offsetYSpring = SpringValue(0f, stiffness = 260f, damping = 24f),
                        phaseOffset = idx * 1.37f,
                        lastDataSignature = data.hashCode(),
                    ),
                )
            }
            addView(rowLayout, rowLp)
        }

        if (oldVisualPos.isNotEmpty()) {
            // Seed spring offsets after layout so swapped tiles glide smoothly into their new slots
            post {
                for (t in tiles) {
                    if (t.idx == draggingIdx) continue
                    val prev = oldVisualPos[t.def.id] ?: continue
                    val restX = getTileRestX(t)
                    val restY = getTileRestY(t)
                    t.offsetXSpring.snap(prev.first - restX)
                    t.offsetYSpring.snap(prev.second - restY)
                    t.offsetXSpring.target = 0f
                    t.offsetYSpring.target = 0f
                }
            }
        }

        if (isEditMode && canAdd) {
            val slot = FrameLayout(context).apply {
                clipChildren = false
                clipToPadding = false
            }
            val addSize = dp(50f)
            val addCircle = FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(34, 255, 255, 255))
                    setStroke(dp(1.3f), Color.argb(176, 255, 255, 255), dpf(6f), dpf(4f))
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { onOpenGallery?.invoke() }
            }
            SpringTouch.attach(addCircle, 0.90f)
            addCircle.addView(
                MaterialIconFont.makeIconView(context, "add", 22f, Color.WHITE),
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
            )
            slot.addView(addCircle, FrameLayout.LayoutParams(addSize, addSize, Gravity.CENTER))

            val targetRow = lastRowLayout
            if (targetRow != null && lastRowUsed + 1 <= 4) {
                targetRow.addView(slot, LayoutParams(unitW, unitW).apply { marginStart = gap })
            } else {
                val addRow = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    clipChildren = false
                    clipToPadding = false
                }
                addRow.addView(slot, LayoutParams(unitW, unitW))
                addView(addRow, LayoutParams(dockW, LayoutParams.WRAP_CONTENT).apply {
                    if (rows.isNotEmpty()) topMargin = gap
                })
            }
        } else if (!isEditMode && rows.isEmpty()) {
            val hint = FrameLayout(context).apply {
                background = makeDashedBg(Color.argb(16, 255, 255, 255), Color.argb(105, 255, 255, 255), 18f)
                isClickable = true
                isFocusable = true
                setOnClickListener { onOpenGallery?.invoke() }
            }
            hint.addView(
                makeText("Long-press anywhere to add widgets", 12f, fontMedium, Color.argb(220, 255, 255, 255)),
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
            )
            addView(hint, LayoutParams(dockW, dp(46f)))
        }
    }

    private fun getTileRestX(t: TileHolder): Float {
        val row = t.outer.parent as? View ?: return t.outer.left.toFloat()
        return row.left.toFloat() + t.outer.left.toFloat()
    }

    private fun getTileRestY(t: TileHolder): Float {
        val row = t.outer.parent as? View ?: return t.outer.top.toFloat()
        return row.top.toFloat() + t.outer.top.toFloat()
    }

    private fun hitTestTile(localX: Float, localY: Float, excludeIdx: Int = -1): Int {
        for (t in tiles) {
            if (t.idx == excludeIdx) continue
            val l = getTileRestX(t)
            val top = getTileRestY(t)
            val r = l + t.outer.width.coerceAtLeast(1)
            val b = top + t.outer.height.coerceAtLeast(1)
            if (localX in l..r && localY in top..b) return t.idx
        }
        return -1
    }

    private fun isInsideRemoveBadge(t: TileHolder, localX: Float, localY: Float): Boolean {
        if (t.badgeView.visibility != VISIBLE) return false
        val l = getTileRestX(t) + t.badgeView.left - dp(6f)
        val top = getTileRestY(t) + t.badgeView.top - dp(6f)
        val r = l + t.badgeView.width + dp(12f)
        val b = top + t.badgeView.height + dp(12f)
        return localX in l..r && localY in top..b
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!editMode || tiles.isEmpty()) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val idx = hitTestTile(ev.x, ev.y)
                downTileIdx = idx
                if (idx in tiles.indices) {
                    val t = tiles[idx]
                    if (isInsideRemoveBadge(t, ev.x, ev.y)) {
                        downTileIdx = -1
                        return false
                    }
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (downTileIdx !in tiles.indices) return false
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (dx * dx + dy * dy > touchSlop * touchSlop) {
                    beginDrag(downTileIdx)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                downTileIdx = -1
            }
        }
        return false
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!editMode || draggingIdx !in tiles.indices) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                dragCenterX = dragStartCenterX + (ev.rawX - downRawX)
                dragCenterY = dragStartCenterY + (ev.rawY - downRawY)
                val cur = tiles[draggingIdx]
                dragTx = dragCenterX - (getTileRestX(cur) + cur.outer.width * 0.5f)
                dragTy = dragCenterY - (getTileRestY(cur) + cur.outer.height * 0.5f)
                cur.outer.translationX = dragTx
                cur.outer.translationY = dragTy

                val nowMs = System.currentTimeMillis()
                if (nowMs - lastSwapMs >= 200L) {
                    val targetIdx = hitTestTile(dragCenterX, dragCenterY, excludeIdx = draggingIdx)
                    if (targetIdx in tiles.indices && targetIdx != draggingIdx) {
                        performDragSwap(draggingIdx, targetIdx)
                        lastSwapMs = nowMs
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                endDrag()
                return true
            }
        }
        return true
    }

    private fun beginDrag(idx: Int) {
        val t = tiles.getOrNull(idx) ?: return
        draggingIdx = idx
        parent?.requestDisallowInterceptTouchEvent(true)
        dragStartCenterX = getTileRestX(t) + t.outer.width * 0.5f
        dragStartCenterY = getTileRestY(t) + t.outer.height * 0.5f
        dragCenterX = dragStartCenterX
        dragCenterY = dragStartCenterY
        dragTx = 0f
        dragTy = 0f
        t.spec.zLayer = 2
        t.outer.elevation = dpf(10f)
        t.outer.translationZ = dpf(14f)
        (t.outer.parent as? View)?.translationZ = dpf(14f)
        t.selectSpring.target = 1.4f
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun performDragSwap(fromIdx: Int, toIdx: Int) {
        val ctx = lastCtx ?: return
        if (fromIdx !in currentIds.indices || toIdx !in currentIds.indices) return

        val oldVisualPos = HashMap<String, Pair<Float, Float>>(tiles.size)
        for (t in tiles) {
            oldVisualPos[t.def.id] = (getTileRestX(t) + t.outer.translationX) to (getTileRestY(t) + t.outer.translationY)
        }

        val nextIds = ArrayList(currentIds)
        val moved = nextIds.removeAt(fromIdx)
        nextIds.add(toIdx, moved)

        draggingIdx = toIdx
        rebuildInternal(nextIds, ctx, true, null, currentIds.toSet(), oldVisualPos)

        val lifted = tiles.getOrNull(draggingIdx)
        if (lifted != null) {
            lifted.spec.zLayer = 2
            lifted.outer.elevation = dpf(10f)
            lifted.outer.translationZ = dpf(14f)
            (lifted.outer.parent as? View)?.translationZ = dpf(14f)
            lifted.selectSpring.snap(1.4f)
            post {
                val cur = tiles.getOrNull(draggingIdx) ?: return@post
                dragTx = dragCenterX - (getTileRestX(cur) + cur.outer.width * 0.5f)
                dragTy = dragCenterY - (getTileRestY(cur) + cur.outer.height * 0.5f)
                cur.outer.translationX = dragTx
                cur.outer.translationY = dragTy
            }
        }
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        onReorderWidgets?.invoke(nextIds)
    }

    private fun endDrag() {
        val idx = draggingIdx
        draggingIdx = -1
        downTileIdx = -1
        parent?.requestDisallowInterceptTouchEvent(false)
        val t = tiles.getOrNull(idx) ?: return
        t.offsetXSpring.snap(dragTx)
        t.offsetYSpring.snap(dragTy)
        t.offsetXSpring.target = 0f
        t.offsetYSpring.target = 0f
        t.selectSpring.target = 0f
        t.spec.zLayer = 0
        t.outer.elevation = 0f
        t.outer.translationZ = 0f
        (t.outer.parent as? View)?.translationZ = 0f
    }

    fun stepAndSync(dtSec: Float) {
        if (editMode) jiggleTime += dtSec
        for (t in tiles) {
            val ms = t.mountSpring.step(dtSec)
            val ss = t.selectSpring.step(dtSec)
            val bs = t.badgeSpring.step(dtSec).coerceIn(0f, 1.15f)
            val ox = t.offsetXSpring.step(dtSec)
            val oy = t.offsetYSpring.step(dtSec)

            val scale = ms * (1f + ss * 0.05f)
            t.outer.scaleX = scale
            t.outer.scaleY = scale

            val isDragged = (t.idx == draggingIdx)
            if (isDragged) {
                t.outer.translationX = dragTx
                t.outer.translationY = dragTy
                t.contentView.rotation = 0f
            } else if (editMode) {
                val freq = 15.5f + (t.idx % 3) * 1.4f
                val wave = sin(jiggleTime * freq + t.phaseOffset)
                val wave2 = sin(jiggleTime * (freq * 0.7f) + t.phaseOffset * 1.5f)
                val maxDeg = when (t.def.size) { 4 -> 0.55f; 2 -> 0.95f; else -> 1.35f }
                // Micro-orbit keeps Vulkan glass & text moving smoothly together
                t.outer.translationX = wave * dpf(0.75f) + ox
                t.outer.translationY = wave2 * dpf(0.55f) + oy
                t.contentView.rotation = wave * maxDeg
            } else {
                t.outer.translationX = ox
                t.outer.translationY = oy
                t.contentView.rotation = 0f
            }

            if (bs > 0.02f) {
                t.badgeView.visibility = VISIBLE
                t.badgeView.alpha = bs.coerceIn(0f, 1f)
                t.badgeView.scaleX = bs
                t.badgeView.scaleY = bs
            } else {
                t.badgeView.visibility = GONE
                t.badgeView.alpha = 0f
            }
        }
    }

    private fun accentForWidget(id: String): Int = when (id) {
        "session_rect", "biome_timer_rect", "reconnects_circle" -> Color.parseColor("#7CC4FA")
        "best_aura_rect", "rolls_circle", "merchants_circle", "merchants_rect" -> Color.parseColor("#FDE68A")
        "fish_circle", "fish_rate_rect", "uptime_circle", "biomes_circle" -> Color.parseColor("#6EE7B7")
        "aura_rect", "items_circle", "items_rect" -> Color.parseColor("#D8B4FE")
        else -> Color.parseColor("#E6F0FF")
    }

    private fun buildCircle(def: WidgetDef, data: WidgetData.Simple, unitW: Int): BuiltContent {
        val iconView = MaterialIconFont.makeIconView(context, def.icon, 13f, accentForWidget(def.id))
        val numSp = if (unitW < dp(76f)) 20f else 22f
        val valTv = makeText(data.value, numSp, fontBold, data.accentColor ?: Color.WHITE).apply {
            maxLines = 1
            letterSpacing = -0.02f
            setShadowLayer(dpf(4f), 0f, dpf(1f), Color.argb(90, 6, 12, 24))
        }
        val subTv = makeText(data.subtitle, 8.8f, fontMedium, Color.argb(210, 255, 255, 255)).apply {
            maxLines = 2
            setLineSpacing(0f, 0.94f)
            setShadowLayer(dpf(3f), 0f, dpf(1f), Color.argb(80, 6, 12, 24))
        }
        val root = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(7f), dp(6f), dp(7f), dp(6f))
            addView(iconView)
            addView(valTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2f) })
            addView(subTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(1f) })
        }
        return BuiltContent(root, valTv, subTv)
    }

    private fun buildRect(def: WidgetDef, data: WidgetData.Simple): BuiltContent {
        val eyebrow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconBadge = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dpf(6f)
                setColor(Color.argb(36, 255, 255, 255))
            }
            addView(
                MaterialIconFont.makeIconView(context, def.icon, 11.5f, accentForWidget(def.id)),
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
            )
        }
        eyebrow.addView(iconBadge, LayoutParams(dp(19f), dp(19f)))
        eyebrow.addView(
            makeText(def.title.uppercase(Locale.US), 9.5f, fontBold, Color.argb(200, 255, 255, 255), Gravity.START).apply {
                letterSpacing = 0.06f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6f) },
        )

        val valTv = makeText(data.value, 19.5f, fontBold, data.accentColor ?: Color.WHITE, Gravity.START).apply {
            maxLines = 1
            letterSpacing = -0.02f
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(dpf(4f), 0f, dpf(1f), Color.argb(90, 6, 12, 24))
        }
        val subTv = makeText(data.subtitle, 10.5f, fontRegular, Color.argb(200, 255, 255, 255), Gravity.START).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(dpf(3f), 0f, dpf(1f), Color.argb(80, 6, 12, 24))
        }
        val root = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13f), dp(9f), dp(13f), dp(9f))
            addView(eyebrow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(valTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5f) })
            addView(subTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(1.5f) })
        }
        return BuiltContent(root, valTv, subTv)
    }

    private fun buildTimeline(data: WidgetData.Timeline): View {
        val total = data.segments.sumOf { max(1L, it.to - it.from) }.coerceAtLeast(1L)
        return LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))

            val header = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            header.addView(MaterialIconFont.makeIconView(context, "timeline", 12f, Color.parseColor("#7CC4FA")))
            header.addView(
                makeText("SKY TIMELINE", 9.5f, fontBold, Color.argb(200, 255, 255, 255), Gravity.START).apply {
                    letterSpacing = 0.06f
                },
                LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(5f) },
            )
            header.addView(
                makeText(LockScreenModel.formatHm(total).replace(" 00s", ""), 9.5f, fontMedium, Color.argb(176, 255, 255, 255), Gravity.END),
            )
            addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

            val bar = LinearLayout(context).apply {
                orientation = HORIZONTAL
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, dpf(6f))
                    }
                }
            }
            if (data.segments.isEmpty()) {
                bar.addView(View(context).apply { setBackgroundColor(Color.argb(46, 255, 255, 255)) }, LayoutParams(0, dp(12f), 1f))
            } else {
                data.segments.forEach { seg ->
                    val w = (max(1L, seg.to - seg.from).toFloat() / total.toFloat()).coerceAtLeast(0.04f)
                    bar.addView(View(context).apply { setBackgroundColor(seg.color) }, LayoutParams(0, dp(12f), w))
                }
            }
            addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, dp(12f)).apply { topMargin = dp(8f) })

            val legend = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            data.biomes.forEachIndexed { idx, (name, secs) ->
                val itemColor = LockScreenModel.ALL_BIOMES.firstOrNull {
                    it.label.equals(name, ignoreCase = true) || it.key.equals(name, ignoreCase = true)
                }?.color ?: Color.parseColor("#B4BAC2")
                val entry = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = when (idx) {
                        0 -> Gravity.START or Gravity.CENTER_VERTICAL
                        data.biomes.lastIndex -> Gravity.END or Gravity.CENTER_VERTICAL
                        else -> Gravity.CENTER
                    }
                }
                entry.addView(View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(itemColor)
                    }
                }, LayoutParams(dp(6f), dp(6f)))
                val txt = "$name ${LockScreenModel.formatHm(secs).replace(" 00s", "")}"
                entry.addView(
                    makeText(txt, 9.5f, fontMedium, Color.argb(226, 255, 255, 255), Gravity.START).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    },
                    LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(4f) },
                )
                legend.addView(entry, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            addView(legend, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(7f) })
        }
    }

    private fun buildRecent(data: WidgetData.Recent): View {
        return LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), dp(9f), dp(14f), dp(9f))

            val header = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            header.addView(MaterialIconFont.makeIconView(context, "history", 12f, Color.parseColor("#D8B4FE")))
            header.addView(
                makeText("RECENT BIOMES", 9.5f, fontBold, Color.argb(194, 255, 255, 255), Gravity.START).apply {
                    letterSpacing = 0.06f
                },
                LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(5f) },
            )
            header.addView(
                makeText("Last 3h", 9.5f, fontMedium, Color.argb(158, 255, 255, 255), Gravity.END),
            )
            addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

            val strip = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            data.items.forEachIndexed { idx, slot ->
                val isNow = idx == 0
                val col = LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(2f), dp(4f), dp(2f), dp(4f))
                    if (isNow) {
                        background = GradientDrawable().apply {
                            cornerRadius = dpf(11f)
                            setColor(Color.argb(33, 255, 255, 255))
                        }
                    }
                }
                col.addView(
                    makeText(slot.label, 10.5f, if (isNow) fontBold else fontMedium, if (isNow) Color.WHITE else Color.argb(200, 255, 255, 255)).apply {
                        maxLines = 1
                    },
                )
                col.addView(
                    BiomeIconView.make(context, slot.biome, slot.gameTime, 21f, Color.WHITE),
                    LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f) },
                )
                strip.addView(col, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            addView(strip, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(7f) })
        }
    }

    private fun buildSummary(data: WidgetData.Summary): View {
        return LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            data.cells.forEachIndexed { idx, cell ->
                if (idx > 0) {
                    addView(
                        View(context).apply { setBackgroundColor(Color.argb(46, 255, 255, 255)) },
                        LayoutParams(dp(0.7f), dp(36f)).apply {
                            marginStart = dp(6f)
                            marginEnd = dp(6f)
                        },
                    )
                }
                val col = LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                col.addView(
                    makeText(cell.label.uppercase(Locale.US), 9f, fontBold, Color.argb(174, 255, 255, 255), Gravity.START).apply {
                        letterSpacing = 0.05f
                        maxLines = 1
                    },
                )
                col.addView(
                    makeText(cell.value, 15.5f, fontBold, Color.WHITE, Gravity.START).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    },
                    LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3f) },
                )
                col.addView(
                    makeText(cell.sub, 10f, fontMedium, Color.parseColor("#C4E4FF"), Gravity.START).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    },
                    LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(1.5f) },
                )
                addView(col, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
        }
    }

    private fun makeDashedBg(fill: Int, stroke: Int, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = dpf(radiusDp)
            setColor(fill)
            setStroke(dp(1.25f), stroke, dpf(6f), dpf(4f))
        }
    }

    private fun makeText(label: String, sizeSp: Float, tf: Typeface, color: Int, grav: Int = Gravity.CENTER): TextView {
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
