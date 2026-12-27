package com.prabhjot.infall.engine

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES30
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * All shader programs by name. The first screen's are built straight away; the rest are built on a
 * second thread that shares the GL context, so switching modes doesn't stall the picture.
 */
class Programs(private val src: ShaderSource) {
    private val ready = ConcurrentHashMap<String, Program>()
    private val pending = ConcurrentHashMap<String, CountDownLatch>()

    private fun make(name: String): Program {
        fun q(frag: String, defs: String = "", ext: String = "") = Program(name, Gl.QUAD_VS, src.build(frag, defs, ext))
        // the quick way of following light comes in three steps: a few rays, a check, and the picture (Lattice.kt)
        val step = when { name.endsWith(":n") -> "#define NODES\n"; name.endsWith(":c") -> "#define CHECK\n"; else -> "#define GASMAP\n" }
        return when (name.substringBefore(':')) {
            "cast" -> q("cast.frag", step)
            "castRoom" -> q("cast.frag", step + "#define ROOM\n")
            "castWorlds" -> q("cast.frag", step + "#define WORLDS\n")
            "castin" -> q("castin.frag", step)
            "castpair" -> q("castpair.frag", step)
            "castpairRoom" -> q("castpair.frag", step + "#define ROOM\n")
            "trace" -> q("trace.frag")
            "traceRoom" -> q("trace.frag", "#define ROOM\n")
            "traceWorlds" -> q("trace.frag", "#define WORLDS\n")
            "comp" -> q("composite.frag")
            "compGlass" -> q("composite.frag", "#define HOLLOW\n")
            "compRoom" -> q("composite.frag", "#define ROOM\n")
            "mergeRoom" -> q("merge.frag", "#define ROOM\n")
            "doorLow" -> q("door.frag", "#define LOW\n")
            "compAge" -> q("composite.frag", "#define AGE\n")
            "compWorlds" -> q("composite.frag", "#define WORLDS\n")
            "compRoomWorlds" -> q("composite.frag", "#define ROOM\n#define WORLDS\n")
            "camera" -> q("camera.frag", ext = "#extension GL_OES_EGL_image_external_essl3 : require\n")
            "debris" -> Program(name, src.build("debris.vert"), src.build("debris.frag"))
            "splat" -> Program(name, src.build("splat.vert"), src.build("splat.frag"))
            "dust" -> Program(name, src.build("dust.vert"), src.build("dust.frag"))
            else -> q("$name.frag")
        }
    }

    operator fun get(name: String): Program {
        ready[name]?.let { return it }
        pending[name]?.await(20, TimeUnit.SECONDS)
        return ready[name] ?: make(name).also { ready[name] = it }
    }

    fun isReady(name: String) = ready.containsKey(name)

    fun forget() { ready.clear(); pending.clear() }

    /** Call on the GL thread with a current context. */
    fun warmUp(names: List<String>) {
        val display = EGL14.eglGetCurrentDisplay(); val share = EGL14.eglGetCurrentContext()
        if (share == EGL14.EGL_NO_CONTEXT) return
        val cfg = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_NONE), 0, cfg, 0, 1, n, 0)
        if (n[0] == 0) return
        val ctx = EGL14.eglCreateContext(display, cfg[0], share, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) { EGL14.eglGetError(); return }
        val surf = EGL14.eglCreatePbufferSurface(display, cfg[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        val todo = names.filter { !ready.containsKey(it) }
        todo.forEach { pending[it] = CountDownLatch(1) }
        Thread({
            try {
                if (EGL14.eglMakeCurrent(display, surf, surf, ctx)) for (t in todo) {
                    try { val p = make(t); GLES30.glFinish(); ready[t] = p } catch (e: Throwable) { Log.e(TAG, "warm-up of $t failed: ${e.message}") }
                    pending[t]?.countDown()
                }
            } finally {
                todo.forEach { pending[it]?.countDown() }
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, surf); EGL14.eglDestroyContext(display, ctx)
            }
        }, "infall-shaders").apply { priority = Thread.NORM_PRIORITY - 1 }.start()
    }
}
