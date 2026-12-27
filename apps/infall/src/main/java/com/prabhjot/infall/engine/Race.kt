package com.prabhjot.infall.engine

import android.util.Log

/** What one comparison found, in milliseconds. */
class Lap(val where: String, val lightOld: Double, val lightNew: Double, val frameOld: Double, val frameNew: Double, val w: Int, val h: Int)

/**
 * The old way of following light against the new one, on this phone, now: the same moment is drawn both ways, one after
 * the other, and the graphics chip is timed from start to finish. Two dozen frames of that; the middle one counts.
 */
class Race {
    @Volatile var on = false; private set
    @Volatile var laps: List<Lap> = emptyList(); private set
    /** What is on the screen, in words. Set by the engine. */
    var where = ""
    private var n = 0; private var a = 0.0; private var b = 0.0
    private val old = ArrayList<Double>(); private val new = ArrayList<Double>(); private val rest = ArrayList<Double>()
    var size = 0 to 0

    /** On the drawing thread. */
    fun begin() { n = -4; old.clear(); new.clear(); rest.clear(); on = true }
    fun stop() { on = false }

    private inline fun time(what: () -> Unit): Double { Gl.waitForGpu(); val t = System.nanoTime(); what(); Gl.waitForGpu(); return (System.nanoTime() - t) / 1e6 }

    fun light(oldWay: () -> Unit, newWay: () -> Boolean) {
        var ok = true
        if (n and 1 == 0) { a = time(oldWay); b = time { ok = newWay() } } else { b = time { ok = newWay() }; a = time(oldWay) }
        if (!ok) { oldWay(); on = false }
    }

    fun frame(ms: Double) {
        if (n >= 0) { old += a; new += b; rest += ms - a - b }
        if (++n < 24) return
        fun mid(l: List<Double>) = l.sorted()[l.size / 2]
        val r = mid(rest).coerceAtLeast(0.0); val lap = Lap(where, mid(old), mid(new), mid(old) + r, mid(new) + r, size.first, size.second)
        laps = laps.filter { it.where != where } + lap; on = false
        Log.i(TAG, "race $where: light ${"%.1f".format(lap.lightOld)} -> ${"%.1f".format(lap.lightNew)} ms, frame ${"%.1f".format(lap.frameOld)} -> ${"%.1f".format(lap.frameNew)} ms at ${lap.w}x${lap.h}")
    }
}
