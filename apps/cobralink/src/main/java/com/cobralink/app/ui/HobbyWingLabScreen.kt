package com.cobralink.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cobralink.app.hobbywing.HobbyWingConnState
import com.cobralink.app.hobbywing.HobbyWingProtocolMode
import com.cobralink.app.hobbywing.HobbyWingViewModel
import com.cobralink.app.ui.theme.CobraColors

private enum class HwLabTab(val label: String) {
    CONNECT("Connect"),
    PARAMS("Params"),
    MONITOR("Monitor"),
    TRACE("Trace")
}

@Composable
fun HobbyWingLabScreen(
    hwViewModel: HobbyWingViewModel,
    hasBlePermissions: Boolean,
    onRequestBlePermissions: () -> Unit,
    onToast: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val isEd = CobraColors.IsEditorial
    val cardRadius = if (isEd) 2.dp else 14.dp

    val connState by hwViewModel.connState.collectAsState()
    val devices by hwViewModel.devices.collectAsState()
    val showAllBle by hwViewModel.showAllBle.collectAsState()
    val otaPassword by hwViewModel.otaPassword.collectAsState()
    val protocolMode by hwViewModel.protocolMode.collectAsState()
    val escInfo by hwViewModel.escInfo.collectAsState()
    val catalogProfiles by hwViewModel.catalogProfiles.collectAsState()
    val activeProfile by hwViewModel.activeProfile.collectAsState()
    val paramValues by hwViewModel.paramValues.collectAsState()
    val pendingChanges by hwViewModel.pendingChanges.collectAsState()
    val liveMonitor by hwViewModel.liveMonitor.collectAsState()
    val monitorPolling by hwViewModel.monitorPolling.collectAsState()
    val trace by hwViewModel.trace.collectAsState()

    var activeTab by remember { mutableStateOf(HwLabTab.CONNECT) }
    var catalogQuery by remember { mutableStateOf("") }
    var showCatalogPicker by remember { mutableStateOf(false) }
    var rawHexInput by remember { mutableStateOf("01 FE 04 03 24 2C 00 01") }
    var confirmFactoryReset by remember { mutableStateOf(false) }
    val writeStatus by hwViewModel.writeStatus.collectAsState()

    // Back: close the catalog search, then return to the first lab tab; the app-level handler closes the lab.
    BackHandler(enabled = activeTab != HwLabTab.values().first()) { activeTab = HwLabTab.values().first() }
    BackHandler(enabled = showCatalogPicker) {
        showCatalogPicker = false
        catalogQuery = ""
    }

    if (confirmFactoryReset) {
        AlertDialog(
            onDismissRequest = { confirmFactoryReset = false },
            title = { Text("Factory-reset this ESC?") },
            text = {
                Text(
                    "Every setting on the HobbyWing ESC goes back to factory defaults. This can't be undone from CobraLink, " +
                        "and you'll need to redo throttle calibration and your setup."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmFactoryReset = false
                    hwViewModel.resetFactoryDefaults()
                }) { Text("Reset ESC", color = CobraColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmFactoryReset = false }) { Text("Cancel") } }
        )
    }

    val copyTrace = {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("HobbyWing Trace", hwViewModel.buildTraceReport()))
        onToast("HobbyWing BLE trace copied to clipboard")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CobraColors.Background)
    ) {
        // Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (isEd) {
                        Brush.horizontalGradient(listOf(CobraColors.Background, CobraColors.Background))
                    } else {
                        Brush.horizontalGradient(listOf(CobraColors.HeaderTint, CobraColors.Surface, CobraColors.Surface))
                    }
                )
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        CobraHaptics.click(view)
                        onBack()
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = CobraColors.TextPrimary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Science,
                            contentDescription = null,
                            tint = CobraColors.Amber,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "HobbyWing ESC",
                            color = CobraColors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "EXPERIMENTAL · ${connState.label.uppercase()}",
                        fontFamily = FontFamily.Monospace,
                        color = if (connState == HobbyWingConnState.READY || connState == HobbyWingConnState.DEMO) {
                            CobraColors.Amber
                        } else {
                            CobraColors.TextSecondary
                        },
                        fontSize = 10.sp
                    )
                }
                IconButton(
                    onClick = {
                        CobraHaptics.click(view)
                        copyTrace()
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy Trace",
                        tint = CobraColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // 4-tab bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HwLabTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    Surface(
                        shape = RoundedCornerShape(if (isEd) 2.dp else 10.dp),
                        color = if (selected) CobraColors.PrimaryContainer else CobraColors.Surface,
                        border = BorderStroke(
                            1.dp,
                            if (selected) CobraColors.Primary else CobraColors.Border
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .editorialClickable {
                                CobraHaptics.click(view)
                                activeTab = tab
                            }
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) CobraColors.Primary else CobraColors.TextSecondary
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = CobraColors.Border)
        }

        // Body
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (activeTab) {
                HwLabTab.CONNECT -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(cardRadius),
                            color = CobraColors.Surface,
                            border = BorderStroke(1.dp, CobraColors.Border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "BLE OTA Programmer",
                                    color = CobraColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Supports HobbyWing OTA BLE modules (F1F0/F2F0) with Classic OTA and HBUS G2/G3 protocols. Isolated from Castle/CobraLink.",
                                    color = CobraColors.TextSecondary,
                                    fontSize = 12.sp
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            CobraHaptics.click(view)
                                            if (!hasBlePermissions) {
                                                onRequestBlePermissions()
                                            } else if (connState == HobbyWingConnState.SCANNING) {
                                                hwViewModel.stopScan()
                                            } else {
                                                hwViewModel.startScan()
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = CobraColors.Primary),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.Bluetooth, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            if (connState == HobbyWingConnState.SCANNING) "Stop Scan" else "Scan HobbyWing BLE"
                                        )
                                    }
                                    if (connState == HobbyWingConnState.READY || connState == HobbyWingConnState.DEMO) {
                                        OutlinedButton(
                                            onClick = {
                                                CobraHaptics.click(view)
                                                hwViewModel.disconnect()
                                            }
                                        ) {
                                            Text("Disconnect", color = CobraColors.TextPrimary)
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Show all BLE devices (for renamed OTA modules)",
                                        color = CobraColors.TextSecondary,
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = showAllBle,
                                        onCheckedChange = { hwViewModel.setShowAllBle(it) },
                                        colors = SwitchDefaults.colors(checkedTrackColor = CobraColors.Primary)
                                    )
                                }

                                OutlinedTextField(
                                    value = otaPassword,
                                    onValueChange = { hwViewModel.setOtaPassword(it) },
                                    label = { Text("OTA Programmer Password (default 000000)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    HobbyWingProtocolMode.entries.forEach { mode ->
                                        val selected = protocolMode == mode
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (selected) CobraColors.PrimaryContainer else CobraColors.Background,
                                            border = BorderStroke(
                                                1.dp,
                                                if (selected) CobraColors.Primary else CobraColors.Border
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .editorialClickable {
                                                    CobraHaptics.click(view)
                                                    hwViewModel.setProtocolMode(mode)
                                                }
                                        ) {
                                            Box(
                                                modifier = Modifier.padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = mode.label,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (selected) CobraColors.Primary else CobraColors.TextSecondary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ESC Info summary
                    if (connState == HobbyWingConnState.READY || connState == HobbyWingConnState.DEMO) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(cardRadius),
                                color = CobraColors.Surface,
                                border = BorderStroke(1.dp, CobraColors.Primary.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = escInfo.modelName,
                                        color = CobraColors.TextPrimary,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "HW: ${escInfo.hardwareId} · FW: ${escInfo.firmwareVersion} · ${escInfo.detectedProtocol}",
                                        fontFamily = FontFamily.Monospace,
                                        color = CobraColors.TextSecondary,
                                        fontSize = 11.sp
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { hwViewModel.probeEsc() }) {
                                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Probe ESC", color = CobraColors.TextPrimary)
                                        }
                                        Button(
                                            onClick = {
                                                hwViewModel.readParameters()
                                                activeTab = HwLabTab.PARAMS
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = CobraColors.Primary)
                                        ) {
                                            Text("Open Parameters")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Discovered BLE devices
                    if (devices.isNotEmpty()) {
                        items(devices, key = { it.address }) { dev ->
                            Surface(
                                shape = RoundedCornerShape(cardRadius),
                                color = CobraColors.Surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (dev.hasF1F0Service) CobraColors.Amber else CobraColors.Border
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .editorialClickable {
                                        CobraHaptics.click(view)
                                        hwViewModel.connect(dev)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = dev.name,
                                            color = CobraColors.TextPrimary,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${dev.address} · ${dev.rssi} dBm${if (dev.hasF1F0Service) " · HW F1F0" else ""}",
                                            fontFamily = FontFamily.Monospace,
                                            color = CobraColors.TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Text(
                                        text = "CONNECT",
                                        fontFamily = FontFamily.Monospace,
                                        color = CobraColors.Primary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    // Offline Bench Demo Mode
                    item {
                        Surface(
                            shape = RoundedCornerShape(cardRadius),
                            color = CobraColors.Surface,
                            border = BorderStroke(1.dp, CobraColors.Border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Bench Demo Mode (No ESC Required)",
                                    color = CobraColors.TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Test the HobbyWing UI, 115+ Car ESC parameter catalog from HW Link V2, and live monitor offline.",
                                    color = CobraColors.TextSecondary,
                                    fontSize = 11.5.sp
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            CobraHaptics.click(view)
                                            hwViewModel.connectDemo("DEMO_MAX6_G2")
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("MAX6 G2 Demo", color = CobraColors.TextPrimary, fontSize = 12.sp)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            CobraHaptics.click(view)
                                            hwViewModel.connectDemo("DEMO_XR8_G2S")
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("XR8 G2S Demo", color = CobraColors.TextPrimary, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                HwLabTab.PARAMS -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(cardRadius),
                            color = CobraColors.Surface,
                            border = BorderStroke(1.dp, CobraColors.Border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = activeProfile?.displayName ?: "No Profile Selected",
                                            color = CobraColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "${activeProfile?.items?.size ?: 0} settings · ${catalogProfiles.size} HW profiles loaded",
                                            fontFamily = FontFamily.Monospace,
                                            color = CobraColors.TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    OutlinedButton(onClick = { showCatalogPicker = !showCatalogPicker }) {
                                        Text(
                                            if (showCatalogPicker) "Hide List" else "Change ESC",
                                            color = CobraColors.TextPrimary,
                                            fontSize = 11.5.sp
                                        )
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { hwViewModel.readParameters() },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Read ESC", color = CobraColors.TextPrimary, fontSize = 12.sp)
                                    }
                                    Button(
                                        onClick = { hwViewModel.writePendingChanges() },
                                        enabled = pendingChanges.isNotEmpty(),
                                        colors = ButtonDefaults.buttonColors(containerColor = CobraColors.Primary),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Write (${pendingChanges.size})", fontSize = 12.sp)
                                    }
                                    OutlinedButton(onClick = { confirmFactoryReset = true }) {
                                        Text("Reset", color = CobraColors.Amber, fontSize = 12.sp)
                                    }
                                }

                                writeStatus?.let {
                                    Text(it, color = CobraColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                                }

                                if (showCatalogPicker) {
                                    OutlinedTextField(
                                        value = catalogQuery,
                                        onValueChange = { catalogQuery = it },
                                        label = { Text("Search 115+ HobbyWing Car ESCs...") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    val filtered = catalogProfiles.filter {
                                        catalogQuery.isBlank() ||
                                            it.displayName.contains(catalogQuery, ignoreCase = true) ||
                                            it.id.contains(catalogQuery, ignoreCase = true)
                                    }.take(20)
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        filtered.forEach { prof ->
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = CobraColors.Background,
                                                border = BorderStroke(1.dp, CobraColors.Border),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .editorialClickable {
                                                        hwViewModel.selectCatalogProfile(prof)
                                                        showCatalogPicker = false
                                                    }
                                            ) {
                                                Text(
                                                    text = "${prof.displayName} (${prof.items.size} items)",
                                                    color = CobraColors.TextPrimary,
                                                    fontSize = 12.sp,
                                                    modifier = Modifier.padding(10.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val paramItems = activeProfile?.items.orEmpty()
                    items(paramItems, key = { it.index }) { item ->
                        val baseVal = paramValues[item.index] ?: item.min
                        val currentVal = pendingChanges[item.index] ?: baseVal
                        val modified = pendingChanges.containsKey(item.index)

                        Surface(
                            shape = RoundedCornerShape(cardRadius),
                            color = CobraColors.Surface,
                            border = BorderStroke(
                                1.dp,
                                if (modified) CobraColors.Amber else CobraColors.Border
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${item.index.toString().padStart(2, '0')} · ${item.name}",
                                        color = CobraColors.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (modified) {
                                        Text(
                                            text = "MODIFIED",
                                            fontFamily = FontFamily.Monospace,
                                            color = CobraColors.Amber,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                if (item.options.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        item.options.forEachIndexed { optIdx, optLabel ->
                                            val value = item.min + optIdx
                                            val selected = currentVal == value
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (selected) CobraColors.PrimaryContainer else CobraColors.Background,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (selected) CobraColors.Primary else CobraColors.Border
                                                ),
                                                modifier = Modifier.editorialClickable {
                                                    CobraHaptics.click(view)
                                                    hwViewModel.setPendingParam(item.index, value)
                                                }
                                            ) {
                                                Text(
                                                    text = optLabel,
                                                    color = if (selected) CobraColors.Primary else CobraColors.TextSecondary,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "Value: $currentVal (range ${item.min}..${item.max})",
                                        fontFamily = FontFamily.Monospace,
                                        color = CobraColors.TextSecondary,
                                        fontSize = 11.5.sp
                                    )
                                }
                            }
                        }
                    }
                }

                HwLabTab.MONITOR -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(cardRadius),
                            color = CobraColors.Surface,
                            border = BorderStroke(1.dp, CobraColors.Border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = "Real-Time Telemetry",
                                            color = CobraColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Updated: ${liveMonitor.updatedAt}",
                                            fontFamily = FontFamily.Monospace,
                                            color = CobraColors.TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Button(
                                        onClick = { hwViewModel.toggleMonitorPolling() },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (monitorPolling) CobraColors.Amber else CobraColors.Primary
                                        )
                                    ) {
                                        Icon(
                                            if (monitorPolling) Icons.Default.Stop else Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (monitorPolling) "Stop" else "Start Live")
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    HwMetricTile("VOLTAGE", "%.1f V".format(liveMonitor.voltageV), Modifier.weight(1f))
                                    HwMetricTile("THROTTLE", "${liveMonitor.throttlePct}%", Modifier.weight(1f))
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    HwMetricTile("MOTOR RPM", "${liveMonitor.rpm}", Modifier.weight(1f))
                                    HwMetricTile("ESC TEMP", "%.1f °C".format(liveMonitor.escTempC), Modifier.weight(1f))
                                }
                                HwMetricTile("MOTOR TEMP", "%.1f °C".format(liveMonitor.motorTempC), Modifier.fillMaxWidth())
                            }
                        }
                    }
                }

                HwLabTab.TRACE -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(cardRadius),
                            color = CobraColors.Surface,
                            border = BorderStroke(1.dp, CobraColors.Border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = rawHexInput,
                                    onValueChange = { rawHexInput = it },
                                    label = { Text("Send Raw Hex to HobbyWing DATA_TX") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { hwViewModel.sendRawHex(rawHexInput) },
                                        colors = ButtonDefaults.buttonColors(containerColor = CobraColors.Primary),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Send Hex")
                                    }
                                    OutlinedButton(onClick = { copyTrace() }) {
                                        Text("Copy", color = CobraColors.TextPrimary)
                                    }
                                    OutlinedButton(onClick = { hwViewModel.clearTrace() }) {
                                        Text("Clear", color = CobraColors.TextSecondary)
                                    }
                                }
                            }
                        }
                    }

                    items(trace.reversed(), key = { it.id }) { entry ->
                        val dirColor = when (entry.dir) {
                            "TX" -> CobraColors.Primary
                            "RX" -> Color(0xFF34D399)
                            "ERR" -> Color(0xFFF87171)
                            else -> CobraColors.Amber
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = CobraColors.Surface,
                            border = BorderStroke(1.dp, CobraColors.Border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "${entry.time} [${entry.dir}] ${entry.message}",
                                    fontFamily = FontFamily.Monospace,
                                    color = dirColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (entry.hex.isNotEmpty()) {
                                    Text(
                                        text = entry.hex,
                                        fontFamily = FontFamily.Monospace,
                                        color = CobraColors.TextSecondary,
                                        fontSize = 10.5.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HwMetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = CobraColors.Background,
        border = BorderStroke(1.dp, CobraColors.Border),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = label,
                fontFamily = FontFamily.Monospace,
                color = CobraColors.TextMuted,
                fontSize = 10.sp
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = value,
                fontFamily = FontFamily.Monospace,
                color = CobraColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
