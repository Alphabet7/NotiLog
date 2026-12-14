package com.cobralink.app.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Centralized, crisp Taptic-style haptics helper for CobraLink.
 *
 * Uses native Android `HapticFeedbackConstants` and crisp single/dual-impulse
 * `VibrationEffect.Composition` LRA primitives (`PRIMITIVE_LOW_TICK`, `PRIMITIVE_TICK`,
 * `PRIMITIVE_CLICK`) routed with `USAGE_TOUCH`. Zero raw millisecond buzzes (`createOneShot`
 * or `createWaveform`) and zero muddy motor ramps (`QUICK_RISE` / `THUD`).
 */
object CobraHaptics {
    @Volatile
    var enabled: Boolean = true

    @Volatile
    private var lastTickMs: Long = 0L

    @Volatile
    private var lastGraphMs: Long = 0L

    @Volatile
    private var cachedVibrator: Vibrator? = null

    @Volatile
    private var initialized: Boolean = false

    @Volatile
    private var supportsPrimitives: Boolean = false

    // Crisp, decisive pre-composed LRA primitives (API 30+)
    private var effLowTick: VibrationEffect? = null
    private var effTick: VibrationEffect? = null
    private var effClick: VibrationEffect? = null
    private var effTabTap: VibrationEffect? = null
    private var effPageForward: VibrationEffect? = null
    private var effPageBack: VibrationEffect? = null
    private var effConfirm: VibrationEffect? = null
    private var effReject: VibrationEffect? = null
    private var effSwitchOn: VibrationEffect? = null
    private var effSwitchOff: VibrationEffect? = null
    private var effGraphBuckets: Array<VibrationEffect>? = null

    private val touchAttrsApi33: Any? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_TOUCH)
                .build()
        } else {
            null
        }
    }

    private fun ensureInitialized(context: Context): Vibrator? {
        if (!initialized) {
            val appCtx = context.applicationContext
            val vib = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                    vm?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
            }.getOrNull()

            val hasVib = runCatching { vib?.hasVibrator() == true }.getOrDefault(false)
            if (hasVib && vib != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                    val core = vib.arePrimitivesSupported(
                        VibrationEffect.Composition.PRIMITIVE_TICK,
                        VibrationEffect.Composition.PRIMITIVE_CLICK
                    )
                    if (core.all { it }) {
                        val hasLowTick = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            vib.arePrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
                                .firstOrNull() == true
                        val softPrim = if (hasLowTick) {
                            VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                        } else {
                            VibrationEffect.Composition.PRIMITIVE_TICK
                        }

                        effLowTick = singlePrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.44f)
                        effTick = singlePrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.62f)
                        effClick = singlePrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.76f)
                        effTabTap = singlePrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.80f)

                        // Directional crisp mechanical click when gliding between pages
                        effPageForward = dualPrimitive(
                            VibrationEffect.Composition.PRIMITIVE_TICK, 0.50f,
                            VibrationEffect.Composition.PRIMITIVE_CLICK, 0.82f,
                            delayMs = 18
                        )
                        effPageBack = dualPrimitive(
                            VibrationEffect.Composition.PRIMITIVE_CLICK, 0.76f,
                            VibrationEffect.Composition.PRIMITIVE_TICK, 0.46f,
                            delayMs = 18
                        )

                        // Clean Taptic-style double-impulse confirmation for Apply / Connect / Icon pick
                        effConfirm = dualPrimitive(
                            VibrationEffect.Composition.PRIMITIVE_TICK, 0.58f,
                            VibrationEffect.Composition.PRIMITIVE_CLICK, 0.94f,
                            delayMs = 30
                        )
                        // Crisp descending impulse for Reset / Discard / Error
                        effReject = dualPrimitive(
                            VibrationEffect.Composition.PRIMITIVE_CLICK, 0.78f,
                            VibrationEffect.Composition.PRIMITIVE_TICK, 0.48f,
                            delayMs = 26
                        )

                        effSwitchOn = singlePrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.78f)
                        effSwitchOff = singlePrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.54f)

                        // 16 progressive crisp detents (0.30..0.94) for telemetry graphs & curve sliders
                        effGraphBuckets = Array(16) { idx ->
                            when {
                                idx <= 5 -> singlePrimitive(softPrim, 0.30f + (idx / 5f) * 0.20f)
                                idx <= 11 -> singlePrimitive(
                                    VibrationEffect.Composition.PRIMITIVE_TICK,
                                    0.52f + ((idx - 6) / 5f) * 0.22f
                                )
                                else -> singlePrimitive(
                                    VibrationEffect.Composition.PRIMITIVE_CLICK,
                                    0.74f + ((idx - 12) / 3f) * 0.20f
                                )
                            }
                        }
                        supportsPrimitives = true
                        cachedVibrator = vib
                    }
                }
            }
            initialized = true
        }
        return if (supportsPrimitives) cachedVibrator else null
    }

    private fun singlePrimitive(primitiveId: Int, scale: Float): VibrationEffect {
        return VibrationEffect.startComposition()
            .addPrimitive(primitiveId, scale.coerceIn(0.20f, 1.0f), 0)
            .compose()
    }

    private fun dualPrimitive(
        firstId: Int,
        firstScale: Float,
        secondId: Int,
        secondScale: Float,
        delayMs: Int
    ): VibrationEffect {
        return VibrationEffect.startComposition()
            .addPrimitive(firstId, firstScale.coerceIn(0.20f, 1.0f), 0)
            .addPrimitive(secondId, secondScale.coerceIn(0.20f, 1.0f), delayMs)
            .compose()
    }

    private fun playPrimitive(view: View, effect: VibrationEffect?, fallbackConstant: Int) {
        val vib = ensureInitialized(view.context)
        if (vib != null && effect != null) {
            val ok = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    vib.vibrate(effect, touchAttrsApi33 as VibrationAttributes)
                } else {
                    vib.vibrate(effect)
                }
                true
            }.getOrDefault(false)
            if (ok) return
        }
        view.performHapticFeedback(fallbackConstant)
    }

    /** Progressive crisp detent scaled by [intensity] in 0f..1f for graphs and charts. */
    fun graphFeel(view: View, intensity: Float) {
        if (!enabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastGraphMs < 20L) return
        lastGraphMs = now
        ensureInitialized(view.context)
        val idx = (intensity.coerceIn(0f, 1f) * 15f).toInt().coerceIn(0, 15)
        playPrimitive(view, effGraphBuckets?.getOrNull(idx), HapticFeedbackConstants.CLOCK_TICK)
    }

    /** Crisp tactile lock-on when grabbing or placing a curve point. */
    fun pointGrab(view: View) {
        if (!enabled) return
        ensureInitialized(view.context)
        playPrimitive(view, effClick, HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /** Crisp tactile stop at 0% / 100% graph boundaries. */
    fun boundaryStop(view: View) {
        if (!enabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastGraphMs < 38L) return
        lastGraphMs = now
        ensureInitialized(view.context)
        playPrimitive(view, effClick, HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /** Crisp detent when crossing 25%, 50%, or 75% grid lines. */
    fun gridMilestone(view: View, normalizedY: Float) {
        if (!enabled) return
        ensureInitialized(view.context)
        playPrimitive(view, effTick, HapticFeedbackConstants.CLOCK_TICK)
    }

    /** Snappy, instant tactile click for switches and toggles. */
    fun switchToggle(view: View, checked: Boolean) {
        if (!enabled) return
        ensureInitialized(view.context)
        val eff = if (checked) effSwitchOn else effSwitchOff
        playPrimitive(view, eff, HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /** Instant crisp mechanical click when tapping a bottom navigation page tab. */
    fun tabTap(view: View) {
        if (!enabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastTickMs < 35L) return
        lastTickMs = now
        ensureInitialized(view.context)
        playPrimitive(view, effTabTap, HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /** Directional crisp click when swiping/gliding between pages. */
    fun pageGlide(view: View, forward: Boolean) {
        if (!enabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastTickMs < 45L) return
        lastTickMs = now
        ensureInitialized(view.context)
        val eff = if (forward) effPageForward else effPageBack
        playPrimitive(view, eff, HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /** Progressive crisp detent for sliders and steppers. */
    fun sliderDetent(view: View, fraction: Float) {
        if (!enabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastTickMs < 22L) return
        lastTickMs = now
        ensureInitialized(view.context)
        val idx = (fraction.coerceIn(0f, 1f) * 15f).toInt().coerceIn(0, 15)
        playPrimitive(view, effGraphBuckets?.getOrNull(idx), HapticFeedbackConstants.CLOCK_TICK)
    }

    /** Crisp tactile tick for chips, steppers, segmented controls, and presets. */
    fun tick(view: View) {
        if (!enabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastTickMs < 22L) return
        lastTickMs = now
        ensureInitialized(view.context)
        playPrimitive(view, effLowTick, HapticFeedbackConstants.CLOCK_TICK)
    }

    /** Sharp, decisive click for buttons, cards, and actions. */
    fun click(view: View) {
        if (!enabled) return
        ensureInitialized(view.context)
        playPrimitive(view, effClick, HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /** Crisp double-impulse confirmation for Apply in Settings, Apply Curves, Icon Pick, and ESC Ready. */
    fun confirm(view: View) {
        if (!enabled) return
        ensureInitialized(view.context)
        val fallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        playPrimitive(view, effConfirm, fallback)
    }

    /** Crisp descending click for discarding edits, reset actions, or errors. */
    fun reject(view: View) {
        if (!enabled) return
        ensureInitialized(view.context)
        val fallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        playPrimitive(view, effReject, fallback)
    }
}
