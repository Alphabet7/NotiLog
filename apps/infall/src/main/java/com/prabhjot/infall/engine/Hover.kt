package com.prabhjot.infall.engine

import com.prabhjot.infall.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Holding still just above the horizon. Time runs slower the closer you are, so from there you watch the rest of
 * the universe race through its future. The rate is the exact one for Kerr's hole; below a certain depth the picture
 * only gets smaller (it really does repeat itself), so from there on the view is magnified instead.
 */
class Hover {
    enum class Phase { OFF, DOWN, STILL, UP, GONE }
    @Volatile var phase = Phase.OFF; private set
    val on get() = phase != Phase.OFF
    /** Kept after you come back up: home is older now. log10 of years; below 0 is under a year. */
    @Volatile var age = -9.0; private set
    val aged get() = age > 2.5
    /** log10 of how many times faster home's clock runs than yours. */
    @Volatile var rate = 0.0; private set
    @Volatile var mine = 0.0; private set
    @Volatile var sinking = false
    @Volatile var rising = false
    @Volatile var caption = 0; private set
    @Volatile var white = 0.0; private set
    val events = java.util.concurrent.ConcurrentLinkedQueue<Int>()        // 1 supernova, 2 galaxies meet, 3 the lights go out, 4 the hole is gone

    // for the sky
    var flow = 0.0; private set
    var pop = 0.0; private set
    var turn = 0.0; private set            // 0 sky as it hangs from outside .. 1 turned so that Andromeda is overhead
    val m31: Double get() { val x = 10.0.pow(age) / 4.5e9; return if (x < 0.9985) min(0.055 / (1 - x).pow(0.95), 1.7) else 1.7 }
    /** How much gas is left round the hole: it flares when the galaxies meet, then runs out. */
    val gas get() = if (age < 9) 1.0 else (1 + 0.7 * smooth(9.55, 9.75, age) * (1 - smooth(9.9, 10.3, age))) * (1 - smooth(10.8, 12.6, age))
    var tame = 1.0; private set
    val magnified get() = rate > log10(DEEP) + 0.05

    private var go = 0.0; private var t = 0.0
    private var r0 = 46.0; private var mu0 = 0.2; private var phi = 0.0; private var tan0 = 0.466; private var roll0 = 0.0
    private var yaw = 0.0; private var pitch = 0.0; private var zoom = 1.0; private var zoomTo = 1.0
    private var said = HashSet<Int>(); private var until = 0.0

    fun begin(e: Eye, tanHalf: Double) {
        phase = Phase.DOWN; go = 0.0; t = 0.0; mine = 0.0; rate = 0.0; r0 = e.r; mu0 = e.mu; phi = e.phi; tan0 = tanHalf
        roll0 = kotlin.math.atan2(-(e.up dot e.eph), -(e.up dot e.eth)); yaw = 0.0; pitch = 0.0; zoom = 1.0; zoomTo = 1.0; white = 0.0
        said.clear(); caption = 0; sinking = false; rising = false; events.clear()
    }
    fun up() { if (phase == Phase.DOWN || phase == Phase.STILL) { phase = Phase.UP; sinking = false; caption = 0 } }
    fun stop() { phase = Phase.OFF; caption = 0; white = 0.0; tame = 1.0; turn = 0.0; sinking = false; rising = false }
    /** Back to today's sky. */
    fun reset() { age = -9.0; flow = 0.0; pop = 0.0 }
    fun drag(dx: Double, dy: Double) { yaw += dx; pitch += dy }
    fun zoom(k: Double) { zoomTo = (zoomTo * k).coerceIn(0.30, 3.0) }

    /** Moves everything on and points [e]. Returns false once you're back outside. */
    fun step(e: Eye, dt: Double, a: Double, aspect: Double, tiltX: Double, tiltY: Double): Boolean {
        t += dt; if (phase != Phase.UP && phase != Phase.GONE) mine += dt
        when (phase) {
            Phase.DOWN -> { go = min(1.0, go + dt / 7.5); if (go >= 1) phase = Phase.STILL }
            Phase.UP -> { go = max(0.0, go - dt / 4.0); if (go <= 0) { stop(); return false } }
            Phase.GONE -> { white = min(1.0, white + dt / 2.2); if (white >= 1.0) { stop(); reset(); return false } }
            else -> Unit
        }
        val s = go * go * (3 - 2 * go)
        // how deep: the factor between the clocks, 1/sqrt(g) for someone standing still
        val seen = exp(kotlin.math.ln(1.02) * (1 - s) + kotlin.math.ln(DEEP) * s)
        clock(dt, seen)
        val f = min(max(seen, if (phase == Phase.STILL) DEEP else seen), DEEP)
        val r = if (go <= 0.0) r0 else min(r0, radius(f, a)).let { lerp(r0, it, smooth(0.0, 0.25, s)) }
        val mu = lerp(mu0, if (mu0 >= 0) 0.35 else -0.35, s)
        Flight.set(e, r, mu, phi, a)
        e.frame = 1; e.beta = V3.ZERO
        tame = max(1.0, f / 1.5); turn = smooth(0.15, 0.85, go)

        zoom += (zoomTo - zoom) * ease(6.0, dt)
        val wide = lerp(tan0, 0.95, smooth(0.0, 0.5, s)); val eyeW = 2.05 / f / max(aspect, 0.4)
        val tan = min(lerp(wide, min(0.95, eyeW), smooth(0.70, 1.0, s)) / zoom, 1.3 / max(aspect, 0.8))
        // turn from the hole to the sky, by way of the horizon line
        val al = PI * smooth(0.12, 0.80, go); val sd = if (mu0 >= 0) 1.0 else -1.0
        var fw = V3(-cos(al), 0.0, -sin(al)); fw = (fw + V3(0.0, 0.42 * sd / f, -1.25 / f) * smooth(0.55, 1.0, go)).unit()
        var u = V3(0.0, -1.0, 0.0)
        val rl = roll0 * (1 - smooth(0.0, 0.5, go))
        val yw = yaw * 2 * tan * aspect + tiltX * 0.10 * tan; val pt = pitch * 2 * tan + tiltY * 0.10 * tan
        fw = M3.rot(u, yw) * fw; val sideV = (fw cross u).unit(); fw = M3.rot(sideV, pt) * fw; u = (u - fw * (u dot fw)).unit()
        u = M3.rot(fw, rl) * u
        fun out(v: V3) = e.er * v.x + e.eth * v.y + e.eph * v.z
        e.look(out(fw), out(u), tan, aspect)
        speak()
        return true
    }

    private fun clock(dt: Double, seen: Double) {
        if (phase == Phase.GONE) return
        val was = age
        if (phase == Phase.STILL && sinking) {
            // sinking: the clock runs away at a pace you can follow, slower where there is something to see
            val pace = when {
                age < 3 -> 1.5; age < 6 -> 0.75; age < 8.9 -> 0.55; age < 9.40 -> 0.13; age < 9.68 -> 0.055; age < 9.95 -> 0.085; age < 10.6 -> 0.28; age < 14.4 -> 0.42
                age < 20 -> 2.4; age < 96 -> 9.0; else -> 1.6
            }
            val from = max(age, -1.5); age = from + dt * pace
            rate = max(rate, log10((10.0.pow(min(age, 290.0)) - 10.0.pow(from)) / dt) + YEAR)
        } else {
            rate = when (phase) {
                Phase.DOWN -> log10(max(seen, 1.0))
                Phase.STILL -> if (rising) max(log10(DEEP), rate - dt * max(2.5, rate * 0.55)) else max(rate, log10(DEEP))
                else -> max(0.0, rate - dt * 40)
            }
            if (phase != Phase.UP) add(dt * 10.0.pow(rate - YEAR))
        }
        val years = 10.0.pow(min(rate, 300.0) - YEAR)           // per second of yours
        val lively = if (phase == Phase.UP) 0.0 else 1.0
        flow += dt * lively * 0.20 * min(1.0, years / 4e4) * (1 - 0.6 * smooth(9.0, 9.7, age)); pop += dt * lively * min(1.5, years / 6e5 * 1.5)
        fun passed(x: Double) = was < x && age >= x
        if (passed(9.62)) events.add(2); if (passed(14.0)) events.add(3)
        if (age >= 100 && phase == Phase.STILL) { phase = Phase.GONE; events.add(4); caption = R.string.hov_gone; until = t + 9 }
    }
    private fun add(years: Double) { age = log10(10.0.pow(max(age, -12.0)) + years) }

    /** Radius where someone holding still ages [f] times slower than home. */
    private fun radius(f: Double, a: Double): Double {
        var lo = Kerr.horizon(a) + 1e-9; var hi = 400.0
        repeat(60) { val m = (lo + hi) / 2; val ra = m * m + a * a; if (ra / sqrt((ra - 2 * m) * (m * m + a * a * 0.1225)) > f) lo = m else hi = m }
        return hi
    }

    private fun say(id: Int, secs: Double) { if (said.add(id)) { caption = id; until = t + secs } }
    private fun speak() {
        if (caption != 0 && t > until) caption = 0
        if (phase != Phase.STILL) return
        when {
            age > 60 -> say(R.string.hov_holes, 5.0)
            age > 14.6 -> say(R.string.hov_dark, 6.0)
            age > 13.0 -> say(R.string.hov_last, 6.0)
            age > 10.7 -> say(R.string.hov_red, 6.0)
            age > 9.93 -> say(R.string.hov_one, 6.0)
            age > 9.50 -> say(R.string.hov_meet, 7.0)
            age > 8.7 -> say(R.string.hov_m31, 6.0)
            age > 5.4 -> say(R.string.hov_nova, 6.0)
            age > 3.6 -> say(R.string.hov_stars, 5.0)
            age > -8.9 -> say(R.string.hov_start, 9.0)
        }
    }

    /** Hole directions to galactic ones. While you go down the sky is turned so that Andromeda ends up overhead. */
    fun sky(now: M3, e: Eye): M3 {
        if (turn <= 0) return now
        val az = e.phi - 1.5875; val lat = if (mu0 >= 0) 0.4274 else -0.4274; val d = V3(cos(lat) * cos(az), cos(lat) * sin(az), sin(lat))
        fun frame(d: V3, up: V3): M3 { val s = (d cross up).unit(); return M3(d, s, s cross d) }
        val to = frame(M31, V3(0.3, 0.1, 1.0)) * frame(d, V3.Z).t()
        val r = to * now.t(); val c = ((r.a.x + r.b.y + r.c.z - 1) / 2).coerceIn(-1.0, 1.0); val an = kotlin.math.acos(c)
        val ax = V3(r.b.z - r.c.y, r.c.x - r.a.z, r.a.y - r.b.x); if (an < 1e-4 || ax.len < 1e-6) return to
        return M3.rot(ax, an * turn) * now
    }

    companion object { const val DEEP = 12.0;
        private fun gal(l: Double, b: Double) = V3(cos(b * PI / 180) * cos(l * PI / 180), cos(b * PI / 180) * sin(l * PI / 180), sin(b * PI / 180))
        val M31 = gal(121.2, -21.6); val M31_POLE = V3(0.25, -0.45, 0.86).unit()
        private const val YEAR = 7.499
        /** How the two clocks compare, in words. */
        fun pace(l: Double): String {
            val f = 10.0.pow(min(l, 12.0))
            return when {
                f < 1.05 -> "Time runs almost the same out there."
                l < 1.75 -> "Out there, time runs %.1f times faster.".format(java.util.Locale.US, f)
                l < 3.3 -> "Each second here is ${(f / 60).toInt().coerceAtLeast(1)} ${if (f < 120) "minute" else "minutes"} out there."
                l < 4.95 -> "Each second here is ${max(1, (f / 3600).toInt())} ${if (f < 7200) "hour" else "hours"} out there."
                else -> "Each second here is ${years(l - YEAR)} out there."
            }
        }
        /** "4.6 billion years" */
        fun years(l: Double): String {
            if (l < -0.4) { val d = 10.0.pow(l) * 365.25; return if (d < 1.0 / 24) (d * 86400).toInt().let { "%d:%02d".format(it / 60, it % 60) } else if (d < 2) "${max(1, (d * 24).toInt())} hours" else "${d.toInt()} days" }
            if (l < 3) { val y = 10.0.pow(l); return if (y < 1.5) "1 year" else "${y.toInt()} years" }
            val (div, name) = when { l < 6 -> 3 to "thousand"; l < 9 -> 6 to "million"; l < 12 -> 9 to "billion"; l < 15 -> 12 to "trillion"; else -> return "10" + sup(l.toInt()) + " years" }
            val v = 10.0.pow(l - div); return (if (v < 10) "%.1f".format(java.util.Locale.US, v) else "${v.toInt()}") + " $name years"
        }
        private fun sup(n: Int) = n.toString().map { "⁰¹²³⁴⁵⁶⁷⁸⁹"[it - '0'] }.joinToString("")
    }
}
