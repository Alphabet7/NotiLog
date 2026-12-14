package com.cobralink.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.cobralink.app.ble.BleTraceEntry
import com.cobralink.app.ble.TraceDirection
import com.cobralink.app.storage.PublicStorageHelper
import com.cobralink.app.ui.theme.CobraColors

@Composable
fun ConsoleScreen(viewModel: CobraLinkViewModel) {
    val entries by viewModel.traceEntries.collectAsState()
    val context = LocalContext.current
    val view = LocalView.current
    var filterMode by remember { mutableIntStateOf(0) } // 0=All, 1=TX/RX, 2=Warn/Err
    var autoScroll by remember { mutableStateOf(true) }

    val filtered = remember(entries, filterMode) {
        when (filterMode) {
            1 -> entries.filter { it.direction == TraceDirection.TX || it.direction == TraceDirection.RX }
            2 -> entries.filter { it.direction == TraceDirection.WARN || it.direction == TraceDirection.ERROR }
            else -> entries
        }
    }

    val listState = rememberLazyListState()
    com.prabhjot.core.ui.ScrollToTopOnBack(listState, enabled = LocalPageBackEnabled.current)
    LaunchedEffect(filtered.size, autoScroll) {
        if (autoScroll && filtered.isNotEmpty()) {
            listState.animateScrollToItem(filtered.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CobraColors.Background)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "BLE Packet Console",
                    color = CobraColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${filtered.size} / ${entries.size} events",
                    fontFamily = FontFamily.Monospace,
                    color = CobraColors.TextSecondary,
                    fontSize = 10.sp
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(onClick = {
                    CobraHaptics.confirm(view)
                    viewModel.saveDiagnosticReportToDownloads()
                }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.SaveAlt, contentDescription = "Save debug report", tint = CobraColors.CobraGreen, modifier = Modifier.size(19.dp))
                }
                IconButton(
                    onClick = {
                        CobraHaptics.click(view)
                        if (!PublicStorageHelper.openCobraLinkDownloadsFolder(context)) {
                            viewModel.postBanner("Open Files > Downloads > CobraLink")
                        }
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = "Open Downloads/CobraLink", tint = CobraColors.Amber, modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = {
                    CobraHaptics.reject(view)
                    viewModel.clearTrace()
                }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Clear trace", tint = CobraColors.Danger, modifier = Modifier.size(19.dp))
                }
            }
        }

        // 1-tap Diagnostic Copy & Share
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = {
                    CobraHaptics.confirm(view)
                    val report = viewModel.buildFullDiagnosticReport()
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("CobraLink Debug Report", report))
                    viewModel.postBanner("Copied debug report (${entries.size} events)")
                },
                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CobraColors.CobraGreen,
                    contentColor = CobraColors.OnPrimary
                )
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy Debug Report", fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    CobraHaptics.click(view)
                    val file = viewModel.createDiagnosticReportFile()
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, file.name)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(sendIntent, "Share Debug Report (.txt)"))
                },
                modifier = Modifier.heightIn(min = 44.dp),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(17.dp), tint = CobraColors.InfoBlue)
                Spacer(Modifier.width(6.dp))
                Text("Share .txt", fontSize = 13.sp, color = CobraColors.InfoBlue, maxLines = 1)
            }
        }

        // Compact Filter Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ConsolePill("All", filterMode == 0, CobraColors.CobraGreen) { CobraHaptics.tick(view); filterMode = 0 }
                ConsolePill("TX/RX", filterMode == 1, CobraColors.InfoBlue) { CobraHaptics.tick(view); filterMode = 1 }
                ConsolePill("Warn/Err", filterMode == 2, CobraColors.Amber) { CobraHaptics.tick(view); filterMode = 2 }
            }
            ConsolePill("Auto-Scroll", autoScroll, CobraColors.CobraGreen) {
                autoScroll = !autoScroll
                CobraHaptics.switchToggle(view, autoScroll)
            }
        }

        if (filtered.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CobraColors.Surface, RoundedCornerShape(10.dp))
                    .border(1.dp, CobraColors.Border, RoundedCornerShape(10.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("No matching BLE events", color = CobraColors.TextSecondary, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Connect to your Cobra 5HV B-Link to inspect TX/RX frames in real time.",
                    color = CobraColors.TextMuted,
                    fontSize = 11.sp
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .background(CobraColors.SurfaceDeep, RoundedCornerShape(10.dp))
                    .border(1.dp, CobraColors.Border, RoundedCornerShape(10.dp)),
                contentPadding = PaddingValues(6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                items(filtered, key = { it.id }) { entry ->
                    TraceRow(entry)
                }
            }
        }
    }
}

@Composable
private fun ConsolePill(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else CobraColors.Surface)
            .border(1.dp, if (selected) accent.copy(alpha = 0.75f) else CobraColors.Border, RoundedCornerShape(9.dp))
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else CobraColors.TextSecondary
        )
    }
}

@Composable
private fun TraceRow(entry: BleTraceEntry) {
    val badgeColor = when (entry.direction) {
        TraceDirection.TX -> CobraColors.InfoBlue
        TraceDirection.RX -> CobraColors.CobraGreen
        TraceDirection.INFO -> CobraColors.TextSecondary
        TraceDirection.WARN -> CobraColors.Amber
        TraceDirection.ERROR -> CobraColors.Danger
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CobraColors.Surface.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
            .padding(horizontal = 7.dp, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = entry.formattedTime(),
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                color = CobraColors.TextMuted
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = entry.direction.name,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                color = badgeColor
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = "[${entry.channel}]",
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                color = CobraColors.TextSecondary
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = entry.label,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = CobraColors.TextPrimary,
                maxLines = 1
            )
        }
        Text(
            text = entry.detail,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            lineHeight = 13.sp,
            color = if (entry.direction == TraceDirection.ERROR) CobraColors.Danger else CobraColors.TextSecondary
        )
    }
}
