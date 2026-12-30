package com.foumacro.mini.vk

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView

class VulkanWeatherSurfaceView(context: Context) : SurfaceView(context), SurfaceHolder.Callback {

    var onSurfaceRecreated: (() -> Unit)? = null

    init {
        VulkanWeatherEngine.initialize(context)
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val frame = holder.surfaceFrame
        val w = if (frame.width() > 0) frame.width() else width
        val h = if (frame.height() > 0) frame.height() else height
        VulkanWeatherEngine.setSurface(holder.surface, w, h)
        onSurfaceRecreated?.invoke()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        VulkanWeatherEngine.resize(width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        VulkanWeatherEngine.setSurface(null, 0, 0)
    }
}
