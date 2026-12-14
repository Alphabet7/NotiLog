package com.veschud.studio.ui.components

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veschud.studio.BuildConfig
import com.veschud.studio.model.AppThemeMode
import com.veschud.studio.model.HudStudioConfig
import com.veschud.studio.ui.theme.LocalStudioColors
import com.veschud.studio.update.UpdateNotificationManager
import com.veschud.studio.viewmodel.HudStudioUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsStudioPanel(
    uiState: HudStudioUiState,
    onUpdateConfig: (rebuildTimeline: Boolean, (HudStudioConfig) -> HudStudioConfig) -> Unit,
    onFlushAutoSave: () -> Unit,
    onLoadSample72V: () -> Unit,
    onLoadCanyonRegen: () -> Unit,
    onResetAllSettings: () -> Unit,
    onOpenAbout: () -> Unit = {},
    onOpenUpdate: () -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = LocalStudioColors.current
    val haptics = LocalStudioHaptics.current
    val context = LocalContext.current
    val config = uiState.config

    var perfPrefsExpanded by remember { mutableStateOf(false) }
    var demosMaintenanceExpanded by remember { mutableStateOf(false) }
    var showChromeAccentPicker by remember { mutableStateOf(false) }
    var showResetConfirmDialog by remember { mutableStateOf(false) }
    var updateAlertsEnabled by remember { mutableStateOf(UpdateNotificationManager.isEnabled(context)) }

    fun hapticTap() {
        haptics.click()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 0. Studio Experience Mode (Simple Clean UI by default vs Pro Mode)
        StudioGroupedSection(
            title = "Interface Complexity",
            accentColor = if (config.advancedMode) colors.accentSecondary else colors.good,
            trailingHint = if (config.advancedMode) "Pro Mode" else "Simple"
        ) {
            StudioToggleRow(
                title = "Pro / Advanced Controls",
                subtitle = "Unlocks 12-row telemetry breakdowns, drivetrain calibration, custom encoder settings & live system diagnostics",
                checked = config.advancedMode,
                onCheckedChange = { enabled ->
                    haptics.toggle(enabled)
                    onUpdateConfig(false) { it.copy(advancedMode = enabled) }
                }
            )
        }

        // 1. Appearance & Material You
        StudioGroupedSection(
            title = "Appearance & Material You",
            accentColor = colors.accentPrimary,
            trailingHint = config.appThemeMode.label
        ) {
            Text("Theme Mode", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textMuted)
            StudioSegmentedControl(
                options = listOf("Dark", "Light", "System"),
                selectedIndex = AppThemeMode.entries.indexOf(config.appThemeMode).coerceAtLeast(0),
                onSelectIndex = { idx ->
                    hapticTap()
                    val m = AppThemeMode.entries[idx]
                    onUpdateConfig(false) { it.copy(appThemeMode = m) }
                }
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                StudioToggleRow(
                    title = "Material You Dynamic Color",
                    subtitle = "Adapts chrome accents to your wallpaper",
                    checked = config.useDynamicColor,
                    onCheckedChange = { c ->
                        hapticTap()
                        onUpdateConfig(false) { it.copy(useDynamicColor = c) }
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showChromeAccentPicker = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(13.dp)
                            .clip(CircleShape)
                            .background(colors.accentPrimary)
                            .border(0.75.dp, Color.White, CircleShape)
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Custom App Accent", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                }
                if (config.uiAccentOverrideArgb != null) {
                    OutlinedButton(
                        onClick = {
                            hapticTap()
                            onUpdateConfig(false) { it.copy(uiAccentOverrideArgb = null) }
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = "Reset Accent", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // 2. Display Scaling, Playback & Haptics
        ProgressiveSectionCard(
            title = "Display, Playback & Haptics",
            summary = "UI ${String.format(Locale.US, "%.2fx", config.uiScaleFactor)} • Preview ${if (config.previewRenderQuality >= 2) "120Hz" else "60Hz"} • ${if (config.enableHaptics) "Haptics On" else "Muted"}",
            expanded = perfPrefsExpanded,
            onToggle = { perfPrefsExpanded = !perfPrefsExpanded }
        ) {
            StudioToggleRow(
                title = "Expressive Material Motion Springs",
                subtitle = "Smooth state & color transitions across tabs",
                checked = config.enableUiAnimations,
                onCheckedChange = { c -> onUpdateConfig(false) { it.copy(enableUiAnimations = c) } }
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                StudioToggleRow(
                    title = "Fast-Scroll Motion Blur",
                    subtitle = "Directional vertical Gaussian blur with boosted fling speed",
                    checked = config.enableScrollMotionBlur,
                    onCheckedChange = { c -> onUpdateConfig(false) { it.copy(enableScrollMotionBlur = c) } }
                )
                if (config.enableScrollMotionBlur) {
                    ExpressiveSliderRow(
                        title = "Motion Blur Intensity",
                        valueBadge = "${config.scrollMotionBlurPct}%",
                        value = config.scrollMotionBlurPct.toFloat(),
                        valueRange = 0f..200f,
                        onValueChange = { v ->
                            val stepped = ((v / 5f).toInt() * 5).coerceIn(0, 200)
                            onUpdateConfig(false) { it.copy(scrollMotionBlurPct = stepped) }
                        }
                    )
                }
            }

            ExpressiveSliderRow(
                title = "Interface UI Scale",
                valueBadge = String.format(Locale.US, "%.2fx", config.uiScaleFactor),
                value = config.uiScaleFactor,
                valueRange = 0.90f..1.15f,
                onValueChange = { v ->
                    val stepped = ((v * 20f).toInt() / 20f).coerceIn(0.90f, 1.15f)
                    onUpdateConfig(false) { it.copy(uiScaleFactor = stepped) }
                }
            )

            StudioToggleRow(
                title = "Compact Interface Density",
                subtitle = "Reduces panel padding for dense data monitoring",
                checked = config.compactDensity,
                onCheckedChange = { c -> onUpdateConfig(false) { it.copy(compactDensity = c) } }
            )

            Text("Live Preview Refresh Rate", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.textMuted)
            StudioSegmentedControl(
                options = listOf("Balanced 60Hz", "Ultra 120Hz"),
                selectedIndex = if (config.previewRenderQuality >= 2) 1 else 0,
                onSelectIndex = { idx ->
                    onUpdateConfig(false) { it.copy(previewRenderQuality = if (idx == 1) 2 else 1) }
                }
            )

            StudioToggleRow(
                title = "Tactile Haptic Feedback",
                subtitle = "Vibrations for play/pause, sliders, buttons & export alerts",
                checked = config.enableHaptics,
                onCheckedChange = { c ->
                    onUpdateConfig(false) { it.copy(enableHaptics = c) }
                }
            )
            if (config.enableHaptics) {
                OutlinedButton(
                    onClick = { haptics.success() },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Test Haptic Pulse", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            StudioToggleRow(
                title = "Keep Screen Awake During Playback",
                subtitle = "Prevents screen timeout while reviewing telemetry",
                checked = config.keepScreenOnDuringPlayback,
                onCheckedChange = { c -> onUpdateConfig(false) { it.copy(keepScreenOnDuringPlayback = c) } }
            )

            StudioToggleRow(
                title = "Auto-Jump to Peak Pull on CSV Load",
                subtitle = "Positions playhead near peak electrical pull after importing",
                checked = config.autoJumpToPeakOnLoad,
                onCheckedChange = { c -> onUpdateConfig(false) { it.copy(autoJumpToPeakOnLoad = c) } }
            )
        }

        // 3. Project Auto-Save, Sample Rides & Reset
        ProgressiveSectionCard(
            title = "Project Auto-Save, Samples & Reset",
            summary = if (uiState.lastAutoSavedMs > 0L) {
                "Auto-saved ${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(uiState.lastAutoSavedMs))} • ${uiState.stats.activeFileName}"
            } else {
                uiState.stats.activeFileName
            },
            expanded = demosMaintenanceExpanded,
            onToggle = { demosMaintenanceExpanded = !demosMaintenanceExpanded }
        ) {
            val savedStr = remember(uiState.lastAutoSavedMs) {
                if (uiState.lastAutoSavedMs > 0L) {
                    SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(Date(uiState.lastAutoSavedMs))
                } else {
                    "Active session"
                }
            }
            CleanMetricRow("Last Saved State", savedStr)
            CleanMetricRow("Active CSV Log", uiState.stats.activeFileName, monospaceValue = false)
            CleanMetricRow(
                "Reference Video",
                uiState.referenceVideo?.displayName ?: "None linked",
                monospaceValue = false
            )
            OutlinedButton(
                onClick = {
                    hapticTap()
                    onFlushAutoSave()
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save Project Snapshot Now", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }

            HairlineDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { hapticTap(); onLoadSample72V() },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Load 72V Pull", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = { hapticTap(); onLoadCanyonRegen() },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Load 84V Canyon", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }

            OutlinedButton(
                onClick = { showResetConfirmDialog = true },
                border = BorderStroke(1.dp, colors.bad.copy(alpha = 0.65f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.RestartAlt, contentDescription = null, tint = colors.bad, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Reset All Studio Settings", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = colors.bad)
            }

            if (config.advancedMode) {
                HairlineDivider()

                Surface(
                    color = colors.bgDeep,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.75.dp, colors.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(bottom = 4.dp)
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null, tint = colors.accentPrimary, modifier = Modifier.size(15.dp))
                            Text("Hardware & Build Profile", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.accentPrimary)
                        }
                        CleanMetricRow("Application", "VESC HUD Studio v${BuildConfig.VERSION_NAME}", monospaceValue = false)
                        CleanMetricRow("Device", "${Build.MANUFACTURER} ${Build.MODEL}", monospaceValue = false)
                        CleanMetricRow("Android OS", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                        CleanMetricRow("Supported ABIs", Build.SUPPORTED_ABIS.joinToString(", "))
                    }
                }
            }
        }

        // 4. About, Creator Credits & Donate
        StudioGroupedSection(
            title = "About & Support",
            accentColor = colors.accentSecondary,
            trailingHint = "v${BuildConfig.VERSION_NAME}"
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Text(
                    text = "CREATED BY",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.sp,
                    color = colors.accentSecondary
                )
                CreatorCreditBadgeRow()
                Text(
                    text = "High-speed VESC telemetry parser, compositing stage & HEVC/Alpha exporter.",
                    fontSize = 11.sp,
                    color = colors.textMuted
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        hapticTap()
                        onOpenAbout()
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("About Page", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }

                Button(
                    onClick = {
                        haptics.success()
                        openDonatePayPalUrl(context)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF0070BA),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Favorite, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Donate", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                }
            }

            OutlinedButton(
                onClick = {
                    hapticTap()
                    onOpenUpdate()
                },
                border = BorderStroke(
                    0.85.dp,
                    if (uiState.update.available) colors.good else colors.accentPrimary.copy(alpha = 0.6f)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.SystemUpdate,
                    contentDescription = null,
                    tint = if (uiState.update.available) colors.good else colors.accentPrimary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (uiState.update.available && !uiState.update.latest?.versionName.isNullOrBlank()) {
                        "Update Available: v${uiState.update.latest?.versionName}"
                    } else {
                        "Check for App Updates (v${BuildConfig.VERSION_NAME})"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (uiState.update.available) colors.good else colors.textMain
                )
            }

            StudioToggleRow(
                title = "Update Alerts",
                subtitle = "Checks every 6h (Battery Saver) or 15m (Active Dev) and alerts you when a new build is pushed",
                checked = updateAlertsEnabled,
                onCheckedChange = { enabled ->
                    haptics.toggle(enabled)
                    updateAlertsEnabled = enabled
                    UpdateNotificationManager.setEnabled(context, enabled)
                    if (enabled) {
                        onRequestNotificationPermission()
                    }
                }
            )
        }
    }

    if (showChromeAccentPicker) {
        StudioColorPickerDialog(
            title = "Custom App Chrome Accent",
            initialArgb = config.uiAccentOverrideArgb ?: 0xFFD63EE8.toInt(),
            onDismiss = { showChromeAccentPicker = false },
            onSelectColor = { argb ->
                onUpdateConfig(false) { it.copy(uiAccentOverrideArgb = argb) }
                showChromeAccentPicker = false
            }
        )
    }

    if (showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
            containerColor = colors.bgCard,
            title = { Text("Reset Studio Preferences?", fontWeight = FontWeight.Bold, color = colors.textMain) },
            text = {
                Text(
                    "Restores visual styles, pack physics, export presets/options, and app chrome settings to defaults. Your exported files and current CSV stay untouched.",
                    fontSize = 13.sp,
                    color = colors.textMuted
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showResetConfirmDialog = false
                    onResetAllSettings()
                }) {
                    Text("Reset Defaults", color = colors.bad, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirmDialog = false }) {
                    Text("Cancel", color = colors.textMain)
                }
            }
        )
    }
}
