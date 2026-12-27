package com.prabhjot.infall

import android.app.WallpaperColors
import android.graphics.Color
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import com.prabhjot.infall.engine.Controls
import com.prabhjot.infall.engine.Stats

/** The hole behind the home screen, drawn only while you can see it. Every day it's a little closer. */
class Wallpaper : WallpaperService() {
    override fun onCreateEngine(): WallpaperService.Engine = Behind()

    private inner class Behind : WallpaperService.Engine() {
        private var view: Face? = null
        private var hole: com.prabhjot.infall.engine.Engine? = null
        private val main = Handler(Looper.getMainLooper())
        private var shown = false; private var woke = 0L

        /** A GL surface that draws into the wallpaper's own window. */
        private inner class Face : GLSurfaceView(this@Wallpaper) { override fun getHolder(): SurfaceHolder = surfaceHolder; fun gone() = onDetachedFromWindow() }

        override fun onCreate(holder: SurfaceHolder?) {
            super.onCreate(holder)
            val p = getSharedPreferences("infall", MODE_PRIVATE); val c = Controls()
            c.spin = p.getFloat("spin", 0.90f).toDouble(); c.temp = p.getFloat("temp", 5200f).toDouble(); c.disc = p.getFloat("disc", 16f).toDouble(); c.gas = p.getFloat("gas", 1f).toDouble(); c.pace = p.getFloat("pace", 14f).toDouble().coerceAtMost(14.0)
            val e = com.prabhjot.infall.engine.Engine(assets, c, Stats()); hole = e; e.mostFps = 30.0; e.backdrop = away()
            view = Face().apply { setEGLContextClientVersion(3); setEGLConfigChooser(8, 8, 8, 0, 0, 0); preserveEGLContextOnPause = true; setRenderer(e); renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY; onPause() }
        }

        /** How far off it is today: it starts at 60 and comes 3 percent nearer each day, down to where its edge fills the screen. */
        private fun away(): Double {
            if (isPreview) return 46.0
            val p = getSharedPreferences("infall", MODE_PRIVATE); val now = System.currentTimeMillis()
            val from = p.getLong("wall_since", 0L).takeIf { it in 1..now } ?: now.also { p.edit().putLong("wall_since", it).apply() }
            return (60 * Math.pow(0.97, (now - from) / 86_400_000.0)).coerceAtLeast(11.0)
        }

        private val tick = object : Runnable {
            override fun run() {
                if (!shown) return
                view?.requestRender()
                val saving = getSystemService(PowerManager::class.java).isPowerSaveMode
                // lively when you arrive, then calm
                val gap = if (saving) 200L else if (SystemClock.uptimeMillis() - woke < 8000) 33L else 50L
                main.postDelayed(this, gap)
            }
        }
        override fun onVisibilityChanged(visible: Boolean) {
            if (visible == shown) return
            shown = visible
            if (visible) { woke = SystemClock.uptimeMillis(); hole?.backdrop = away(); view?.onResume(); main.post(tick) } else { main.removeCallbacks(tick); view?.onPause() }
        }
        override fun onComputeColors() = WallpaperColors(Color.valueOf(0xFF000000.toInt()), Color.valueOf(0xFFFFB870.toInt()), Color.valueOf(0xFF7A3A12.toInt()))
        override fun onDestroy() { shown = false; main.removeCallbacks(tick); view?.onPause(); view?.gone(); view = null; super.onDestroy() }
    }
}
