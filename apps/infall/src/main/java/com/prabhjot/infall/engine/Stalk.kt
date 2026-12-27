package com.prabhjot.infall.engine

import com.prabhjot.infall.R
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The one in your room that only moves when you aren't looking. Entirely made up, and it says so at the end:
 * a real hole would never follow anyone, because it couldn't know that anyone was there.
 */
class Stalk {
    @Volatile var on = false; private set
    @Volatile var caption = 0; private set
    @Volatile var over = false; private set
    /** The picture, 1 seen .. 0 black; the room's own light, 0 as it is .. 1 nearly gone; how much bigger it has become. */
    var light = 1.0; private set
    var dark = 0.0; private set
    var grow = 1.0; private set
    // for sound and touch
    @Volatile var hum = 0.0; private set
    @Volatile var pan = 0.0; private set
    @Volatile var beats = 0; private set
    @Volatile var breath = 0.0; private set
    @Volatile var breathing = 0.0; private set
    /** 1 a heartbeat, 2 it has come closer, 3 a blink, 4 the end */
    val events = java.util.concurrent.ConcurrentLinkedQueue<Int>()
    @Volatile var near = 0.0; private set
    val clock get() = t

    private var t = 0.0; private var away = 0.0; private var watched = 0.0; private var steps = 0; private var told = 0
    private var blink = 0; private var shut = 0.0; private var wait = 0.0; private var end = -1.0
    private var heart = 0.0; private var lung = 0.0; private var dist = 2.4
    private val said = HashSet<Int>(); private var until = 0.0

    fun begin() {
        on = true; over = false; caption = 0; light = 0.0; dark = 0.0; grow = 1.0; hum = 0.0; pan = 0.0; beats = 0; near = 0.0; events.clear()
        t = 0.0; away = 0.0; watched = 0.0; steps = 0; told = 0; blink = 0; shut = 0.0; wait = 0.0; end = -1.0; heart = 0.0; lung = 0.0; dist = 2.4; said.clear(); until = 0.0
    }
    fun stop() { on = false; caption = 0; light = 1.0; dark = 0.0; grow = 1.0; hum = 0.0; breathing = 0.0; events.clear() }

    private fun say(id: Int, secs: Double) { if (said.add(id)) { caption = id; until = t + secs } }
    /** Somewhere [d] metres away, [turn] radians round from the way you face. */
    private fun spot(pos: V3, look: V3, turn: Double, d: Double): V3 { val a = atan2(look.x, look.z) + turn; return V3(pos.x + sin(a) * d, pos.y - 0.10, pos.z + cos(a) * d) }

    /** [look]: the way the phone faces. [seen]: any of it is on the screen. Returns where it is now. */
    fun step(dt: Double, pos: V3, look: V3, right: V3, hole: V3, seen: Boolean): V3 {
        t += dt; var at = hole; val to = at - pos; dist = to.len
        if (caption != 0 && t > until) caption = 0
        val side = (to.unit() dot right).coerceIn(-1.0, 1.0); pan += (side - pan) * ease(6.0, dt)
        if (end >= 0) return ending(dt, at)

        if (seen) { watched += dt; away = 0.0 } else { away += dt; watched = 0.0 }
        when {
            t > 1.5 && t < 8 -> say(R.string.st_rule, 6.0)
            t > 9 && steps == 0 -> say(R.string.st_hear, 6.0)
        }
        if (steps == 0 && t > 18 && watched > 6) say(R.string.st_turn, 7.0)

        // out of sight: it comes nearer, and round to where you still aren't looking
        if (away > 0.9 && blink == 0) {
            away -= if (steps == 0) 1.6 else 2.4; steps++
            at = spot(pos, look, PI + (Random.nextDouble() - 0.5) * 1.3, max(dist * 0.74, 0.85))
        }
        if (seen && steps > told) {
            told = steps; events.add(2)
            when (steps) { 1, 2 -> say(R.string.st_closer, 4.0); 3, 4 -> say(R.string.st_where, 4.0) }
        }
        // near enough, or never let out of sight: then it stops playing by the rule
        if (blink == 0 && seen && watched > 2.2 && (dist < 1.05 || (steps == 0 && t > 38))) { blink = 1; wait = 0.0 }
        if (blink > 0) {
            wait -= dt; shut -= dt
            if (wait <= 0) {
                val d = when (blink) { 1 -> min(dist * 0.8, 1.3); 2 -> 0.85; 3 -> 0.55; else -> { end = 0.0; events.add(4); caption = 0; return at } }
                at = spot(pos, look, 0.0, d).let { V3(it.x, pos.y + (look.y * d).coerceIn(-0.5, 0.5), it.z) }; shut = 0.40; events.add(3); steps++; told = steps
                if (blink == 1) say(R.string.st_blink, 3.6) else if (blink == 2) say(R.string.st_need, 4.6)
                wait = when (blink) { 1 -> 5.0; 2 -> 5.4; else -> 2.6 }; blink++
            }
        }
        near = smooth(2.4, 0.5, dist)
        val want = if (shut > 0) 0.0 else smooth(0.2, 1.6, t); light = if (want < light) max(want, light - dt / 0.05) else min(want, light + dt / 0.5)
        dark += (max(near, 0.25 * smooth(0.0, 6.0, t)) - dark) * ease(1.2, dt); grow += (1 + 0.7 * near - grow) * ease(2.0, dt)
        // you hear it only while you can't see it
        hum = if (seen) 0.0 else 0.35 + 0.65 * near
        body(dt, 62 + 62 * near, 0.35 + 0.5 * near)
        return at
    }

    private fun ending(dt: Double, at: V3): V3 {
        end += dt; light = max(0.0, light - dt / 0.12); hum = 0.0; if (end > 0.2) breathing = 0.0 else body(dt, 124.0, 0.8)
        if (end > 4.5) say(R.string.st_end1, 7.5); if (end > 13.5) say(R.string.st_end2, 7.0)
        if (end > 21.5) over = true
        return at
    }
    private fun body(dt: Double, bpm: Double, loud: Double) {
        val h = heart.toInt(); heart += dt * bpm / 60; if (heart.toInt() != h) { beats++; events.add(1) }
        lung += dt * (0.20 + 0.16 * near); breath = sin(lung * 2 * PI); breathing = loud
    }
}
