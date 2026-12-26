package com.prabhjot.infall.engine

import com.prabhjot.infall.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A second hole arrives. The two circle, losing energy to gravitational waves, and merge. Orbit, speed-up and the
 * ringing afterwards follow Einstein's equations (to the first order that shows); the film slows down for the end.
 */
class Crash {
    @Volatile var on = false; private set
    /** Time left before they touch, in light-crossing times of a unit mass. Negative: it has happened. */
    @Volatile var tau = 0.0; private set
    var t = 0.0; private set
    val m1 = 1.0; val m2 = 0.8; val total get() = m1 + m2
    private val eta = m1 * m2 / (total * total)
    /** Mass of what's left: a twentieth of it leaves as waves. */
    val left = 0.95 * (m1 + m2)
    @Volatile var caption = 0; private set
    val events = java.util.concurrent.ConcurrentLinkedQueue<Int>()      // 1 half a turn, 2 they touch, 3 the light arrives
    /** For the ear: how fast the waves come, as a tone, and how loud. */
    @Volatile var tone = 0.0; private set
    @Volatile var loud = 0.0; private set
    /** -1..1 with every half-turn, so you hear them go round. */
    val sweep get() = if (on && tau > 0) cos(2 * phase(tau)) else 0.0
    var room = false
    private var said = HashSet<Int>(); private var until = 0.0; private var turns = 0

    fun begin(inRoom: Boolean) { on = true; tau = START; t = 0.0; caption = 0; said.clear(); events.clear(); room = inRoom; turns = 0; tone = 0.0; loud = 0.0 }
    fun stop() { on = false; caption = 0; tone = 0.0; loud = 0.0 }

    val sep get() = (256.0 / 5 * eta * total.pow(3) * max(tau, 0.0)).pow(0.25)
    private fun phase(x: Double) = if (x > 0) -(eta * x / (5 * total)).pow(0.625) / eta else -0.265 * x / total
    private val omega get() = if (tau > 0) sqrt(total / max(sep, 2.2 * total * 0.8).pow(3)) else 0.265 / total
    private val dir get() = phase(tau).let { V3(cos(it), sin(it), 0.0) }
    private val across get() = phase(tau).let { V3(-sin(it), cos(it), 0.0) }
    val p1 get() = dir * (-m2 / total * sep); val p2 get() = dir * (m1 / total * sep)
    val v1 get() = across * (-m2 / total * sep * min(omega, 0.09)); val v2 get() = across * (m1 / total * sep * min(omega, 0.09))
    val strength get() = if (tau > 0) min((5 * total / (eta * (tau + 2.5 * total))).pow(0.25) * 0.42, 1.0) else exp(tau / (12 * total))
    /** Outer edges of the two discs and the inner edge of the shared one: each hole's pull trims the other's gas. */
    fun gas(disc: Double): V3 { val s = sep; return V3(if (0.42 * s > 4.9 * m1) min(disc, 0.42 * s) else 0.0, if (0.38 * s > 4.9 * m2) min(disc * 0.8, 0.38 * s) else 0.0, max(1.9 * s, 5.2 * total)) }
    val ring get() = if (tau < 0) 0.20 * exp(tau / (12 * total)) else 0.20 * smooth(5.0, 0.0, tau)
    val shock get() = if (tau < 0) 7 * total - tau * 0.62 else 0.0
    /** How strongly the waves are drawn. Real ones would move the picture by far less than an atom. */
    val wave get() = 0.30 * strength * smooth(0.0, 6.0, t)
    val shear get() = 0.075 * strength.pow(2) * smooth(2.0, 9.0, t)

    /** Returns false on the step the light of the merger reaches the eye at [dist]: time to show the new hole. */
    fun step(dt: Double, dist: Double): Boolean {
        t += dt
        val was = phase(tau)
        tau -= dt * (if (tau > 0) 0.165 * tau + 12.0 * total * 0.62 else 14.0 + 16.0 * smooth(-20.0, -70.0, tau)) * smooth(-0.6, 1.6, t)
        if (floor(phase(tau) / PI) != floor(was / PI) && tau > -60) { turns++; events.add(1) }
        if (tau <= 0 && said.add(-1)) events.add(2)
        val hz = omega / PI
        tone = 34.0 * (hz / 0.004).pow(0.78).coerceIn(0.6, 14.0) * (if (tau < 0) 1.35 else 1.0); loud = strength.pow(1.6) * smooth(0.0, 3.0, t)
        if (caption != 0 && t > until) caption = 0
        when {
            tau < -25 -> say(R.string.cr_end, 9.0)
            tau in 0.0..420.0 -> say(if (room) R.string.cr_room else R.string.cr_wave, 7.0)
            t > 1.2 -> say(R.string.cr_start, 7.0)
        }
        if (tau < 0 && shock > min(dist * 0.92, 90.0)) { events.add(3); return false }
        return true
    }
    private fun say(id: Int, secs: Double) { if (said.add(id)) { caption = id; until = t + secs } }
    fun sayOn() = caption
    companion object { const val START = 7600.0; const val SPIN = 0.69 }
}
