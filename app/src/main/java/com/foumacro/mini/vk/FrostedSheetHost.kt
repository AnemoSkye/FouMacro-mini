package com.foumacro.mini.vk

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.max

/**
 * Full-screen Layer 1 overlay host rendering all 6 frosted modals in native Vulkan:
 * - Bottom Sheets (TopSlotPicker, ClockPicker, WidgetGallery, SessionReport):
 *   Spring slide-up + interactive swipe-down with iOS rubber-band resistance & live depthBlur fade.
 * - Container-Morphing Dialogs (WeatherPreview, WeatherHistory):
 *   True Apple container expansion (bounds + cornerRadius + hardware outline clip, ZERO stretching!).
 */
class FrostedSheetHost(
    context: Context,
    private val fontRegular: Typeface,
    private val fontMedium: Typeface,
    private val fontBold: Typeface,
    private val glassSync: LiquidGlassSync,
) : FrameLayout(context) {

    enum class Style { SHEET, DIALOG }

    var onDepthChange: ((Float) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()
    private fun dpf(v: Float): Float = v * density

    private val scrim: View
    private var activeStyle = Style.SHEET
    private var activeContainer: LinearLayout? = null
    private var activeContent: LinearLayout? = null
    private var activeSpec: LiquidGlassSync.GlassSpec? = null
    private var open = false
    private var bottomInsetPx = dp(16f)

    // Springs & interactive drag state
    private val progressSpring = SpringValue(0f, stiffness = 225f, damping = 25f)
    private val widthSpring = SpringValue(0f, stiffness = 235f, damping = 24f)
    private val dragSpring = SpringValue(0f, stiffness = 290f, damping = 28f)
    private var dragging = false
    private var dragStartY = 0f
    private var dragOffsetY = 0f
    private var velocityTracker: VelocityTracker? = null

    // Outline clip tracking for DIALOG container morph
    private var dlgClipL = 0
    private var dlgClipT = 0
    private var dlgClipR = 0
    private var dlgClipB = 0
    private var dlgClipRad = 0f
    private var lastClipKey = -1L

    init {
        visibility = GONE
        clipChildren = false
        clipToPadding = false

        scrim = View(context).apply {
            isClickable = true
            setOnClickListener { dismiss() }
        }
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setBottomInsetPx(px: Int) {
        bottomInsetPx = px
    }

    fun isOpen(): Boolean = open

    fun dismiss() {
        if (!open) return
        open = false
        dragging = false
        progressSpring.target = 0f
        widthSpring.target = 0f
        dragSpring.target = 0f
    }

    private fun present(
        style: Style,
        title: String,
        subtitle: String,
        tintColor: Int = Color.argb(184, 13, 19, 32),
        cornerRadiusDp: Float = 32f,
        bodyBuilder: (LinearLayout) -> Unit,
    ) {
        clearActiveImmediate()
        activeStyle = style
        open = true
        visibility = VISIBLE
        lastClipKey = -1L
        dragOffsetY = 0f
        dragSpring.snap(0f)

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            if (style == Style.SHEET) {
                setPadding(dp(20f), dp(10f), dp(20f), dp(22f) + bottomInsetPx)
            } else {
                setPadding(dp(20f), dp(18f), dp(20f), dp(18f))
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        val l = dlgClipL.coerceIn(0, view.width)
                        val t = dlgClipT.coerceIn(0, view.height)
                        val r = dlgClipR.coerceIn(l + 1, view.width.coerceAtLeast(l + 1))
                        val b = dlgClipB.coerceIn(t + 1, view.height.coerceAtLeast(t + 1))
                        val rad = dlgClipRad.coerceAtMost(minOf(r - l, b - t) * 0.5f)
                        outline.setRoundRect(l, t, r, b, rad)
                    }
                }
            }
        }

        val contentWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        if (style == Style.SHEET) {
            val handleWrap = FrameLayout(context).apply {
                setPadding(0, dp(2f), 0, dp(10f))
            }
            val handle = View(context).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dpf(2f)
                    setColor(Color.argb(115, 255, 255, 255))
                }
            }
            handleWrap.addView(handle, LayoutParams(dp(40f), dp(4f), Gravity.CENTER))
            attachSheetDrag(handleWrap)
            contentWrap.addView(handleWrap, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12f))
        }
        val titleCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(makeText(title, 20f, fontBold, Color.WHITE, Gravity.START))
        if (subtitle.isNotEmpty()) {
            titleCol.addView(
                makeText(subtitle, 12f, fontRegular, Color.argb(210, 232, 240, 255), Gravity.START),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(2f)
                },
            )
        }
        header.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10f) })

        val closeBtn = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(42, 255, 255, 255))
                setStroke(dp(1f), Color.argb(62, 255, 255, 255))
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { dismiss() }
        }
        SpringTouch.attach(closeBtn, 0.90f)
        closeBtn.addView(
            MaterialIconFont.makeIconView(context, "close", 18f, Color.WHITE),
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        header.addView(closeBtn, LinearLayout.LayoutParams(dp(34f), dp(34f)))
        if (style == Style.SHEET) attachSheetDrag(header)
        contentWrap.addView(header)

        bodyBuilder(contentWrap)
        container.addView(contentWrap)

        val lp = if (style == Style.SHEET) {
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        } else {
            val maxW = (resources.displayMetrics.widthPixels - dp(32f)).coerceAtMost(dp(400f))
            LayoutParams(maxW, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        addView(container, lp)

        val spec = glassSync.add(
            LiquidGlassSync.GlassSpec(
                view = if (style == Style.SHEET) container else null,
                cornerRadiusDp = cornerRadiusDp,
                tintColor = tintColor,
                borderColor = Color.argb(66, 255, 255, 255),
                overlayAlpha = 0.06f,
                refractionStrength = 0f,
                specularStrength = 0.20f,
                chromaticAberration = 0f,
                shadowStrength = 0.24f,
                zLayer = 2,
                opacity = 0f,
            ),
        )

        activeContainer = container
        activeContent = contentWrap
        activeSpec = spec

        progressSpring.snap(0f)
        widthSpring.snap(0f)
        progressSpring.target = 1f
        widthSpring.target = 1f
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachSheetDrag(view: View) {
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = true
                    dragStartY = event.rawY
                    dragOffsetY = dragSpring.value
                    velocityTracker?.recycle()
                    velocityTracker = VelocityTracker.obtain()
                    velocityTracker?.addMovement(event)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) return@setOnTouchListener false
                    velocityTracker?.addMovement(event)
                    val rawDy = event.rawY - dragStartY
                    // Authentic iOS rubber-band resistance upward, 1:1 tracking downward
                    val mapped = if (rawDy < 0f) rawDy * 0.16f else rawDy
                    dragOffsetY = mapped
                    dragSpring.snap(mapped)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) return@setOnTouchListener false
                    dragging = false
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vy = velocityTracker?.yVelocity ?: 0f
                    velocityTracker?.recycle()
                    velocityTracker = null

                    if (dragOffsetY > dpf(88f) || vy > dpf(750f)) {
                        dismiss()
                    } else {
                        dragSpring.target = 0f
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun clearActiveImmediate() {
        activeSpec?.let { glassSync.remove(it) }
        activeSpec = null
        activeContainer?.let { removeView(it) }
        activeContainer = null
        activeContent = null
    }

    fun stepAndSync(dtSec: Float): Float {
        val c = activeContainer
        val spec = activeSpec
        if (c == null || spec == null) {
            onDepthChange?.invoke(0f)
            return 0f
        }

        val p = progressSpring.step(dtSec)
        val pW = widthSpring.step(dtSec)
        val pClamp = p.coerceIn(0f, 1f)

        if (!open && pClamp <= 0.005f) {
            clearActiveImmediate()
            visibility = GONE
            onDepthChange?.invoke(0f)
            return 0f
        }

        val hMeasure = if (c.height > 0) c.height else {
            val mw = if (activeStyle == Style.SHEET) width.coerceAtLeast(dp(320f))
            else (width - dp(32f)).coerceIn(dp(260f), dp(400f))
            c.measure(
                MeasureSpec.makeMeasureSpec(mw, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            c.measuredHeight.coerceAtLeast(dp(180f))
        }

        val effDepth: Float
        if (activeStyle == Style.SHEET) {
            val dragY = if (dragging) dragOffsetY else dragSpring.step(dtSec)
            val baseOffset = (1f - p) * (hMeasure.toFloat() + dpf(48f))
            c.translationY = baseOffset + dragY
            spec.opacity = pClamp
            val dragFade = (1f - (dragY / max(hMeasure.toFloat(), 1f)).coerceIn(0f, 1f))
            effDepth = (pClamp * dragFade).coerceIn(0f, 1f)
            activeContent?.alpha = 1f
        } else {
            // True Apple container-morph dialog (expands width, height, cornerRadius — ZERO stretching!)
            val targetW = c.width.takeIf { it > 0 } ?: (width - dp(32f)).coerceIn(dp(260f), dp(400f))
            val targetH = hMeasure.toFloat()
            val startW = dpf(180f).coerceAtMost(targetW.toFloat())
            val startH = dpf(56f).coerceAtMost(targetH)

            val curW = (startW + (targetW.toFloat() - startW) * pW).coerceAtLeast(dpf(120f))
            val curH = (startH + (targetH - startH) * p).coerceAtLeast(dpf(42f))
            val curR = 28f + 4f * pClamp

            val cx = width * 0.5f
            val cy = height * 0.5f
            spec.x = cx - curW * 0.5f
            spec.y = cy - curH * 0.5f
            spec.w = curW
            spec.h = curH
            spec.cornerRadiusDp = curR
            spec.opacity = (pClamp * 1.6f).coerceIn(0f, 1f)

            val clipL = ((targetW.toFloat() - curW) * 0.5f).toInt()
            val clipR = ((targetW.toFloat() + curW) * 0.5f).toInt()
            val clipT = ((targetH - curH) * 0.5f).toInt()
            val clipB = ((targetH + curH) * 0.5f).toInt()
            val key = (clipL.toLong() shl 45) xor (clipT.toLong() shl 30) xor (clipR.toLong() shl 15) xor clipB.toLong()
            if (key != lastClipKey) {
                lastClipKey = key
                dlgClipL = clipL
                dlgClipT = clipT
                dlgClipR = clipR
                dlgClipB = clipB
                dlgClipRad = dpf(curR)
                c.invalidateOutline()
            }

            activeContent?.alpha = ((pClamp - 0.18f) / 0.45f).coerceIn(0f, 1f)
            effDepth = pClamp
        }

        onDepthChange?.invoke(effDepth)
        return effDepth
    }

    // ------------------------------------------------------------------------ 1. Top Slot Picker
    fun openTopSlotPicker(selected: String, ctx: LockScreenContext, onSelect: (String) -> Unit) {
        present(Style.SHEET, "Top Text", "Choose what appears above the clock") { body ->
            val scroll = makeScroll(360f)
            val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            LockScreenModel.TOP_SLOT_OPTIONS.forEachIndexed { idx, opt ->
                val active = selected == opt.key
                val row = makeOptionRow(active).apply {
                    setOnClickListener {
                        onSelect(opt.key)
                        dismiss()
                    }
                }
                val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                col.addView(makeText(opt.label, 14.5f, fontBold, if (active) Color.parseColor("#0A1020") else Color.WHITE, Gravity.START))
                col.addView(
                    makeText(
                        LockScreenModel.evaluateTopSlot(opt.key, ctx),
                        12f, fontRegular,
                        if (active) Color.argb(185, 10, 16, 32) else Color.argb(210, 232, 240, 255),
                        Gravity.START,
                    ).apply { maxLines = 1 },
                )
                row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                if (active) row.addView(MaterialIconFont.makeIconView(context, "check-circle", 22f, Color.parseColor("#0A84FF")))
                list.addView(row, rowLp(idx > 0))
            }
            scroll.addView(list)
            body.addView(scroll)
        }
    }

    // ------------------------------------------------------------------------ 2. Clock Picker
    fun openClockPicker(
        clockMode: String,
        clockSize: String,
        ctx: LockScreenContext,
        onSelectMode: (String) -> Unit,
        onSelectSize: (String) -> Unit,
    ) {
        present(Style.SHEET, "Clock", "Pick what the large display shows and its height") { body ->
            body.addView(makeKicker("HEIGHT"))
            val segRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            val segButtons = ArrayList<Pair<String, FrameLayout>>()
            var curSize = clockSize
            fun refreshSegs() {
                segButtons.forEach { (key, btn) ->
                    val act = key == curSize
                    btn.background = GradientDrawable().apply {
                        cornerRadius = dpf(14f)
                        setColor(if (act) Color.WHITE else Color.argb(34, 255, 255, 255))
                        setStroke(dp(1f), if (act) Color.WHITE else Color.argb(44, 255, 255, 255))
                    }
                    (btn.getChildAt(0) as? TextView)?.setTextColor(if (act) Color.parseColor("#0A1020") else Color.WHITE)
                }
            }
            LockScreenModel.CLOCK_SIZE_OPTIONS.forEachIndexed { i, opt ->
                val btn = FrameLayout(context).apply {
                    setPadding(0, dp(10f), 0, dp(10f))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        curSize = opt.key
                        refreshSegs()
                        onSelectSize(opt.key)
                    }
                }
                SpringTouch.attach(btn, 0.94f)
                btn.addView(makeText(opt.label, 13f, fontBold, Color.WHITE), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                segButtons.add(opt.key to btn)
                segRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = dp(8f)
                })
            }
            refreshSegs()
            body.addView(segRow)

            body.addView(makeKicker("DATA SOURCE"), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14f) })
            val scroll = makeScroll(300f)
            val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            LockScreenModel.CLOCK_MODE_OPTIONS.forEachIndexed { idx, opt ->
                val active = clockMode == opt.key
                val live = LockScreenModel.evaluateClockDisplay(opt.key, ctx)
                val row = makeOptionRow(active).apply {
                    setOnClickListener {
                        onSelectMode(opt.key)
                        dismiss()
                    }
                }
                val iconBox = makeIconBox(opt.icon, active)
                row.addView(iconBox)
                val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                col.addView(makeText(opt.label, 14.5f, fontBold, if (active) Color.parseColor("#0A1020") else Color.WHITE, Gravity.START))
                col.addView(makeText(opt.desc, 11.5f, fontRegular, if (active) Color.argb(185, 10, 16, 32) else Color.argb(205, 232, 240, 255), Gravity.START))
                row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12f); marginEnd = dp(8f) })
                row.addView(makeText(live.text, 13.5f, fontBold, if (active) Color.parseColor("#0A84FF") else Color.WHITE))
                list.addView(row, rowLp(idx > 0))
            }
            scroll.addView(list)
            body.addView(scroll)
        }
    }

    // ------------------------------------------------------------------------ 3. Widget Gallery
    fun openWidgetGallery(
        widgetIds: List<String>,
        ctx: LockScreenContext,
        onAddWidget: (String) -> Boolean,
    ) {
        present(Style.SHEET, "Add Widgets", "") { body ->
            val currentIds = ArrayList(widgetIds)
            val subTv = makeText("", 12f, fontMedium, Color.argb(215, 232, 240, 255), Gravity.START)
            body.addView(subTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8f) })

            val scroll = makeScroll(400f)
            val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            scroll.addView(list)
            body.addView(scroll)

            fun rebuild() {
                list.removeAllViews()
                val used = LockScreenModel.totalWidgetUnits(currentIds)
                val remaining = max(0, LockScreenModel.MAX_WIDGET_UNITS - used)
                subTv.text = "$remaining of ${LockScreenModel.MAX_WIDGET_UNITS} grid units available"

                val groups = listOf(
                    "CIRCULAR  (1×1)" to LockScreenModel.WIDGET_CATALOG.filter { it.size == 1 },
                    "PILLS  (2×1)" to LockScreenModel.WIDGET_CATALOG.filter { it.size == 2 },
                    "WIDE CARDS  (4×1)" to LockScreenModel.WIDGET_CATALOG.filter { it.size == 4 },
                )
                groups.forEachIndexed { gIdx, (gTitle, items) ->
                    list.addView(
                        makeKicker(gTitle),
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            if (gIdx > 0) topMargin = dp(14f)
                        },
                    )
                    items.forEachIndexed { idx, w ->
                        val already = currentIds.contains(w.id)
                        val fits = w.size <= remaining
                        val enabled = !already && fits
                        val data = LockScreenModel.evaluateWidget(w.id, ctx)
                        val preview = when (data) {
                            is WidgetData.Simple -> if (data.subtitle.isNotEmpty()) "${data.value} · ${data.subtitle.replace('\n', ' ')}" else data.value
                            is WidgetData.Timeline -> "Colored biome strip"
                            is WidgetData.Recent -> "Now + 4 recent biomes"
                            is WidgetData.Summary -> "Working · Fish · Biomes · Best"
                        }
                        val row = makeOptionRow(false).apply {
                            alpha = if (enabled) 1f else 0.46f
                            isEnabled = enabled
                            if (enabled) {
                                setOnClickListener {
                                    if (onAddWidget(w.id)) {
                                        currentIds.add(w.id)
                                        rebuild()
                                    }
                                }
                            }
                        }
                        row.addView(makeIconBox(w.icon, false))
                        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                        col.addView(makeText(w.title, 14f, fontBold, Color.WHITE, Gravity.START))
                        col.addView(makeText(preview, 11.5f, fontRegular, Color.argb(205, 232, 240, 255), Gravity.START).apply { maxLines = 1 })
                        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12f); marginEnd = dp(8f) })
                        val tag = when {
                            already -> makeText("Added", 11.5f, fontBold, BiomeTheme.GOOD)
                            !fits -> makeText("Needs ${w.size}u", 11f, fontMedium, Color.argb(180, 255, 255, 255))
                            else -> MaterialIconFont.makeIconView(context, "add-circle", 22f, Color.WHITE)
                        }
                        row.addView(tag)
                        list.addView(row, rowLp(idx > 0))
                    }
                }
            }
            rebuild()
        }
    }

    // ------------------------------------------------------------------------ 4. Session Report
    fun openSessionReport(status: MacroStatus) {
        val rep = status.report
        val workingS = rep.workingS.takeIf { it > 0 } ?: status.runningS
        val uptimePct = (rep.uptime * 100f).toInt()
        val rate = rep.fishPerHour.toInt()
        val mSummary = if (rep.merchants.isEmpty()) "None yet"
        else rep.merchants.entries.joinToString(", ") { "${it.key} ${it.value}x" }

        present(Style.SHEET, "Session Report", "Live telemetry from your current macro run") { body ->
            val scroll = makeScroll(420f)
            val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

            fun statBox(lbl: String, value: String, sub: String): LinearLayout {
                return LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(13f), dp(12f), dp(13f), dp(12f))
                    background = GradientDrawable().apply {
                        cornerRadius = dpf(18f)
                        setColor(Color.argb(30, 255, 255, 255))
                        setStroke(dp(1f), Color.argb(42, 255, 255, 255))
                    }
                    addView(makeText(lbl, 11f, fontMedium, Color.argb(185, 255, 255, 255), Gravity.START))
                    addView(makeText(value, 21f, fontBold, Color.WHITE, Gravity.START))
                    addView(makeText(sub, 11f, fontRegular, Color.argb(215, 232, 240, 255), Gravity.START))
                }
            }

            val r1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            r1.addView(statBox("Working", LockScreenModel.formatHm(workingS), "$uptimePct% uptime"),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(5f) })
            r1.addView(statBox("Fish", rep.fish.toString(), if (rate > 0) "$rate an hour" else "No rate yet"),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(5f) })
            val r2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            r2.addView(statBox("Biomes", rep.biomesStarted.toString(), "started"),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(5f) })
            r2.addView(statBox("Items used", rep.itemsUsed.toString(), if (rep.rolls > 0) "${rep.rolls} rolls" else "tracked live"),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(5f) })
            list.addView(r1)
            list.addView(r2, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) })

            list.addView(makeKicker("THE SKY OVER THIS TIME"), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14f) })
            val tlBar = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, dpf(7f))
                    }
                }
            }
            val totalDur = rep.timeline.sumOf { max(1L, it.to - it.from) }.coerceAtLeast(1L)
            if (rep.timeline.isEmpty()) {
                tlBar.addView(View(context).apply { setBackgroundColor(Color.argb(42, 255, 255, 255)) }, LinearLayout.LayoutParams(0, dp(22f), 1f))
            } else {
                rep.timeline.forEach { seg ->
                    val w = (max(1L, seg.to - seg.from).toFloat() / totalDur.toFloat()).coerceAtLeast(0.04f)
                    tlBar.addView(View(context).apply { setBackgroundColor(seg.color) }, LinearLayout.LayoutParams(0, dp(22f), w))
                }
            }
            list.addView(tlBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(22f)))

            list.addView(makeKicker("BIOMES"), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14f) })
            rep.biomeS.forEach { (name, secs) -> list.addView(makeDetailRow(name, LockScreenModel.formatHm(secs), Color.WHITE, true)) }

            list.addView(makeKicker("WHAT GOT DONE"), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14f) })
            rep.itemsBreakdown.forEach { (tool, cnt) -> list.addView(makeDetailRow(tool, "$cnt worked", Color.WHITE, true)) }
            list.addView(makeDetailRow("Merchants", mSummary, Color.WHITE, true))
            val best = rep.bestAura
            list.addView(
                makeDetailRow(
                    "Best aura",
                    if (best != null) "${best.name}, ${LockScreenModel.formatOdds(best.odds)}" else "None yet",
                    if (best != null) Color.parseColor("#FFE599") else Color.WHITE,
                    true,
                ),
            )
            list.addView(
                makeDetailRow(
                    "Reconnects",
                    if (rep.reconnects == 0) "none needed" else "${rep.reconnects} recovered",
                    if (rep.reconnects == 0) BiomeTheme.GOOD else Color.WHITE,
                    false,
                ),
            )

            scroll.addView(list)
            body.addView(scroll)
        }
    }

    // ------------------------------------------------------------------------ 5. Weather Preview (Container-Morph Dialog!)
    fun openWeatherPreview(initial: PreviewState, onChange: (PreviewState) -> Unit) {
        present(
            Style.DIALOG,
            "Weather Preview",
            "Test Vulkan skies, time of day & clouds live",
            tintColor = Color.argb(176, 13, 19, 32),
        ) { body ->
            var state = initial
            val modeBtns = ArrayList<Pair<Boolean, FrameLayout>>()
            val timeBtns = ArrayList<Pair<String, FrameLayout>>()
            var cycleBtnRef: FrameLayout? = null
            var cycleTvRef: TextView? = null
            val cloudBtns = ArrayList<Pair<String, FrameLayout>>()
            val biomeBtns = ArrayList<Pair<String, LinearLayout>>()

            fun stylePill(v: View, active: Boolean, radiusDp: Float) {
                v.background = GradientDrawable().apply {
                    cornerRadius = dpf(radiusDp)
                    setColor(if (active) Color.WHITE else Color.argb(32, 255, 255, 255))
                    setStroke(dp(1f), if (active) Color.WHITE else Color.argb(42, 255, 255, 255))
                }
            }

            fun refreshAll() {
                modeBtns.forEach { (isPrev, btn) ->
                    val act = state.enabled == isPrev
                    stylePill(btn, act, 14f)
                    (btn.getChildAt(0) as? TextView)?.setTextColor(if (act) Color.parseColor("#0A1020") else Color.WHITE)
                }
                timeBtns.forEach { (k, btn) ->
                    val act = state.enabled && !state.autoCycle && state.timeMode == k
                    stylePill(btn, act, 12f)
                    (btn.getChildAt(0) as? TextView)?.setTextColor(if (act) Color.parseColor("#0A1020") else Color.WHITE)
                }
                val cycling = state.enabled && state.autoCycle
                cycleBtnRef?.let { stylePill(it, cycling, 999f) }
                cycleTvRef?.apply {
                    text = if (cycling) "❚❚ 24h Cycle" else "▶ 24h Cycle"
                    setTextColor(if (cycling) Color.parseColor("#0A1020") else Color.WHITE)
                }
                cloudBtns.forEach { (k, btn) ->
                    val act = state.enabled && state.cloudStyle == k
                    stylePill(btn, act, 12f)
                    (btn.getChildAt(0) as? TextView)?.setTextColor(if (act) Color.parseColor("#0A1020") else Color.WHITE)
                }
                biomeBtns.forEach { (k, chip) ->
                    val act = state.enabled && state.biome == k
                    stylePill(chip, act, 999f)
                    (chip.getChildAt(1) as? TextView)?.setTextColor(if (act) Color.parseColor("#0A1020") else Color.WHITE)
                }
            }

            fun emit(next: PreviewState) {
                state = next
                refreshAll()
                onChange(next)
            }

            val modeRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            listOf(false to "Live PC", true to "Preview").forEachIndexed { i, (isPrev, label) ->
                val btn = FrameLayout(context).apply {
                    setPadding(0, dp(10f), 0, dp(10f))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { emit(state.copy(enabled = isPrev)) }
                }
                SpringTouch.attach(btn, 0.94f)
                btn.addView(makeText(label, 13.5f, fontBold, Color.WHITE), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                modeBtns.add(isPrev to btn)
                modeRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dp(8f) })
            }
            body.addView(modeRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12f) })

            val timeHeader = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            timeHeader.addView(makeKicker("TIME OF DAY").apply { setPadding(0, 0, 0, 0) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val cTv = makeText("▶ 24h Cycle", 11f, fontBold, Color.WHITE)
            val cBtn = FrameLayout(context).apply {
                setPadding(dp(10f), dp(4.5f), dp(10f), dp(4.5f))
                isClickable = true
                isFocusable = true
                setOnClickListener { emit(state.copy(enabled = true, autoCycle = !state.autoCycle)) }
                addView(cTv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            }
            SpringTouch.attach(cBtn, 0.93f)
            cycleBtnRef = cBtn
            cycleTvRef = cTv
            timeHeader.addView(cBtn)
            body.addView(timeHeader, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(7f) })

            val timeRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            LockScreenModel.TIME_MODES.forEachIndexed { i, t ->
                val btn = FrameLayout(context).apply {
                    setPadding(dp(2f), dp(9f), dp(2f), dp(9f))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { emit(state.copy(enabled = true, timeMode = t.key, autoCycle = false)) }
                }
                SpringTouch.attach(btn, 0.93f)
                btn.addView(makeText(t.label, 12f, fontBold, Color.WHITE), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                timeBtns.add(t.key to btn)
                timeRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dp(6f) })
            }
            body.addView(timeRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12f) })

            body.addView(makeKicker("CLOUD STYLE"))
            val cloudRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            LockScreenModel.CLOUD_STYLES.forEachIndexed { i, cs ->
                val btn = FrameLayout(context).apply {
                    setPadding(dp(2f), dp(9f), dp(2f), dp(9f))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { emit(state.copy(enabled = true, cloudStyle = cs.key)) }
                }
                SpringTouch.attach(btn, 0.93f)
                btn.addView(makeText(cs.label, 11.5f, fontBold, Color.WHITE).apply { maxLines = 1 }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                cloudBtns.add(cs.key to btn)
                cloudRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dp(6f) })
            }
            body.addView(cloudRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12f) })

            val scroll = makeScroll(290f)
            val groupsCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            LockScreenModel.BIOME_GROUPS.forEach { grp ->
                groupsCol.addView(makeKicker(grp.title.uppercase()), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f) })
                // Wrapped chip rows (2–3 per row)
                var row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                var inRow = 0
                grp.items.forEachIndexed { idx, item ->
                    val chip = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                        setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { emit(state.copy(enabled = true, biome = item.key)) }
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
                        groupsCol.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6f) })
                        row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                        inRow = 0
                    }
                }
            }
            scroll.addView(groupsCol)
            body.addView(scroll)
            refreshAll()
        }
    }

    // ------------------------------------------------------------------------ 6. Weather History (Container-Morph Dialog!)
    fun openWeatherHistory(status: MacroStatus) {
        val history = status.weatherHistory
        val counts = LinkedHashMap<String, Pair<Int, String>>()
        for (h in history) {
            val key = h.pretty.ifEmpty { h.biome }
            val prev = counts[key]
            counts[key] = ((prev?.first ?: 0) + 1) to h.biome
        }

        present(
            Style.DIALOG,
            "Weather History",
            "Recent biomes spotted in the last 3 hours",
            tintColor = Color.argb(176, 13, 19, 32),
        ) { body ->
            if (counts.isNotEmpty()) {
                body.addView(makeKicker("SUMMARY"))
                var chipRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                var inRow = 0
                val entries = counts.entries.sortedByDescending { it.value.first }
                entries.forEachIndexed { idx, (name, info) ->
                    val chip = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(11f), dp(6f), dp(11f), dp(6f))
                        background = GradientDrawable().apply {
                            cornerRadius = dpf(999f)
                            setColor(Color.argb(32, 255, 255, 255))
                            setStroke(dp(1f), Color.argb(44, 255, 255, 255))
                        }
                    }
                    chip.addView(BiomeIconView.make(context, info.second, status.gameTime, 15f, Color.WHITE))
                    chip.addView(makeText(name, 12f, fontMedium, Color.WHITE), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6f); marginEnd = dp(6f) })
                    chip.addView(makeText(info.first.toString(), 12f, fontBold, Color.parseColor("#FFE599")))
                    chipRow.addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (inRow > 0) marginStart = dp(6f) })
                    inRow++
                    if (inRow == 2 || idx == entries.lastIndex) {
                        if (inRow == 1) chipRow.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(6f) })
                        body.addView(chipRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6f) })
                        chipRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                        inRow = 0
                    }
                }
            }

            body.addView(makeKicker("TIMELINE"), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) })
            val scroll = makeScroll(300f)
            val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            if (history.isEmpty()) {
                list.addView(makeText("No weather history yet. Biomes will appear here as soon as Sol's RNG reports them.", 13.5f, fontRegular, Color.argb(215, 232, 240, 255), Gravity.START))
            } else {
                history.forEachIndexed { idx, item ->
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(10f), 0, dp(10f))
                    }
                    row.addView(BiomeIconView.make(context, item.biome, status.gameTime, 24f, Color.WHITE))
                    val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    col.addView(makeText(item.pretty.ifEmpty { item.biome }, 14.5f, fontMedium, Color.WHITE, Gravity.START))
                    col.addView(makeText(LockScreenModel.formatShortTime(item.at), 11.5f, fontRegular, Color.argb(180, 232, 240, 255), Gravity.START))
                    row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12f) })
                    row.addView(makeText(LockScreenModel.formatAgo(item.at), 11.5f, fontRegular, Color.argb(215, 232, 240, 255)))
                    list.addView(row)
                    if (idx < history.lastIndex) {
                        list.addView(View(context).apply { setBackgroundColor(Color.argb(40, 255, 255, 255)) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1))
                    }
                }
            }
            scroll.addView(list)
            body.addView(scroll)
        }
    }

    // ------------------------------------------------------------------------ UI Builders
    private fun makeScroll(maxHeightDp: Float): ScrollView {
        return object : RubberBandScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val maxH = MeasureSpec.makeMeasureSpec(dp(maxHeightDp), MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, maxH)
            }
        }
    }

    private fun makeOptionRow(active: Boolean): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                cornerRadius = dpf(18f)
                setColor(if (active) Color.WHITE else Color.argb(28, 255, 255, 255))
                setStroke(dp(1f), if (active) Color.WHITE else Color.argb(38, 255, 255, 255))
            }
            SpringTouch.attach(this, 0.97f)
        }
    }

    private fun makeIconBox(iconName: String, active: Boolean): FrameLayout {
        return FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dpf(12f)
                setColor(if (active) Color.argb(36, 10, 132, 255) else Color.argb(36, 255, 255, 255))
            }
            addView(
                MaterialIconFont.makeIconView(context, iconName, 19f, if (active) Color.parseColor("#0A84FF") else Color.WHITE),
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
            )
            layoutParams = LinearLayout.LayoutParams(dp(36f), dp(36f))
        }
    }

    private fun makeDetailRow(name: String, value: String, valueColor: Int, divider: Boolean): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(9f), 0, dp(9f))
            }
            row.addView(makeText(name, 13.5f, fontMedium, Color.argb(215, 232, 240, 255), Gravity.START), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(makeText(value, 13.5f, fontBold, valueColor, Gravity.END))
            addView(row)
            if (divider) {
                addView(View(context).apply { setBackgroundColor(Color.argb(40, 255, 255, 255)) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1))
            }
        }
    }

    private fun makeKicker(text: String): TextView {
        return makeText(text, 10.5f, fontBold, Color.argb(185, 255, 255, 255), Gravity.START).apply {
            letterSpacing = 0.09f
            setPadding(0, 0, 0, dp(7f))
        }
    }

    private fun rowLp(topGap: Boolean): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            if (topGap) topMargin = dp(8f)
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
