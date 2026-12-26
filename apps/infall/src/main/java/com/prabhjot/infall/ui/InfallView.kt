package com.prabhjot.infall.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.opengl.EGLExt
import android.opengl.GLSurfaceView
import android.os.Build
import android.util.Log
import com.prabhjot.infall.engine.Engine
import com.prabhjot.infall.engine.TAG
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.egl.EGLSurface

/** The picture itself. With [hdr] it asks for a surface that can be brighter than white. */
@SuppressLint("ViewConstructor")
class InfallView(context: Context, engine: Engine, hdr: Boolean) : GLSurfaceView(context) {
    init {
        setEGLContextClientVersion(3)
        engine.hdrSurface = false
        var float = false
        setEGLConfigChooser { egl: EGL10, d: EGLDisplay ->
            fun pick(vararg a: Int): EGLConfig? { val c = arrayOfNulls<EGLConfig>(1); val n = IntArray(1); return if (egl.eglChooseConfig(d, a, c, 1, n) && n[0] > 0) c[0] else null }
            val es3 = intArrayOf(EGL10.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL10.EGL_SURFACE_TYPE, EGL10.EGL_WINDOW_BIT)
            val ext = egl.eglQueryString(d, EGL10.EGL_EXTENSIONS) ?: ""
            if (hdr && "EGL_EXT_gl_colorspace_scrgb_linear" in ext && "EGL_EXT_pixel_format_float" in ext)
                pick(*es3, EGL10.EGL_RED_SIZE, 16, EGL10.EGL_GREEN_SIZE, 16, EGL10.EGL_BLUE_SIZE, 16, EGL10.EGL_ALPHA_SIZE, 16, 0x3339, 0x333B, EGL10.EGL_NONE)?.let { float = true; return@setEGLConfigChooser it }
            pick(*es3, EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 0, EGL10.EGL_NONE)
                ?: throw IllegalStateException("No OpenGL ES 3 screen format")
        }
        setEGLWindowSurfaceFactory(object : EGLWindowSurfaceFactory {
            override fun createWindowSurface(egl: EGL10, d: EGLDisplay, c: EGLConfig, w: Any): EGLSurface? {
                if (float) {
                    val s = try { egl.eglCreateWindowSurface(d, c, w, intArrayOf(0x309D, 0x3350, EGL10.EGL_NONE)) } catch (e: Exception) { null }    // colour space: scRGB, linear
                    if (s != null && s != EGL10.EGL_NO_SURFACE) { engine.hdrSurface = true; Log.i(TAG, "HDR surface"); return s }
                    egl.eglGetError()
                }
                engine.hdrSurface = false
                return try { egl.eglCreateWindowSurface(d, c, w, null) } catch (e: IllegalArgumentException) { Log.w(TAG, "surface: ${e.message}"); null }
            }
            override fun destroySurface(egl: EGL10, d: EGLDisplay, s: EGLSurface) { egl.eglDestroySurface(d, s) }
        })
        if (hdr) holder.setFormat(PixelFormat.RGBA_F16)
        preserveEGLContextOnPause = true
        setRenderer(engine)
        renderMode = RENDERMODE_WHEN_DIRTY
        if (hdr && Build.VERSION.SDK_INT >= 35) try { setDesiredHdrHeadroom(6f) } catch (_: Throwable) { }
    }
}
