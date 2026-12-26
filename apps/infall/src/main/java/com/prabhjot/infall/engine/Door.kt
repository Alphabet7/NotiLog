package com.prabhjot.infall.engine

import com.prabhjot.infall.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A doorway in the room. It is Ellis's wormhole: a ball you can look into and walk into, and inside it there is no
 * inside, only the way out on the far side. The light paths are exact; holding one open would take matter nobody has.
 *
 * All positions are metres with y up, in the room's own axes. Both sides share those axes, so walking on simply works.
 */
class Door {
    @Volatile var on = false; private set
    /** 0 you are in your room, 1 you are on the far side. */
    @Volatile var side = 0; private set
    @Volatile var caption = 0; private set
    @Volatile var gliding = false; private set
    @Volatile var near = 0.0; private set                 // 0 far off .. 1 at the threshold
    val events = java.util.concurrent.ConcurrentLinkedQueue<Int>()       // 1 stepped out over there, 2 back home
    /** Which far world this one opens on. */
    var place = SHORES[0]; private set
    private var count = 0
    /** The one the next door opens on, so its sky can be painted in good time. */
    val next get() = SHORES[count % SHORES.size]

    var radius = 0.02; private set
    private var full = 0.52
    /** The mouth on your side, and the eye seen from it. */
    var centre = V3.ZERO; private set
    var rel = V3(0.0, 0.0, 2.0); private set
    var ripple = 0.0; private set
    /** Height of the mouth above the water. */
    var above = 1.3; private set
    /** Turns the far sky so that what is worth seeing lies straight ahead as the door opens. */
    var yaw = M3.I; private set

    private var t = 0.0; private var since = 9.0; private var said = HashSet<Int>(); private var until = 0.0; private var ground = -1.4; private var speed = 0.0

    fun begin(pos: V3, back: V3, floor: Double?) {
        val f = V3(-back.x, 0.0, -back.z).let { if (it.len < 0.2) V3(0.0, 0.0, -1.0) else it.unit() }
        place = SHORES[count++ % SHORES.size]
        side = 0; t = 0.0; since = 9.0; radius = 0.02; gliding = false; speed = 0.0; caption = 0; said.clear(); events.clear(); ripple = 0.0
        ground = floor ?: (pos.y - 1.42)
        centre = V3(pos.x + f.x * 2.1, max(pos.y - 0.06, ground + full * 1.15), pos.z + f.z * 2.1); rel = pos - centre
        yaw = M3(f cross V3.Y, V3.Y, -f); above = centre.y - ground; on = true
    }
    fun stop() { on = false; caption = 0; gliding = false; near = 0.0 }
    /** The door comes to you and takes you through. */
    fun glide() { if (on && t > 2.0) { gliding = true; speed = 0.0 } }
    fun scale(k: Double) { full = (full * k).coerceIn(0.25, 1.1) }
    /** The tracker lost its bearings: put the door back where it was, relative to you. */
    fun follow(pos: V3) { centre = pos - rel }

    fun step(dt: Double, pos: V3, floor: Double?) {
        t += dt; since += dt
        val open = clamp01((t - 0.3) / 2.6); radius += (full * (1 - (1 - open).pow(3)) * (1 + 0.10 * sin(open * PI)) - radius) * ease(9.0, dt); radius = max(radius, 0.02)
        if (floor != null) ground += (floor - ground) * ease(1.5, dt)
        rel = pos - centre
        // it meets you at your own height, so you never have to duck
        val d0 = rel.len
        if (since > 0.8 && d0 < radius * 5) centre = V3(centre.x, max(centre.y + (pos.y - 0.04 - centre.y) * ease(1.6, dt), ground + radius * 1.04), centre.z)
        if (gliding) {
            speed += (0.95 - speed) * ease(1.6, dt)
            val arriving = since < 6 && gone
            centre = if (!arriving) centre + (pos - centre).unit() * (speed * dt) else centre - V3(rel.x, 0.0, rel.z).unit() * (speed * dt)
            if (arriving && d0 > radius + 1.25) { gliding = false; gone = false }
        }
        rel = pos - centre
        if (rel.len < radius && t > 1.0) {
            val n = if (rel.len < 1e-4) V3(0.0, 0.0, 1.0) else rel.unit()
            if (since > 0.5) {
                // through the throat: you come out at the opposite point of the other mouth, still facing the way you faced
                side = 1 - side; since = 0.0; gone = gliding; rel = -n * (radius * 1.002); centre = pos - rel; events.add(if (side == 1) 1 else 2)
            } else { rel = n * (radius * 1.002); centre = pos - rel }
        }
        ripple += ((if (since < 3) 2.6 else 1.0) - ripple) * ease(1.2, dt)
        above = max(centre.y - ground, radius * 1.02); near = clamp01(1 - (rel.len - radius) / 1.6)
        speak()
    }
    private var gone = false

    // --- light paths ---------------------------------------------------------------------------

    /** How far from the throat you are along the way through, given the straight distance to the middle of the ball. */
    private fun depth(d: Double): Double {
        val q = radius; if (d >= 1.25 * q) return sqrt(d * d - q * q)
        val s = ((d - q) / (0.25 * q)).coerceIn(0.0, 1.0); return 0.75 * q * (1.444 * s - 0.444 * s * s)
    }
    val here: V3 get() { val l = depth(rel.len); return rel.unit() * sqrt(l * l + radius * radius) }
    var turnAt = 1.0; private set
    val paths = FloatArray(N * 2 * 4)

    /** Works out where light ends up for every angle to the mouth. [wall]: how far away this room's walls are. */
    fun trace(wall: Double) {
        val q = radius; val l0 = max(depth(rel.len), 1e-4); val r0 = sqrt(l0 * l0 + q * q); turnAt = asin(min(q / r0, 1.0))
        for (row in 0..1) {
            val far = if ((row == 0) == (side == 0)) FAR else wall
            val end = sqrt(far * far - q * q); val sg = if (row == 0) -1.0 else 1.0
            for (i in 0 until N) {
                val x = (2.0.pow(i / (N - 1.0) * 12) - 1) / 4095
                val al = if (row == 0) min(turnAt * (1 - x), turnAt * (1 - 2e-6)).coerceAtLeast(1e-6) else max(turnAt + x * (PI - turnAt), turnAt * (1 + 2e-6)).coerceAtMost(PI - 1e-6)
                val b = r0 * sin(al); var l = l0; var p = -cos(al); var ph = 0.0; var n = 0
                while (n++ < 260) {
                    val r2 = l * l + q * q; val r = sqrt(r2); var h = 0.19 * r * min(1.0, 0.3 + abs(l) / r + q / r)
                    var last = false
                    if (p * sg > 0 && sg * l > 0 && sg * l + abs(p) * h >= end) { h = max(end - sg * l, 0.0) / max(abs(p), 1e-3); last = true }
                    val k = b * b
                    val a1 = k * l / (r2 * r2); val f1 = b / r2
                    val l2 = l + h / 2 * p; val p2 = p + h / 2 * a1; val s2 = l2 * l2 + q * q; val a2 = k * l2 / (s2 * s2)
                    val l3 = l + h / 2 * p2; val p3 = p + h / 2 * a2; val s3 = l3 * l3 + q * q; val a3 = k * l3 / (s3 * s3)
                    val l4 = l + h * p3; val p4 = p + h * a3; val s4 = l4 * l4 + q * q
                    l += h / 6 * (p + 2 * p2 + 2 * p3 + p4); p += h / 6 * (a1 + 2 * a2 + 2 * a3 + k * l4 / (s4 * s4)); ph += h / 6 * (f1 + 2 * b / s2 + 2 * b / s3 + b / s4)
                    if (last) break
                }
                val o = (row * N + i) * 4
                paths[o] = ph.toFloat(); paths[o + 1] = atan2(b / sqrt(l * l + q * q), abs(p)).toFloat()
            }
        }
    }

    private fun say(id: Int, secs: Double) { if (said.add(id)) { caption = id; until = t + secs } }
    private fun speak() {
        if (caption != 0 && t > until) caption = 0
        if (side == 0) { if (t > 2.6) say(R.string.dr_open, 7.0); if (said.contains(R.string.dr_through) && since > 1.0) say(R.string.dr_home, 5.0) }
        else { if (since > 1.2) say(R.string.dr_through, 6.0); if (t > until + 1.5 && since > 9) say(R.string.dr_made, 6.0) }
    }

    /** One far world: its sky, what hangs in it and the light that falls on the water. Directions: x right, y up, z towards you. */
    class Shore(val sky: Universe, val at: V3, val size: Double, val sun: V3, val sunCol: V3, val sunSize: Double, val pole: V3, val haze: V3, val water: V3, val gain: Double, val tilt: M3, val lamp: Double)

    companion object {
        const val N = 320; const val FAR = 60.0
        val SHORES = arrayOf(
            Shore(Universe.out(0, false), V3(-0.33, 0.34, -1.0).unit(), 0.32, V3(0.42, 0.26, -0.85).unit(), V3(1.0, 0.95, 0.88), 0.02, V3(0.3, 0.86, 0.42).unit(), V3(0.10, 0.16, 0.20), V3(0.02, 0.07, 0.08), 1.0, M3.rot(V3.X, -PI / 2), 9000.0),
            Shore(Universe.out(0, true), V3(0.26, 0.36, -1.0).unit(), 0.21, V3(-0.62, 0.20, -0.75).unit(), V3(1.0, 0.82, 0.62), 0.02, V3(-0.42, 0.80, 0.30).unit(), V3(0.21, 0.13, 0.10), V3(0.05, 0.05, 0.06), 1.0, M3.rot(V3.X, -1.2), 4200.0),
            Shore(Universe.ring(0), V3(0.0, 0.17, -1.0).unit(), 0.30, V3(0.0, 0.17, -1.0).unit(), V3(1.0, 0.25, 0.07), 0.02, V3(0.2, 0.95, 0.1).unit(), V3(0.23, 0.055, 0.022), V3(0.06, 0.012, 0.008), 0.9, M3.rot(V3.X, -PI / 2), 2300.0),
            Shore(Universe("The arms", 1, 3.1, 3400.0, 0), V3(-0.22, 0.33, -1.0).unit(), 0.13, V3(0.7, 0.32, -0.5).unit(), V3(1.0, 0.9, 0.75), 0.012, V3(0.5, 0.7, 0.4).unit(), V3(0.13, 0.095, 0.075), V3(0.03, 0.045, 0.06), 1.0, M3.rot(V3.X, -0.95), 5600.0),
        )
    }
}
