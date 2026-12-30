package com.foumacro.mini.vk

import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.abs

class SpringValue(
    initial: Float = 0f,
    var stiffness: Float = 190f,
    var damping: Float = 20f,
) {
    var value: Float = initial
    var target: Float = initial
    var velocity: Float = 0f

    fun snap(v: Float) {
        value = v
        target = v
        velocity = 0f
    }

    fun step(dtSec: Float): Float {
        val dt = dtSec.coerceIn(0.001f, 0.033f)
        val acc = (target - value) * stiffness - velocity * damping
        velocity += acc * dt
        value += velocity * dt
        if (abs(target - value) < 0.0008f && abs(velocity) < 0.0008f) {
            value = target
            velocity = 0f
        }
        return value
    }

    companion object {
        fun snappy(initial: Float = 0f) = SpringValue(initial, stiffness = 280f, damping = 24f)
        fun smooth(initial: Float = 0f) = SpringValue(initial, stiffness = 175f, damping = 21f)
        fun bouncy(initial: Float = 0f) = SpringValue(initial, stiffness = 210f, damping = 17f)
    }
}

object SpringTouch {
    private val downInterp = DecelerateInterpolator(1.6f)
    private val upInterp = OvershootInterpolator(1.1f)

    fun attach(view: View, scaleTo: Float = 0.955f) {
        view.setOnTouchListener { v, event ->
            if (!v.isEnabled) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .scaleX(scaleTo)
                        .scaleY(scaleTo)
                        .setDuration(110L)
                        .setInterpolator(downInterp)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(240L)
                        .setInterpolator(upInterp)
                        .start()
                }
            }
            false // Keep standard OnClickListener firing
        }
    }
}
