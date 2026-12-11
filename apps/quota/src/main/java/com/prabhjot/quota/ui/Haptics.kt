package com.prabhjot.quota.ui

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/**
 * Pixel-quality haptics: uses the platform's named effects (Confirm, Reject, segment ticks...),
 * which the Pixel's actuator renders as crisp clicks rather than buzzes. Can be switched off in Settings.
 */
class Haptics(private val view: View, private val enabled: () -> Boolean) {
    private fun play(constant: Int) {
        if (enabled()) view.performHapticFeedback(constant)
    }

    /** Light tap: opening a card, a menu, a sheet. */
    fun tap() = play(HapticFeedbackConstants.CONTEXT_CLICK)

    /** Something finished well: refreshed, connected. */
    fun confirm() = play(HapticFeedbackConstants.CONFIRM)

    /** Something failed or was removed. */
    fun reject() = play(HapticFeedbackConstants.REJECT)

    /** Choosing one option of a segmented group. */
    fun segment() = play(HapticFeedbackConstants.SEGMENT_TICK)

    /** Each step of a slider. */
    fun tick() = play(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK)

    fun toggle(on: Boolean) = play(if (on) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF)

    /** Pull-to-refresh pulled far enough / predictive back committed. */
    fun threshold() = play(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE)

    fun longPress() = play(HapticFeedbackConstants.LONG_PRESS)
}

val LocalHaptics = compositionLocalOf<Haptics?> { null }

@Composable
fun rememberHaptics(enabled: () -> Boolean): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view, enabled) }
}

/** The app-wide instance (provided in MainActivity). */
@Composable
fun haptics(): Haptics = LocalHaptics.current ?: rememberHaptics { true }
