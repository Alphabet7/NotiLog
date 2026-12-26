package com.prabhjot.infall.engine

import com.prabhjot.infall.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atanh
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * The fall: through the horizon, through the inner horizon, through the ring, out into the second universe.
 * Position, speed, aberration and light come from the Kerr solution; only the pace and the steering are staged.
 */
class Ride {
    enum class Leg { NONE, FALL, INSIDE, RING, BEYOND, FLOAT }

    var leg = Leg.NONE; private set
    val on get() = leg != Leg.NONE
    val beyond get() = leg == Leg.FLOAT
    private var t = 0.0
    /** Seconds since the fall began. */
    var elapsed = 0.0; private set
    private var r0 = 46.0; private var mu0 = 0.2; private var phi0 = 0.0
    private var muEnd = 0.8
    private var fwd = V3.X; private var up = V3.Z
    private var fwd0 = V3.X; private var tan0 = 0.466
    private var dragYaw = 0.0; private var dragPitch = 0.0; private var idle = 9.0
    @Volatile var flash = floatArrayOf(0f, 0f, 0f, 0f)
    /** Text shown on screen (0 = none). */
    @Volatile var caption = 0
    /** 0..1 progress of the fall towards the horizon, for sound. */
    @Volatile var depth = 0.0
    @Volatile var radius = 46.0

    /** Room mode: turns the hole's axes so that, on the way in, it stays in the same real direction. */
    var carry = M3.I; private set
    private var lastIn = V3.X

    // free float on the far side
    private var az = 0.0; private var lat = 0.6; private var dist = 6.0; private var vAz = 0.0; private var vLat = 0.0

    fun start(e: Eye, tanHalf: Double) {
        leg = Leg.FALL; t = 0.0; elapsed = 0.0; r0 = e.r; mu0 = e.mu; phi0 = e.phi
        muEnd = if (mu0 >= 0) 0.80 else -0.80
        fwd = e.fwd; up = e.up; fwd0 = e.fwd; tan0 = tanHalf; dragYaw = 0.0; dragPitch = 0.0; idle = 9.0
        flash = floatArrayOf(0f, 0f, 0f, 0f); caption = 0; carry = M3.I; lastIn = -e.er
    }
    fun stop() { leg = Leg.NONE; caption = 0; depth = 0.0; flash = floatArrayOf(0f, 0f, 0f, 0f) }

    fun drag(dx: Double, dy: Double) {
        if (leg == Leg.FLOAT) { vAz = -dx * 2.4; vLat = dy * 2.0 } else { dragYaw -= dx * 1.6; dragPitch = (dragPitch - dy * 1.2).coerceIn(-1.3, 1.3); idle = 0.0 }
    }
    fun zoom(k: Double) { if (leg == Leg.FLOAT) dist = (dist / k).coerceIn(1.6, 26.0) }

    /** Moves [e]. With [head] set (room mode) the phone decides where to look. Returns true while the deep shader is needed. */
    fun step(e: Eye, dt: Double, a: Double, aspect: Double, head: M3?, minTan: Double): Boolean {
        t += dt; idle += dt; elapsed += dt
        if (idle > 3.0) { val k = ease(0.8, dt); dragYaw -= wrapPi(dragYaw) * k; dragPitch -= dragPitch * k }
        val rp = Kerr.horizon(a); val rm = Kerr.inner(a)
        var yaw = 0.0; var tan = tan0; var r: Double; var mu = muEnd; val phi: Double
        var white = 0.0; var push = 0.0
        when (leg) {
            Leg.FALL -> {
                val T = 13.5; val x = clamp01(t / T); val s = x * x * (3 - 2 * x) * 0.55 + x * 0.45
                r = 0.2 + exp(lerp(ln(r0 - 0.2), ln(rp - 0.2), s))      // slow and grand far out, quick at the edge
                mu = lerp(mu0, muEnd, smooth(0.0, 1.0, ln(r0 / r) / ln(r0 / 3.2)))
                phi = phi0 + 0.5 * s
                tan = lerp(tan0, 0.95, smooth(0.25, 0.95, s)); depth = s
                caption = when { t < 5.0 -> R.string.ride_fall; r < 5.2 && r > 2.4 -> R.string.ride_disc; else -> 0 }
                if (t >= T) next(Leg.INSIDE)
            }
            Leg.INSIDE -> {
                val T = 9.5; val x = clamp01(t / T)
                r = lerp(rp, rm * 1.03, x * x * (3 - 2 * x)); phi = phi0 + 0.5 + 0.35 * x; tan = 0.95
                yaw = PI * (smooth(0.06, 0.28, x) - smooth(0.70, 0.90, x)); depth = 1 + x
                // Straining outwards all the way down: the faster you push against the fall, the smaller and
                // bluer the circle of sky behind you gets. In a room it stays wide enough to find by turning.
                push = (if (head != null) 1.3 else 1.9) * smooth(0.04, 0.62, x) * (1 - smooth(0.72, 0.90, x))
                caption = if (x < 0.66) (if (head != null) R.string.ride_horizon_room else R.string.ride_horizon) else 0
                white = smooth(0.90, 1.0, x)
                if (t >= T) next(Leg.RING)
            }
            Leg.RING -> {
                val T = 10.0; val x = clamp01(t / T); val s = x * x * (3 - 2 * x)
                r = lerp(rm * 0.96, -1.0, s); phi = phi0 + 0.85 + 0.25 * x; tan = 0.95; depth = 2 + x
                caption = if (t < 5.2) R.string.ride_inner else if (x < 0.93) R.string.ride_ring else 0
                white = 1 - smooth(0.0, 0.17, x)
                if (t >= T) next(Leg.BEYOND)
            }
            Leg.BEYOND -> {
                val T = 11.0; val x = clamp01(t / T); val s = x * (2 - x)
                r = lerp(-1.0, -6.0, s); phi = phi0 + 1.10 + 0.25 * x; tan = lerp(0.95, maxOf(tan0, 0.62), smooth(0.4, 1.0, x)); depth = 3 + x
                yaw = PI * smooth(0.36, 0.72, x)
                caption = if (x < 0.40) R.string.ride_beyond else if (x > 0.52) (if (head != null) R.string.ride_home_room else R.string.ride_home) else 0
                if (t >= T) { next(Leg.FLOAT); az = phi; lat = PI / 2 - kotlin.math.acos(abs(mu)); dist = 6.0; vAz = 0.05; vLat = 0.0 }
            }
            else -> {
                vAz += (0.035 - vAz) * ease(0.5, dt); vLat -= vLat * ease(1.6, dt)
                az += vAz * dt; lat = (lat + vLat * dt).coerceIn(0.10, 1.50)
                r = -dist; mu = sin(lat) * if (muEnd > 0) 1 else -1; phi = az; tan = maxOf(tan0, 0.62); yaw = PI; depth = 4.0
                caption = if (t < 6.0) R.string.ride_home else 0
            }
        }
        radius = r
        if (abs(r) < 1e-3) r = if (r < 0) -1e-3 else 1e-3
        place(e, r, mu, phi, a)
        val deep = r < rm
        e.frame = if (deep) 1 else 0
        e.beta = if (deep) V3(-0.35 * smooth(-2.0, 0.0, r), 0.0, 0.0) else V3(tanh(atanh(climb(r, r0, a)) + push), 0.0, 0.0)
        val tx = maxOf(tan, minTan)
        if (head != null) {
            val now = -e.er; val ax = lastIn cross now; val s = ax.len
            if (s > 1e-9) carry = (M3.rot(ax * (1 / s), kotlin.math.atan2(s, lastIn dot now)) * carry).ortho()
            lastIn = now
            e.look(carry * -head.c, carry * head.b, tx, aspect)
        }
        else {
            // aim: towards the hole (inwards along r), turned by the script and by the finger
            val inward = -e.er
            val hint = (up - inward * (up dot inward)).unit()
            var f = M3.rot(hint, yaw + dragYaw) * inward
            val side = (f cross hint).unit()
            f = M3.rot(side, dragPitch) * f
            if (leg == Leg.FALL) f = (fwd0 * (1 - smooth(0.0, 4.0, t)) + f * smooth(0.0, 4.0, t)).unit()
            fwd = (fwd + (f - fwd) * ease(5.0, dt)).unit()
            // keep the horizon steady: carry the up vector along, easing it towards the spin axis
            val want = if (abs(fwd.z) < 0.97) V3.Z * (if (up.z >= 0) 1.0 else -1.0) else up
            up = (up + (want - up) * (0.25 * dt)).let { (it - fwd * (it dot fwd)).unit() }
            e.look(fwd, up, tx, aspect)
        }
        flash = floatArrayOf(7.0f, 7.6f, 8.6f, white.toFloat())
        return deep
    }

    private fun next(l: Leg) { leg = l; t = 0.0 }

    /** Speed of a faller released at r0, seen from the frame that fell from infinity. */
    private fun climb(r: Double, r0: Double, a: Double): Double {
        if (r <= 0) return 0.0
        val e2 = 1 - 2 / maxOf(r0, 2.2); val al = sqrt(2 * r / (r * r + a * a * 0.6))
        val d = al * al - (al * al + e2) * (1 - e2)
        return ((al - sqrt(maxOf(d, 0.0))) / (al * al + e2)).coerceIn(0.0, 0.98)
    }

    companion object {
        fun place(e: Eye, r: Double, mu: Double, phi: Double, a: Double) {
            val s = sqrt(1 - mu * mu); val ra = sqrt(r * r + a * a); val cp = kotlin.math.cos(phi); val sp = sin(phi)
            e.r = r; e.mu = mu; e.phi = phi; e.sheet = if (r < 0) -1 else 1
            e.pos = V3(ra * s * cp, ra * s * sp, r * mu)
            e.er = V3(r / ra * s * cp, r / ra * s * sp, mu).unit(); e.eth = V3(ra * mu * cp, ra * mu * sp, -r * s).unit(); e.eph = V3(-sp, cp, 0.0)
        }
    }
}
