package com.veschud.studio

import android.app.Application
import com.veschud.studio.engine.StudioAppPresence
import com.veschud.studio.update.UpdateNotificationManager

/**
 * Application entry point registering [StudioAppPresence] and scheduling periodic
 * background OTA update checks before any Activity lifecycle callback runs.
 */
class VescHudApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        StudioAppPresence.register(this)
        UpdateNotificationManager.schedulePeriodicChecks(this)
    }
}
