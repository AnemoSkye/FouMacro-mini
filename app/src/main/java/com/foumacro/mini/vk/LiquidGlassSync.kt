package com.foumacro.mini.vk

import android.graphics.Color
import android.graphics.RectF
import android.view.Choreographer
import android.view.View

class LiquidGlassSync(
    private val rootView: View,
    private val maxSurfaces: Int = 24,
) : Choreographer.FrameCallback {

    data class GlassSpec(
        var view: View? = null,
        var clipView: View? = null,
        var x: Float = 0f,
        var y: Float = 0f,
        var w: Float = 0f,
        var h: Float = 0f,
        var x2: Float = 0f,
        var y2: Float = 0f,
        var w2: Float = 0f,
        var h2: Float = 0f,
        var cornerRadiusDp: Float = 26f,
        var cornerRadius2Dp: Float = 26f,
        var tintColor: Int = Color.argb(66, 255, 255, 255),
        var borderColor: Int = Color.argb(128, 255, 255, 255),
        var tintColor2: Int = 0, // 0 = inherit tintColor
        var borderColor2: Int = 0, // 0 = inherit borderColor
        var useDualTint: Boolean = false,
        var overlayAlpha: Float = 0.08f,
        var refractionStrength: Float = 0.0f,
        var specularStrength: Float = 0.25f,
        var smoothK: Float = 0f,
        var opacity: Float = 1.0f,
        var chromaticAberration: Float = 0.0f,
        var blurMix: Float = 1.0f,
        var shadowStrength: Float = 0.16f,
        var collidesRain: Boolean = false,
        var softBottomFade: Boolean = false,
        var zLayer: Int = 0, // 0 = Base (below depth blur), 1 = Overlay (above depth blur)
        var visible: Boolean = true,
    )

    private val entries = ArrayList<GlassSpec>(maxSurfaces)
    private val textLayers = ArrayList<VulkanOverlayTextView>(2)
    private val packed = FloatArray(maxSurfaces * VulkanWeatherEngine.GLASS_FLOATS_PER_SURFACE)
    private val tempRect = RectF()
    private val clipRect = RectF()
    private val density = rootView.resources.displayMetrics.density
    private var running = false
    private var onFrameHook: ((Float) -> Unit)? = null
    private var lastFrameNs = 0L

    fun add(spec: GlassSpec): GlassSpec {
        entries.add(spec)
        return spec
    }

    fun remove(spec: GlassSpec) {
        entries.remove(spec)
    }

    fun removeAll(specs: Collection<GlassSpec>) {
        entries.removeAll(specs.toSet())
    }

    fun addTextLayer(view: VulkanOverlayTextView) {
        if (!textLayers.contains(view)) textLayers.add(view)
    }

    fun clear() {
        entries.clear()
        textLayers.clear()
    }

    fun setOnFrameHook(hook: ((dtSec: Float) -> Unit)?) {
        onFrameHook = hook
    }

    fun start() {
        if (running) return
        running = true
        lastFrameNs = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stop() {
        if (!running) return
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = if (lastFrameNs == 0L) 0.016f
        else ((frameTimeNanos - lastFrameNs) / 1_000_000_000.0).toFloat().coerceIn(0.001f, 0.05f)
        lastFrameNs = frameTimeNanos

        onFrameHook?.invoke(dt)

        val rootW = rootView.width.toFloat().coerceAtLeast(1f)
        val rootH = rootView.height.toFloat().coerceAtLeast(1f)

        // Sync cached-glyph Vulkan text layers (Slot 0 Clock, Slot 1 Subtitle)
        for (i in 0 until textLayers.size) {
            textLayers[i].syncToVulkan(rootView)
        }

        var count = 0
        for (i in 0 until entries.size) {
            if (count >= maxSurfaces) break
            val spec = entries[i]
            if (!spec.visible || spec.opacity <= 0.005f) continue

            val rx: Float
            val ry: Float
            val rw: Float
            val rh: Float
            var effOpacity = spec.opacity
            var effCornerDp = spec.cornerRadiusDp

            val v = spec.view
            if (v != null) {
                if (v.visibility != View.VISIBLE || v.width <= 0 || v.height <= 0) continue
                val accAlpha = computeTransformedBounds(v, rootView, tempRect)
                if (accAlpha <= 0.005f) continue
                rx = tempRect.left
                ry = tempRect.top
                rw = tempRect.width()
                rh = tempRect.height()
                effOpacity *= accAlpha
                val uniformScale = minOf(rw / v.width.toFloat(), rh / v.height.toFloat()).coerceIn(0.25f, 2.0f)
                effCornerDp *= uniformScale
            } else {
                if (spec.w <= 0f || spec.h <= 0f) continue
                rx = spec.x
                ry = spec.y
                rw = spec.w
                rh = spec.h
            }

            var cl = 0f
            var ct = 0f
            var cr = rootW
            var cb = rootH
            val cv = spec.clipView
            if (cv != null && cv.visibility == View.VISIBLE && cv.width > 0 && cv.height > 0) {
                computeTransformedBounds(cv, rootView, clipRect)
                cl = clipRect.left.coerceAtLeast(0f)
                ct = clipRect.top.coerceAtLeast(0f)
                cr = clipRect.right.coerceAtMost(rootW)
                cb = clipRect.bottom.coerceAtMost(rootH)
                if (cr <= cl || cb <= ct) continue
            }

            val b = count * VulkanWeatherEngine.GLASS_FLOATS_PER_SURFACE
            // rect
            packed[b + 0] = rx
            packed[b + 1] = ry
            packed[b + 2] = rw
            packed[b + 3] = rh
            // rect2
            packed[b + 4] = spec.x2
            packed[b + 5] = spec.y2
            packed[b + 6] = spec.w2
            packed[b + 7] = spec.h2
            // clipRect
            packed[b + 8] = cl
            packed[b + 9] = ct
            packed[b + 10] = cr
            packed[b + 11] = cb
            // tint
            packed[b + 12] = Color.red(spec.tintColor) / 255f
            packed[b + 13] = Color.green(spec.tintColor) / 255f
            packed[b + 14] = Color.blue(spec.tintColor) / 255f
            packed[b + 15] = Color.alpha(spec.tintColor) / 255f
            // borderColor
            packed[b + 16] = Color.red(spec.borderColor) / 255f
            packed[b + 17] = Color.green(spec.borderColor) / 255f
            packed[b + 18] = Color.blue(spec.borderColor) / 255f
            packed[b + 19] = Color.alpha(spec.borderColor) / 255f
            // tint2 (negative alpha tells shader to inherit tint)
            if (spec.useDualTint) {
                packed[b + 20] = Color.red(spec.tintColor2) / 255f
                packed[b + 21] = Color.green(spec.tintColor2) / 255f
                packed[b + 22] = Color.blue(spec.tintColor2) / 255f
                packed[b + 23] = Color.alpha(spec.tintColor2) / 255f
                packed[b + 24] = Color.red(spec.borderColor2) / 255f
                packed[b + 25] = Color.green(spec.borderColor2) / 255f
                packed[b + 26] = Color.blue(spec.borderColor2) / 255f
                packed[b + 27] = Color.alpha(spec.borderColor2) / 255f
            } else {
                packed[b + 20] = 0f; packed[b + 21] = 0f; packed[b + 22] = 0f; packed[b + 23] = -1f
                packed[b + 24] = 0f; packed[b + 25] = 0f; packed[b + 26] = 0f; packed[b + 27] = -1f
            }
            // style
            packed[b + 28] = effCornerDp * density
            packed[b + 29] = spec.overlayAlpha
            packed[b + 30] = spec.refractionStrength
            packed[b + 31] = spec.specularStrength
            // morphParams
            packed[b + 32] = spec.smoothK * density
            packed[b + 33] = spec.cornerRadius2Dp * density
            packed[b + 34] = effOpacity
            packed[b + 35] = spec.chromaticAberration
            // extra
            packed[b + 36] = spec.blurMix
            packed[b + 37] = spec.shadowStrength
            var flags = 0
            if (spec.collidesRain) flags = flags or VulkanWeatherEngine.GLASS_FLAG_COLLIDES_RAIN
            if (spec.softBottomFade) flags = flags or VulkanWeatherEngine.GLASS_FLAG_SOFT_BOTTOM_FADE
            packed[b + 38] = flags.toFloat()
            packed[b + 39] = spec.zLayer.toFloat()

            count++
        }

        VulkanWeatherEngine.updateGlassSurfaces(packed, count)
        Choreographer.getInstance().postFrameCallback(this)
    }

    companion object {
        /**
         * Walks view -> rootView accumulating scale, translation, scroll offset, and alpha
         * so pressed/receding/scrolling glass tracks Vulkan pixel-for-pixel.
         */
        fun computeTransformedBounds(view: View, rootView: View, out: RectF): Float {
            if (!view.isAttachedToWindow) return 0f
            var left = 0f
            var top = 0f
            var right = view.width.toFloat()
            var bottom = view.height.toFloat()
            var alpha = 1f
            var cur: View? = view

            while (cur != null && cur !== rootView) {
                if (cur.visibility != View.VISIBLE) return 0f
                alpha *= cur.alpha
                if (alpha <= 0.005f) return 0f
                val px = cur.pivotX
                val py = cur.pivotY
                val sx = cur.scaleX
                val sy = cur.scaleY
                left = px + (left - px) * sx + cur.left + cur.translationX
                right = px + (right - px) * sx + cur.left + cur.translationX
                top = py + (top - py) * sy + cur.top + cur.translationY
                bottom = py + (bottom - py) * sy + cur.top + cur.translationY

                val parent = cur.parent
                if (parent is View) {
                    left -= parent.scrollX
                    right -= parent.scrollX
                    top -= parent.scrollY
                    bottom -= parent.scrollY
                    cur = parent
                } else {
                    break
                }
            }
            out.set(left, top, right, bottom)
            return alpha.coerceIn(0f, 1f)
        }
    }
}
