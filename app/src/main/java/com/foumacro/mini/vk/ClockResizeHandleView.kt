package com.foumacro.mini.vk

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

/**
 * Iconic iOS 26/27 bottom-right corner resize handle for the Lock Screen Hero Clock.
 * Drag up/down to smoothly morph the variable-font clock height while width stays pinned.
 */
class ClockResizeHandleView(context: Context) : View(context) {

    var onResizeStart: (() -> Unit)? = null
    var onResizeDeltaPx: ((dyPx: Float) -> Unit)? = null
    var onResizeEnd: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dpf(v: Float): Float = v * density

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
        strokeWidth = dpf(4.4f)
        setShadowLayer(dpf(4f), 0f, dpf(1.5f), Color.argb(120, 6, 12, 24))
    }
    private val cornerPath = Path()
    private var dragging = false
    private var lastRawY = 0f

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        isClickable = true
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val inset = dpf(4.5f)
        val arm = dpf(20f)
        val rad = dpf(15f)

        cornerPath.reset()
        // Smooth rounded L-arc hugging the bottom-right corner
        cornerPath.moveTo(w - inset - arm, h - inset)
        cornerPath.lineTo(w - inset - rad, h - inset)
        cornerPath.quadTo(w - inset, h - inset, w - inset, h - inset - rad)
        cornerPath.lineTo(w - inset, h - inset - arm)

        strokePaint.color = if (dragging) Color.parseColor("#E0F2FF") else Color.WHITE
        strokePaint.strokeWidth = if (dragging) dpf(5.2f) else dpf(4.4f)
        canvas.drawPath(cornerPath, strokePaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || visibility != VISIBLE) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = true
                lastRawY = event.rawY
                parent?.requestDisallowInterceptTouchEvent(true)
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                invalidate()
                onResizeStart?.invoke()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                val dy = event.rawY - lastRawY
                lastRawY = event.rawY
                onResizeDeltaPx?.invoke(dy)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return false
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                onResizeEnd?.invoke()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
