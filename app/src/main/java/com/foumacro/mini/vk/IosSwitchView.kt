package com.foumacro.mini.vk

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.View
import kotlin.math.abs

/**
 * Crisp 50dp × 30dp iOS-style toggle switch driven by a snappy spring.
 */
class IosSwitchView(context: Context) : View(context) {

    var onCheckedChange: ((Boolean) -> Unit)? = null

    var checked: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            thumbSpring.target = if (value) 1f else 0f
            startAnimIfNeeded()
        }

    private val density = resources.displayMetrics.density
    private fun dpf(v: Float): Float = v * density

    private val thumbSpring = SpringValue.snappy(0f)
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackRect = RectF()
    private var animating = false
    private var lastNs = 0L

    private val animTick = object : Runnable {
        override fun run() {
            val now = System.nanoTime()
            val dt = if (lastNs == 0L) 0.016f else ((now - lastNs) / 1e9).toFloat().coerceIn(0.001f, 0.05f)
            lastNs = now
            val v = thumbSpring.step(dt)
            invalidate()
            if (abs(thumbSpring.target - v) > 0.002f || abs(thumbSpring.velocity) > 0.002f) {
                postOnAnimation(this)
            } else {
                thumbSpring.snap(thumbSpring.target)
                animating = false
                invalidate()
            }
        }
    }

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener {
            val next = !checked
            checked = next
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onCheckedChange?.invoke(next)
        }
    }

    fun setCheckedImmediate(value: Boolean) {
        checked = value
        thumbSpring.snap(if (value) 1f else 0f)
        animating = false
        invalidate()
    }

    private fun startAnimIfNeeded() {
        if (!animating) {
            animating = true
            lastNs = 0L
            postOnAnimation(animTick)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(dpf(46f).toInt(), dpf(27f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val p = thumbSpring.value.coerceIn(0f, 1f)
        val rad = h * 0.5f

        trackRect.set(0f, 0f, w, h)
        trackPaint.color = BiomeTheme.argbLerp(
            Color.argb(58, 255, 255, 255),
            Color.argb(232, 255, 255, 255),
            p,
        )
        canvas.drawRoundRect(trackRect, rad, rad, trackPaint)

        val thumbPad = dpf(3f)
        val thumbR = (h - thumbPad * 2f) * 0.5f
        val minCx = thumbPad + thumbR
        val maxCx = w - thumbPad - thumbR
        val cx = minCx + (maxCx - minCx) * p
        thumbPaint.color = BiomeTheme.argbLerp(
            Color.parseColor("#E5E7EB"),
            Color.parseColor("#0A1020"),
            p,
        )
        canvas.drawCircle(cx, h * 0.5f, thumbR, thumbPaint)
    }
}
