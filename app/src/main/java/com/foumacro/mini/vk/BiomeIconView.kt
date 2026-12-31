package com.foumacro.mini.vk

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * Isolated drop-in biome/weather icon swap point.
 * Uses layered Apple Weather SF-Symbol-inspired vector icons for the 5 Stock iOS 27
 * biomes (Normal Day/Sunrise/Sunset/Night, Windy, Rainy, Snowy, Sand Storm) and falls
 * back to existing Material icons for Custom Shaders & Gradient Placeholders.
 */
object BiomeIconView {

    private enum class AppleKind {
        SUN, SUNRISE, MOON_STARS, WIND, RAIN, SNOW, SAND_DUST
    }

    private val BIOME_ICON_MAP = mapOf(
        "NORMAL" to "wb-sunny",
        "WINDY" to "air",
        "RAINY" to "water-drop",
        "SNOWY" to "ac-unit",
        "SAND STORM" to "grain",
        "SANDSTORM" to "grain",
        "HELL" to "local-fire-department",
        "STARFALL" to "auto-awesome",
        "CORRUPTION" to "blur-on",
        "NULL" to "visibility",
        "HEAVEN" to "flare",
        "GLITCHED" to "bug-report",
        "AURORA" to "auto-awesome",
        "LOST FOREST" to "park",
        "DREAMSPACE" to "psychology",
        "CYBERSPACE" to "memory",
        "THE RADIANT FOREST" to "stars",
        "SINGULARITY" to "blur-on",
        "GRAVEYARD" to "nights-stay",
        "PUMPKIN MOON" to "nights-stay",
        "BLOOD RAIN" to "water-drop",
        "うっせぇわ" to "flash-on",
        "唱" to "auto-awesome",
        "踊" to "air",
        "ビバリウム" to "water-drop",
        "モンストロ" to "bug-report",
    )

    fun iconNameFor(biome: String, gameTime: String = "Daytime"): String {
        val key = biome.trim().uppercase(Locale.US)
        val isNight = gameTime.lowercase(Locale.US).contains("night")
        if (key == "NORMAL" && isNight) return "nights-stay"
        return BIOME_ICON_MAP[key] ?: "cloud"
    }

    fun make(
        context: Context,
        biome: String,
        gameTime: String = "Daytime",
        sizeSp: Float = 24f,
        color: Int = Color.WHITE,
    ): View {
        val key = biome.trim().uppercase(Locale.US)
        val gt = gameTime.lowercase(Locale.US)
        val appleKind = when (key) {
            "NORMAL" -> when {
                gt.contains("night") -> AppleKind.MOON_STARS
                gt.contains("sunrise") || gt.contains("sunset") || gt.contains("dawn") || gt.contains("dusk") -> AppleKind.SUNRISE
                else -> AppleKind.SUN
            }
            "WINDY" -> AppleKind.WIND
            "RAINY" -> AppleKind.RAIN
            "SNOWY" -> AppleKind.SNOW
            "SAND STORM", "SANDSTORM" -> AppleKind.SAND_DUST
            else -> null
        }
        return if (appleKind != null) {
            AppleWeatherIconView(context, appleKind, sizeSp)
        } else {
            MaterialIconFont.makeIconView(context, iconNameFor(biome, gameTime), sizeSp, color)
        }
    }

    private class AppleWeatherIconView(
        context: Context,
        private val kind: AppleKind,
        private val sizeSp: Float,
    ) : View(context) {

        private val pxSize = (sizeSp * resources.displayMetrics.scaledDensity).toInt().coerceAtLeast(16)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()
        private val rect = RectF()

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(pxSize, pxSize)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val s = minOf(width, height).toFloat()
            val cx = width * 0.5f
            val cy = height * 0.5f

            when (kind) {
                AppleKind.SUN -> drawSun(canvas, cx, cy, s)
                AppleKind.SUNRISE -> drawSunrise(canvas, cx, cy, s)
                AppleKind.MOON_STARS -> drawMoonStars(canvas, cx, cy, s)
                AppleKind.WIND -> drawWind(canvas, cx, cy, s)
                AppleKind.RAIN -> drawRain(canvas, cx, cy, s)
                AppleKind.SNOW -> drawSnow(canvas, cx, cy, s)
                AppleKind.SAND_DUST -> drawSandDust(canvas, cx, cy, s)
            }
        }

        private fun drawSun(canvas: Canvas, cx: Float, cy: Float, s: Float) {
            val rCore = s * 0.24f
            // Subtle warm halo
            paint.shader = RadialGradient(
                cx, cy, s * 0.48f,
                intArrayOf(Color.argb(95, 255, 214, 70), Color.argb(0, 255, 190, 20)),
                null, Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, s * 0.48f, paint)
            paint.shader = null

            // 8 crisp rounded golden rays
            strokePaint.strokeWidth = s * 0.088f
            strokePaint.color = Color.parseColor("#FFC824")
            val r0 = s * 0.34f
            val r1 = s * 0.435f
            for (i in 0 until 8) {
                val a = (i * Math.PI / 4.0).toFloat()
                canvas.drawLine(cx + cos(a) * r0, cy + sin(a) * r0, cx + cos(a) * r1, cy + sin(a) * r1, strokePaint)
            }

            // Radiant golden orb
            paint.shader = LinearGradient(
                cx, cy - rCore, cx, cy + rCore,
                Color.parseColor("#FFE869"), Color.parseColor("#FFAE00"), Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, rCore, paint)
            paint.shader = null
        }

        private fun drawSunrise(canvas: Canvas, cx: Float, cy: Float, s: Float) {
            val hy = cy + s * 0.14f
            val r = s * 0.27f

            canvas.save()
            canvas.clipRect(0f, 0f, width.toFloat(), hy)
            paint.shader = LinearGradient(
                cx, hy - r, cx, hy + r * 0.2f,
                Color.parseColor("#FFE46B"), Color.parseColor("#FF7A38"), Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, hy + r * 0.08f, r, paint)
            paint.shader = null
            canvas.restore()

            strokePaint.strokeWidth = s * 0.075f
            strokePaint.color = Color.parseColor("#FFB942")
            val rays = floatArrayOf(-135f, -90f, -45f)
            for (deg in rays) {
                val rad = Math.toRadians(deg.toDouble()).toFloat()
                canvas.drawLine(
                    cx + cos(rad) * s * 0.34f, hy + sin(rad) * s * 0.34f,
                    cx + cos(rad) * s * 0.43f, hy + sin(rad) * s * 0.43f,
                    strokePaint,
                )
            }

            strokePaint.strokeWidth = s * 0.072f
            strokePaint.color = Color.parseColor("#F4F8FF")
            canvas.drawLine(cx - s * 0.38f, hy + s * 0.03f, cx + s * 0.38f, hy + s * 0.03f, strokePaint)
        }

        private fun drawMoonStars(canvas: Canvas, cx: Float, cy: Float, s: Float) {
            val mcx = cx - s * 0.06f
            val mcy = cy + s * 0.04f
            val mr = s * 0.30f

            // Crescent using clean path subtraction (API 28+ safe)
            val moonPath = Path().apply { addCircle(mcx, mcy, mr, Path.Direction.CW) }
            val cutPath = Path().apply { addCircle(mcx + mr * 0.44f, mcy - mr * 0.34f, mr * 0.80f, Path.Direction.CW) }
            moonPath.op(cutPath, Path.Op.DIFFERENCE)

            paint.shader = LinearGradient(
                mcx - mr, mcy - mr, mcx + mr, mcy + mr,
                Color.parseColor("#F8FAFF"), Color.parseColor("#AFC8FF"), Shader.TileMode.CLAMP,
            )
            canvas.drawPath(moonPath, paint)
            paint.shader = null

            // Two crisp 4-point twinkling stars
            paint.color = Color.parseColor("#FFE99B")
            drawStar4(canvas, cx + s * 0.24f, cy - s * 0.20f, s * 0.13f)
            paint.color = Color.parseColor("#E6F0FF")
            drawStar4(canvas, cx + s * 0.32f, cy + s * 0.05f, s * 0.08f)
        }

        private fun drawStar4(canvas: Canvas, x: Float, y: Float, r: Float) {
            val k = r * 0.32f
            path.reset()
            path.moveTo(x, y - r)
            path.quadTo(x + k * 0.4f, y - k * 0.4f, x + r, y)
            path.quadTo(x + k * 0.4f, y + k * 0.4f, x, y + r)
            path.quadTo(x - k * 0.4f, y + k * 0.4f, x - r, y)
            path.quadTo(x - k * 0.4f, y - k * 0.4f, x, y - r)
            path.close()
            canvas.drawPath(path, paint)
        }

        private fun drawWind(canvas: Canvas, cx: Float, cy: Float, s: Float) {
            strokePaint.strokeWidth = s * 0.082f
            strokePaint.shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                Color.WHITE, Color.parseColor("#A4DCFF"), Shader.TileMode.CLAMP,
            )

            // Top curl
            val y1 = cy - s * 0.13f
            path.reset()
            path.moveTo(cx - s * 0.36f, y1)
            path.lineTo(cx + s * 0.14f, y1)
            rect.set(cx + s * 0.04f, y1 - s * 0.20f, cx + s * 0.24f, y1)
            path.arcTo(rect, 90f, -240f, false)
            canvas.drawPath(path, strokePaint)

            // Middle longer curl
            val y2 = cy + s * 0.04f
            path.reset()
            path.moveTo(cx - s * 0.40f, y2)
            path.lineTo(cx + s * 0.28f, y2)
            rect.set(cx + s * 0.18f, y2, cx + s * 0.39f, y2 + s * 0.21f)
            path.arcTo(rect, -90f, 240f, false)
            canvas.drawPath(path, strokePaint)

            // Bottom short streamline
            val y3 = cy + s * 0.21f
            path.reset()
            path.moveTo(cx - s * 0.24f, y3)
            path.lineTo(cx + s * 0.04f, y3)
            rect.set(cx - s * 0.03f, y3, cx + s * 0.12f, y3 + s * 0.15f)
            path.arcTo(rect, -90f, 220f, false)
            canvas.drawPath(path, strokePaint)

            strokePaint.shader = null
        }

        private fun drawCloudShape(canvas: Canvas, cx: Float, cy: Float, s: Float, botTint: Int) {
            path.reset()
            val cw = s * 0.78f
            val left = cx - cw * 0.5f
            val right = cx + cw * 0.5f
            val bot = cy + s * 0.14f
            path.addCircle(left + cw * 0.28f, bot - s * 0.15f, s * 0.17f, Path.Direction.CW)
            path.addCircle(cx - s * 0.01f, bot - s * 0.24f, s * 0.22f, Path.Direction.CW)
            path.addCircle(right - cw * 0.24f, bot - s * 0.13f, s * 0.15f, Path.Direction.CW)
            rect.set(left + s * 0.04f, bot - s * 0.18f, right - s * 0.04f, bot)
            path.addRoundRect(rect, s * 0.09f, s * 0.09f, Path.Direction.CW)

            paint.shader = LinearGradient(
                cx, bot - s * 0.44f, cx, bot,
                Color.WHITE, botTint, Shader.TileMode.CLAMP,
            )
            canvas.drawPath(path, paint)
            paint.shader = null
        }

        private fun drawRain(canvas: Canvas, cx: Float, cy: Float, s: Float) {
            drawCloudShape(canvas, cx, cy - s * 0.04f, s, Color.parseColor("#CBD9EA"))
            strokePaint.strokeWidth = s * 0.072f
            strokePaint.shader = LinearGradient(
                cx, cy + s * 0.16f, cx, cy + s * 0.42f,
                Color.parseColor("#5ED0FF"), Color.parseColor("#0A84FF"), Shader.TileMode.CLAMP,
            )
            val xs = floatArrayOf(-0.18f, 0.02f, 0.21f)
            val ys = floatArrayOf(0.20f, 0.24f, 0.19f)
            for (i in 0..2) {
                val dx = cx + s * xs[i]
                val dy = cy + s * ys[i]
                canvas.drawLine(dx, dy, dx - s * 0.06f, dy + s * 0.15f, strokePaint)
            }
            strokePaint.shader = null
        }

        private fun drawSnow(canvas: Canvas, cx: Float, cy: Float, s: Float) {
            drawCloudShape(canvas, cx, cy - s * 0.04f, s, Color.parseColor("#D9E8FA"))
            paint.color = Color.parseColor("#CBE7FF")
            paint.shader = null
            canvas.drawCircle(cx - s * 0.19f, cy + s * 0.25f, s * 0.056f, paint)
            canvas.drawCircle(cx + s * 0.01f, cy + s * 0.34f, s * 0.058f, paint)
            canvas.drawCircle(cx + s * 0.20f, cy + s * 0.24f, s * 0.056f, paint)
        }

        private fun drawSandDust(canvas: Canvas, cx: Float, cy: Float, s: Float) {
            // Warm glowing amber sun behind dust haze
            val sr = s * 0.22f
            paint.shader = LinearGradient(
                cx - s * 0.08f, cy - s * 0.32f, cx - s * 0.08f, cy + s * 0.12f,
                Color.parseColor("#FFE08A"), Color.parseColor("#DF9236"), Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx - s * 0.06f, cy - s * 0.12f, sr, paint)
            paint.shader = null

            // Layered wind-blown sand ribbons & suspended grains
            strokePaint.strokeWidth = s * 0.072f
            strokePaint.color = Color.parseColor("#F5C982")
            canvas.drawLine(cx - s * 0.34f, cy + s * 0.06f, cx + s * 0.34f, cy + s * 0.06f, strokePaint)
            strokePaint.color = Color.parseColor("#E3A85A")
            canvas.drawLine(cx - s * 0.26f, cy + s * 0.21f, cx + s * 0.28f, cy + s * 0.21f, strokePaint)

            paint.color = Color.parseColor("#FFE5B4")
            canvas.drawCircle(cx + s * 0.28f, cy - s * 0.14f, s * 0.044f, paint)
            canvas.drawCircle(cx - s * 0.26f, cy - s * 0.22f, s * 0.036f, paint)
            canvas.drawCircle(cx + s * 0.14f, cy + s * 0.34f, s * 0.042f, paint)
            canvas.drawCircle(cx - s * 0.10f, cy + s * 0.34f, s * 0.038f, paint)
        }
    }
}
