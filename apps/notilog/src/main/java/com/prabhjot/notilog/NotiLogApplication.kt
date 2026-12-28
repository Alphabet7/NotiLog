package com.prabhjot.notilog

import android.app.Application
import androidx.work.Configuration

/** Background jobs ("About me") are set up when first used, not every time the app or the logger starts. */
class NotiLogApplication : Application(), Configuration.Provider {
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()
}
