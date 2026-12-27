package com.prabhjot.infall.sense

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.prabhjot.infall.engine.Engine
import com.prabhjot.infall.engine.Flight
import kotlin.math.abs

/** Vibration that follows the physics: a crackle while something tears, a thud when it's gone, a swell in the fall. */
class Touch(context: Context, private val engine: Engine) {
    private val vib: Vibrator? = context.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() }
    private val attrs = VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_MEDIA).build()
    private fun has(vararg p: Int) = vib?.areAllPrimitivesSupported(*p) == true
    private val rich = has(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, VibrationEffect.Composition.PRIMITIVE_THUD, VibrationEffect.Composition.PRIMITIVE_TICK, VibrationEffect.Composition.PRIMITIVE_SLOW_RISE, VibrationEffect.Composition.PRIMITIVE_QUICK_FALL)
    /** Android 16 lets an app draw the strength and sharpness of a vibration as a curve; Pixels with the right motor play it. */
    private val curves = try { Build.VERSION.SDK_INT >= 36 && vib?.areEnvelopeEffectsSupported() == true } catch (_: Throwable) { false }
    private var next = 0L

    private fun play(e: VibrationEffect) { if (engine.controls.haptics) try { vib?.vibrate(e, attrs) } catch (_: Exception) { } }
    private fun one(p: Int, s: Float, fallback: Long) = play(if (rich) VibrationEffect.startComposition().addPrimitive(p, s.coerceIn(0.05f, 1f)).compose() else VibrationEffect.createOneShot(fallback, (s * 200).toInt().coerceIn(1, 255)))

    fun tick(s: Float = 0.5f) = one(VibrationEffect.Composition.PRIMITIVE_TICK, s, 8)
    fun release() = one(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, 0.6f, 20)
    fun gone() = one(VibrationEffect.Composition.PRIMITIVE_THUD, 1f, 60)

    /** A swell that rises and drops away, like something huge going past. */
    fun swell(ms: Long, strength: Float) {
        if (curves) try {
            play(VibrationEffect.BasicEnvelopeBuilder().setInitialSharpness(0.05f)
                .addControlPoint(strength * 0.35f, 0.1f, ms * 5 / 10).addControlPoint(strength, 0.45f, ms * 3 / 10).addControlPoint(strength * 0.5f, 0.1f, ms / 10).addControlPoint(0f, 0.05f, ms / 10).build())
            return
        } catch (_: Throwable) { }
        val n = (ms / 40).toInt().coerceIn(4, 60)
        play(VibrationEffect.createWaveform(LongArray(n) { 40 }, IntArray(n) { i -> val x = i / (n - 1f); ((if (x < 0.8f) x / 0.8f else (1 - x) / 0.2f) * strength * 200).toInt().coerceIn(0, 255) }, -1))
    }

    /** Called about ten times a second. */
    fun follow(now: Long) {
        if (now < next || !engine.controls.haptics) return
        val tear = engine.feeder.out.tearing; val r = engine.ride
        when {
            tear > 0.05f && !r.on -> {
                if (rich) {
                    val c = VibrationEffect.startComposition(); val n = 1 + (tear * 4).toInt()
                    repeat(n) { c.addPrimitive(if (it % 3 == 2) VibrationEffect.Composition.PRIMITIVE_TICK else VibrationEffect.Composition.PRIMITIVE_LOW_TICK, (0.15f + 0.85f * tear * Math.random().toFloat()).coerceIn(0.05f, 1f), if (it == 0) 0 else 12 + (Math.random() * 45).toInt()) }
                    play(c.compose())
                } else play(VibrationEffect.createOneShot(14, (30 + 150 * tear).toInt()))
                next = now + 110
            }
            r.heat > 0.12 -> { one(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, (0.15f + 0.5f * r.heat.toFloat()) * (0.8f + 0.4f * Math.random().toFloat()), 9); next = now + 62 }
            r.leg == Flight.Leg.FALL && r.depth > 0.45 -> { val s = ((r.depth - 0.45) / 0.55).toFloat(); one(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.1f + 0.7f * s * s, 10); next = now + (260 - 200 * s).toLong() }
            engine.hover.sinking && engine.hover.phase == com.prabhjot.infall.engine.Hover.Phase.STILL -> { one(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.22f, 6); next = now + 120 }
            engine.crash.on && engine.crash.tau < 30 && engine.crash.strength > 0.3 -> { one(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, engine.crash.strength.toFloat(), 14); next = now + 60 }
            r.leg == Flight.Leg.RING && abs(r.radius) < 0.35 -> { one(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.5f, 10); next = now + 70 }
        }
    }
    /** One half-turn of the two holes: a wave going past. */
    fun beat(s: Float) = one(if (s < 0.3f) VibrationEffect.Composition.PRIMITIVE_LOW_TICK else VibrationEffect.Composition.PRIMITIVE_TICK, (s * 1.6f).coerceIn(0.12f, 1f), (10 + 30 * s).toLong())
    /** Your heart: two soft blows, close together. */
    fun heart(s: Float) {
        if (s < 0.03f) return
        if (rich) play(VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, (s * 0.8f).coerceIn(0.05f, 1f)).addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, (s * 0.5f).coerceIn(0.04f, 1f), 90).compose())
        else play(VibrationEffect.createWaveform(longArrayOf(0, 26, 120, 20), intArrayOf(0, (s * 170).toInt().coerceIn(1, 255), 0, (s * 100).toInt().coerceIn(1, 255)), -1))
    }
    /** The last third of a second. */
    fun last() = play(VibrationEffect.createWaveform(longArrayOf(0, 60, 60, 60, 60, 60), intArrayOf(0, 60, 110, 160, 210, 255), -1))
    /** They touch: two blows and a ring that dies away. */
    fun crash() {
        if (rich) try {
            val c = VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1f).addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1f, 40)
            for (k in 0 until 7) c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, (0.9f - k * 0.12f).coerceAtLeast(0.06f), 34)
            play(c.compose()); return
        } catch (_: Exception) { }
        play(VibrationEffect.createWaveform(longArrayOf(0, 90, 40, 70, 40, 50, 40, 30), intArrayOf(0, 255, 0, 200, 0, 120, 0, 60), -1))
    }
    fun stop() { vib?.cancel() }
}
