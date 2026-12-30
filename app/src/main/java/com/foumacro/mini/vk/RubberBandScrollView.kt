package com.foumacro.mini.vk

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.ScrollView
import kotlin.math.abs
import kotlin.math.sign

/**
 * Authentic iPhone OS UIScrollView-style rubber-band overscroll ScrollView.
 * - Allows pulling past top and bottom bounds with progressive asymptotic resistance.
 * - Springs smoothly back to rest using a tuned harmonic spring on release.
 * - Respects child requestDisallowInterceptTouchEvent (clock resize handle & widget drag).
 * - Supports an optional always-on progressive bottom fading edge above floating chrome.
 */
open class RubberBandScrollView(context: Context) : ScrollView(context) {

    var alwaysFadeBottom: Boolean = false
        set(value) {
            field = value
            isVerticalFadingEdgeEnabled = false
            invalidate()
        }
    var bottomFadeClearPx: Int = 0
    var bottomFadeSpanPx: Int = (96f * resources.displayMetrics.density).toInt()
    var topFadeStrength: Float = 0.25f

    private val fadeMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    }
    private var lastFadeGradKey = -1L

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val bounceSpring = SpringValue(0f, stiffness = 215f, damping = 24f)
    private var velocityTracker: VelocityTracker? = null
    private var downY = 0f
    private var lastY = 0f
    private var overscrollRaw = 0f
    private var overscrollVisual = 0f
    private var inOverscroll = false
    private var childDisallowed = false
    private var springRunning = false
    private var lastFrameNs = 0L
    private var pendingFlingVy = 0f
    private var flingActive = false

    private val springTick = object : Runnable {
        override fun run() {
            val now = System.nanoTime()
            val dt = if (lastFrameNs == 0L) 0.016f
            else ((now - lastFrameNs) / 1e9).toFloat().coerceIn(0.001f, 0.033f)
            lastFrameNs = now

            val v = bounceSpring.step(dt)
            applyVisualOffset(v)

            if (abs(v) > 0.35f || abs(bounceSpring.velocity) > 8f) {
                postOnAnimation(this)
            } else {
                bounceSpring.snap(0f)
                overscrollRaw = 0f
                applyVisualOffset(0f)
                springRunning = false
            }
        }
    }

    init {
        overScrollMode = OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
    }

    private fun maxScrollY(): Int {
        val child = getChildAt(0) ?: return 0
        val contentH = child.height + paddingTop + paddingBottom
        return (contentH - height).coerceAtLeast(0)
    }

    private fun rubberBand(raw: Float, dim: Float): Float {
        if (dim <= 1f || raw == 0f) return 0f
        val c = 0.55f
        val a = abs(raw)
        return sign(raw) * ((a * dim * c) / (dim + c * a))
    }

    private fun invertRubberBand(visual: Float, dim: Float): Float {
        if (dim <= 1f || visual == 0f) return 0f
        val c = 0.55f
        val a = abs(visual).coerceAtMost(dim * 0.92f)
        return sign(visual) * ((a * dim) / (c * (dim - a)))
    }

    private fun applyVisualOffset(offsetY: Float) {
        overscrollVisual = offsetY
        val child = getChildAt(0) ?: return
        child.translationY = offsetY
    }

    private fun stopSpring() {
        if (springRunning) {
            removeCallbacks(springTick)
            springRunning = false
        }
    }

    private fun startSpringBack(initialVelocityY: Float = 0f) {
        val child = getChildAt(0)
        if (child == null || (abs(overscrollVisual) < 0.5f && abs(initialVelocityY) < 40f)) {
            overscrollRaw = 0f
            applyVisualOffset(0f)
            return
        }
        bounceSpring.snap(overscrollVisual)
        bounceSpring.target = 0f
        bounceSpring.velocity = initialVelocityY.coerceIn(-2400f, 2400f)
        lastFrameNs = 0L
        if (!springRunning) {
            springRunning = true
            postOnAnimation(springTick)
        }
    }

    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        childDisallowed = disallowIntercept
        if (disallowIntercept && inOverscroll) {
            inOverscroll = false
            startSpringBack(0f)
        }
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }

    override fun fling(velocityY: Int) {
        pendingFlingVy = velocityY.toFloat()
        flingActive = true
        super.fling(velocityY)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (flingActive && !inOverscroll) {
            val max = maxScrollY()
            val hitTop = (t == 0 && oldt > 0 && pendingFlingVy < 0f)
            val hitBot = (max > 0 && t >= max && oldt < max && pendingFlingVy > 0f)
            if (hitTop || hitBot) {
                flingActive = false
                val kick = (-pendingFlingVy * 0.22f).coerceIn(-1100f, 1100f)
                startSpringBack(kick)
            }
        }
    }

    override fun getBottomFadingEdgeStrength(): Float {
        return 0f
    }

    override fun getTopFadingEdgeStrength(): Float {
        return 0f
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (!alwaysFadeBottom || height <= 0) {
            super.dispatchDraw(canvas)
            return
        }
        val sy = scrollY.toFloat()
        val h = height.toFloat()
        val clearPx = bottomFadeClearPx.toFloat().coerceIn(0f, h * 0.45f)
        val spanPx = bottomFadeSpanPx.toFloat().coerceIn(1f, h * 0.55f)
        val fadeBot = sy + h
        val fadeClearTop = (fadeBot - clearPx).coerceAtLeast(sy)
        val fadeStart = (fadeClearTop - spanPx).coerceAtLeast(sy)

        // Draw upper non-faded region directly (zero layer overhead)
        if (fadeStart > sy) {
            val s1 = canvas.save()
            canvas.clipRect(0f, sy, width.toFloat(), fadeStart)
            super.dispatchDraw(canvas)
            canvas.restoreToCount(s1)
        }

        // Draw smooth cubic mist fade strip dissolving cleanly before the floating navbar
        val stripH = (fadeBot - fadeStart).coerceAtLeast(1f)
        val clearStop = ((fadeClearTop - fadeStart) / stripH).coerceIn(0f, 1f)
        val key = (fadeStart.toInt().toLong() shl 32) xor (fadeBot.toInt().toLong() shl 12) xor (clearStop * 1000f).toLong()
        if (key != lastFadeGradKey) {
            lastFadeGradKey = key
            fadeMaskPaint.shader = LinearGradient(
                0f, fadeStart, 0f, fadeBot,
                intArrayOf(
                    0x00000000,
                    0x55000000,
                    0xCC000000.toInt(),
                    0xFF000000.toInt(),
                    0xFF000000.toInt(),
                ),
                floatArrayOf(0f, clearStop * 0.42f, clearStop * 0.78f, clearStop, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        val s2 = canvas.saveLayer(0f, fadeStart, width.toFloat(), fadeBot, null)
        super.dispatchDraw(canvas)
        canvas.drawRect(0f, fadeStart, width.toFloat(), fadeBot, fadeMaskPaint)
        canvas.restoreToCount(s2)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            childDisallowed = false
            flingActive = false
            downY = ev.rawY
            lastY = ev.rawY
            if (springRunning) {
                stopSpring()
                overscrollRaw = invertRubberBand(overscrollVisual, height.toFloat().coerceAtLeast(300f))
            }
        }
        if (childDisallowed) return false
        return super.onInterceptTouchEvent(ev)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (childDisallowed) return false
        val dim = height.toFloat().coerceAtLeast(360f)

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                flingActive = false
                stopSpring()
                downY = ev.rawY
                lastY = ev.rawY
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain()
                velocityTracker?.addMovement(ev)
                if (abs(overscrollVisual) > 0.5f) {
                    inOverscroll = true
                    overscrollRaw = invertRubberBand(overscrollVisual, dim)
                    return true
                }
                inOverscroll = false
                overscrollRaw = 0f
                return super.onTouchEvent(ev)
            }
            MotionEvent.ACTION_MOVE -> {
                if (velocityTracker == null) velocityTracker = VelocityTracker.obtain()
                velocityTracker?.addMovement(ev)
                val dy = ev.rawY - lastY
                lastY = ev.rawY

                val curScroll = scrollY
                val maxScroll = maxScrollY()
                val pullingPastTop = (curScroll <= 0 && dy > 0f)
                val pullingPastBot = (curScroll >= maxScroll && dy < 0f)

                if (inOverscroll) {
                    overscrollRaw += dy
                    // Seamlessly hand back to native scroll when finger reverses past zero
                    if (curScroll <= 0 && overscrollRaw < 0f) {
                        val remainder = overscrollRaw
                        overscrollRaw = 0f
                        inOverscroll = false
                        applyVisualOffset(0f)
                        if (maxScroll > 0) scrollBy(0, (-remainder).toInt())
                        return true
                    } else if (curScroll >= maxScroll && overscrollRaw > 0f && maxScroll > 0) {
                        val remainder = overscrollRaw
                        overscrollRaw = 0f
                        inOverscroll = false
                        applyVisualOffset(0f)
                        scrollBy(0, (-remainder).toInt())
                        return true
                    }
                    applyVisualOffset(rubberBand(overscrollRaw, dim))
                    return true
                } else if ((pullingPastTop || pullingPastBot) && abs(ev.rawY - downY) > touchSlop * 0.25f) {
                    inOverscroll = true
                    overscrollRaw = dy
                    applyVisualOffset(rubberBand(overscrollRaw, dim))
                    return true
                }
                return super.onTouchEvent(ev)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                var vy = 0f
                velocityTracker?.let { vt ->
                    vt.addMovement(ev)
                    vt.computeCurrentVelocity(1000)
                    vy = vt.yVelocity
                    vt.recycle()
                }
                velocityTracker = null

                if (inOverscroll || abs(overscrollVisual) > 0.5f) {
                    inOverscroll = false
                    overscrollRaw = 0f
                    startSpringBack(vy * 0.32f)
                    return true
                }
                return super.onTouchEvent(ev)
            }
        }
        return super.onTouchEvent(ev)
    }

    override fun onDetachedFromWindow() {
        stopSpring()
        velocityTracker?.recycle()
        velocityTracker = null
        super.onDetachedFromWindow()
    }
}
