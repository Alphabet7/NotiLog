package com.prabhjot.infall.engine

import android.opengl.GLES30
import kotlin.math.abs

/** Live numbers for the performance panel. */
class Stats {
    @Volatile var fps = 0f
    @Volatile var gpuMs = 0f
    @Volatile var scale = 0f
    @Volatile var width = 0
    @Volatile var height = 0
    @Volatile var renderer = ""
    @Volatile var heat = 0
    @Volatile var hdr = 1f
    @Volatile var problem: String? = null
}

/**
 * Keeps the picture smooth: measures how long the GPU really takes (or, without that, the frame rate)
 * and trades ray resolution for speed. The sky and the camera picture always stay at full resolution.
 */
class Quality(private val stats: Stats) {
    private val levels = floatArrayOf(0.28f, 0.34f, 0.40f, 0.47f, 0.55f, 0.64f, 0.74f, 0.86f, 1.0f)
    private var level = 4
    private var timers = false
    private val q = IntArray(4)
    private val open = BooleanArray(4)
    private var head = 0
    private var gpu = 0.0
    private var hold = 0.0
    private var frames = 0; private var clock = 0.0
    private var slow = 0; private var good = 0; private var ceiling = levels.lastIndex; private var risen = false
    @Volatile var fixed: Float? = null
    @Volatile var heat = 0

    val scale get() = fixed ?: levels[level]

    fun create() {
        timers = Gl.has("GL_EXT_disjoint_timer_query")
        if (timers) { GLES30.glGenQueries(4, q, 0); open.fill(false) }
        Gl.drainErrors("timers")
        hold = 1.2
    }

    fun begin() {
        if (!timers) return
        val a = IntArray(1)
        if (open[head]) {
            GLES30.glGetQueryObjectuiv(q[head], GLES30.GL_QUERY_RESULT_AVAILABLE, a, 0)
            if (a[0] == 0) { skip = true; return }
            GLES30.glGetQueryObjectuiv(q[head], GLES30.GL_QUERY_RESULT, a, 0)
            val ms = (a[0].toLong() and 0xffffffffL) / 1e6
            GLES30.glGetIntegerv(0x8FBB, a, 0)      // GPU_DISJOINT: clock changed, ignore
            if (a[0] == 0 && ms in 0.05..400.0) gpu = if (gpu == 0.0) ms else gpu + (ms - gpu) * 0.12
            open[head] = false
        }
        skip = false
        GLES30.glBeginQuery(0x88BF, q[head])        // TIME_ELAPSED
    }
    private var skip = false

    fun end() {
        if (!timers) return
        if (!skip) { GLES30.glEndQuery(0x88BF); open[head] = true }
        head = (head + 1) % 4
    }

    /** Returns true when the resolution changed. */
    fun frame(dt: Double, targetFps: Double): Boolean {
        frames++; clock += dt; hold -= dt
        if (clock >= 0.5) { stats.fps = (frames / clock).toFloat(); frames = 0; clock = 0.0 }
        stats.gpuMs = gpu.toFloat(); stats.scale = scale; stats.heat = heat
        if (fixed != null || hold > 0) return false
        val budget = 1000.0 / targetFps * when { heat >= 3 -> 0.40; heat == 2 -> 0.55; else -> 0.74 }
        val was = level
        if (timers && gpu > 0) {
            // Some drivers exaggerate GPU time. While frames still arrive on time and the phone is cool, don't go below a decent picture.
            val floor = if (heat < 2 && stats.fps >= targetFps * 0.96) 3 else 0
            if (gpu > budget * 1.12 && level > floor) { level--; if (gpu > budget * 1.8 && level > floor) level-- }
            else if (level < levels.lastIndex) { val k = levels[level + 1] / levels[level]; if (gpu * k * k < budget * 0.86 && heat < 2) level++ }
        } else if (!timers) {
            // no GPU clock: step down when it is clearly struggling, creep up when it isn't, and remember where the ceiling was
            if (stats.fps > 0 && stats.fps < targetFps * 0.88) { slow++; good = 0 } else { slow = 0; good++ }
            if (slow > 40 && level > 0) { if (risen) ceiling = level - 1; risen = false; level--; slow = 0 }
            else if (good > targetFps * 5 && level < ceiling && heat < 2) { level++; risen = true; good = 0 }
        }
        if (level != was) { hold = if (level < was) 0.6 else 2.5; gpu = 0.0; return true }
        return false
    }

    fun close(a: Float, b: Float) = abs(a - b) < 0.001f
}
