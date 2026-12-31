package com.foumacro.mini.vk

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.view.Surface
import org.json.JSONObject

object VulkanWeatherEngine {
    private const val TAG = "FouMacroVK"

    const val GLASS_FLOATS_PER_SURFACE = 40
    const val GLASS_FLAG_COLLIDES_RAIN = 1
    const val GLASS_FLAG_SOFT_BOTTOM_FADE = 2

    const val TEXT_SLOT_CLOCK = 0
    const val TEXT_SLOT_SUBTITLE = 1

    init {
        System.loadLibrary("foumacro_vk")
    }

    private var palettesLoaded = false

    fun initialize(context: Context) {
        val am = context.applicationContext.assets
        nativeInit(am)
        if (!palettesLoaded) {
            loadSkyPalettes(am)
            palettesLoaded = true
        }
    }

    private fun loadSkyPalettes(assetManager: AssetManager) {
        try {
            val jsonStr = assetManager.open("weather/sky_palettes.json")
                .bufferedReader()
                .use { it.readText() }
            val root = JSONObject(jsonStr)
            nativeClearPalettes()
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val arr = root.getJSONArray(key)
                val count = arr.length()
                val packed = FloatArray(count * 12)
                for (i in 0 until count) {
                    val o = arr.getJSONObject(i)
                    val base = i * 12
                    packed[base + 0] = o.getDouble("e").toFloat()
                    packed[base + 1] = if (o.getBoolean("pm")) 1f else 0f
                    val top = o.getJSONArray("top")
                    packed[base + 2] = top.getDouble(0).toFloat()
                    packed[base + 3] = top.getDouble(1).toFloat()
                    packed[base + 4] = top.getDouble(2).toFloat()
                    val mid = o.getJSONArray("mid")
                    packed[base + 5] = mid.getDouble(0).toFloat()
                    packed[base + 6] = mid.getDouble(1).toFloat()
                    packed[base + 7] = mid.getDouble(2).toFloat()
                    val bot = o.getJSONArray("bot")
                    packed[base + 8] = bot.getDouble(0).toFloat()
                    packed[base + 9] = bot.getDouble(1).toFloat()
                    packed[base + 10] = bot.getDouble(2).toFloat()
                    packed[base + 11] = o.optDouble("mp", 0.5).toFloat()
                }
                nativeAddPaletteTable(key, packed, count)
            }
            Log.i(TAG, "Loaded sky_palettes.json into native Vulkan engine")
        } catch (e: Exception) {
            Log.e(TAG, "Failed loading sky_palettes.json: ${e.message}")
        }
    }

    @JvmStatic
    fun decodeAssetBitmap(assetManager: AssetManager, path: String): Bitmap? {
        return try {
            assetManager.open(path).use { stream ->
                val opts = BitmapFactory.Options().apply {
                    inPremultiplied = false
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeStream(stream, null, opts)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun setSurface(surface: Surface?, width: Int, height: Int) {
        nativeSetSurface(surface, width, height)
    }

    fun resize(width: Int, height: Int) {
        nativeResize(width, height)
    }

    fun setPaused(paused: Boolean) {
        nativeSetPaused(paused)
    }

    fun setAppPaused(paused: Boolean) {
        nativeSetAppPaused(paused)
    }

    fun setWeatherEffectsEnabled(enabled: Boolean) {
        nativeSetWeatherEffectsEnabled(enabled)
    }

    fun setWeatherState(
        biome: String,
        gameTime: String,
        solarElevationOverride: Float = Float.NaN,
        cloudRegime: String = "CIRRUS",
    ) {
        nativeSetWeatherState(biome, gameTime, solarElevationOverride, cloudRegime)
    }

    fun setDepthBlur(amount: Float) {
        nativeSetDepthBlur(amount)
    }

    fun setEdgeBlur(
        topH: Float,
        topInt: Float,
        botH: Float,
        botInt: Float,
        r: Float = 0.04f,
        g: Float = 0.07f,
        b: Float = 0.13f,
        a: Float = 0.28f,
    ) {
        nativeSetEdgeBlur(topH, topInt, botH, botInt, r, g, b, a)
    }

    fun updateGlassSurfaces(packed: FloatArray, count: Int) {
        nativeSetGlassSurfaces(packed, count)
    }

    fun setTextLayerParams(
        slot: Int,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        r: Float,
        g: Float,
        b: Float,
        opacity: Float,
        overlayStrength: Float,
        glassRim: Boolean,
        isDarkInk: Boolean,
        refractionStrength: Float,
        shadowStrength: Float,
        visible: Boolean,
    ) {
        nativeSetTextLayerParams(
            slot, x, y, w, h,
            r, g, b, opacity,
            overlayStrength, glassRim, isDarkInk,
            refractionStrength, shadowStrength, visible,
        )
    }

    fun uploadTextMask(slot: Int, bitmap: Bitmap) {
        nativeUploadTextMask(slot, bitmap)
    }

    fun getStats(out5: FloatArray) {
        nativeGetStats(out5)
    }

    fun getGpuName(): String = nativeGetGpuName()

    fun destroy() {
        nativeDestroy()
    }

    @JvmStatic private external fun nativeInit(assetManager: AssetManager)
    @JvmStatic private external fun nativeClearPalettes()
    @JvmStatic private external fun nativeAddPaletteTable(name: String, data: FloatArray, stopCount: Int)
    @JvmStatic private external fun nativeSetSurface(surface: Surface?, width: Int, height: Int)
    @JvmStatic private external fun nativeResize(width: Int, height: Int)
    @JvmStatic private external fun nativeSetPaused(paused: Boolean)
    @JvmStatic private external fun nativeSetAppPaused(paused: Boolean)
    @JvmStatic private external fun nativeSetWeatherEffectsEnabled(enabled: Boolean)
    @JvmStatic private external fun nativeSetWeatherState(
        biome: String,
        gameTime: String,
        solarElevOverride: Float,
        cloudRegime: String,
    )
    @JvmStatic private external fun nativeSetDepthBlur(amount: Float)
    @JvmStatic private external fun nativeSetEdgeBlur(
        topH: Float, topInt: Float, botH: Float, botInt: Float,
        r: Float, g: Float, b: Float, a: Float,
    )
    @JvmStatic private external fun nativeSetGlassSurfaces(packed: FloatArray, count: Int)
    @JvmStatic private external fun nativeSetTextLayerParams(
        slot: Int,
        x: Float, y: Float, w: Float, h: Float,
        r: Float, g: Float, b: Float, opacity: Float,
        overlayStrength: Float, glassRim: Boolean, isDarkInk: Boolean,
        refractionStrength: Float, shadowStrength: Float, visible: Boolean,
    )
    @JvmStatic private external fun nativeUploadTextMask(slot: Int, bitmap: Bitmap)
    @JvmStatic private external fun nativeGetStats(out5: FloatArray)
    @JvmStatic private external fun nativeGetGpuName(): String
    @JvmStatic private external fun nativeDestroy()
}
