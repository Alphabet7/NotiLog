package com.prabhjot.notilog

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.prabhjot.notilog.ui.NotiLogApp
import com.prabhjot.notilog.ui.theme.NotiLogTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NotiLogTheme { NotiLogApp(vm) }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }
}
