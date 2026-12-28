package com.prabhjot.notilog

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.core.ui.AppTheme
import com.prabhjot.notilog.learn.AboutViewModel
import com.prabhjot.notilog.ui.LockScreen
import com.prabhjot.notilog.ui.NotiLogApp

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val about: AboutViewModel by viewModels()
    private lateinit var lock: AppLock

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lock = AppLock(this)
        // The app switcher shows a blank card instead of your messages. Normal screenshots still work.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
        if (intent.getBooleanExtra("demo", false)) about.seedDemo()
        setContent {
            AppTheme {
                val locked by lock.locked.collectAsStateWithLifecycle()
                if (locked) LockScreen(onUnlock = { lock.unlock() }) else NotiLogApp(vm, about, lock)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        lock.onStart()
    }

    override fun onResume() {
        super.onResume()
        lock.unlock(tapped = false)
        vm.onResume()
        about.onResume()
    }

    override fun onStop() {
        lock.onStop()
        super.onStop()
    }
}
