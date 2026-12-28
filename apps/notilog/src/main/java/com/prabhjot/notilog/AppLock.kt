package com.prabhjot.notilog

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.activity.ComponentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Optional lock: fingerprint, face or the phone's own PIN before the log is shown. Off by default.
 * Logging itself keeps running while locked. A new process always starts locked.
 */
class AppLock(private val activity: ComponentActivity) {
    private val prefs = activity.getSharedPreferences("lock", Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean("on", false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _locked = MutableStateFlow(_enabled.value && !recentlyOpen())
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    private var asking: CancellationSignal? = null
    private var declined = false // you backed out: wait for a tap on Unlock instead of asking in a loop

    fun onStart() {
        if (_enabled.value && !recentlyOpen()) _locked.value = true
    }

    fun onStop() {
        if (_enabled.value && !_locked.value) leftAt = SystemClock.elapsedRealtime()
        if (asking == null) declined = false // really left the app (not just Android's PIN screen on top)
    }

    /** Shows Android's own unlock sheet: by itself when the app opens, or when you tap Unlock. */
    fun unlock(tapped: Boolean = true) {
        if (!_locked.value || asking != null || (declined && !tapped)) return
        if (!phoneHasLock()) { opened(); return } // the phone's screen lock was removed: nothing to check against
        ask("Unlock NotiLog", onFail = {}) { opened() }
    }

    /** Turning it on or off both need you, so nobody else can switch it off. */
    fun toggle(message: (String) -> Unit) {
        if (!phoneHasLock()) { message("Set a screen lock on your phone first"); return }
        val turnOn = !_enabled.value
        ask(if (turnOn) "Turn on app lock" else "Turn off app lock", onFail = message) {
            prefs.edit().putBoolean("on", turnOn).apply()
            _enabled.value = turnOn
            opened()
            message(if (turnOn) "App lock is on" else "App lock is off")
        }
    }

    private fun opened() {
        leftAt = SystemClock.elapsedRealtime()
        _locked.value = false
    }

    private fun phoneHasLock() = activity.getSystemService(KeyguardManager::class.java).isDeviceSecure

    private fun ask(title: String, onFail: (String) -> Unit, onOk: () -> Unit) {
        val cancel = CancellationSignal().also { asking = it }
        BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
            .build()
            .authenticate(cancel, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { asking = null; onOk() }
                override fun onAuthenticationError(code: Int, text: CharSequence?) {
                    asking = null
                    if (code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED) declined = true
                    if (code != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED && code != BiometricPrompt.BIOMETRIC_ERROR_CANCELED) onFail(text?.toString() ?: "Couldn't check it was you")
                }
            })
    }

    companion object {
        /** Quick app switches don't ask again. */
        private const val GRACE_MS = 30_000L
        private var leftAt = 0L // per process, so a fresh start is always locked
        private fun recentlyOpen() = leftAt != 0L && SystemClock.elapsedRealtime() - leftAt < GRACE_MS
    }
}
