package com.foumacro.mini.vk

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView

object MaterialIconFont {
    private var cached: Typeface? = null

    private val glyphs = mapOf(
        "home" to 0xE88A,
        "bolt" to 0xEA0B,
        "settings" to 0xE8B8,
        "play-arrow" to 0xE037,
        "pause" to 0xE034,
        "stop" to 0xE047,
        "expand-more" to 0xE5CF,
        "close" to 0xE5CD,
        "dashboard-customize" to 0xE99B,
        "assessment" to 0xE85C,
        "wb-sunny" to 0xE430,
        "history" to 0xE889,
        "cloud" to 0xE2BD,
        "schedule" to 0xE8B5,
        "refresh" to 0xE5D5,
        "check" to 0xE5CA,
        "add" to 0xE145,
        "remove" to 0xE15B,
        "qr-code-scanner" to 0xF206,
        "wifi" to 0xE63E,
        "tune" to 0xE429,
        "auto-awesome" to 0xE65F,
        "nights-stay" to 0xEA46,
        "water-drop" to 0xE798,
        "ac-unit" to 0xEB3B,
        "air" to 0xEFD8,
        "local-fire-department" to 0xEF55,
        "star" to 0xE838,
        "visibility" to 0xE8F4,
        // Phase 3 widgets & sheets
        "timer" to 0xE425,
        "access-time" to 0xE192,
        "casino" to 0xEB40,
        "phishing" to 0xEAD7,
        "public" to 0xE80B,
        "set-meal" to 0xF1EA,
        "inventory-2" to 0xE1A1,
        "speed" to 0xE9E4,
        "storefront" to 0xEA12,
        "stars" to 0xE8D0,
        "trending-up" to 0xE8E5,
        "build" to 0xE869,
        "shopping-bag" to 0xF1CC,
        "wb-cloudy" to 0xE42D,
        "timeline" to 0xE922,
        "add-circle-outline" to 0xE148,
        "add-circle" to 0xE147,
        "check-circle" to 0xE86C,
        "grain" to 0xE3EA,
        "flash-on" to 0xE3E7,
        "blur-on" to 0xE3A5,
        "flare" to 0xE3E4,
        "bug-report" to 0xE868,
        "park" to 0xEA63,
        "psychology" to 0xEA4A,
        "memory" to 0xE322,
        "link-off" to 0xE16F,
        "add-link" to 0xE178,
        "devices" to 0xE1B1,
        "arrow-back" to 0xE5C4,
        "help-outline" to 0xE8FD,
        "vpn-key" to 0xE0DA,
        "chevron-right" to 0xE5CC,
    )

    fun typeface(context: Context): Typeface {
        cached?.let { return it }
        val tf = try {
            Typeface.createFromAsset(context.applicationContext.assets, "fonts/MaterialIcons.ttf")
        } catch (_: Exception) {
            Typeface.DEFAULT
        }
        cached = tf
        return tf
    }

    fun glyph(name: String): String {
        val code = glyphs[name] ?: return ""
        return String(Character.toChars(code))
    }

    fun makeIconView(context: Context, name: String, sizeSp: Float, color: Int): TextView {
        return TextView(context).apply {
            text = glyph(name)
            typeface = typeface(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
    }
}
