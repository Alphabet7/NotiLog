package com.veschud.studio.engine

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tracks whether any UI activity of the app is currently visible in the foreground.
 * Used to send a high-priority system completion notification when an export finishes
 * while the user is away from the app.
 */
object StudioAppPresence {
    private val initialized = AtomicBoolean(false)
    private val startedActivities = AtomicInteger(0)

    val isInForeground: Boolean
        get() = startedActivities.get() > 0

    fun register(application: Application) {
        if (!initialized.compareAndSet(false, true)) return
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities.incrementAndGet()
            }

            override fun onActivityStopped(activity: Activity) {
                val next = startedActivities.decrementAndGet()
                if (next < 0) startedActivities.set(0)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
