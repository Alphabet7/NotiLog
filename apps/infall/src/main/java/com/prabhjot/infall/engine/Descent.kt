package com.prabhjot.infall.engine

import com.prabhjot.infall.R
import java.util.Locale
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The one meant to frighten: a hole that isn't eating, so there is nothing to see but where the sky is missing.
 *
 * The hole is forty billion Suns and doesn't spin; everything you see and every clock comes from Schwarzschild's solution.
 * You come closer with an engine holding you up, wait at the edge while home grows old, and then the engine stops.
 * What is made up: the engine, the voices from home, and how much faster than life the film runs. The last ten seconds
 * run at their real speed.
 */
class Descent {
    enum class Part { OFF, FAR, DOWN, EDGE, DARK, INSIDE, END, AFTER, OUT }
    @Volatile var part = Part.OFF; private set
    val on get() = part != Part.OFF
    /** The person is holding "Turn back". */
    @Volatile var held = false
    /** The way the phone points (right, up, back), or null when it can't tell. */
    @Volatile var phone: M3? = null

    // --- for the interface
    @Volatile var caption = 0; private set
    /** The last words from home and when they were sent. */
    @Volatile var word = 0; private set
    @Volatile var sent = ""; private set
    @Volatile var mine = 0.0; private set
    @Volatile var home = -9.0; private set                 // log10 of years
    /** Speed needed to get away from here, in parts of the speed of light. Past 1 nothing can. */
    @Volatile var need = 0.0; private set
    /** Seconds of your own time until the end; below 0 when it isn't running. */
    @Volatile var left = -1.0; private set
    /** Show the Solar System beside the hole, to scale: 0 .. 1. */
    @Volatile var scale = 0.0; private set
    @Volatile var ring = 0.0; private set
    @Volatile var fog = 0.0; private set
    /** It has all been said; only the way home is left. */
    @Volatile var over = false; private set
    @Volatile var clocks = false; private set
    @Volatile var canTurn = false; private set
    @Volatile var counting = false; private set

    // --- for the picture
    /** Everything seen, 0 black .. 1. */
    var light = 0.0; private set
    var tame = 1.0; private set
    var flow = 0.0; private set; var pop = 0.0; private set; var few = 0.0; private set
    /** At the very end the last of the sky is one line, and all its light is in it. */
    val blue get() = if (part == Part.INSIDE) 2.8 + 3.4 * smooth(38.0, 52.0, x) else 2.8
    /** How much of that line there is. */
    val last get() = if (part == Part.INSIDE) smooth(55.5, 61.0, x) * (0.8 + 0.2 * smooth(10.0, 1.0, left)) else 0.0
    /** Longer strides for the light very close to the end, where paths are long and straight. */
    val stride get() = if (radius < 0.1) min(3.0, 0.8 + 0.02 / max(radius, 0.002)) else 1.0
    /** The sky moves on while you wait at the edge. */
    val aged get() = part != Part.FAR

    // --- for sound and touch
    /** 1 a heartbeat, 2 a word from home, 3 the engine coughs, 4 it stops, 5 the last third of a second, 6 the end */
    val events = java.util.concurrent.ConcurrentLinkedQueue<Int>()
    @Volatile var beats = 0; private set
    @Volatile var words = 0; private set
    @Volatile var engine = 0.0; private set                // how loud the engine is
    @Volatile var strain = 0.0; private set                // how hard it works
    @Volatile var breath = 0.0; private set                // -1 in .. 1 out
    @Volatile var breathing = 0.0; private set             // how loud
    @Volatile var weight = 0.0; private set                // how much of the sky is gone
    @Volatile var falling = 0.0; private set

    val clock get() = all
    var radius = 900.0; private set
    private var t = 0.0; private var all = 0.0; private var lift = 0.0; private var fresh = 0.0
    private var eps = 0.03; private var tau = 0.0; private var pushed = 0.0; private var x = 0.0
    private var yaw = 0.0; private var pitch = 0.0; private var ref: M3? = null; private var held0 = 0.0
    private var heart = 0.0; private var lung = 0.0
    private val said = HashSet<Int>(); private var until = 0.0; private var told = 0

    fun begin() {
        part = Part.FAR; t = 0.0; all = 0.0; lift = 0.0; x = 0.0; pushed = 0.0; yaw = 0.0; pitch = 0.0; ref = null; held0 = 0.0; heart = 0.0; lung = 0.0; said.clear(); until = 0.0; told = 0
        caption = 0; word = 0; sent = ""; mine = 0.0; home = -9.0; left = -1.0; scale = 0.0; ring = 0.0; over = false; clocks = false; canTurn = false; counting = false; held = false; light = 0.0; flow = 0.0; pop = 0.0; few = 0.0
        beats = 0; words = 0; engine = 0.0; strain = 0.0; breathing = 0.0; weight = 0.0; falling = 0.0; events.clear(); eps = 1 / EDGE_F
    }
    fun stop() { part = Part.OFF; caption = 0; word = 0; held = false; left = -1.0; engine = 0.0; breathing = 0.0; weight = 0.0; falling = 0.0; events.clear() }
    fun drag(dx: Double, dy: Double) { yaw += dx; pitch += dy }
    /** For tests and recordings: on through the first [secs] seconds without showing them. */
    fun hurry(secs: Double) { val e = Eye(); repeat((secs * 30).toInt()) { step(e, 1 / 30.0, 0.45, 0.0, 0.0) }; events.clear() }

    private fun go(p: Part) { part = p; t = 0.0 }

    /** Own time (in units of the hole's mass) from radius [r] to the end, for a fall with energy [e]. */
    private fun whole(r: Double, e: Double): Double { val k = 1 - e * e; val a = asin(sqrt((k * r / 2).coerceIn(0.0, 1.0))); return 2 / k.pow(1.5) * (a - sin(a) * cos(a)) }
    private fun where(tau: Double, e: Double): Double { var lo = 0.0; var hi = 2.0; repeat(46) { val m = (lo + hi) / 2; if (whole(m, e) < tau) lo = m else hi = m }; return hi }

    /** Moves everything on by [dt] seconds and points [e]. Returns false once it's over and you are back outside. */
    fun step(e: Eye, dt: Double, aspect: Double, tiltX: Double, tiltY: Double): Boolean {
        val outside = part == Part.FAR || part == Part.DOWN || part == Part.EDGE
        all += dt; fresh += dt
        // holding "Turn back" really works out here, but the deeper you are the slower it goes
        val slow = when (part) { Part.FAR -> 4.0; Part.DOWN -> 4.0 + 6 * min(t / DOWN, 1.0); else -> 13.0 }
        if (outside) {
            val was = lift; lift = if (held) min(1.0, lift + dt / slow) else max(0.0, lift - dt / 4.5)
            if (was > 0.25 && !held && said.add(-1)) say(R.string.deep_pulls, 4.0)
            if (lift >= 1.0) { go(Part.OUT); caption = 0; word = 0; held = false }
        }
        if (!(outside && (held || lift > 0.02))) t += dt
        mine += dt

        // --- how close
        var r = when (part) {
            Part.FAR -> exp(lerp(ln(900.0), ln(26.0), (t / FAR).let { it * (0.55 + 0.45 * it) }.coerceAtMost(1.0)))
            Part.DOWN -> 2 + exp(lerp(ln(24.0), ln(at(12.0) - 2), smoothish(t / DOWN)))
            Part.EDGE -> at(lerp(12.0, EDGE_F, smooth(0.0, EDGE, t)))
            Part.DARK -> if (t < BLACK) at(EDGE_F) else 1.9999
            Part.OUT -> 2 + exp(lerp(ln(60.0), ln(300.0), min(t / 14, 1.0)))
            else -> 1.0
        }
        if (outside && lift > 0) r = 2 + exp(lerp(ln(r - 2), ln(60.0), smoothish(lift)))
        val f = 1 / sqrt(max(1 - 2 / r, 1e-6))
        when (part) {
            Part.FAR -> if (t >= FAR) go(Part.DOWN)
            Part.DOWN -> if (t >= DOWN) go(Part.EDGE)
            Part.EDGE -> { news(dt); if (t >= EDGE) go(Part.DARK) }
            Part.DARK -> {
                if (t > 0.35 && said.add(-2)) events.add(3); if (t > 1.15 && said.add(-3)) events.add(3)
                if (t > 2.0 && said.add(-4)) { events.add(4); caption = 0; word = 0 }
                if (t > BLACK + 2.6) { go(Part.INSIDE); x = 0.0; flow = 0.0; tau = whole(1.9999, eps) * HOLE }
            }
            Part.INSIDE -> { r = inside(dt) }
            Part.END -> if (t > 6.5) go(Part.AFTER)
            Part.OUT -> if (t > 15) { stop(); return false }
            else -> Unit
        }
        radius = r
        need = if (part == Part.END || part == Part.AFTER) 9.0 else sqrt(2 / r)

        // --- the eye
        val hovering = part == Part.FAR || part == Part.DOWN || part == Part.EDGE || part == Part.OUT || (part == Part.DARK && t < BLACK)
        e.sheet = 1; val s = sqrt(1 - MU * MU); val rr = max(r, 0.0018)
        e.r = rr; e.mu = MU; e.phi = PHI; e.er = V3(s * cos(PHI), s * sin(PHI), MU); e.eth = V3(MU * cos(PHI), MU * sin(PHI), -s); e.eph = V3(-sin(PHI), cos(PHI), 0.0); e.pos = e.er * rr
        e.frame = 0; e.beta = V3(if (hovering) sqrt(2 / rr) else drop(rr, eps), 0.0, 0.0)
        tame = max(1.0, (if (hovering) f else { val q = 1 - 2 / rr; if (kotlin.math.abs(q) < 1e-9) 1 / (2 * eps) else (eps - sqrt(max(eps * eps - q, 0.0))) / q }) / 1.4)
        look(e, dt, r, f, aspect, tiltX, tiltY)

        // --- light, clocks, body
        few = if (hovering) smooth(3.0, 9.0, f) else 1 - smooth(15.0, 36.0, x)
        light = when (part) {
            Part.FAR -> smooth(0.5, 5.0, t); Part.DARK -> if (t < 0.35) 1.0 else if (t < 0.55) 0.25 else if (t < 1.15) 1.0 else if (t < 1.45) 0.1 else if (t < 2.0) 0.9 else if (t < BLACK) 1 - smooth(2.0, 2.3, t) else 0.0
            Part.INSIDE -> smooth(1.0, 6.0, t); Part.END, Part.AFTER -> 0.0; Part.OUT -> 1 - smooth(13.0, 15.0, t); else -> 1.0
        }
        scale = if (part == Part.FAR) smooth(27.0, 29.0, t) * (1 - smooth(43.0, 45.0, t)) * (1 - smooth(0.02, 0.2, lift)) else 0.0
        ring = if (part == Part.FAR) smooth(34.5, 36.0, t) else 0.0
        clocks = part == Part.EDGE && t > 1.5
        canTurn = (part == Part.FAR && t > 41) || part == Part.DOWN || part == Part.EDGE || part == Part.DARK || (part == Part.INSIDE && left > 0.5); counting = x > 9.3
        body(dt, f)
        speak()
        if (caption != 0 && all > until) caption = 0
        if (word != 0 && fresh > 6.2) word = 0
        return true
    }

    /** Between the edge and the end. The clock runs faster than life until the last ten seconds. */
    private fun inside(dt: Double): Double {
        val all0 = whole(1.9999, 0.03) * HOLE; x += dt
        // pushing, whichever way, adds speed through what is now space and takes away from what is now time
        if (held) { pushed += dt; val r0 = where(tau / HOLE, eps); eps = min(eps + dt * 0.16, 0.96); val shorter = whole(r0, eps) * HOLE; if (shorter < tau) tau = shorter }
        val day = 86400.0
        val rate = when { x < 9.5 -> 1.0; tau > 1.2 * day -> (all0 - 1.2 * day) / 27; tau > 10 -> tau / 2.75; else -> 1.0 }
        tau -= dt * min(rate, max((tau - 9.9) / dt, 1.0)); left = max(tau, 0.0)
        if (left < 0.34 && said.add(-5)) events.add(5)
        if (left <= 0.0) { events.add(6); caption = 0; word = 0; held = false; go(Part.END) }
        return where(tau / HOLE, eps)
    }

    /** Outward speed, seen by the ones who fell from far away, of someone falling with energy [e0] at [r]. */
    private fun drop(r: Double, e0: Double): Double {
        val a = sqrt(2 / r); val k = 1 - a * a; val d = sqrt(max(e0 * e0 - 1 + a * a, 0.0))
        for (sg in doubleArrayOf(-1.0, 1.0)) { val q = (e0 * a + sg * d) / (if (kotlin.math.abs(k) < 1e-9) 1e-9 else k); val q0 = e0 + a * q; if (q0 > 0) { val b = q / q0; if (b in -0.99999..0.99999) return b } }
        return 0.0
    }

    // --- home ------------------------------------------------------------------------------------

    private class Note(val at: Double, val age: Double, val id: Int, val whenSent: String)
    private val notes = listOf(
        Note(4.0, -2.56, R.string.deep_h1, "Day 1"), Note(10.5, -1.24, R.string.deep_h2, "Week 3"), Note(17.0, 0.0, R.string.deep_h3, "Year 1"), Note(23.5, 0.61, R.string.deep_h4, "Year 4"),
        Note(30.0, 1.05, R.string.deep_h5, "Year 11"), Note(36.5, 1.42, R.string.deep_h6, "Year 26"), Note(43.0, 1.77, R.string.deep_h7, "Year 58"), Note(49.5, 1.99, R.string.deep_h8, "Year 97"),
    )
    private fun news(dt: Double) {
        // how old home is at each moment of the wait
        val xs = doubleArrayOf(0.0) + notes.map { it.at } + doubleArrayOf(57.0, 64.0, 72.0, EDGE); val ys = doubleArrayOf(-5.0) + notes.map { it.age } + doubleArrayOf(2.45, 3.55, 5.0, 5.75)
        var k = 0; while (k < xs.size - 2 && t > xs[k + 1]) k++
        val was = home; home = max(home, lerp(ys[k], ys[k + 1], ((t - xs[k]) / (xs[k + 1] - xs[k])).coerceIn(0.0, 1.0)))
        val years = (10.0.pow(home) - 10.0.pow(was)) / max(dt, 1e-3)
        flow += dt * 0.20 * min(1.0, years / 4e3); pop += dt * min(1.0, years / 6e4)
        if (told < notes.size && t > notes[told].at) { val n = notes[told++]; word = n.id; sent = n.whenSent; fresh = 0.0; words++; events.add(2) }
    }

    // --- body ------------------------------------------------------------------------------------

    private fun body(dt: Double, f: Double) {
        val bpm = when (part) { Part.FAR -> lerp(58.0, 66.0, t / FAR); Part.DOWN -> lerp(66.0, 84.0, t / DOWN); Part.EDGE -> lerp(80.0, 70.0, t / EDGE); Part.DARK -> if (t > 2) 118.0 else 72.0; Part.INSIDE -> if (left < 12) 128.0 else lerp(108.0, 88.0, min(x / 30, 1.0)); Part.OUT -> lerp(96.0, 62.0, min(t / 12, 1.0)); else -> 0.0 }
        val h = heart; heart += dt * bpm / 60; if (bpm > 0 && heart.toInt() != h.toInt() && !(part == Part.INSIDE && left < 0.4)) { beats++; events.add(1) }
        lung += dt * (if (part == Part.DARK && t > 2) 0.42 else if (part == Part.INSIDE) (if (left < 12) 0.50 else 0.30) else 0.19 + 0.06 * strain)
        breath = sin(lung * 2 * PI); val quiet = part == Part.END || part == Part.AFTER
        breathing = if (quiet || (part == Part.DARK && t in 1.9..4.4)) 0.0 else smooth(1.0, 7.0, all) * (if (part == Part.DARK || part == Part.INSIDE) 1.0 else 0.55)
        fog = if (quiet) 0.0 else breathing * max(0.0, sin(lung * 2 * PI - 0.7)).pow(1.5)
        strain = if (engineWorks()) (smooth(0.0, 1.0, log10(f) / 1.6) + 0.35 * (if (held) 1.0 else 0.0)).coerceAtMost(1.2) else 0.0
        engine = if (part == Part.FAR) smooth(2.0, 9.0, t) * 0.6 else if (part == Part.OUT) 1 - smooth(10.0, 14.0, t) else if (engineWorks()) 0.6 + 0.4 * strain else 0.0
        // share of the sky that is dark, for someone holding still at this distance
        weight = when (part) { Part.INSIDE -> 0.75 * smooth(14.0, 44.0, x) * smooth(0.0, 10.0, left); Part.DARK -> if (t < 2) 1.0 else 0.0; Part.END, Part.AFTER -> 0.0; else -> { val b = 27 * (1 - 2 / radius) / (radius * radius); val c = sqrt(max(1 - b, 0.0)); if (radius > 3) (1 - c) / 2 else (1 + c) / 2 } }
        falling = if (part == Part.INSIDE) 0.6 * smooth(10.0, 26.0, x) * smooth(6.0, 11.0, left) else 0.0
    }
    private fun engineWorks() = part == Part.FAR || part == Part.DOWN || part == Part.EDGE || part == Part.OUT || (part == Part.DARK && (t < 0.35 || t in 0.55..1.15 || t in 1.45..2.0))

    // --- where to look -----------------------------------------------------------------------------

    private fun look(e: Eye, dt: Double, r: Double, f: Double, aspect: Double, tiltX: Double, tiltY: Double) {
        // the film's own idea of where to look: at it, then back at the sky, then at the line the sky becomes
        val d = if (part == Part.EDGE || part == Part.DARK) 1.0 else if (part == Part.DOWN) t / DOWN else 0.0
        val back = PI / 2 * (smooth(0.24, 0.42, d) + smooth(0.53, 0.78, d)) * (1 - smooth(0.25, 0.9, lift)) * (if (part == Part.OUT) 0.0 else 1.0)
        var fw = V3(-cos(back), 0.0, -sin(back)); var up = V3(0.0, -1.0, 0.0)
        var tan = lerp(0.466, 1.0, smooth(12.0, 2.6, r)); var low = 0.13
        if (part == Part.INSIDE || part == Part.END || part == Part.AFTER) {
            val q = PI / 2 * smooth(34.0, 54.0, x); fw = V3(cos(q), sin(q), 0.0); up = V3(sin(q), -cos(q), 0.0); tan = 1.0; low = 0.16 * (1 - smooth(34.0, 54.0, x))
        }
        if (part == Part.EDGE || part == Part.DARK) { tan = lerp(1.0, 0.62, smooth(10.0, EDGE, if (part == Part.DARK) EDGE else t)) }
        fw = (fw - up * (low * tan)).unit(); up = (up - fw * (up dot fw)).unit()
        // the phone is your head: turn it and you look around. The middle follows you, faster while the film itself is turning
        val follow = when (part) { Part.FAR -> 0.04; Part.DOWN -> if (d > 0.22) 0.35 else 0.05; Part.EDGE -> 0.18; else -> 0.12 }
        val ph = phone; var turn = M3.I
        if (ph != null) {
            held0 += dt; val old = ref?.takeIf { held0 > 1.0 } ?: ph;      // the first second only finds out how you hold it
            val m = old.t() * ph
            val c = ((m.a.x + m.b.y + m.c.z - 1) / 2).coerceIn(-1.0, 1.0); val an = kotlin.math.acos(c); val ax = V3(m.b.z - m.c.y, m.c.x - m.a.z, m.a.y - m.b.x)
            ref = if (an > 1e-4 && ax.len > 1e-6) (old * M3.rot(ax, an * ease(follow, dt))).ortho() else old
            turn = m
        } else turn = M3.rot(V3.Y, -tiltX * 0.5) * M3.rot(V3.X, tiltY * 0.5)
        val k = 1 - ease(0.10, dt); yaw *= k; pitch *= k
        val hand = M3.rot(V3.Y, yaw * 2 * tan * aspect) * M3.rot(V3.X, pitch * 2 * tan)
        val b = M3(fw cross up, up, -fw) * hand * turn
        fun out(v: V3) = e.er * v.x + e.eth * v.y + e.eph * v.z
        e.look(out(-b.c), out(b.b), min(tan, 1.35 / max(aspect, 0.8)), aspect)
    }

    // --- words -------------------------------------------------------------------------------------

    private fun say(id: Int, secs: Double) { if (said.add(id)) { caption = id; until = all + secs } }
    private fun speak() {
        when (part) {
            Part.FAR -> when {
                t > 40.0 -> say(R.string.deep_engine, 5.5); t > 34.5 -> say(R.string.deep_voyager, 5.0); t > 28.0 -> say(R.string.deep_scale, 6.0); t > 21.0 -> say(R.string.deep_suns, 6.2)
                t > 14.5 -> say(R.string.deep_dark, 5.8); t > 8.2 -> say(R.string.deep_look, 5.6); t > 3.0 -> say(R.string.deep_there, 4.6)
            }
            Part.DOWN -> when { t > 33.5 -> say(R.string.deep_circle, 8.0); t > 24.5 -> say(R.string.deep_back, 5.0); t > 17.0 -> say(R.string.deep_half, 5.5); t > 4.0 -> say(R.string.deep_leave, 6.5) }
            Part.EDGE -> when { t > 71.5 -> say(R.string.deep_stars, 5.0); t > 57.5 -> say(R.string.deep_everyone, 6.0) }
            Part.DARK -> if (t > BLACK + 0.6) say(R.string.deep_stopped, 4.0)
            Part.INSIDE -> when {
                left < 9.0 -> { if (caption != 0 && left < 4) caption = 0 }
                left < 60.0 -> say(R.string.deep_third, 6.5)
                x > 46.0 -> say(R.string.deep_see, 5.5); x > 34.0 -> say(R.string.deep_later, 8.5)
                pushed > 1.2 -> say(R.string.deep_sooner, 5.5)
                x > 20.0 -> say(R.string.deep_try, 6.5); x > 9.5 -> say(R.string.deep_days, 7.5); x > 2.5 -> say(R.string.deep_crossed, 6.0)
            }
            Part.AFTER -> when { t > 21.5 -> { say(R.string.deep_today, 600.0); if (t > 24) over = true }; t > 11.5 -> say(R.string.deep_forgets, 8.5); t > 0.5 -> say(R.string.deep_watched, 9.5) }
            Part.OUT -> when { t > 8.0 -> say(R.string.deep_out2, 6.0); t > 1.0 -> say(if (home > -0.3) R.string.deep_out_late else R.string.deep_out, 6.0) }
            else -> Unit
        }
    }

    companion object {
        /** Forty billion Suns: this many seconds of light across half its shadowless radius (G M / c^3). */
        const val HOLE = 4.9255e-6 * 4.07e10
        /** Astronomical units to one G M / c^2 of it. */
        const val AU = HOLE / 499.005
        private const val FAR = 46.0; private const val DOWN = 44.0; private const val EDGE = 77.0; private const val BLACK = 2.6; private const val EDGE_F = 34.0
        // the side from which the middle of the Milky Way is behind it
        private const val MU = -0.36; private const val PHI = -0.86
        private fun at(f: Double) = 2 / (1 - 1 / (f * f))
        private fun smoothish(x: Double): Double { val c = x.coerceIn(0.0, 1.0); return c * 0.6 + 0.4 * c * c * (3 - 2 * c) }
        /** "7 days 06:31:08", or tenths of a second at the very end. */
        fun until(s: Double): String {
            if (s < 10) return "%.1f".format(Locale.US, max(s, 0.0))
            val n = s.toLong(); val d = n / 86400; val h = n / 3600 % 24; val m = n / 60 % 60; val q = n % 60
            return (if (d > 0) "$d ${if (d == 1L) "day" else "days"} " else "") + if (n < 3600) "%d:%02d".format(m, q) else "%02d:%02d:%02d".format(h, m, q)
        }
        fun speed(v: Double) = if (v >= 1) "${(v * 100).let { if (it > 9999) "%,d".format(Locale.US, it.toLong()) else it.toLong().toString() }}%" else if (v > 0.995) "%.2f%%".format(Locale.US, min(v * 100, 99.99)) else "${(v * 100).toInt()}%"
    }
}
