package com.veschud.studio

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.veschud.studio.ui.StudioMainScreen
import com.veschud.studio.ui.theme.VescHudStudioTheme
import com.veschud.studio.update.UpdateNotificationManager
import com.veschud.studio.viewmodel.HudStudioViewModel

class MainActivity : ComponentActivity() {

    private val studioViewModel: HudStudioViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        handleIncomingIntent(intent)

        setContent {
            val uiState by studioViewModel.uiState.collectAsStateWithLifecycle()
            @OptIn(androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi::class)
            val windowSizeClass = calculateWindowSizeClass(this)

            VescHudStudioTheme(config = uiState.config) {
                StudioMainScreen(
                    viewModel = studioViewModel,
                    windowSizeClass = windowSizeClass
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri ->
                val scheme = uri.scheme?.lowercase()
                val safeUri = when (scheme) {
                    "content" -> true
                    "file" -> {
                        val rawPath = uri.path
                        if (rawPath.isNullOrBlank()) {
                            false
                        } else {
                            runCatching {
                                val targetCanon = java.io.File(rawPath).canonicalPath
                                val appDataCanon = java.io.File(applicationInfo.dataDir).canonicalPath
                                !targetCanon.startsWith(appDataCanon)
                            }.getOrDefault(false)
                        }
                    }
                    else -> false
                }
                if (safeUri) {
                    studioViewModel.loadCsvFromUri(uri)
                }
            }
        }
        val tabExtraInt = intent.getIntExtra("select_tab", -1)
        val tabExtraStr = intent.getStringExtra("select_tab")?.trim()?.lowercase()
        val resolvedTab = when {
            tabExtraInt in 0..3 -> tabExtraInt
            tabExtraStr == "style" || tabExtraStr == "design" || tabExtraStr == "0" -> 0
            tabExtraStr == "physics" || tabExtraStr == "calib" || tabExtraStr == "calibration" || tabExtraStr == "sync" || tabExtraStr == "1" -> 1
            tabExtraStr == "export" || tabExtraStr == "2" -> 2
            tabExtraStr == "settings" || tabExtraStr == "3" -> 3
            else -> -1
        }
        if (resolvedTab in 0..3) {
            studioViewModel.setSelectedTab(resolvedTab)
        }
        val openUpdateDialog = intent.getBooleanExtra(UpdateNotificationManager.EXTRA_OPEN_UPDATE_DIALOG, false) ||
            intent.getStringExtra(UpdateNotificationManager.EXTRA_OPEN_UPDATE_DIALOG)?.equals("true", ignoreCase = true) == true
        if (openUpdateDialog) {
            UpdateNotificationManager.clearUpdateNotification(this)
            studioViewModel.openUpdateDialog()
        }
        // Automation / test-only intent extras are strictly restricted to debug builds
        if (BuildConfig.DEBUG) {
            val themeExtra = intent.getStringExtra("set_theme_mode")
            if (!themeExtra.isNullOrBlank()) {
                val mode = com.veschud.studio.model.AppThemeMode.entries.firstOrNull {
                    it.name.equals(themeExtra, ignoreCase = true)
                }
                if (mode != null) {
                    studioViewModel.updateConfig { it.copy(appThemeMode = mode) }
                }
            }
            val backdropExtra = intent.getStringExtra("set_backdrop")?.trim()?.lowercase()
            if (backdropExtra == "green" || backdropExtra == "none") {
                studioViewModel.updateConfig { it.copy(previewBackdrop = backdropExtra, exportBgMode = backdropExtra) }
            }
            val triggerExport = intent.getBooleanExtra("trigger_quick_export", false) ||
                intent.getStringExtra("trigger_quick_export")?.equals("true", ignoreCase = true) == true
            if (triggerExport) {
                studioViewModel.startExport(quick2SecSample = true)
            }
        }
    }
}
