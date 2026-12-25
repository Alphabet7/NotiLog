package com.prabhjot.notilog

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.prabhjot.notilog.learn.AboutViewModel
import com.prabhjot.notilog.ui.NotiLogApp
import com.prabhjot.core.ui.AppTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val about: AboutViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent.getBooleanExtra("demo", false)) about.seedDemo()
        setContent {
            AppTheme { NotiLogApp(vm, about) }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
        about.onResume()
    }
}
