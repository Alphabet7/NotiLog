package com.veschud.studio.ui.components

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

/**
 * Hardware-backed tactile feedback controller tuned for Google Pixel (Tensor linear actuator)
 * and Samsung Galaxy Tab / One UI devices.
 *
 * Uses [Vibrator] / [VibratorManager] with [VibrationAttributes.USAGE_HARDWARE_FEEDBACK]
 * when available so interactive haptics remain crisp and responsive even if global soft-keyboard
 * touch feedback is lowered, while honoring the in-app [enabled] preference cleanly.
 */
interface StudioHaptics {
    fun tick()
    fun graphFeel(intensity: Float)
    fun tabTap()
    fun pageGlide(forward: Boolean)
    fun click()
    fun heavyClick()
    fun toggle(checked: Boolean)
    fun success()
    fun error()
}

object NoOpStudioHaptics : StudioHaptics {
    override fun tick() {}
    override fun graphFeel(intensity: Float) {}
    override fun tabTap() {}
    override fun pageGlide(forward: Boolean) {}
    override fun click() {}
    override fun heavyClick() {}
    override fun toggle(checked: Boolean) {}
    override fun success() {}
    override fun error() {}
}

val LocalStudioHaptics = staticCompositionLocalOf<StudioHaptics> { NoOpStudioHaptics }

private class HardwareStudioHaptics(
    context: Context,
    private val view: View,
    var enabled: Boolean
) : StudioHaptics {

    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    private val hasVibrator: Boolean = runCatching { vibrator?.hasVibrator() == true }.getOrDefault(false)
    private val hasAmplitude: Boolean = runCatching { vibrator?.hasAmplitudeControl() == true }.getOrDefault(false)

    // Pre-query hardware effect support once on API 30+ (Pixel & One UI devices)
    private val supportMap: Map<Int, Boolean> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && vibrator != null && hasVibrator) {
            val effects = intArrayOf(
                VibrationEffect.EFFECT_TICK,
                VibrationEffect.EFFECT_CLICK,
                VibrationEffect.EFFECT_HEAVY_CLICK,
                VibrationEffect.EFFECT_DOUBLE_CLICK
            )
            val res = vibrator.areEffectsSupported(*effects)
            effects.indices.associate { idx ->
                effects[idx] to (res.getOrNull(idx) == Vibrator.VIBRATION_EFFECT_SUPPORT_YES)
            }
        } else {
            emptyMap()
        }
    }.getOrDefault(emptyMap())

    // Pre-composed 16-level adaptive Taptic buckets for scrubbing Speed/Power peaks
    private val graphBuckets: Array<VibrationEffect>? = runCatching {
        if (!hasVibrator || vibrator == null) return@runCatching null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val coreOk = vibrator.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_TICK,
                VibrationEffect.Composition.PRIMITIVE_CLICK
            )
            val lowOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
            } else false
            if (coreOk) {
                val softPrim = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lowOk) {
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                } else {
                    VibrationEffect.Composition.PRIMITIVE_TICK
                }
                return@runCatching Array(16) { idx ->
                    when {
                        idx <= 3 -> VibrationEffect.startComposition()
                            .addPrimitive(softPrim, (0.26f + idx * 0.08f).coerceAtMost(0.50f), 0)
                            .compose()
                        idx <= 11 -> VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, (0.48f + (idx - 4) * 0.055f).coerceAtMost(0.90f), 0)
                            .compose()
                        else -> VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, (0.64f + (idx - 12) * 0.12f).coerceAtMost(1.0f), 0)
                            .compose()
                    }
                }
            }
        }
        Array(16) { idx ->
            val amp = if (hasAmplitude) (55 + idx * 12).coerceIn(55, 240) else VibrationEffect.DEFAULT_AMPLITUDE
            VibrationEffect.createOneShot(10L, amp)
        }
    }.getOrNull()

    // Pre-cached USAGE_TOUCH attributes & CobraLink LRA primitives for crisp, zero-glitch Taptic feel
    private val cachedVibrationAttrs: VibrationAttributes? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        VibrationAttributes.Builder()
            .setUsage(VibrationAttributes.USAGE_TOUCH)
            .build()
    } else null

    @Suppress("DEPRECATION")
    private val cachedAudioAttrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val supportsCorePrimitives: Boolean = runCatching {
        hasVibrator && vibrator != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            vibrator.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_TICK,
                VibrationEffect.Composition.PRIMITIVE_CLICK
            )
    }.getOrDefault(false)

    private val cachedTabTapEffect: VibrationEffect? = runCatching {
        if (!supportsCorePrimitives || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@runCatching null
        VibrationEffect.startComposition()
            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.80f, 0)
            .compose()
    }.getOrNull()

    // Exact CobraLink directional dual-impulse mechanical glide (18ms spacing)
    private val cachedPageForwardEffect: VibrationEffect? = runCatching {
        if (!supportsCorePrimitives || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@runCatching null
        VibrationEffect.startComposition()
            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.50f, 0)
            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.82f, 18)
            .compose()
    }.getOrNull()

    private val cachedPageBackEffect: VibrationEffect? = runCatching {
        if (!supportsCorePrimitives || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@runCatching null
        VibrationEffect.startComposition()
            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.76f, 0)
            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.46f, 18)
            .compose()
    }.getOrNull()

    private val cachedTickEffect: VibrationEffect? = runCatching {
        if (!hasVibrator) return@runCatching null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && supportMap[VibrationEffect.EFFECT_TICK] == true) {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
        } else {
            VibrationEffect.createOneShot(12L, if (hasAmplitude) 115 else VibrationEffect.DEFAULT_AMPLITUDE)
        }
    }.getOrNull()

    private val cachedClickEffect: VibrationEffect? = runCatching {
        if (!hasVibrator) return@runCatching null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && supportMap[VibrationEffect.EFFECT_CLICK] == true) {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
        } else {
            VibrationEffect.createOneShot(16L, if (hasAmplitude) 175 else VibrationEffect.DEFAULT_AMPLITUDE)
        }
    }.getOrNull()

    private val cachedHeavyClickEffect: VibrationEffect? = runCatching {
        if (!hasVibrator) return@runCatching null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && supportMap[VibrationEffect.EFFECT_HEAVY_CLICK] == true) {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
        } else {
            VibrationEffect.createOneShot(26L, if (hasAmplitude) 230 else VibrationEffect.DEFAULT_AMPLITUDE)
        }
    }.getOrNull()

    @Volatile
    private var lastTickWallMs: Long = 0L

    @Volatile
    private var lastPageGlideWallMs: Long = 0L

    override fun tabTap() {
        if (!enabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastPageGlideWallMs < 35L) return
        lastPageGlideWallMs = now
        val vib = vibrator
        val effect = cachedTabTapEffect
        if (hasVibrator && vib != null && effect != null) {
            val ok = runCatching { vibrateWithAttributes(effect, vib); true }.getOrDefault(false)
            if (ok) return
        }
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    override fun pageGlide(forward: Boolean) {
        if (!enabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastPageGlideWallMs < 45L) return
        lastPageGlideWallMs = now
        val vib = vibrator
        val effect = if (forward) cachedPageForwardEffect else cachedPageBackEffect
        if (hasVibrator && vib != null && effect != null) {
            val ok = runCatching { vibrateWithAttributes(effect, vib); true }.getOrDefault(false)
            if (ok) return
        }
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    override fun graphFeel(intensity: Float) {
        if (!enabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastTickWallMs < 20L) return
        lastTickWallMs = now
        val buckets = graphBuckets
        if (hasVibrator && buckets != null) {
            val idx = (intensity.coerceIn(0f, 1f) * 15f).toInt().coerceIn(0, 15)
            runCatching { vibrateWithAttributes(buckets[idx]) }
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    override fun tick() {
        if (!enabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastTickWallMs < 24L) return
        lastTickWallMs = now

        if (hasVibrator) {
            playEffectOrOneShot(
                predefinedEffect = VibrationEffect.EFFECT_TICK,
                fallbackDurationMs = 12L,
                fallbackAmplitude = 115
            )
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    override fun click() {
        if (!enabled) return
        if (hasVibrator) {
            playEffectOrOneShot(
                predefinedEffect = VibrationEffect.EFFECT_CLICK,
                fallbackDurationMs = 18L,
                fallbackAmplitude = 175
            )
        } else {
            val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                HapticFeedbackConstants.CONTEXT_CLICK
            } else {
                HapticFeedbackConstants.KEYBOARD_TAP
            }
            view.performHapticFeedback(flag)
        }
    }

    override fun heavyClick() {
        if (!enabled) return
        if (hasVibrator) {
            playEffectOrOneShot(
                predefinedEffect = VibrationEffect.EFFECT_HEAVY_CLICK,
                fallbackDurationMs = 28L,
                fallbackAmplitude = 230
            )
        } else {
            val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.CONFIRM
            } else {
                HapticFeedbackConstants.LONG_PRESS
            }
            view.performHapticFeedback(flag)
        }
    }

    override fun toggle(checked: Boolean) {
        if (!enabled) return
        if (checked) {
            if (hasVibrator) {
                playEffectOrOneShot(
                    predefinedEffect = VibrationEffect.EFFECT_CLICK,
                    fallbackDurationMs = 20L,
                    fallbackAmplitude = 195
                )
            } else {
                click()
            }
        } else {
            if (hasVibrator) {
                playEffectOrOneShot(
                    predefinedEffect = VibrationEffect.EFFECT_TICK,
                    fallbackDurationMs = 13L,
                    fallbackAmplitude = 125
                )
            } else {
                tick()
            }
        }
    }

    override fun success() {
        if (!enabled) return
        if (hasVibrator) {
            val played = runCatching {
                val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    supportMap[VibrationEffect.EFFECT_DOUBLE_CLICK] == true
                ) {
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
                } else {
                    VibrationEffect.createWaveform(
                        longArrayOf(0L, 18L, 48L, 30L),
                        if (hasAmplitude) intArrayOf(0, 175, 0, 240) else intArrayOf(0, 255, 0, 255),
                        -1
                    )
                }
                vibrateWithAttributes(effect)
                true
            }.getOrDefault(false)
            if (played) return
        }
        val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(flag)
    }

    override fun error() {
        if (!enabled) return
        if (hasVibrator) {
            runCatching {
                val effect = VibrationEffect.createWaveform(
                    longArrayOf(0L, 18L, 36L, 18L, 36L, 24L),
                    if (hasAmplitude) intArrayOf(0, 220, 0, 220, 0, 245) else intArrayOf(0, 255, 0, 255, 0, 255),
                    -1
                )
                vibrateWithAttributes(effect)
                return
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view.performHapticFeedback(HapticFeedbackConstants.REJECT)
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    private fun playEffectOrOneShot(
        predefinedEffect: Int,
        fallbackDurationMs: Long,
        fallbackAmplitude: Int
    ) {
        val vib = vibrator ?: return
        runCatching {
            val effect = when (predefinedEffect) {
                VibrationEffect.EFFECT_TICK -> cachedTickEffect
                VibrationEffect.EFFECT_CLICK -> cachedClickEffect
                VibrationEffect.EFFECT_HEAVY_CLICK -> cachedHeavyClickEffect
                else -> null
            } ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                supportMap[predefinedEffect] == true
            ) {
                VibrationEffect.createPredefined(predefinedEffect)
            } else {
                val amp = if (hasAmplitude) fallbackAmplitude else VibrationEffect.DEFAULT_AMPLITUDE
                VibrationEffect.createOneShot(fallbackDurationMs, amp)
            }
            vibrateWithAttributes(effect, vib)
        }
    }

    private fun vibrateWithAttributes(effect: VibrationEffect, vib: Vibrator = vibrator!!) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && cachedVibrationAttrs != null) {
            vib.vibrate(effect, cachedVibrationAttrs)
        } else {
            @Suppress("DEPRECATION")
            vib.vibrate(effect, cachedAudioAttrs)
        }
    }
}

@Composable
fun rememberStudioHaptics(enabled: Boolean): StudioHaptics {
    val context = LocalContext.current
    val view = LocalView.current
    val instance = remember(context.applicationContext, view) {
        view.isHapticFeedbackEnabled = true
        HardwareStudioHaptics(context.applicationContext, view, enabled)
    }
    instance.enabled = enabled
    return instance
}
