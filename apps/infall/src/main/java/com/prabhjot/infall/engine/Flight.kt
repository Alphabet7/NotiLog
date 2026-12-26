package com.prabhjot.infall.engine

import com.prabhjot.infall.R
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The fall, flown by the person. The path is a real one (see [Traveller]); what is staged is how fast the film runs,
 * where the camera looks when nobody is steering, and what the other universes look like.
 *
 * In through the horizon there are two ways on. Push inwards and you go through the ring; let go and the spin throws
 * you back up, through a white hole, into a universe that isn't the one you left. Push hard one way or the other on
 * the way up and it's a different one again.
 */
class Flight {
    enum class Leg { NONE, FALL, INSIDE, RING, THROUGH, OUT, BEYOND }

    @Volatile var leg = Leg.NONE; private set
    val on get() = leg != Leg.NONE
    /** Seconds since the fall began, and in this leg. */
    var elapsed = 0.0; private set
    private var t = 0.0
    val me = Traveller()
    /** How many holes deep. */
    @Volatile var depthCount = 0; private set

    // what the renderer needs
    /** 0 home, 1 the far side, 2 through the ring, 3 the one you're thrown out into. */
    var worlds = Array(4) { Universe.HOME }; private set
    var turns = Array(4) { M3.I }; private set
    /** Which light tracer: true = the one that knows the inside. */
    var inner = false; private set
    var exit = 0; private set
    var pastLight = 1.0; private set
    var objectIn = -1; private set
    var objectAt = V3.ZERO; private set
    var objectFade = 0.0; private set
    var sunDir = V3.X; private set; var objectPole = V3.Z; private set
    /** 0 far outside .. 1 inside: how much the eye has to squint. */
    val soft get() = if (me.r < 0) 1.0 else smooth(7.0, 1.5, me.r)
    /** Light trapped round the ring; from the way out it would only be a haze. */
    val ringGlow get() = if (me.way == 1 || me.r < 0.3) 0.5 else lerp(0.5, 0.12, smooth(0.3, 0.7, me.r))
    /** Could any light from world [i] reach you here? */
    fun canSee(i: Int) = when (i) { 0 -> true; 1 -> inner; 2 -> inner && me.r < 1.0; else -> exit == 3 }
    /** Turn of the local axes in the last step, for the renderer's memory of the last frame. */
    var turned: M3? = null; private set

    // what the interface and the senses need
    @Volatile var radius = 46.0; private set
    @Volatile var depth = 0.0; private set           // 0..1 towards the horizon
    @Volatile var caption = 0
    @Volatile var arrived = false; private set
    @Volatile var heat = 0.0; private set            // how hard it is being pushed, eased
    /** Where you are on the route, for the little map: leg plus how far through it. */
    @Volatile var along = 0.0; private set
    @Volatile var flash = floatArrayOf(0f, 0f, 0f, 0f); private set
    val events = java.util.concurrent.ConcurrentLinkedQueue<Int>()     // 1 horizon, 2 inner horizon, 3 thrown back, 4 ring, 5 out, 6 arrived
    @Volatile var burning = false
    /** Things tried, so the hints stop repeating. */
    private var burnt = 0.0

    // looking: view and up directions along the local (r, theta, phi) axes, as seen by you
    private var f = V3(-1.0, 0.0, 0.0); private var u = V3(0.0, -1.0, 0.0)
    private var idle = 9.0; private var spinYaw = 0.0; private var swing = 0.0
    private var tan = 0.466; private var speed = 0.0
    private var glow = 9.0; private var fadeIn = 0.0; private var planned = false; private var muGoal = 0.5; private var mu0 = 0.0; private var r0 = 46.0
    private var said = HashSet<Int>(); private var sayUntil = 0.0; private var turnBack = 0.0
    /** Room: turns the phone's directions into local ones. */
    private var hold: M3? = null

    fun begin(e: Eye, tanHalf: Double, a: Double) {
        worlds = arrayOf(Universe.HOME, Universe.far(0), Universe.ring(0), Universe.out(0, false)); depthCount = 0
        start(e.r, e.mu, e.phi, V3(e.fwd dot e.er, e.fwd dot e.eth, e.fwd dot e.eph), V3(e.up dot e.er, e.up dot e.eth, e.up dot e.eph), tanHalf, a)
        elapsed = 0.0; said.clear(); burnt = 0.0; fromHere = true; other = false
    }

    private fun start(r: Double, mu: Double, phi: Double, look: V3, up: V3, tanHalf: Double, a: Double) {
        turns = Array(4) { M3.I }
        me.way = 1; me.a = a
        val fall = sqrt(2 * r / (r * r + a * a * mu * mu))                 // at rest among the stars = holding still in the rain
        me.place(r, mu.coerceIn(-0.93, 0.93).let { if (abs(it) < 0.05) 0.05 else it }, phi + 0.0, V3(fall / sqrt(max(1 - fall * fall, 0.05)), 0.0, 0.0))
        r0 = r; mu0 = me.mu; muGoal = if (mu0 >= 0) 0.52 else -0.52
        f = look.unit(); u = (up - f * (up dot f)).unit(); tan = tanHalf; hold = null
        idle = 9.0; swing = 0.0; speed = 0.0; glow = 9.0; planned = false; objectIn = -1; objectFade = 0.0; pastLight = 1.0; exit = 0; inner = false
        arrived = false; sided = false; steered = false; burning = false; heat = 0.0; flash = floatArrayOf(0f, 0f, 0f, 0f); caption = 0; sayUntil = 0.0; turnBack = 0.0; idleAim = V3(-1.0, 0.0, 0.0)
        go(Leg.FALL)
    }
    /** The universe you're in becomes home; its hole leads on to new ones. */
    fun again(a: Double) {
        val here = when (leg) { Leg.THROUGH -> worlds[2]; Leg.BEYOND, Leg.OUT -> worlds[3]; else -> worlds[0] }
        if (here !== worlds[0]) { depthCount++; val n = depthCount; worlds = arrayOf(here, fresh(Universe.far(n), here), fresh(Universe.ring(n), here), fresh(Universe.out(n, false), here)) }
        other = false; burnt = 0.0; fromHere = false
        start(30.0, 0.30, 0.4, V3(-1.0, 0.0, 0.05), V3(0.0, -1.0, 0.0), 0.52, a)
    }
    private fun fresh(x: Universe, notLike: Universe) = if (x.sky != notLike.sky) x else Universe(x.name, (x.sky + 1) % 5, x.seed + 1, x.temp, x.world)

    fun stop() { leg = Leg.NONE; caption = 0; depth = 0.0; burning = false; heat = 0.0; flash = floatArrayOf(0f, 0f, 0f, 0f); events.clear(); arrived = false; turned = null }

    private fun go(l: Leg) { leg = l; t = 0.0 }

    fun drag(dx: Double, dy: Double) {
        val s = u; val side = (f cross s).unit()
        val m = M3.rot(s, dx * tan * 2.0) * M3.rot(side, dy * tan * 2.2)
        f = (m * f).unit(); u = (m * u).let { (it - f * (it dot f)).unit() }; hold = hold?.let { (m * it).ortho() }
        idle = 0.0; swing = 0.0
    }
    /** Points the view sideways, towards the other way out (test runs only). */
    fun aimAcross() { f = V3(-1.0, 0.0, 0.05).unit(); u = (V3(0.0, -1.0, 0.0)).let { (it - f * (it dot f)).unit() }; idle = 0.0 }
    fun turnRound() { swing = Math.PI; idle = -5.0 }
    fun zoom(k: Double) { zoomTo = (zoomTo * k).coerceIn(0.7, 2.6) }
    private var zoomTo = 1.0; private var zoom = 1.0

    // ---------------------------------------------------------------------------------------------

    /** Moves everything on by [dt] seconds and points [e]. [head]: the phone's axes in the room, if it steers the view. */
    fun step(e: Eye, dt: Double, a: Double, aspect: Double, head: M3?, base: M3, minTan: Double, tiltX: Double, tiltY: Double) {
        t += dt; elapsed += dt; idle += dt; turned = null
        me.respin(a)
        heat += ((if (burning) 1.0 else 0.0) - heat) * ease(if (burning) 6.0 else 3.5, dt)
        if (burning) { idle = min(idle, 0.0); burnt += dt }
        if (head != null && hold == null) hold = if (fromHere) axesOf(e).t() * base else startHold(head)
        val nose = if (head != null) hold!! * -head.c else f
        val rp = me.outerR; val rm = me.innerR

        // --- push
        // once you have changed sides inside the white hole you are on your way out, and nothing you do in there can stop it
        if (heat > 0.01 && !(sided && leg == Leg.OUT)) { val q = me.p.len; me.push(nose, dt * heat * (if (leg == Leg.OUT && nose.x < -0.2) 1.7 else if (me.r in 0.0..rp) 0.42 else 0.60) / (1 + (if ((me.p dot nose) > 0) q * q * 0.35 else 0.0))) }
        else if ((leg == Leg.BEYOND || leg == Leg.THROUGH) && arrived) { val sp = me.p.len; if (sp > 0.18) me.brake(1 - ease(0.8, dt) * (1 - 0.18 / sp)) }
        // let go outside and you simply fall again
        if (leg == Leg.FALL && burnt > 0.0 && heat < 0.05) me.brake(1 - ease(0.45, dt))
        // let go on the way out and the stream of space carries you clear of the hole
        if (leg == Leg.BEYOND) { if (burning) steered = true; if (!steered && !arrived) me.brake(1 - ease(1.5, dt)) }
        if (leg == Leg.OUT && sided) me.brake(1 - ease(1.5, dt))
        if (leg == Leg.FALL && me.r > 70 && me.w > 0) me.push(V3(-1.0, 0.0, 0.0), dt * 0.8)
        guard()

        // --- fall
        val before = me.r
        val v = pace(); val natural = naturalSpeed(); val now = abs(me.w) / me.sig
        me.fall(dt * v / sqrt(max(now, 0.2 * natural) * natural) * smooth(0.0, 2.5, t + (if (leg == Leg.FALL) 0.15 else 9.0)))
        // while nobody steers, the pilot trims the approach so you come in above the glowing gas
        if (leg == Leg.FALL && burnt < 0.3) trim(lerp(mu0, muGoal, smooth(0.0, 1.0, kotlin.math.ln(r0 / me.r) / kotlin.math.ln(r0 / 3.0))))
        if (abs(me.r) < 0.14 && abs(me.mu) < 0.16) trim(if (me.mu >= 0) 0.16 else -0.16)      // never into the ring itself

        // --- which part of the map
        if (me.way == 1 && me.w > 0 && me.r < rp) { chart(-1, false); events.add(3) }
        if (me.way == 1 && me.r > rm && me.r < rp - 0.15 && me.bigP(rm) < -0.02) chart(1, true)
        if (me.way == -1 && me.r > rm + 0.12 && me.r < rp && me.bigP(rp) < -0.02) { chart(-1, true); sided = true }
        when (leg) {
            Leg.FALL -> if (me.r < rp) { go(Leg.INSIDE); inner = true; events.add(1) }
            Leg.INSIDE -> if (me.r < rm) { go(Leg.RING); events.add(2); glow = 0.0 }
            Leg.RING -> if (me.r < 0) { go(Leg.THROUGH); events.add(4); settleObject(2) } else if (me.r > rm) { go(Leg.OUT); events.add(2); glow = 0.0; objectIn = -1 }
            Leg.THROUGH -> if (me.r > 0) { go(Leg.RING); objectIn = -1; arrived = false; events.add(4) }
            Leg.OUT -> if (me.r > rp) { go(Leg.BEYOND); steered = false; exit = 3; events.add(5); settleObject(3) }
            Leg.BEYOND -> {
                // falling back into the hole you came out of: the way back has closed, it leads somewhere new
                if (me.w < 0 && me.r < 9) pastLight = max(0.0, pastLight - dt / 1.2)
                if (pastLight <= 0.0 && me.w < 0 && me.r < 7) adopt()
            }
            else -> Unit
        }
        if (before > 0 && leg == Leg.THROUGH && t < dt * 1.5) Unit
        radius = me.r
        depth = when (leg) { Leg.FALL -> clamp01(kotlin.math.ln(r0 / me.r) / kotlin.math.ln(r0 / rp)); else -> 1.0 }
        along = progress(rp, rm)
        glow += dt
        if (objectIn >= 0) { objectFade = min(1.0, objectFade + dt / 2.5); val d = (objectAt - here()).len; if (!arrived && leg != Leg.FALL && d < worlds[objectIn].size * 3.5) { arrived = true; events.add(6) }; keepOff() }

        // --- where the eye is
        placeEye(e)
        e.frame = me.frame; e.beta = me.beta
        val wide = tanFor(); tan += (wide - tan) * ease(0.9, dt); zoom += (zoomTo - zoom) * ease(6.0, dt)
        val tx = min(max(tan / zoom, minTan), 1.45 / max(aspect, 0.6))
        fun out(v: V3) = e.er * v.x + e.eth * v.y + e.eph * v.z
        if (head != null) {
            // The hole's own directions stay put in the room: down the hole is where the hole was when you let go.
            swinging(dt)?.let { hold = (it * hold!!).ortho() }
            val h = hold!!
            e.look(out(h * -head.c), out(h * head.b), tx, aspect)
            f = h * -head.c; u = h * head.b
        } else {
            direct(dt)
            val side = (f cross u).unit()
            val m = M3.rot(u, -tiltX * 0.24) * M3.rot(side, tiltY * 0.20)
            e.look(out(m * f), out(m * u), tx, aspect)
        }
        // light from everywhere at once, for a moment, at the inner horizon
        flash = floatArrayOf(6.4f, 6.9f, 8.0f, (smooth(0.0, 0.14, glow) * (1 - smooth(0.16, 1.0, glow)) * 0.94).toFloat())
        speak()
    }

    private fun guard() {
        // Never let a push turn time round outside, or leave the charts between the horizons.
        val rp = me.outerR; val rm = me.innerR
        if (me.r > rp && me.way == 1 && me.bigP(rp) < 0.05) me.brake(0.97)
        if (me.p.len > 40) me.brake(40 / me.p.len)
        if (me.r in rm..rp && abs(me.r - rm) < 0.12 && me.way == 1 && me.bigP(rm) < 0.03) me.push(V3(-1.0, 0.0, 0.0), 0.05)
        if (me.r in rm..rp && abs(me.r - rp) < 0.15 && me.way == -1 && me.bigP(rp) < 0.03) me.push(V3(1.0, 0.0, 0.0), 0.05)
    }

    private fun trim(mu: Double) { val d = mu - me.mu; if (abs(d) > 1e-6) me.place(me.r, mu, me.phi, me.p) }

    private fun chart(way: Int, flip: Boolean) {
        val m = me.rechart(way, flip)
        f = (m * f).unit(); u = (m * u).let { (it - f * (it dot f)).unit() }; idleAim = m * idleAim; hold = hold?.let { (m * it).ortho() }
        turned = turned?.let { m * it } ?: m
        if (flip) {
            val mirror = M3(V3.X, V3(0.0, -1.0, 0.0), V3.Z)
            val w = worlds; val q = turns; val n = depthCount
            val exitWorld = if (way == -1) { other = !other; fresh(Universe.out(n, other), worlds[0]) } else w[3]
            worlds = arrayOf(w[1], w[0], w[2], exitWorld); turns = arrayOf(q[1] * mirror, q[0] * mirror, q[2], M3.I)
        }
    }
    private var sided = false; private var steered = false
    private var other = false; private var nearest = 99.0

    /** In a new universe and heading back down its hole: it is simply home now. */
    private fun adopt() {
        depthCount++; val n = depthCount; val here = worlds[3]
        worlds = arrayOf(here, fresh(Universe.far(n), here), fresh(Universe.ring(n), here), fresh(Universe.out(n, false), here)); other = false
        sided = false; steered = false
        turns = Array(4) { M3.I }; exit = 0; pastLight = 1.0; objectIn = 0; planned = false; arrived = false; inner = false; burnt = 9.0
        if (me.way == -1) chart(1, false)
        r0 = 30.0; go(Leg.FALL)
    }

    /** Coordinates as if space were flat: right far from the hole, where the worlds are. */
    fun here() = flat(me)
    private fun flat(q: Traveller): V3 { val s = sqrt(1 - q.mu * q.mu); val ra = sqrt(q.r * q.r + q.a * q.a); return V3(ra * s * kotlin.math.cos(q.phi), ra * s * kotlin.math.sin(q.phi), q.r * q.mu) }

    /** Hangs this universe's world beside the path you're on, so there is something worth arriving for. */
    private fun settleObject(slot: Int) {
        val u0 = worlds[slot]; val q = me.copy(); if (slot == 3) q.brake(0.0); val goal = 27.0; var i = 0
        if (q.r > 0 && q.w < 0) q.w = -q.w
        while (abs(q.r) < goal && i++ < 4000 && !(abs(q.r) > 6 && q.w * q.r < 0)) q.fall(0.02 + abs(q.r) * 0.03)
        val at = flat(q); val q0 = q.copy(); q0.fall(0.5); val dir = (flat(q0) - at).let { if (it.len < 1e-6) at.unit() else it.unit() }
        val side = (dir cross V3.Z).unit(); val upw = side cross dir
        val off = (side * 0.80 + upw * -0.34).unit()
        objectAt = at + dir * (u0.size * 0.4) + off * (u0.size * 2.35)
        val toMe = (at - objectAt).unit()
        // lit from the side, so you come in over the night and see the day break round its edge
        sunDir = (dir * 0.80 + toMe * 0.22 + upw * 0.36 - side * 0.10).unit()
        objectPole = (upw * 0.88 + side * 0.36 - dir * 0.30).unit()
        objectIn = slot; objectFade = 0.0; arrived = false; nearest = 99.0
    }
    private fun keepOff() {
        val c = objectAt; val d = here() - c; val lim = worlds[objectIn].size * 1.22
        if (d.len < lim) { val n = d.unit(); val pr = me.p; val e = Eye(); placeAxes(e); val v = e.er * pr.x + e.eth * pr.y + e.eph * pr.z; val inw = v dot n; if (inw < 0) { val nv = v - n * (inw * 1.02); me.push(V3(nv dot e.er, nv dot e.eth, nv dot e.eph) - pr, 0.5) } }
    }

    // --- how fast the film runs ------------------------------------------------------------------

    /** Wanted change of radius per second. */
    private fun pace(): Double {
        val r = me.r; val rp = me.outerR; val rm = me.innerR
        val v = when (leg) {
            Leg.FALL -> (r - 0.90) * 0.34
            Leg.INSIDE -> { val x = (r - rm) / (rp - rm); lerp(0.040, 0.055, smooth(0.0, 0.5, x)) + 0.09 * smooth(0.75, 1.0, x) * (1 - smooth(0.0, 1.2, t)) }
            Leg.RING -> if (me.way == 1) 0.052 else 0.085
            Leg.THROUGH -> (abs(r) + 0.30) * 0.36
            Leg.OUT -> 0.125
            Leg.BEYOND -> max((r - 0.90) * 0.33, 0.14)
            else -> 0.0
        }
        if (objectIn < 0 || (leg != Leg.THROUGH && leg != Leg.BEYOND)) return v
        val d = (objectAt - here()).len / worlds[objectIn].size
        val leaving = arrived && d > nearest + 0.15; nearest = min(nearest, d)
        return min(v, if (leaving) 0.28 else max(0.0, d - 1.4) * worlds[objectIn].size * 0.12 + 0.10)
    }
    /** The usual speed of someone falling freely from far away, per unit of their own time. */
    private fun naturalSpeed(): Double { val r = abs(me.r); return max(sqrt(2 * r * (r * r + me.a * me.a)) / me.sig, if (me.r < 0) 0.45 else 0.34) }

    // --- where to look ---------------------------------------------------------------------------

    private var idleAim = V3(-1.0, 0.0, 0.0)

    /** Centre of the round window (exact) through which a universe is seen from inside. [sign] +1 home, -1 the far side. */
    private fun window(sign: Double): V3 {
        val s = sqrt(1 - me.mu * me.mu); val al = me.way * sqrt(2 * max(me.r, 0.0) / me.sig); val ra = me.r * me.r + me.a * me.a; val big = me.outerR * me.outerR + me.a * me.a
        return V3(sign * al * (big - me.a * me.a * s * s), 0.0, sign * me.a * s * sqrt(ra)).unit()
    }
    /** What direction [n] of a local observer looks like to you. */
    private fun seen(n: V3) = Traveller.boost(n, me.beta * -1.0).second.unit()
    private fun toObject(): V3 { val e = Eye(); placeAxes(e); val d = (objectAt - here()).unit(); val n = V3(d dot e.er, d dot e.eth, d dot e.eph)
        // space itself streams past here, and that shifts where things appear
        val flow = if (me.r > 0) sqrt(2 * me.r / me.sig).coerceAtMost(0.95) * -me.way else 0.0
        return seen(Traveller.boost(n, V3(-flow, 0.0, 0.0)).second.unit()) }

    private fun target(): V3 {
        val r = me.r; val ringward = V3(-1.0, 0.0, -0.22)
        return when (leg) {
            Leg.FALL -> if (objectIn >= 0) seen(V3(-1.0, 0.0, 0.0)) else seen(V3(-1.0, 0.0, 0.0))
            Leg.INSIDE -> if (r > me.outerR - 0.13) seen(window(1.0)) else seen(window(-1.0))
            Leg.RING -> if (me.way == 1) { val k = smooth(0.42, 0.20, r); seen((window(-1.0) * (1 - k) + ringward.unit() * k).unit()) } else if (r < 0.26) seen(ringward.unit()) else seen(window(-1.0))
            Leg.THROUGH -> if (r > -0.9) seen(V3(-1.0, 0.0, 0.0)) else if (r > -4.5) seen(V3(1.0, 0.0, 0.0)) else toObject()
            Leg.OUT -> if (r < me.innerR + 0.62 * (me.outerR - me.innerR)) seen(window(-1.0)) else seen(V3(1.0, 0.0, 0.12).unit())
            Leg.BEYOND -> if (r < 5.5) seen(V3(1.0, 0.0, 0.05).unit()) else if (r < 13 && !arrived) seen(V3(-1.0, 0.0, 0.0)) else toObject()
            else -> V3(-1.0, 0.0, 0.0)
        }
    }
    /** One step of turning right round, or null. */
    private fun swinging(dt: Double): M3? {
        if (swing <= 0) return null
        val w = min(swing, dt * (1.2 + 3.4 * minOf(swing, Math.PI - swing + 0.15).coerceAtMost(1.0))); swing -= w; if (swing < 1e-3) swing = 0.0
        return M3.rot(u, w)
    }
    private fun direct(dt: Double) {
        swinging(dt)?.let { f = (it * f).unit() }
        if (idle < 3.0) return
        val want = target(); idleAim = (idleAim + (want - idleAim) * ease(3.0, dt)).unit()
        val ang = acos((f dot idleAim).coerceIn(-1.0, 1.0)); if (ang < 1e-4) { roll(dt); return }
        val step = min(ang, dt * min(1.0 * ang + 0.02, 0.85) * smooth(3.0, 4.6, idle))
        val ax = (f cross idleAim).let { if (it.len < 1e-3) u else it.unit() }
        val m = M3.rot(ax, step); f = (m * f).unit(); u = (m * u).let { (it - f * (it dot f)).unit() }
        roll(dt)
    }
    private fun roll(dt: Double) {
        val top = V3(0.0, if (me.mu >= 0 || leg != Leg.FALL) -1.0 else -1.0, 0.0); val w = top - f * (top dot f); if (w.len < 0.15) return
        val s = (u cross w.unit()) dot f; val c = u dot w.unit(); val a = atan2(s, c)
        u = (M3.rot(f, a * ease(0.35, dt)) * u).let { (it - f * (it dot f)).unit() }
    }
    private fun tanFor() = when (leg) {
        Leg.FALL -> lerp(0.50, 0.98, smooth(12.0, 2.0, me.r))
        Leg.INSIDE -> 1.16
        Leg.RING -> 1.22
        Leg.THROUGH -> lerp(1.12, 0.62, smooth(1.0, 9.0, -me.r))
        Leg.OUT -> 1.16
        Leg.BEYOND -> lerp(1.10, 0.62, smooth(3.0, 14.0, me.r))
        else -> 0.5
    }

    // --- the room --------------------------------------------------------------------------------

    private var fromHere = true
    private fun axesOf(e: Eye) = M3(e.er, e.eth, e.eph)
    /** The hole's axes as they lie in the room now: its directions stay put around you while you fall. */
    fun roomAxes(e: Eye) = axesOf(e) * (hold ?: M3.I)
    /** Falling again: down is whichever way the phone faces. */
    private fun startHold(head: M3): M3 {
        val d = (-head.c).unit(); val up0 = (head.b - d * (head.b dot d)).unit(); val s = d cross up0
        val room = M3(d, up0, s); val loc = M3(V3(-1.0, 0.0, 0.0), V3(0.0, -1.0, 0.0), V3(-1.0, 0.0, 0.0) cross V3(0.0, -1.0, 0.0))
        return loc * room.t()
    }

    // --- placing the eye -------------------------------------------------------------------------

    private fun placeAxes(e: Eye) = set(e, me.r, me.mu, me.phi, me.a)
    private fun placeEye(e: Eye) { set(e, me.r, me.mu, if (inner) me.phi else me.phi + doran(me.r, me.a), me.a) }

    // --- words -----------------------------------------------------------------------------------

    private fun say(id: Int, secs: Double) { if (said.add(id)) { caption = id; sayUntil = elapsed + secs } }
    private fun speak() {
        if (caption != 0 && elapsed > sayUntil) caption = 0
        if (caption != 0 && elapsed < sayUntil - 1.0 && sayUntil - elapsed > 0) { if (leg != Leg.RING || said.contains(R.string.fly_choice)) return }
        when (leg) {
            Leg.FALL -> if (depthCount == 0) { if (t > 0.6) say(R.string.fly_start, 6.0); if (me.r < 6.0) say(R.string.fly_disc, 4.0) }
            Leg.INSIDE -> { say(if (hold != null) R.string.fly_horizon_room else R.string.fly_horizon, 5.0); if (me.r < 1.20) say(R.string.fly_eye, 7.0) }
            Leg.RING -> { if (me.way == 1) say(R.string.fly_choice, 9.0) else say(R.string.fly_thrown, 5.0) }
            Leg.THROUGH -> { say(R.string.fly_ring, 6.0); if (me.r < -5) say(R.string.fly_beyond, 7.0) }
            Leg.OUT -> say(R.string.fly_white, 7.0)
            Leg.BEYOND -> { if (me.r > 2.6) say(if (hold != null) R.string.fly_out_room else R.string.fly_out, 6.0); if (arrived) say(R.string.fly_arrived, 8.0) }
            else -> Unit
        }
    }

    private fun progress(rp: Double, rm: Double): Double = when (leg) {
        Leg.FALL -> depth
        Leg.INSIDE -> 1 + clamp01((rp - me.r) / (rp - rm))
        Leg.RING -> if (me.way == 1) 2 + 0.5 * clamp01(1 - me.r / rm) else 2.5 + 0.5 * clamp01(me.r / rm)
        Leg.OUT -> 3 + clamp01((me.r - rm) / (rp - rm))
        Leg.BEYOND -> 4 + 0.999 * clamp01(kotlin.math.ln(me.r / rp) / kotlin.math.ln(27 / rp))
        Leg.THROUGH -> 5 + clamp01(kotlin.math.ln(1 - me.r) / kotlin.math.ln(28.0))
        else -> 0.0
    }

    companion object {
        fun set(e: Eye, r: Double, mu: Double, phi: Double, a: Double) {
            val s = sqrt(1 - mu * mu); val ra = sqrt(r * r + a * a); val cp = kotlin.math.cos(phi); val sp = kotlin.math.sin(phi)
            e.r = r; e.mu = mu; e.phi = phi; e.sheet = if (r < 0) -1 else 1
            e.pos = V3(ra * s * cp, ra * s * sp, r * mu)
            e.er = V3(r / ra * s * cp, r / ra * s * sp, mu).unit(); e.eth = V3(ra * mu * cp, ra * mu * sp, -r * s).unit(); e.eph = V3(-sp, cp, 0.0)
        }
        /** Longitude in the falling frame's coordinates minus the ingoing ones, outside the hole. */
        fun doran(r: Double, a: Double): Double {
            var sum = 0.0; val n = 48                        // substitute r' = r / x
            for (i in 0 until n) { val x = (i + 0.5) / n; val q = r / x; val d = q * q - 2 * q + a * a; val b = sqrt(2 * q / (q * q + a * a)); val g = if (abs(d) < 1e-6) 0.0 else a * (1 - b) / d; sum += g * r / (x * x) / n }
            return sum
        }
    }
}
