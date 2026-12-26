package com.prabhjot.infall.sense

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.prabhjot.infall.engine.Engine
import com.prabhjot.infall.engine.Ride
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
            r.leg == Ride.Leg.FALL && r.depth > 0.45 -> { val s = ((r.depth - 0.45) / 0.55).toFloat(); one(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.1f + 0.7f * s * s, 10); next = now + (260 - 200 * s).toLong() }
            r.leg == Ride.Leg.RING && abs(r.radius) < 0.35 -> { one(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.5f, 10); next = now + 70 }
        }
    }
    fun stop() { vib?.cancel() }
}
