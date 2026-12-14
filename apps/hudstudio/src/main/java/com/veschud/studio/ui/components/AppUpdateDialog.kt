package com.veschud.studio.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veschud.studio.BuildConfig
import com.veschud.studio.ui.theme.LocalStudioColors
import com.veschud.studio.update.UpdateNotificationManager
import com.veschud.studio.viewmodel.AppUpdateUiState
import java.util.Locale

@Composable
fun AppUpdateDialog(
    update: AppUpdateUiState,
    onCheckAgain: () -> Unit,
    onDownloadAndInstall: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalStudioColors.current
    val context = LocalContext.current
    val latest = update.latest
    var fastDevMode by remember { mutableStateOf(UpdateNotificationManager.isFastPollEnabled(context)) }

    AlertDialog(
        onDismissRequest = { if (!update.downloading) onDismiss() },
        containerColor = colors.bgCard,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.SystemUpdate,
                    contentDescription = null,
                    tint = if (update.available) colors.good else colors.accentPrimary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = if (update.available && latest != null) {
                        "Update Available: v${latest.versionName}"
                    } else {
                        "VESC HUD Studio Updates"
                    },
                    color = colors.textMain,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Installed: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                    color = colors.textMuted,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )

                if (latest != null && latest.versionName.isNotBlank()) {
                    Text(
                        text = "Latest online: v${latest.versionName} (build ${latest.versionCode})",
                        color = if (update.available) colors.good else colors.textMain,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (latest.notes.isNotBlank()) {
                        Surface(
                            color = colors.bgDeep,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.75.dp, colors.borderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "WHAT'S NEW",
                                    color = colors.accentPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.8.sp
                                )
                                Text(
                                    text = latest.notes,
                                    color = colors.textMain,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )
                            }
                        }
                    }
                }

                if (update.checking) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.accentPrimary,
                        trackColor = colors.bgDeep
                    )
                    Text(
                        text = "Checking for latest build…",
                        color = colors.textMuted,
                        fontSize = 12.sp
                    )
                }

                if (update.downloading) {
                    val pct = (update.downloadProgress * 100f).toInt().coerceIn(0, 100)
                    if (update.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { update.downloadProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.good,
                            trackColor = colors.bgDeep
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.good,
                            trackColor = colors.bgDeep
                        )
                    }
                    val dlMb = update.downloadedBytes / 1_048_576.0
                    val totMb = update.totalBytes / 1_048_576.0
                    Text(
                        text = if (update.totalBytes > 0L) {
                            String.format(Locale.US, "Downloading APK… %d%% (%.1f / %.1f MB)", pct, dlMb, totMb)
                        } else {
                            String.format(Locale.US, "Downloading APK… %.1f MB", dlMb)
                        },
                        color = colors.good,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }

                update.statusMessage?.let { msg ->
                    Text(
                        text = msg,
                        color = colors.textMuted,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }

                update.error?.let { err ->
                    Text(
                        text = err,
                        color = colors.bad,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }

                Surface(
                    color = colors.bgDeep,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.75.dp, colors.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Background Alerts: ${if (fastDevMode) "15m Active Dev" else "6h Battery Saver"}",
                                color = colors.textMain,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "App also checks automatically on every launch",
                                color = colors.textMuted,
                                fontSize = 10.5.sp
                            )
                        }
                        Switch(
                            checked = fastDevMode,
                            onCheckedChange = { enabled ->
                                fastDevMode = enabled
                                UpdateNotificationManager.setFastPollEnabled(context, enabled)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF041409),
                                checkedTrackColor = colors.good
                            )
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (update.available && latest != null) {
                Button(
                    onClick = onDownloadAndInstall,
                    enabled = !update.downloading && !update.checking,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.good,
                        contentColor = Color(0xFF041409)
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (update.downloading) "Downloading…" else "Download & Install",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.5.sp
                    )
                }
            } else {
                TextButton(
                    onClick = onCheckAgain,
                    enabled = !update.checking && !update.downloading
                ) {
                    Text(
                        text = if (update.checking) "Checking…" else "Check Again",
                        color = colors.accentPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !update.downloading
            ) {
                Text("Close", color = colors.textMuted)
            }
        }
    )
}
