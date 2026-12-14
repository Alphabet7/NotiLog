package com.cobralink.app.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.cobralink.app.ble.BleConnectionState
import com.cobralink.app.decoder.GearingConfig
import com.cobralink.app.decoder.ParsedLogSession
import com.cobralink.app.decoder.RunComparisonSummary
import com.cobralink.app.decoder.TelemetryAnalytics
import com.cobralink.app.protocol.SessionHeaderInfo
import com.cobralink.app.storage.PublicStorageHelper
import com.cobralink.app.ui.theme.CobraColors
import java.util.Locale

@Composable
fun DataLogScreen(viewModel: CobraLinkViewModel) {
    val context = LocalContext.current
    val view = LocalView.current
    val connState by viewModel.connectionState.collectAsState()
    val escSessions by viewModel.escSessions.collectAsState()
    val savedLogs by viewModel.savedLogs.collectAsState()
    val activeLog by viewModel.activeLog.collectAsState()
    val compareLog by viewModel.compareLog.collectAsState()
    val activeRaw by viewModel.activeRawBytes.collectAsState()
    val lastSavedPath by viewModel.lastSavedPublicPath.collectAsState()
    val progress by viewModel.downloadProgress.collectAsState()
    val isBusy by viewModel.isBusy.collectAsState()
    val poleCount by viewModel.poleCount.collectAsState()
    val useFahrenheit by viewModel.useFahrenheit.collectAsState()
    val useFastLarge by viewModel.useFastLargeDownload.collectAsState()
    val gearing by viewModel.gearingConfig.collectAsState()

    var showSpeedCalc by remember { mutableStateOf(false) }
    var renamingLog by remember { mutableStateOf<SavedLogMeta?>(null) }
    var chartJumpIdx by remember { mutableIntStateOf(-1) }
    var chartJumpToken by remember { mutableIntStateOf(0) }
    var enabledChannels by remember {
        mutableStateOf(TelemetryChannel.entries.filter { it.defaultEnabled }.toSet())
    }

    LaunchedEffect(activeLog?.id) {
        val log = activeLog ?: return@LaunchedEffect
        if (log.points.isNotEmpty()) {
            val maxAmps = log.stats { it.currentA }.max
            val maxRpm = log.stats { it.mechanicalRpm(poleCount) }.max
            enabledChannels = if (maxAmps < 0.5 && maxRpm < 500.0) {
                setOf(
                    TelemetryChannel.VOLTAGE,
                    TelemetryChannel.BEC,
                    TelemetryChannel.ESC_TEMP,
                    TelemetryChannel.THROTTLE
                )
            } else {
                TelemetryChannel.entries.filter { it.defaultEnabled }.toSet()
            }
        }
    }

    fun openDownloadsInExplorer() {
        val opened = PublicStorageHelper.openCobraLinkDownloadsFolder(context)
        if (!opened) {
            viewModel.postBanner("Files are saved in ${PublicStorageHelper.DISPLAY_FOLDER}/")
        }
    }

    val pageListState = androidx.compose.foundation.lazy.rememberLazyListState()
    com.prabhjot.core.ui.ScrollToTopOnBack(pageListState, enabled = LocalPageBackEnabled.current)

    LazyColumn(
        state = pageListState,
        modifier = Modifier
            .fillMaxSize()
            .background(CobraColors.Background),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Compact Header + Action Row
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PSOC Data Logs",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = CobraColors.TextPrimary
                        )
                        Text(
                            text = "Auto-saves .bin + .csv to ${PublicStorageHelper.DISPLAY_FOLDER}/",
                            fontSize = 12.sp,
                            color = CobraColors.TextSecondary,
                            maxLines = 1
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        CompactPillToggle(
                            label = if (useFastLarge) "128B Fast" else "8B Safe",
                            selected = useFastLarge,
                            accent = CobraColors.InfoBlue,
                            onClick = {
                                val next = !useFastLarge
                                CobraHaptics.switchToggle(view, next)
                                viewModel.setUseFastLargeDownload(next)
                            }
                        )
                        IconButton(
                            onClick = {
                                CobraHaptics.click(view)
                                openDownloadsInExplorer()
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = "Open Downloads/CobraLink",
                                tint = CobraColors.Amber,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            CobraHaptics.click(view)
                            viewModel.queryEscDataLogs()
                        },
                        enabled = connState == BleConnectionState.READY && !isBusy,
                        modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CobraColors.CobraGreen, contentColor = CobraColors.OnPrimary)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan ESC Logs", fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            CobraHaptics.click(view)
                            viewModel.loadDemoCobra5HvLog()
                        },
                        modifier = Modifier.heightIn(min = 46.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp), tint = CobraColors.InfoBlue)
                        Spacer(Modifier.width(4.dp))
                        Text("Demo 8S", fontSize = 14.sp, color = CobraColors.InfoBlue, maxLines = 1)
                    }
                }
            }
        }

        // Compact Saved File Path Strip
        if (lastSavedPath != null) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(CobraColors.AmberDark.copy(alpha = 0.45f))
                        .border(1.dp, CobraColors.Amber.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .clickable { openDownloadsInExplorer() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = CobraColors.Amber,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Saved: $lastSavedPath",
                        color = CobraColors.TextPrimary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Download Progress
        if (progress != null) {
            item {
                val p = progress!!
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CobraColors.Surface, RoundedCornerShape(10.dp))
                        .border(1.dp, CobraColors.CobraGreen.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = "Downloading Session #${p.sessionIndex}…",
                            color = CobraColors.CobraGreen,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "${(p.fraction * 100).toInt()}% (${p.downloadedBytes}/${p.totalBytes} B)",
                            fontFamily = FontFamily.Monospace,
                            color = CobraColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { p.fraction },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                        color = CobraColors.CobraGreen,
                        trackColor = CobraColors.SurfaceVariant
                    )
                }
            }
        }

        // Active Decoded Log Viewer
        if (activeLog != null) {
            val session = activeLog!!
            item {
                ActiveLogHeaderCard(
                    session = session,
                    poleCount = poleCount,
                    useFahrenheit = useFahrenheit,
                    showSpeedCalc = showSpeedCalc,
                    hasCompare = compareLog != null,
                    onPoleChange = { viewModel.setPoleCount(it) },
                    onUnitToggle = { viewModel.setUseFahrenheit(!useFahrenheit) },
                    onToggleSpeedCalc = {
                        showSpeedCalc = !showSpeedCalc
                        viewModel.logUiAction("DATALOG", "Speed Calc ${if (showSpeedCalc) "opened" else "closed"}")
                    },
                    onSaveToDownloads = { viewModel.exportActiveLogToDownloads() },
                    onShareSummary = {
                        val summaryText = viewModel.buildActiveRunSummaryText() ?: return@ActiveLogHeaderCard
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "CobraLink Run Summary: ${session.name}")
                            putExtra(Intent.EXTRA_TEXT, summaryText)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share Run Summary"))
                    },
                    onShareCsv = {
                        val csv = session.toCsv(poleCount = poleCount, useFahrenheit = useFahrenheit)
                        val file = viewModel.writeExportFile("${session.id.removeSuffix(".bin")}.csv", csv.toByteArray())
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, "CobraLink Telemetry: ${session.name}")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share Telemetry CSV"))
                    },
                    onShareRaw = {
                        val raw = activeRaw ?: return@ActiveLogHeaderCard
                        val file = viewModel.writeExportFile("${session.id.removeSuffix(".bin")}.bin", raw)
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/octet-stream"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, "CobraLink Raw PSOC Log: ${session.name}")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share Raw PSOC .bin"))
                    }
                )
            }

            if (showSpeedCalc && session.points.isNotEmpty()) {
                item {
                    SpeedGearingCard(
                        session = session,
                        poleCount = poleCount,
                        gearing = gearing,
                        onUpdateGearing = { viewModel.updateGearingConfig(it) }
                    )
                }
            }

            if (session.points.size >= 2) {
                item {
                    InteractiveTelemetryChart(
                        session = session,
                        enabledChannels = enabledChannels,
                        poleCount = poleCount,
                        useFahrenheit = useFahrenheit,
                        compareSession = compareLog,
                        jumpToIdx = chartJumpIdx,
                        jumpToken = chartJumpToken
                    )
                }

                // Compact Channel Toggle Strip
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        for (ch in TelemetryChannel.entries) {
                            val selected = ch in enabledChannels
                            CompactPillToggle(
                                label = ch.shortLabel,
                                selected = selected,
                                accent = ch.color,
                                onClick = {
                                    CobraHaptics.switchToggle(view, !selected)
                                    enabledChannels = if (selected) enabledChannels - ch else enabledChannels + ch
                                }
                            )
                        }
                    }
                }

                // Side-by-Side Run Comparison Table (when Run B is selected)
                val cmp = compareLog
                if (cmp != null) {
                    item {
                        val summary = remember(session.id, cmp.id, poleCount, useFahrenheit, gearing) {
                            TelemetryAnalytics.compareRuns(
                                runA = session,
                                runB = cmp,
                                poleCount = poleCount,
                                useFahrenheit = useFahrenheit,
                                gearing = gearing
                            )
                        }
                        RunComparisonCard(
                            summary = summary,
                            onClear = { viewModel.clearCompareLog() }
                        )
                    }
                }

                // Automatic Run Health & Peak Power Diagnosis
                item {
                    RunHealthDiagnosisCard(
                        session = session,
                        useFahrenheit = useFahrenheit
                    )
                }

                // Compact 2x4 Peak/Avg Stat Grid (tap any tile to jump chart cursor to peak!)
                item {
                    TelemetrySummaryGrid(
                        session = session,
                        poleCount = poleCount,
                        useFahrenheit = useFahrenheit,
                        onJumpToIndex = { idx ->
                            CobraHaptics.tick(view)
                            chartJumpIdx = idx
                            chartJumpToken += 1
                        }
                    )
                }
            }
        }

        // ESC Recorded Sessions List + 1-Tap Pull All
        if (escSessions.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ON COBRA 5HV (${escSessions.size})",
                        color = CobraColors.CobraGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    if (escSessions.size >= 1) {
                        OutlinedButton(
                            onClick = { viewModel.downloadAllEscSessions() },
                            enabled = !isBusy && connState == BleConnectionState.READY,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null, tint = CobraColors.CobraGreen, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (escSessions.size == 1) "Pull Session" else "Pull All (${escSessions.size})",
                                color = CobraColors.CobraGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
            items(escSessions, key = { "esc_${it.index}_${it.head}" }) { hdr ->
                EscSessionCard(
                    header = hdr,
                    enabled = !isBusy && connState == BleConnectionState.READY,
                    onDownload = { viewModel.downloadEscSession(hdr) }
                )
            }
        }

        // Locally Saved Logs (Compact Cards with Compare Button!)
        if (savedLogs.isNotEmpty()) {
            item {
                Text(
                    text = "SAVED ON PHONE (${savedLogs.size})",
                    color = CobraColors.TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            items(savedLogs, key = { it.id }) { meta ->
                val isActive = activeLog?.id == meta.id
                val isComparing = compareLog?.id == meta.id
                SavedLogRowCard(
                    meta = meta,
                    isActive = isActive,
                    isComparing = isComparing,
                    canCompare = activeLog != null && !isActive,
                    onOpen = { viewModel.openSavedLog(meta) },
                    onRename = { renamingLog = meta },
                    onCompare = {
                        if (isComparing) viewModel.clearCompareLog() else viewModel.selectCompareLog(meta)
                    },
                    onExport = { viewModel.exportSavedLogToDownloads(meta) },
                    onShare = {
                        val file = viewModel.getSavedLogFile(meta)
                        if (file.exists()) {
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/octet-stream"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_SUBJECT, meta.fileName)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share ${meta.fileName}"))
                        }
                    },
                    onDelete = { viewModel.deleteSavedLog(meta) }
                )
            }
        }

        if (activeLog == null && escSessions.isEmpty() && savedLogs.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CobraColors.Surface, RoundedCornerShape(12.dp))
                        .border(1.dp, CobraColors.Border, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("No Data Log Loaded", color = CobraColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Connect your Cobra 5HV and tap Scan ESC Logs, or tap Demo 8S to preview telemetry & speed analytics.",
                        color = CobraColors.TextSecondary,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        item { Spacer(Modifier.height(8.dp)) }
    }

    val targetRename = renamingLog
    if (targetRename != null) {
        var nameInput by remember(targetRename.id) { mutableStateOf(targetRename.displayName) }
        var tagInput by remember(targetRename.id) { mutableStateOf(targetRename.tag) }
        val quickTags = remember { listOf("Speed Run", "Bash", "Track", "8S", "6S", "Bench") }
        AlertDialog(
            onDismissRequest = { renamingLog = null },
            containerColor = CobraColors.Surface,
            title = {
                Text(
                    text = "Rename & Tag Run",
                    color = CobraColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Run Name (e.g. 8S 20T Street Pass)", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CobraColors.CobraGreen,
                            unfocusedBorderColor = CobraColors.Border,
                            focusedTextColor = CobraColors.TextPrimary,
                            unfocusedTextColor = CobraColors.TextPrimary
                        )
                    )
                    OutlinedTextField(
                        value = tagInput,
                        onValueChange = { tagInput = it },
                        label = { Text("Tag (optional)", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CobraColors.InfoBlue,
                            unfocusedBorderColor = CobraColors.Border,
                            focusedTextColor = CobraColors.TextPrimary,
                            unfocusedTextColor = CobraColors.TextPrimary
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (t in quickTags) {
                            CompactPillToggle(
                                label = t,
                                selected = tagInput.equals(t, ignoreCase = true),
                                accent = CobraColors.InfoBlue,
                                onClick = { tagInput = if (tagInput.equals(t, ignoreCase = true)) "" else t }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.renameSavedLog(targetRename, nameInput, tagInput)
                        renamingLog = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CobraColors.CobraGreen, contentColor = CobraColors.OnPrimary)
                ) {
                    Text("Save Label", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingLog = null }) {
                    Text("Cancel", color = CobraColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun CompactPillToggle(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else CobraColors.Surface)
            .border(
                width = 1.dp,
                color = if (selected) accent.copy(alpha = 0.75f) else CobraColors.Border,
                shape = RoundedCornerShape(9.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else CobraColors.TextSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun ActiveLogHeaderCard(
    session: ParsedLogSession,
    poleCount: Int,
    useFahrenheit: Boolean,
    showSpeedCalc: Boolean,
    hasCompare: Boolean,
    onPoleChange: (Int) -> Unit,
    onUnitToggle: () -> Unit,
    onToggleSpeedCalc: () -> Unit,
    onSaveToDownloads: () -> Unit,
    onShareSummary: () -> Unit,
    onShareCsv: () -> Unit,
    onShareRaw: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CobraColors.Surface, RoundedCornerShape(10.dp))
            .border(1.dp, CobraColors.Border, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = session.name,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = CobraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "%.1fs · %d pts @ %.0fHz · v%d · %.1f KB",
                        session.durationSec,
                        session.points.size,
                        session.sampleRateHz,
                        session.logVersion,
                        session.rawByteCount / 1024.0
                    ),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = CobraColors.TextSecondary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(onClick = onSaveToDownloads, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.SaveAlt, contentDescription = "Save to Downloads", tint = CobraColors.CobraGreen, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onShareCsv, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Share, contentDescription = "Share CSV", tint = CobraColors.InfoBlue, modifier = Modifier.size(18.dp))
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompactPillToggle(
                label = if (useFahrenheit) "°F" else "°C",
                selected = true,
                accent = CobraColors.Amber,
                onClick = onUnitToggle
            )
            for (p in listOf(2, 4, 6, 8)) {
                CompactPillToggle(
                    label = "${p}P",
                    selected = poleCount == p,
                    accent = CobraColors.CobraGreen,
                    onClick = { onPoleChange(p) }
                )
            }
            CompactPillToggle(
                label = if (showSpeedCalc) "Speed ✓" else "Speed Calc",
                selected = showSpeedCalc,
                accent = CobraColors.InfoBlue,
                onClick = onToggleSpeedCalc
            )
            CompactPillToggle(
                label = "Summary",
                selected = false,
                accent = CobraColors.CobraGreen,
                onClick = onShareSummary
            )
            CompactPillToggle(
                label = ".bin",
                selected = false,
                accent = CobraColors.TextSecondary,
                onClick = onShareRaw
            )
            if (hasCompare) {
                Box(
                    modifier = Modifier
                        .background(CobraColors.CobraGreenDark, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                ) {
                    Text("COMPARE ON", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = CobraColors.CobraGreen)
                }
            }
        }
    }
}

@Composable
private fun SpeedGearingCard(
    session: ParsedLogSession,
    poleCount: Int,
    gearing: GearingConfig,
    onUpdateGearing: (GearingConfig) -> Unit
) {
    val est = remember(session.id, poleCount, gearing) {
        TelemetryAnalytics.estimateSpeed(session, poleCount, gearing)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CobraColors.Surface, RoundedCornerShape(10.dp))
            .border(1.dp, CobraColors.InfoBlue.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Speed, contentDescription = null, tint = CobraColors.InfoBlue, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "ESTIMATED GROUND SPEED",
                    color = CobraColors.InfoBlue,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp
                )
            }
            Text(
                text = String.format(Locale.US, "FDR %.2f:1", est.finalDriveRatio),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = CobraColors.TextSecondary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = String.format(Locale.US, "%.1f mph", est.peakMph),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = CobraColors.CobraGreen
                )
                Text(
                    text = String.format(Locale.US, "(%.1f km/h)", est.peakKmh),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = CobraColors.TextSecondary,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }
            Text(
                text = String.format(Locale.US, "Avg %.1f mph", est.avgMph),
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = CobraColors.TextMuted
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GearStepper(
                label = "Pinion",
                value = "${gearing.pinionTeeth}T",
                onDec = { onUpdateGearing(gearing.copy(pinionTeeth = (gearing.pinionTeeth - 1).coerceAtLeast(8))) },
                onInc = { onUpdateGearing(gearing.copy(pinionTeeth = (gearing.pinionTeeth + 1).coerceAtMost(60))) },
                modifier = Modifier.weight(1f)
            )
            GearStepper(
                label = "Spur",
                value = "${gearing.spurTeeth}T",
                onDec = { onUpdateGearing(gearing.copy(spurTeeth = (gearing.spurTeeth - 1).coerceAtLeast(24))) },
                onInc = { onUpdateGearing(gearing.copy(spurTeeth = (gearing.spurTeeth + 1).coerceAtMost(120))) },
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GearStepper(
                label = "Internal Ratio",
                value = String.format(Locale.US, "%.2f", gearing.diffRatio),
                onDec = { onUpdateGearing(gearing.copy(diffRatio = ((gearing.diffRatio - 0.1).coerceAtLeast(1.0) * 100).toInt() / 100.0)) },
                onInc = { onUpdateGearing(gearing.copy(diffRatio = ((gearing.diffRatio + 0.1).coerceAtMost(12.0) * 100).toInt() / 100.0)) },
                modifier = Modifier.weight(1f)
            )
            GearStepper(
                label = "Tire Ø",
                value = "${gearing.tireDiameterMm.toInt()}mm",
                onDec = { onUpdateGearing(gearing.copy(tireDiameterMm = (gearing.tireDiameterMm - 5.0).coerceAtLeast(40.0))) },
                onInc = { onUpdateGearing(gearing.copy(tireDiameterMm = (gearing.tireDiameterMm + 5.0).coerceAtMost(260.0))) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun GearStepper(
    label: String,
    value: String,
    onDec: () -> Unit,
    onInc: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .background(CobraColors.SurfaceVariant, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(label, fontSize = 9.sp, color = CobraColors.TextMuted, fontWeight = FontWeight.Bold)
            Text(value, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CobraColors.TextPrimary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(CobraColors.Surface)
                    .clickable { onDec() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Remove, contentDescription = null, tint = CobraColors.TextSecondary, modifier = Modifier.size(13.dp))
            }
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(CobraColors.Surface)
                    .clickable { onInc() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = CobraColors.CobraGreen, modifier = Modifier.size(13.dp))
            }
        }
    }
}

@Composable
private fun RunComparisonCard(
    summary: RunComparisonSummary,
    onClear: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CobraColors.Surface, RoundedCornerShape(10.dp))
            .border(1.dp, CobraColors.CobraGreen.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.AutoMirrored.Filled.CompareArrows, contentDescription = null, tint = CobraColors.CobraGreen, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "RUN COMPARISON (A vs B)",
                    color = CobraColors.CobraGreen,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp
                )
            }
            IconButton(onClick = onClear, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Close comparison", tint = CobraColors.TextMuted, modifier = Modifier.size(15.dp))
            }
        }

        // Column headers
        Row(modifier = Modifier.fillMaxWidth()) {
            Text("METRIC", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = CobraColors.TextMuted, modifier = Modifier.weight(1.1f))
            Text("RUN A", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = CobraColors.TextSecondary, textAlign = TextAlign.End, modifier = Modifier.weight(0.8f))
            Text("RUN B", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = CobraColors.InfoBlue, textAlign = TextAlign.End, modifier = Modifier.weight(0.8f))
            Text("DELTA", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = CobraColors.TextMuted, textAlign = TextAlign.End, modifier = Modifier.weight(0.85f))
        }
        HorizontalDivider(color = CobraColors.Border)

        for (r in summary.rows) {
            val deltaColor = when (r.isImproved) {
                true -> CobraColors.CobraGreen
                false -> CobraColors.Danger
                null -> CobraColors.TextSecondary
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(r.label, fontSize = 11.sp, color = CobraColors.TextPrimary, modifier = Modifier.weight(1.1f), maxLines = 1)
                Text(r.runAValue, fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = CobraColors.TextSecondary, textAlign = TextAlign.End, modifier = Modifier.weight(0.8f))
                Text(r.runBValue, fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = CobraColors.InfoBlue, textAlign = TextAlign.End, modifier = Modifier.weight(0.8f))
                Text(r.deltaText, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = deltaColor, textAlign = TextAlign.End, modifier = Modifier.weight(0.85f))
            }
        }
    }
}

private data class CachedLogSummary(
    val vAvg: Double, val vMin: Double, val vMinIdx: Int, val sag: Double,
    val becAvg: Double, val becMin: Double, val becMax: Double, val becMinIdx: Int,
    val iMax: Double, val iAvg: Double, val iMaxIdx: Int,
    val pMax: Double, val pAvg: Double, val pMaxIdx: Int, val totalWh: Double,
    val escMax: Double, val escMin: Double, val escAvg: Double, val escMaxIdx: Int,
    val motMax: Double, val motMin: Double, val motAvg: Double, val motMaxIdx: Int, val motorConnected: Boolean,
    val rpmMax: Double, val rpmAvg: Double, val rpmMaxIdx: Int,
    val ripMax: Double, val ripAvg: Double, val ripMaxIdx: Int
)

@Composable
private fun TelemetrySummaryGrid(
    session: ParsedLogSession,
    poleCount: Int,
    useFahrenheit: Boolean,
    onJumpToIndex: (Int) -> Unit
) {
    // Single-pass memoized summary + peak indices for silky-smooth scrolling even on huge logs
    val s = remember(session.id, poleCount, useFahrenheit) {
        val pts = session.points
        val n = pts.size.coerceAtLeast(1)
        var vSum = 0.0; var vMin = Double.MAX_VALUE; var vMinIdx = 0
        var becSum = 0.0; var becMin = Double.MAX_VALUE; var becMax = -Double.MAX_VALUE; var becMinIdx = 0
        var iSum = 0.0; var iMax = -Double.MAX_VALUE; var iMaxIdx = 0
        var pSum = 0.0; var pMax = -Double.MAX_VALUE; var pMaxIdx = 0
        var escSum = 0.0; var escMin = Double.MAX_VALUE; var escMax = -Double.MAX_VALUE; var escMaxIdx = 0
        var motSum = 0.0; var motMin = Double.MAX_VALUE; var motMax = -Double.MAX_VALUE; var motMaxIdx = 0
        var motMaxC = 0.0
        var rpmSum = 0.0; var rpmMax = -Double.MAX_VALUE; var rpmMaxIdx = 0
        var ripSum = 0.0; var ripMax = -Double.MAX_VALUE; var ripMaxIdx = 0

        for (i in pts.indices) {
            val pt = pts[i]
            vSum += pt.voltageV
            if (pt.voltageV < vMin) { vMin = pt.voltageV; vMinIdx = i }

            becSum += pt.becVoltageV
            if (pt.becVoltageV < becMin) { becMin = pt.becVoltageV; becMinIdx = i }
            if (pt.becVoltageV > becMax) becMax = pt.becVoltageV

            iSum += pt.currentA
            if (pt.currentA > iMax) { iMax = pt.currentA; iMaxIdx = i }

            val pw = pt.powerW
            pSum += pw
            if (pw > pMax) { pMax = pw; pMaxIdx = i }

            val escT = if (useFahrenheit) pt.escTempF else pt.escTempC
            escSum += escT
            if (escT < escMin) escMin = escT
            if (escT > escMax) { escMax = escT; escMaxIdx = i }

            if (pt.motorTempC > motMaxC) motMaxC = pt.motorTempC
            val motT = if (useFahrenheit) pt.motorTempF else pt.motorTempC
            motSum += motT
            if (motT < motMin) motMin = motT
            if (motT > motMax) { motMax = motT; motMaxIdx = i }

            val rpm = pt.mechanicalRpm(poleCount)
            rpmSum += rpm
            if (rpm > rpmMax) { rpmMax = rpm; rpmMaxIdx = i }

            ripSum += pt.rippleV
            if (pt.rippleV > ripMax) { ripMax = pt.rippleV; ripMaxIdx = i }
        }

        CachedLogSummary(
            vAvg = vSum / n, vMin = if (pts.isEmpty()) 0.0 else vMin, vMinIdx = vMinIdx,
            sag = TelemetryAnalytics.computeVoltageSag(session),
            becAvg = becSum / n, becMin = if (pts.isEmpty()) 0.0 else becMin, becMax = if (pts.isEmpty()) 0.0 else becMax, becMinIdx = becMinIdx,
            iMax = if (pts.isEmpty()) 0.0 else iMax, iAvg = iSum / n, iMaxIdx = iMaxIdx,
            pMax = if (pts.isEmpty()) 0.0 else pMax, pAvg = pSum / n, pMaxIdx = pMaxIdx,
            totalWh = TelemetryAnalytics.computeEnergyWh(session),
            escMax = if (pts.isEmpty()) 0.0 else escMax, escMin = if (pts.isEmpty()) 0.0 else escMin, escAvg = escSum / n, escMaxIdx = escMaxIdx,
            motMax = if (pts.isEmpty()) 0.0 else motMax, motMin = if (pts.isEmpty()) 0.0 else motMin, motAvg = motSum / n, motMaxIdx = motMaxIdx,
            motorConnected = motMaxC > 0.5,
            rpmMax = if (pts.isEmpty()) 0.0 else rpmMax, rpmAvg = rpmSum / n, rpmMaxIdx = rpmMaxIdx,
            ripMax = if (pts.isEmpty()) 0.0 else ripMax, ripAvg = ripSum / n, ripMaxIdx = ripMaxIdx
        )
    }
    val tUnit = if (useFahrenheit) "°F" else "°C"

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatCard(
                title = "VOLTAGE · MIN",
                primary = String.format(Locale.US, "%.2f V", s.vAvg),
                sub = String.format(Locale.US, "Min %.2f · Sag %.2fV", s.vMin, s.sag),
                accent = CobraColors.ChartVoltage,
                onClick = { onJumpToIndex(s.vMinIdx) },
                modifier = Modifier.weight(1f)
            )
            StatCard(
                title = "BEC VOLTAGE",
                primary = String.format(Locale.US, "%.2f V", s.becAvg),
                sub = String.format(Locale.US, "Min %.2f · Max %.2fV", s.becMin, s.becMax),
                accent = CobraColors.ChartBec,
                onClick = { onJumpToIndex(s.becMinIdx) },
                modifier = Modifier.weight(1f)
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatCard(
                title = "PEAK CURRENT",
                primary = String.format(Locale.US, "%.1f A", s.iMax),
                sub = String.format(Locale.US, "Avg %.1fA · %.0fmAh", s.iAvg, session.totalMah),
                accent = CobraColors.ChartCurrent,
                onClick = { onJumpToIndex(s.iMaxIdx) },
                modifier = Modifier.weight(1f)
            )
            StatCard(
                title = "PEAK POWER",
                primary = String.format(Locale.US, "%.0f W", s.pMax),
                sub = String.format(Locale.US, "Avg %.0fW · %.2fWh", s.pAvg, s.totalWh),
                accent = CobraColors.ChartPower,
                onClick = { onJumpToIndex(s.pMaxIdx) },
                modifier = Modifier.weight(1f)
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatCard(
                title = "ESC TEMP",
                primary = String.format(Locale.US, "%.1f%s", s.escMax, tUnit),
                sub = String.format(Locale.US, "Min %.1f · Avg %.1f%s", s.escMin, s.escAvg, tUnit),
                accent = CobraColors.ChartEscTemp,
                onClick = { onJumpToIndex(s.escMaxIdx) },
                modifier = Modifier.weight(1f)
            )
            StatCard(
                title = "MOTOR TEMP",
                primary = if (s.motorConnected) String.format(Locale.US, "%.1f%s", s.motMax, tUnit) else "N/C",
                sub = if (s.motorConnected) String.format(Locale.US, "Min %.1f · Avg %.1f%s", s.motMin, s.motAvg, tUnit) else "No sensor",
                accent = CobraColors.ChartMotorTemp,
                onClick = if (s.motorConnected) ({ onJumpToIndex(s.motMaxIdx) }) else null,
                modifier = Modifier.weight(1f)
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatCard(
                title = "PEAK RPM (${poleCount}P)",
                primary = String.format(Locale.US, "%,.0f", s.rpmMax),
                sub = String.format(Locale.US, "Avg %,.0f RPM", s.rpmAvg),
                accent = CobraColors.ChartRpm,
                onClick = { onJumpToIndex(s.rpmMaxIdx) },
                modifier = Modifier.weight(1f)
            )
            StatCard(
                title = "MAX RIPPLE",
                primary = String.format(Locale.US, "%.2f V", s.ripMax),
                sub = String.format(Locale.US, "Avg %.2f V", s.ripAvg),
                accent = CobraColors.ChartRipple,
                onClick = { onJumpToIndex(s.ripMaxIdx) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun StatCard(
    title: String,
    primary: String,
    sub: String,
    accent: Color,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(CobraColors.Surface)
            .border(1.dp, CobraColors.Border, RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accent, letterSpacing = 0.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text(primary, fontFamily = FontFamily.Monospace, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = CobraColors.TextPrimary, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(1.dp))
        Text(sub, fontSize = 11.sp, color = CobraColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun EscSessionCard(
    header: SessionHeaderInfo,
    enabled: Boolean,
    onDownload: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CobraColors.Surface, RoundedCornerShape(10.dp))
            .border(1.dp, CobraColors.CobraGreen.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "ESC Session #${header.index}",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = CobraColors.TextPrimary
            )
            Text(
                text = String.format(Locale.US, "%.1f KB (%d B) · head 0x%04X", header.byteLength / 1024.0, header.byteLength, header.head),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = CobraColors.TextSecondary
            )
        }
        Button(
            onClick = onDownload,
            enabled = enabled,
            modifier = Modifier.heightIn(min = 42.dp),
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            colors = ButtonDefaults.buttonColors(containerColor = CobraColors.CobraGreen, contentColor = CobraColors.OnPrimary)
        ) {
            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text("Pull", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
    }
}

@Composable
private fun SavedLogRowCard(
    meta: SavedLogMeta,
    isActive: Boolean,
    isComparing: Boolean,
    canCompare: Boolean,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onCompare: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val borderColor = when {
        isActive -> CobraColors.CobraGreen.copy(alpha = 0.7f)
        isComparing -> CobraColors.InfoBlue.copy(alpha = 0.7f)
        else -> CobraColors.Border
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CobraColors.Surface)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable { onOpen() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = meta.displayName,
                    color = CobraColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (meta.tag.isNotBlank()) {
                    Text(
                        text = meta.tag,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = CobraColors.Amber,
                        modifier = Modifier
                            .background(CobraColors.AmberDark, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
                if (isActive) {
                    Text(
                        text = "RUN A",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = CobraColors.OnPrimary,
                        modifier = Modifier
                            .background(CobraColors.CobraGreen, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                } else if (isComparing) {
                    Text(
                        text = "RUN B",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier
                            .background(CobraColors.InfoBlue, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            Text(
                text = String.format(Locale.US, "%.1f KB · tap to view", meta.sizeBytes / 1024.0),
                fontFamily = FontFamily.Monospace,
                color = CobraColors.TextMuted,
                fontSize = 11.sp
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            IconButton(onClick = onRename, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Edit, contentDescription = "Rename & Tag", tint = CobraColors.Amber, modifier = Modifier.size(18.dp))
            }
            if (canCompare || isComparing) {
                IconButton(onClick = onCompare, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.CompareArrows,
                        contentDescription = if (isComparing) "Stop comparing" else "Compare as Run B",
                        tint = if (isComparing) CobraColors.InfoBlue else CobraColors.TextSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            IconButton(onClick = onExport, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.SaveAlt, contentDescription = "Save to Downloads", tint = CobraColors.CobraGreen, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onShare, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Share, contentDescription = "Share .bin", tint = CobraColors.InfoBlue, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = CobraColors.Danger, modifier = Modifier.size(18.dp))
            }
        }
    }
}
