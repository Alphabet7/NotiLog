package com.prabhjot.infall.engine

import kotlin.math.abs

/** Live numbers for the performance panel. */
class Stats {
    @Volatile var fps = 0f
    /** How long the graphics chip needs for one whole frame, measured from start to finish. */
    @Volatile var ms = 0f
    @Volatile var target = 60f
    @Volatile var scale = 0f
    @Volatile var width = 0
    @Volatile var height = 0
    @Volatile var renderer = ""
    @Volatile var heat = 0
    @Volatile var problem: String? = null
}

/**
 * Keeps the picture smooth. Now and then it lets the graphics chip finish one frame completely and times it (the chips'
 * own clocks can't be trusted: some answer zero), and from that decides how many rays to follow and how many frames
 * a second to aim for. The sky and the camera picture always stay at full resolution.
 */
class Quality(private val stats: Stats) {
    private val levels = floatArrayOf(0.28f, 0.34f, 0.40f, 0.47f, 0.55f, 0.64f, 0.74f, 0.86f, 1.0f)
    private var level = 7
    var target = 60.0; private set
    @Volatile var fixed: Float? = null
    @Volatile var heat = 0
    /** How close the phone is to slowing itself down, 0 cool .. 1 there. */
    @Volatile var warmth = 0f
    @Volatile var most = 60.0
    /** Leave everything as it is: something is being measured. */
    var still = false

    private val seen = DoubleArray(3); private var readings = 0
    private var next = 0.8; private var hold = 0.0
    private var frames = 0; private var clock = 0.0; private var late = 0.0; private var barred = 0.0; private var bar = 30.0

    val scale get() = fixed ?: levels[level]
    val wantsProbe get() = next <= 0 && !still

    fun create() { again(0.8) }
    private fun again(wait: Double) { readings = 0; next = wait; hold = wait; late = 0.0 }

    fun probed(ms: Double) {
        seen[readings % 3] = ms; readings++
        next = if (readings < 3) 0.12 else 1.5
        stats.ms = (if (readings < 3) ms else middle()).toFloat()
    }
    private fun middle(): Double { val (a, b, c) = seen; return maxOf(minOf(a, b), minOf(maxOf(a, b), c)) }

    /** What a frame would take with [k] times as many rays either way: some of the work doesn't depend on them. */
    private fun guess(ms: Double, k: Double) = ms * (0.35 + 0.65 * k * k)

    /** Returns true when the resolution changed. */
    fun frame(dt: Double): Boolean {
        frames++; clock += dt; hold -= dt; next -= dt; barred -= dt
        if (clock >= 0.5) {
            stats.fps = (frames / clock).toFloat(); frames = 0
            late = if (stats.fps < target * 0.88) late + clock else 0.0; clock = 0.0
        }
        stats.scale = scale; stats.heat = heat; stats.target = target.toFloat()
        if (still) return false
        if (target > most) { target = most; again(0.6) }
        if (most < 60) { target = most } else if (target < 60) target = 60.0
        if (target > 60 && (heat >= 1 || warmth > 0.93f)) { target = 60.0; barred = 60.0; again(0.6) }
        if (readings < 3 || hold > 0) return false
        val ms = middle(); val ease = when { heat >= 3 -> 0.45; heat == 2 -> 0.60; else -> 0.84 }; val room = 1000 / target * ease
        val full = fixed != null || level == levels.lastIndex
        val short = ms > room * 1.06 || (late > 1.0 && ms > room * 0.7)
        if (target > 60 && (short || late > 1.5)) { target = 60.0; barred = bar; bar = (bar * 2).coerceAtMost(600.0); again(0.5); return false }
        if (target >= 60 && target < most && full && barred <= 0 && heat == 0 && warmth < 0.85f && late == 0.0 && ms < 1000 / most * 0.68) { target = most; again(1.0); return false }
        if (fixed != null) return false
        val was = level
        if (short) { level = (level - 1).coerceAtLeast(0); while (level > 0 && guess(ms, (levels[level] / levels[was]).toDouble()) > room * 0.94) level-- }
        else if (heat < 2) while (level < levels.lastIndex && guess(ms, (levels[level + 1] / levels[was]).toDouble()) < room * 0.86) level++
        if (level == was) return false
        again(if (level < was) 0.3 else 0.6)
        return true
    }

    fun close(a: Float, b: Float) = abs(a - b) < 0.001f
}
