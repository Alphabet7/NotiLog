package com.prabhjot.lipo

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.core.ui.AppTheme
import com.prabhjot.core.ui.Motion

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private val openPack = mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        openPack.value = savedInstanceState?.getLong("open", -1)?.takeIf { it >= 0 }
        if (intent.getBooleanExtra("demo", false)) vm.demo()
        if (savedInstanceState == null) handle(intent)
        Checker.schedule(applicationContext)
        setContent {
            AppTheme {
                val packs by vm.packs.collectAsStateWithLifecycle()
                val busy by vm.busy.collectAsStateWithLifecycle()
                val add by vm.add.collectAsStateWithLifecycle()
                val homeList = rememberLazyListState()
                val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                val open = openPack.value?.takeIf { id -> packs == null || packs.orEmpty().any { it.id == id } }
                // Surface, not Box: it also sets the text color, so text stays readable in dark mode.
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    AnimatedContent(
                        targetState = open,
                        transitionSpec = { (fadeIn(Motion.smooth()) + scaleIn(Motion.smooth(), initialScale = 0.96f)) togetherWith fadeOut(Motion.smooth()) },
                        label = "screen",
                    ) { id ->
                        if (id == null) {
                            HomeScreen(packs, busy, homeList, onOpen = { openPack.value = it }, onAdd = { vm.openAdd() }, onRefresh = vm::refresh)
                        } else {
                            BackHandler(enabled = open != null) { openPack.value = null }
                            packs?.firstOrNull { it.id == id }?.let { p ->
                                DetailScreen(p, onBack = { openPack.value = null }, onTarget = { vm.setTarget(p.id, it) }, onRemove = { openPack.value = null; vm.remove(p.id) })
                            }
                        }
                    }
                    (add as? AddState.Open)?.let { AddDialog(it, onEdit = vm::editAdd, onSubmit = vm::submitAdd, onDismiss = vm::closeAdd) }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.onOpen()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong("open", openPack.value ?: -1)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** A tapped alert opens its pack; a link shared from Chrome is added straight away. */
    private fun handle(intent: Intent) {
        intent.getLongExtra("pack", -1).takeIf { it >= 0 }?.let { openPack.value = it }
        if (intent.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            openPack.value = null
            vm.submitAdd(text)
        }
    }
}
