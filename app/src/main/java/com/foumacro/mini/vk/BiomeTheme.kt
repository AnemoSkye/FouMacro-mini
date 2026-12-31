package com.foumacro.mini.vk

import android.graphics.Color
import java.util.Locale

data class BiomeGlassTheme(
    val isBrightSky: Boolean,
    val cardTint: Int,
    val cardBorder: Int,
    val pillTint: Int,
    val pillBorder: Int,
    val navTint: Int,
    val navBorder: Int,
    val navActivePill: Int,
    val fabTint: Int,
    val fabBorder: Int,
    val fabTerminateTint: Int,
    val fabTerminateBorder: Int,
    val edgeTint: Int,
    val clockTint: Int,
    val subtitleTint: Int,
    val clockOverlayStrength: Float,
)

object BiomeTheme {
    val ONLINE: Int = Color.parseColor("#2EE86C")
    val GOOD: Int = Color.parseColor("#34D399")
    val WARN: Int = Color.parseColor("#FBBF24")
    val BAD: Int = Color.parseColor("#FF6B6B")
    val ON: Int = Color.parseColor("#60A5FA")
    val NAV_BLUE: Int = Color.parseColor("#5AC8FA")

    private fun rgba(r: Int, g: Int, b: Int, a: Float): Int =
        Color.argb((a.coerceIn(0f, 1f) * 255f + 0.5f).toInt(), r, g, b)

    fun argbLerp(c0: Int, c1: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        val a = (Color.alpha(c0) + (Color.alpha(c1) - Color.alpha(c0)) * k).toInt()
        val r = (Color.red(c0) + (Color.red(c1) - Color.red(c0)) * k).toInt()
        val g = (Color.green(c0) + (Color.green(c1) - Color.green(c0)) * k).toInt()
        val b = (Color.blue(c0) + (Color.blue(c1) - Color.blue(c0)) * k).toInt()
        return Color.argb(a, r, g, b)
    }

    fun isDarkColor(color: Int): Boolean {
        val lum = (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f
        return lum < 0.45f
    }

    fun forScene(biome: String, gameTime: String): BiomeGlassTheme {
        val bKey = biome.trim().uppercase(Locale.US)
        val gt = gameTime.trim().lowercase(Locale.US)
        val isNight = gt.contains("night")
        val isSunset = gt.contains("sunset") || gt.contains("dusk")
        val isSunrise = gt.contains("sunrise") || gt.contains("dawn")

        return when {
            bKey == "HEAVEN" -> BiomeGlassTheme(
                isBrightSky = true,
                cardTint = rgba(46, 36, 18, 0.36f),
                cardBorder = rgba(255, 255, 255, 0.38f),
                pillTint = rgba(44, 34, 16, 0.40f),
                pillBorder = rgba(255, 255, 255, 0.38f),
                navTint = rgba(68, 54, 28, 0.42f),
                navBorder = rgba(255, 255, 255, 0.36f),
                navActivePill = rgba(255, 255, 255, 0.26f),
                fabTint = rgba(46, 36, 18, 0.44f),
                fabBorder = rgba(255, 255, 255, 0.40f),
                fabTerminateTint = rgba(130, 32, 32, 0.44f),
                fabTerminateBorder = rgba(255, 175, 175, 0.36f),
                edgeTint = rgba(42, 32, 16, 0.36f),
                clockTint = Color.parseColor("#4A360D"),
                subtitleTint = Color.parseColor("#3B2B08"),
                clockOverlayStrength = 0.72f,
            )

            bKey == "NULL" || bKey == "THE RADIANT FOREST" -> BiomeGlassTheme(
                isBrightSky = true,
                cardTint = rgba(24, 32, 46, 0.38f),
                cardBorder = rgba(255, 255, 255, 0.36f),
                pillTint = rgba(22, 30, 44, 0.42f),
                pillBorder = rgba(255, 255, 255, 0.36f),
                navTint = rgba(38, 48, 66, 0.44f),
                navBorder = rgba(255, 255, 255, 0.36f),
                navActivePill = rgba(255, 255, 255, 0.26f),
                fabTint = rgba(24, 32, 46, 0.44f),
                fabBorder = rgba(255, 255, 255, 0.38f),
                fabTerminateTint = rgba(130, 34, 40, 0.44f),
                fabTerminateBorder = rgba(255, 175, 180, 0.36f),
                edgeTint = rgba(24, 34, 48, 0.38f),
                clockTint = Color.parseColor("#253140"),
                subtitleTint = Color.parseColor("#1F2A38"),
                clockOverlayStrength = 0.74f,
            )

            bKey == "HELL" || bKey == "BLOOD RAIN" || bKey == "PUMPKIN MOON" || bKey == "SINGULARITY" -> BiomeGlassTheme(
                isBrightSky = false,
                cardTint = rgba(38, 14, 12, 0.34f),
                cardBorder = rgba(255, 224, 196, 0.24f),
                pillTint = rgba(42, 16, 12, 0.38f),
                pillBorder = rgba(255, 224, 196, 0.26f),
                navTint = rgba(58, 22, 18, 0.46f),
                navBorder = rgba(255, 224, 196, 0.34f),
                navActivePill = rgba(255, 232, 210, 0.24f),
                fabTint = rgba(48, 20, 16, 0.42f),
                fabBorder = rgba(255, 230, 204, 0.30f),
                fabTerminateTint = rgba(150, 28, 28, 0.44f),
                fabTerminateBorder = rgba(255, 160, 150, 0.32f),
                edgeTint = rgba(36, 12, 10, 0.42f),
                clockTint = Color.parseColor("#FFF1D6"),
                subtitleTint = Color.parseColor("#FFF7E8"),
                clockOverlayStrength = 0.88f,
            )

            bKey == "DREAMSPACE" -> BiomeGlassTheme(
                isBrightSky = true,
                cardTint = rgba(92, 32, 68, 0.32f),
                cardBorder = rgba(255, 240, 248, 0.42f),
                pillTint = rgba(98, 34, 72, 0.36f),
                pillBorder = rgba(255, 240, 248, 0.42f),
                navTint = rgba(112, 42, 84, 0.44f),
                navBorder = rgba(255, 240, 248, 0.40f),
                navActivePill = rgba(255, 255, 255, 0.28f),
                fabTint = rgba(98, 34, 72, 0.42f),
                fabBorder = rgba(255, 240, 248, 0.42f),
                fabTerminateTint = rgba(145, 32, 52, 0.44f),
                fabTerminateBorder = rgba(255, 185, 200, 0.38f),
                edgeTint = rgba(92, 34, 68, 0.34f),
                clockTint = Color.parseColor("#5B1A43"),
                subtitleTint = Color.parseColor("#4E153A"),
                clockOverlayStrength = 0.78f,
            )

            bKey == "AURORA" || bKey == "LOST FOREST" -> BiomeGlassTheme(
                isBrightSky = false,
                cardTint = rgba(10, 32, 28, 0.34f),
                cardBorder = rgba(190, 255, 232, 0.24f),
                pillTint = rgba(10, 34, 30, 0.38f),
                pillBorder = rgba(190, 255, 232, 0.26f),
                navTint = rgba(14, 44, 38, 0.46f),
                navBorder = rgba(190, 255, 232, 0.32f),
                navActivePill = rgba(195, 255, 235, 0.24f),
                fabTint = rgba(14, 40, 36, 0.42f),
                fabBorder = rgba(195, 255, 236, 0.28f),
                fabTerminateTint = rgba(132, 30, 42, 0.42f),
                fabTerminateBorder = rgba(255, 165, 178, 0.30f),
                edgeTint = rgba(8, 24, 22, 0.42f),
                clockTint = Color.parseColor("#E2FFF4"),
                subtitleTint = Color.parseColor("#F0FFF9"),
                clockOverlayStrength = 0.88f,
            )

            bKey == "CYBERSPACE" -> BiomeGlassTheme(
                isBrightSky = false,
                cardTint = rgba(8, 24, 52, 0.36f),
                cardBorder = rgba(145, 218, 255, 0.26f),
                pillTint = rgba(10, 28, 58, 0.40f),
                pillBorder = rgba(145, 218, 255, 0.28f),
                navTint = rgba(14, 36, 72, 0.48f),
                navBorder = rgba(145, 218, 255, 0.34f),
                navActivePill = rgba(160, 224, 255, 0.24f),
                fabTint = rgba(12, 32, 66, 0.42f),
                fabBorder = rgba(155, 222, 255, 0.30f),
                fabTerminateTint = rgba(132, 30, 46, 0.42f),
                fabTerminateBorder = rgba(255, 165, 180, 0.30f),
                edgeTint = rgba(6, 18, 40, 0.44f),
                clockTint = Color.parseColor("#D8F4FF"),
                subtitleTint = Color.parseColor("#ECF9FF"),
                clockOverlayStrength = 0.88f,
            )

            bKey == "CORRUPTION" -> BiomeGlassTheme(
                isBrightSky = false,
                cardTint = rgba(28, 16, 44, 0.32f),
                cardBorder = rgba(240, 222, 255, 0.24f),
                pillTint = rgba(30, 18, 48, 0.36f),
                pillBorder = rgba(240, 222, 255, 0.26f),
                navTint = rgba(42, 24, 66, 0.46f),
                navBorder = rgba(240, 222, 255, 0.34f),
                navActivePill = rgba(242, 224, 255, 0.24f),
                fabTint = rgba(38, 22, 56, 0.42f),
                fabBorder = rgba(245, 228, 255, 0.30f),
                fabTerminateTint = rgba(138, 30, 48, 0.42f),
                fabTerminateBorder = rgba(255, 165, 185, 0.30f),
                edgeTint = rgba(26, 14, 44, 0.42f),
                clockTint = Color.parseColor("#F4E6FF"),
                subtitleTint = Color.parseColor("#FAF2FF"),
                clockOverlayStrength = 0.88f,
            )

            bKey == "GLITCHED" -> BiomeGlassTheme(
                isBrightSky = false,
                cardTint = rgba(12, 28, 22, 0.34f),
                cardBorder = rgba(180, 255, 214, 0.24f),
                pillTint = rgba(12, 30, 24, 0.38f),
                pillBorder = rgba(180, 255, 214, 0.28f),
                navTint = rgba(18, 38, 30, 0.48f),
                navBorder = rgba(180, 255, 214, 0.34f),
                navActivePill = rgba(165, 255, 205, 0.24f),
                fabTint = rgba(16, 36, 28, 0.42f),
                fabBorder = rgba(185, 255, 220, 0.30f),
                fabTerminateTint = rgba(130, 28, 36, 0.42f),
                fabTerminateBorder = rgba(255, 160, 170, 0.30f),
                edgeTint = rgba(10, 22, 18, 0.44f),
                clockTint = Color.parseColor("#C8FFE0"),
                subtitleTint = Color.parseColor("#E6FFF1"),
                clockOverlayStrength = 0.86f,
            )

            bKey == "SAND STORM" || bKey == "SANDSTORM" -> BiomeGlassTheme(
                isBrightSky = false,
                cardTint = rgba(42, 30, 16, 0.32f),
                cardBorder = rgba(255, 240, 214, 0.26f),
                pillTint = rgba(44, 32, 18, 0.36f),
                pillBorder = rgba(255, 240, 214, 0.28f),
                navTint = rgba(62, 44, 24, 0.44f),
                navBorder = rgba(255, 240, 214, 0.34f),
                navActivePill = rgba(255, 242, 220, 0.24f),
                fabTint = rgba(48, 34, 18, 0.42f),
                fabBorder = rgba(255, 244, 224, 0.32f),
                fabTerminateTint = rgba(138, 34, 32, 0.42f),
                fabTerminateBorder = rgba(255, 170, 165, 0.30f),
                edgeTint = rgba(38, 26, 14, 0.38f),
                clockTint = Color.parseColor("#FFF6E4"),
                subtitleTint = Color.parseColor("#FFFBF2"),
                clockOverlayStrength = 0.86f,
            )

            bKey == "STARFALL" || isNight -> BiomeGlassTheme(
                isBrightSky = false,
                cardTint = rgba(14, 22, 42, 0.34f),
                cardBorder = rgba(218, 234, 255, 0.22f),
                pillTint = rgba(16, 26, 48, 0.38f),
                pillBorder = rgba(218, 234, 255, 0.24f),
                navTint = rgba(22, 34, 58, 0.48f),
                navBorder = rgba(218, 234, 255, 0.32f),
                navActivePill = rgba(220, 236, 255, 0.24f),
                fabTint = rgba(20, 32, 58, 0.42f),
                fabBorder = rgba(225, 238, 255, 0.28f),
                fabTerminateTint = rgba(135, 32, 42, 0.42f),
                fabTerminateBorder = rgba(255, 165, 175, 0.28f),
                edgeTint = rgba(10, 18, 34, 0.44f),
                clockTint = Color.parseColor("#E6F0FF"),
                subtitleTint = Color.parseColor("#F5F9FF"),
                clockOverlayStrength = 0.84f,
            )

            else -> {
                val clkTint = when {
                    isSunset -> Color.parseColor("#FFF0F4")
                    isSunrise -> Color.parseColor("#FFF7E6")
                    bKey == "RAINY" -> Color.parseColor("#E4ECF7")
                    else -> Color.parseColor("#EFF5FF")
                }
                BiomeGlassTheme(
                    isBrightSky = false,
                    cardTint = rgba(18, 28, 46, 0.28f),
                    cardBorder = rgba(255, 255, 255, 0.24f),
                    pillTint = rgba(18, 28, 48, 0.32f),
                    pillBorder = rgba(255, 255, 255, 0.26f),
                    navTint = rgba(28, 42, 66, 0.44f),
                    navBorder = rgba(255, 255, 255, 0.36f),
                    navActivePill = rgba(255, 255, 255, 0.24f),
                    fabTint = rgba(22, 34, 54, 0.40f),
                    fabBorder = rgba(255, 255, 255, 0.30f),
                    fabTerminateTint = rgba(138, 34, 44, 0.42f),
                    fabTerminateBorder = rgba(255, 175, 185, 0.32f),
                    edgeTint = rgba(14, 24, 42, 0.38f),
                    clockTint = clkTint,
                    subtitleTint = Color.WHITE,
                    clockOverlayStrength = 0.88f,
                )
            }
        }
    }
}
