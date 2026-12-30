package com.foumacro.mini.vk

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/**
 * Transparent layout anchor bound to a Vulkan cached-glyph text slot.
 * Rasterizes the vector glyph path ONCE per (text, typeface, size, flags) change into
 * an RGBA8 mask (R = glyph fill, G = rim stroke, B = soft pre-blurred shadow),
 * while Vulkan renders the actual optical refraction + OVERLAY blend + rim every frame.
 */
class VulkanOverlayTextView(
    context: Context,
    val slot: Int,
) : View(context) {

    private val density = context.resources.displayMetrics.density
    private val tempRect = RectF()
    private val glyphPath = Path()
    private val rimPath = Path()
    private val emptyPath = Path()
    private val shadowPath = Path()
    private val pathBounds = RectF()
    private val matrix = Matrix()

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(255, 255, 0, 0)
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(255, 0, 255, 0)
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(255, 0, 0, 255)
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }

    var text: String = ""
        set(value) {
            if (field != value) {
                field = value
                maskDirty = true
            }
        }
    var typeface: Typeface = Typeface.DEFAULT_BOLD
        set(value) {
            if (field !== value) {
                field = value
                maskDirty = true
            }
        }
    var textSizeSp: Float = 160f
        set(value) {
            if (field != value) {
                field = value
                maskDirty = true
            }
        }
    var letterSpacingVal: Float = 0f
        set(value) {
            if (field != value) {
                field = value
                maskDirty = true
            }
        }
    var stretchY: Float = 1.0f
        set(value) {
            if (field != value) {
                field = value
                maskDirty = true
            }
        }
    var autoFitWidth: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                maskDirty = true
            }
        }
    var edgeToEdge: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                maskDirty = true
            }
        }
    var glassRim: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                maskDirty = true
            }
        }
    var tightClockKerning: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                maskDirty = true
            }
        }
    var sfProTallMorpher: SfProTallMorpher? = null
        set(value) {
            if (field !== value) {
                field = value
                maskDirty = true
            }
        }
    var liveResizeMode: Boolean = false
        set(value) {
            if (field && !value) {
                // Force one razor-sharp final mask rasterization when drag ends
                maskDirty = true
            }
            field = value
        }
    var tintColor: Int = Color.parseColor("#EFF5FF")
    var overlayStrength: Float = 0.88f
    var refractionStrength: Float = 1.0f
    var shadowStrength: Float = 0.16f
    var layerOpacity: Float = 1.0f

    private var lastW = 0
    private var lastH = 0
    private var maskDirty = true
    private var lastMaskUploadMs = 0L

    fun invalidateMask() {
        maskDirty = true
    }

    init {
        setWillNotDraw(true)
        isClickable = false
        isFocusable = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != lastW || h != lastH) {
            lastW = w
            lastH = h
            maskDirty = true
        }
    }

    fun syncToVulkan(rootView: View) {
        if (visibility != VISIBLE || width <= 0 || height <= 0 || text.isEmpty()) {
            VulkanWeatherEngine.setTextLayerParams(
                slot, 0f, 0f, 0f, 0f,
                1f, 1f, 1f, 0f,
                overlayStrength, glassRim, false,
                refractionStrength, shadowStrength, false,
            )
            return
        }

        if (maskDirty) {
            val nowMs = System.currentTimeMillis()
            if (!liveResizeMode || nowMs - lastMaskUploadMs >= 32L) {
                maskDirty = false
                lastMaskUploadMs = nowMs
                rebuildAndUploadMask(width, height)
            }
        }

        val accAlpha = LiquidGlassSync.computeTransformedBounds(this, rootView, tempRect)
        val effOpacity = (accAlpha * layerOpacity).coerceIn(0f, 1f)
        val isDark = BiomeTheme.isDarkColor(tintColor)

        VulkanWeatherEngine.setTextLayerParams(
            slot = slot,
            x = tempRect.left,
            y = tempRect.top,
            w = tempRect.width(),
            h = tempRect.height(),
            r = Color.red(tintColor) / 255f,
            g = Color.green(tintColor) / 255f,
            b = Color.blue(tintColor) / 255f,
            opacity = effOpacity,
            overlayStrength = overlayStrength,
            glassRim = glassRim,
            isDarkInk = isDark,
            refractionStrength = refractionStrength,
            shadowStrength = shadowStrength,
            visible = effOpacity > 0.005f,
        )
    }

    private fun rebuildAndUploadMask(w: Int, h: Int) {
        val txt = text
        if (txt.isEmpty() || w <= 1 || h <= 1) return

        // Cap mask resolution sensibly to save memory while staying razor sharp on 1080px screens
        val scaleDown = if (w > 1080 || h > 640) minOf(1080f / w, 640f / h) else 1f
        val mw = (w * scaleDown).toInt().coerceAtLeast(2)
        val mh = (h * scaleDown).toInt().coerceAtLeast(2)

        val rimMargin = (if (glassRim) 4.0f else 2.5f) * density * scaleDown
        val availW = (mw - rimMargin * 2f).coerceAtLeast(1f)
        val availH = (mh - rimMargin * 2f).coerceAtLeast(1f)

        textPaint.letterSpacing = letterSpacingVal
        textPaint.textSize = textSizeSp * density * scaleDown

        val morpher = sfProTallMorpher
        var sx = 1f
        var sy = stretchY
        var usedMorphed = false
        if (morpher != null && txt.isNotEmpty()) {
            val targetAspect = (availW * 0.99f) / (availH * 0.95f).coerceAtLeast(1f)
            usedMorphed = morpher.buildMorphedPath(txt, targetAspect, tightClockKerning, glyphPath, pathBounds)
            if (usedMorphed) {
                val uni = minOf(
                    (availW * 0.99f) / pathBounds.width(),
                    (availH * 0.95f) / pathBounds.height(),
                )
                sx = uni
                sy = uni
            }
        }
        if (!usedMorphed) {
            textPaint.typeface = typeface
            SfProTallMorpher.buildFallbackPath(textPaint, txt, tightClockKerning, glyphPath, pathBounds)
            if (pathBounds.width() <= 0.5f || pathBounds.height() <= 0.5f) return

            if (autoFitWidth) {
                val targetWFrac = if (edgeToEdge) 0.96f else 0.94f
                val targetHFrac = if (edgeToEdge) 0.95f else 0.88f
                val fitW = (availW * targetWFrac) / pathBounds.width()
                val fitH = (availH * targetHFrac) / (pathBounds.height() * stretchY)
                if (edgeToEdge) {
                    val baseScale = minOf(fitW, fitH)
                    sx = minOf(fitW, baseScale * 1.06f)
                    sy = minOf(fitH, baseScale * 1.14f) * stretchY
                } else {
                    val uni = minOf(fitW, fitH)
                    sx = uni
                    sy = uni * stretchY
                }
            }
        }

        matrix.reset()
        matrix.postTranslate(-pathBounds.centerX(), -pathBounds.centerY())
        matrix.postScale(sx, sy)
        matrix.postTranslate(mw * 0.5f, mh * 0.5f)
        glyphPath.transform(matrix)

        val bmp = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.argb(255, 0, 0, 0))

        // R channel: exact vector glyph fill
        glyphPath.fillType = Path.FillType.WINDING
        canvas.drawPath(glyphPath, fillPaint)

        // G channel: crisp luminous Liquid Glass rim stroke (simplify self-overlaps in SFProTall)
        if (glassRim) {
            rimPath.reset()
            val simplifiedOk = rimPath.op(glyphPath, emptyPath, Path.Op.UNION) && !rimPath.isEmpty
            rimPaint.strokeWidth = (1.35f * density * scaleDown).coerceAtLeast(1.2f)
            canvas.drawPath(if (simplifiedOk) rimPath else glyphPath, rimPaint)
        }

        // B channel: soft pre-blurred drop shadow
        val shadowBlur = (if (glassRim) 7.0f else 3.2f) * density * scaleDown
        val shadowOffY = (if (glassRim) 2.4f else 1.2f) * density * scaleDown
        shadowPaint.maskFilter = BlurMaskFilter(shadowBlur.coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        shadowPath.set(glyphPath)
        shadowPath.offset(0f, shadowOffY)
        canvas.drawPath(shadowPath, shadowPaint)

        VulkanWeatherEngine.uploadTextMask(slot, bmp)
        bmp.recycle()
    }
}
