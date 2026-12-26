package com.prabhjot.infall.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A traveller on the complete Kerr solution: in through the horizon, on through the inner one, past the ring or
 * back out into another universe. The path is the exact free fall for whatever speed you have; pushing changes the speed.
 *
 * [way] +1 uses coordinates that are smooth falling in, -1 the ones that are smooth being thrown out.
 * Velocities are measured by local observers: the "rain" falling with (or thrown out against) you, or, beyond the ring, ones at rest.
 * Radii are in units of the hole's mass; the path parameter is Mino time.
 */
class Traveller {
    var a = 0.92
    var r = 46.0; var way = 1
    var n = V3.X; private var m = V3.ZERO; private var psi = 0.0
    var w = 0.0                                  // dr / d(Mino time)
    var en = 1.0; var l = 0.0; var k = 0.0       // energy, angular momentum, Carter's constant
    var pt = 0.0                                 // polar momentum
    /** Momentum per mass in the local frame, along (r, theta, phi). */
    var p = V3.ZERO

    val mu get() = n.z.coerceIn(-0.99999, 0.99999)
    val phi get() = atan2(n.y, n.x) + psi
    val sig get() = r * r + a * a * mu * mu
    val outerR get() = Kerr.horizon(a)
    val innerR get() = Kerr.inner(a)
    /** 0 = rain frame, 2 = at rest beyond the ring: what the light tracer calls them. */
    val frame get() = if (r < 0) 2 else 0
    val beta: V3 get() = p / sqrt(1 + (p dot p))
    fun bigP(at: Double) = en * (at * at + a * a) - a * l
    fun copy() = Traveller().also { it.a = a; it.r = r; it.way = way; it.n = n; it.m = m; it.psi = psi; it.w = w; it.en = en; it.l = l; it.k = k; it.pt = pt; it.p = p }

    fun place(r: Double, mu: Double, phi: Double, p: V3) {
        this.r = r; val s = sqrt(1 - mu * mu); n = V3(s * cos(phi), s * sin(phi), mu); psi = 0.0; this.p = p; fromLocal()
    }

    /** Constants of motion of something with local momentum ([q0], [q]) here. */
    private class Consts(val e: Double, val l: Double, val pt: Double, val w: Double)
    private fun consts(q0: Double, q: V3): Consts {
        val s = sqrt(1 - mu * mu); val ra = r * r + a * a; val sr = sqrt(ra); val ss = sqrt(sig)
        if (r < 0) {
            val f = sqrt(1 - 2 * r / sig); val d = ra - 2 * r
            return Consts(f * q0, sqrt(d) * s * q.z / f - 2 * a * r * s * s * q0 / (sig * f), ss * q.y, sqrt(d) * ss * q.x)
        }
        val b = way * sqrt(2 * r); val al = b / ss
        return Consts(q0 - al * q.x, s * (sr * q.z - al * a * s * q.x), ss * q.y, sr * ss * q.x - b * (sr * q0 - a * s * q.z))
    }
    /** The way back: local momentum from the constants. [m2] = 1 for a traveller, 0 for light. */
    private fun local(c: Consts, m2: Double): V3 {
        val s = sqrt(1 - mu * mu); val ra = r * r + a * a; val sr = sqrt(ra); val ss = sqrt(sig); val d = ra - 2 * r
        if (r < 0) {
            val f = sqrt(1 - 2 * r / sig)
            return V3(c.w / (sqrt(d) * ss), c.pt / ss, (c.l + 2 * a * r * s * s * c.e / (sig * f * f)) * f / (sqrt(d) * s))
        }
        val b = way * sqrt(2 * r); val al = b / ss; val big = c.e * ra - a * c.l
        val x = if (c.w * way * big < 0) { val q = a * c.e * s - c.l / s; (big * big - (c.pt * c.pt + q * q + m2 * sig) * ra) / (ss * (c.w * sr - b * big)) }
        else (c.w * sr + b * big) / (ss * d)
        return V3(x, c.pt / ss, (c.l / s + al * a * s * x) / sr)
    }
    private fun fromLocal() {
        val c = consts(sqrt(1 + (p dot p)), p); val s = sqrt(1 - mu * mu)
        en = c.e; l = c.l; pt = c.pt; w = c.w
        val q = a * en * s - l / s; k = pt * pt + q * q + a * a * mu * mu
        angles()
    }
    private fun angles() {
        val z = mu; val s = sqrt(1 - z * z); val cp = n.x / s; val sp = n.y / s
        m = V3(z * cp, z * sp, -s) * pt + V3(-sp, cp, 0.0) * (l / s)
    }
    /** After the spin was changed under way. */
    fun respin(na: Double) { if (abs(na - a) > 1e-9) { a = na; fromLocal() } }

    // --- free fall -------------------------------------------------------------------------------

    private fun rAcc(r: Double): Double { val d = r * r - 2 * r + a * a; return 2 * en * r * bigP(r) - (r - 1) * (k + r * r) - d * r }
    private fun nAcc(n: V3): V3 {
        val c = a * a * (en * en - 1); val big = k + 2 * a * l * en - a * a * en * en
        return V3(0.0, 0.0, c * n.z) - n * (big + 2 * c * n.z * n.z)
    }
    private fun drag(r: Double, w: Double): Double {
        val big = bigP(r); val q = big - way * w; val d = r * r - 2 * r + a * a
        val g = if (big * way * w <= 0 && abs(q) > 1e-9) (k + r * r) / q else (big + way * w) / (if (abs(d) < 1e-9) 1e-9 else d)
        return -a * (en - g)
    }
    /** Follows the free fall for [dt] of the traveller's own time. */
    fun fall(dt: Double) {
        val total = dt / maxOf(sig, 1e-3)
        val rate = 4 + sqrt(abs(k)) + abs(en) * (abs(r) + 1) + abs(w) / (abs(r) + 0.3)
        val steps = (abs(total) * rate / 0.05).toInt().coerceIn(1, 400); val h = total / steps
        repeat(steps) {
            val hh = 0.5 * h; val h8 = 0.125 * h * h
            val a1 = rAcc(r); val f1 = nAcc(n)
            val rm = r + hh * w + h8 * a1; val nm = n + m * hh + f1 * h8
            val a2 = rAcc(rm); val f2 = nAcc(nm)
            val re = r + h * w + 0.5 * h * h * a2; val ne = n + m * h + f2 * (0.5 * h * h)
            val a3 = rAcc(re); val f3 = nAcc(ne)
            val k1 = drag(r, w); val k2 = drag(rm, w + hh * a1)
            r += h * w + h * h / 6 * (a1 + 2 * a2); w += h / 6 * (a1 + 4 * a2 + a3)
            n = n + m * h + (f1 + f2 * 2.0) * (h * h / 6); m = m + (f1 + f2 * 4.0 + f3) * (h / 6)
            psi += h / 6 * (k1 + 4 * k2 + drag(r, w))
        }
        n = n.unit()
        val s = sqrt(1 - mu * mu); pt = (m.x * n.x + m.y * n.y) / s * mu - m.z * s
        if (r in -1e-6..1e-6) r = if (w < 0) -1e-6 else 1e-6
        settle()
    }
    /** Puts the speed back on the exact curve for this energy, so small errors never build up. */
    private fun settle() {
        val big = bigP(r); val d = r * r - 2 * r + a * a; val s = sqrt(1 - mu * mu)
        val q = a * en * s - l / s; val th = k - q * q - a * a * mu * mu
        pt = if (th > 0) (if (pt < 0) -1 else 1) * sqrt(th) else 0.0
        val rr = big * big - d * (k + r * r)
        if (rr > 1e-7) w = (if (w < 0) -1 else 1) * sqrt(rr)
        p = local(Consts(en, l, pt, w), 1.0)
    }

    /** A push along [f] (camera axes = local r, theta, phi of someone moving with you), adding [dv] of rapidity. */
    fun push(f: V3, dv: Double) {
        val p0 = sqrt(1 + (p dot p)); val pf = p dot f
        p = p + (f + p * (pf / (1 + p0))) * dv
        fromLocal(); settle()
    }
    /** Gentle braking relative to the local observers. */
    fun brake(k: Double) { p = p * k; fromLocal(); settle() }

    // --- changing charts -------------------------------------------------------------------------

    /** Ingoing minus outgoing longitude. */
    fun twist(r: Double): Double { val q = sqrt(1 - a * a); return a / q * ln(abs(r - 1 - q) / abs(r - 1 + q)) }

    /**
     * Describes the same moment in the other coordinates: [newWay], and with [flip] as seen by someone from the universe
     * on the other side. Nothing moves; returns the turn that keeps every view direction pointing at the same light.
     */
    fun rechart(newWay: Int, flip: Boolean): M3 {
        val sg = if (flip) -1.0 else 1.0
        val b0 = beta; val old = listOf(V3.X, V3.Y, V3.Z).map { d -> val (q0, q) = boost(d, b0 * -1.0); consts(q0, q) }
        var f = phi; val z = mu; val f0 = twist(r)
        if (newWay != way) f -= way * f0
        val me = Consts(en * sg, l * sg, pt, w)
        if (flip) f = -f + newWay * f0
        way = newWay
        p = local(me, 1.0)
        val s = sqrt(1 - z * z); n = V3(s * cos(f), s * sin(f), z); psi = 0.0; en = me.e; l = me.l
        angles()
        val b1 = beta
        val now = old.map { c -> val q = local(Consts(c.e * sg, c.l * sg, c.pt, c.w), 0.0); boost(q.unit(), b1).second.unit() }
        return M3(now[0], now[1], now[2]).ortho()
    }

    companion object {
        /** Light with direction [d] and unit frequency, seen by someone moving at [b]: its frequency and momentum. */
        fun boost(d: V3, b: V3): Pair<Double, V3> {
            val b2 = b dot b; if (b2 < 1e-14) return 1.0 to d
            val g = 1 / sqrt(1 - b2); val bd = b dot d
            return g * (1 - bd) to d + b * ((g - 1) * bd / b2 - g)
        }
    }
}
