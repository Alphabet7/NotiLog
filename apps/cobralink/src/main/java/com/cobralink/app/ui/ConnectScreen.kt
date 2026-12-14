package com.cobralink.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.BluetoothSearching
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cobralink.app.ble.BleConnectionState
import com.cobralink.app.ble.LinkState
import com.cobralink.app.ble.LockState
import com.cobralink.app.ble.ScannedBleDevice
import com.cobralink.app.storage.DeviceAlias
import com.cobralink.app.storage.DeviceAliasStore
import com.cobralink.app.ui.theme.CobraColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectScreen(
    viewModel: CobraLinkViewModel,
    hasBlePermissions: Boolean,
    onRequestPermissions: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToCurves: () -> Unit,
    onNavigateToLogs: () -> Unit
) {
    val isScanning by viewModel.isScanning.collectAsState()
    val devices by viewModel.scannedDevices.collectAsState()
    val showAll by viewModel.showAllBleDevices.collectAsState()
    val connState by viewModel.connectionState.collectAsState()
    val connectedName by viewModel.connectedDeviceName.collectAsState()
    val mtu by viewModel.negotiatedMtu.collectAsState()
    val pin by viewModel.pin.collectAsState()
    val linkState by viewModel.linkState.collectAsState()
    val lockState by viewModel.lockState.collectAsState()
    val fwId by viewModel.firmwareId.collectAsState()
    val blinkVer by viewModel.blinkVersion.collectAsState()
    val matched by viewModel.matchedController.collectAsState()
    val awaitingPowerCycle by viewModel.awaitingPowerCycleReconnect.collectAsState()
    val isBusy by viewModel.isBusy.collectAsState()
    val busyMsg by viewModel.busyMessage.collectAsState()
    val rememberedAddr by viewModel.rememberedDeviceAddress.collectAsState()
    val autoConnect by viewModel.autoConnectLastBlink.collectAsState()
    val deviceAliases by viewModel.deviceAliases.collectAsState()

    val visibleDevices = if (showAll) devices else devices.filter { it.isCastleBlink }
    val view = LocalView.current
    var showPitTools by remember { mutableStateOf(false) }
    var pitToolsInitialTab by remember { mutableIntStateOf(0) }
    var editingAliasDevice by remember { mutableStateOf<ScannedBleDevice?>(null) }

    val pageListState = androidx.compose.foundation.lazy.rememberLazyListState()
    // Connect is the main screen: back scrolls it to the top before the app exits.
    com.prabhjot.core.ui.ScrollToTopOnBack(pageListState, enabled = LocalPageBackEnabled.current)

    LazyColumn(
        state = pageListState,
        modifier = Modifier
            .fillMaxSize()
            .background(CobraColors.Background),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!hasBlePermissions) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CobraColors.AmberDark, RoundedCornerShape(14.dp))
                        .border(1.dp, CobraColors.Amber, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Bluetooth Permissions Needed",
                        color = CobraColors.Amber,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "Allow Nearby Devices / Bluetooth access to discover your Castle B-Link.",
                        color = CobraColors.TextPrimary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                    Button(
                        onClick = onRequestPermissions,
                        modifier = Modifier.heightIn(min = 44.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CobraColors.Amber, contentColor = Color.Black)
                    ) {
                        Text("Grant Bluetooth Access", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }
            }
        }

        // Connection & ESC Cockpit Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow))
                    .clip(RoundedCornerShape(14.dp))
                    .background(CobraColors.Surface)
                    .machinedTopHighlight(
                        tint = if (connState == BleConnectionState.READY) CobraColors.CobraGreen else Color.White,
                        alpha = if (connState == BleConnectionState.READY) 0.35f else 0.09f
                    )
                    .border(1.dp, CobraColors.Border, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CastleHardwareLedCluster(
                            connState = connState,
                            lockState = lockState,
                            linkState = linkState,
                            isScanning = isScanning,
                            awaitingPowerCycle = awaitingPowerCycle
                        )
                        Spacer(Modifier.width(10.dp))
                        val rawName = connectedName ?: "B-Link Connected"
                        val primaryTitle = when (connState) {
                            BleConnectionState.READY -> rawName.substringBefore(" (").trim().ifEmpty { "B-Link" }
                            BleConnectionState.CONNECTING -> "Connecting…"
                            BleConnectionState.DISCOVERING_SERVICES -> "Discovering GATT…"
                            BleConnectionState.DISCONNECTED -> "Not Connected"
                        }
                        val macSubtitle = if (connState == BleConnectionState.READY && rawName.contains("(")) {
                            rawName.substringAfter("(").substringBefore(")").trim()
                        } else {
                            null
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = primaryTitle,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = CobraColors.TextPrimary
                            )
                            if (!macSubtitle.isNullOrBlank()) {
                                Text(
                                    text = macSubtitle,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = CobraColors.TextMuted
                                )
                            }
                        }
                    }

                    if (connState != BleConnectionState.DISCONNECTED) {
                        OutlinedButton(
                            onClick = {
                                CobraHaptics.click(view)
                                viewModel.disconnect()
                            },
                            border = BorderStroke(1.dp, CobraColors.Danger.copy(alpha = 0.7f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("Disconnect", color = CobraColors.Danger, fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }

                if (connState == BleConnectionState.READY || matched != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusTile(
                            label = "LOCK",
                            value = lockState.label,
                            color = if (lockState == LockState.OPEN) CobraColors.CobraGreen else CobraColors.Amber,
                            modifier = Modifier.weight(1f)
                        )
                        StatusTile(
                            label = "ESC LINK",
                            value = linkState.label.substringBefore(" ("),
                            color = if (linkState == LinkState.ESTABLISHED) CobraColors.CobraGreen else CobraColors.Amber,
                            modifier = Modifier.weight(1.35f)
                        )
                        StatusTile(
                            label = "MTU",
                            value = "${mtu}B",
                            color = if (mtu >= 140) CobraColors.CobraGreen else CobraColors.Amber,
                            modifier = Modifier.weight(0.75f)
                        )
                    }
                }

                if (matched != null || fwId != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CobraColors.SurfaceVariant, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Memory, contentDescription = null, tint = CobraColors.CobraGreen, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = matched?.controller?.name ?: "Castle ESC",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = CobraColors.TextPrimary
                            )
                            Text(
                                text = buildString {
                                    append("FW ${matched?.firmware?.version ?: "?"} · ${fwId ?: "?"}")
                                    if (!blinkVer.isNullOrBlank()) append(" · B-Link $blinkVer")
                                },
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = CobraColors.TextSecondary
                            )
                        }
                    }
                }

                if (awaitingPowerCycle) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CobraColors.AmberDark.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                            .border(1.dp, CobraColors.Amber, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                CircularProgressIndicator(
                                    modifier = Modifier.requiredSize(16.dp),
                                    strokeWidth = 2.dp,
                                    color = CobraColors.Amber
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "POWER-CYCLE ESC TO LINK",
                                    color = CobraColors.Amber,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    lineHeight = 17.sp
                                )
                            }
                            Text(
                                text = "Cancel",
                                color = CobraColors.TextSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clickable { viewModel.cancelPowerCycleAutoReconnect() }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }
                        Text(
                            text = "Unplug & replug battery once — CobraLink auto-reconnects, unlocks (PIN $pin), and loads settings.",
                            color = CobraColors.TextPrimary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                    }
                }

                if (connState == BleConnectionState.READY) {
                    if (lockState != LockState.OPEN) {
                        Button(
                            onClick = { viewModel.retryUnlock() },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CobraColors.Amber, contentColor = Color.Black)
                        ) {
                            Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Unlock B-Link (PIN $pin)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    } else {
                        if (linkState != LinkState.ESTABLISHED) {
                            Button(
                                onClick = { viewModel.enterCastleLinkModeAndLoad() },
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = CobraColors.Amber, contentColor = Color.Black)
                            ) {
                                Text("Retry Castle Link Mode", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            QuickJumpTile(
                                label = "Settings",
                                icon = Icons.Default.Tune,
                                accent = CobraColors.CobraGreen,
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    CobraHaptics.tabTap(view)
                                    viewModel.ensureSettingsLoaded()
                                    onNavigateToSettings()
                                }
                            )
                            QuickJumpTile(
                                label = "Curves",
                                icon = Icons.Default.Timeline,
                                accent = CobraColors.Amber,
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    CobraHaptics.tabTap(view)
                                    onNavigateToCurves()
                                }
                            )
                            QuickJumpTile(
                                label = "Logs",
                                icon = Icons.AutoMirrored.Filled.ShowChart,
                                accent = CobraColors.InfoBlue,
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    CobraHaptics.tabTap(view)
                                    viewModel.queryEscDataLogs()
                                    onNavigateToLogs()
                                }
                            )
                        }
                    }
                }

                if (isBusy && busyMsg != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = CobraColors.CobraGreen
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(busyMsg!!, color = CobraColors.CobraGreen, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Big, Clean PIN & Scan Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CobraColors.Surface, RoundedCornerShape(14.dp))
                    .border(1.dp, CobraColors.Border, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .background(CobraColors.Background, RoundedCornerShape(10.dp))
                            .border(1.dp, CobraColors.Border, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (lockState == LockState.OPEN) Icons.Default.LockOpen else Icons.Default.Lock,
                            contentDescription = null,
                            tint = CobraColors.CobraGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("PIN", fontSize = 13.sp, color = CobraColors.TextMuted, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(10.dp))
                        BasicTextField(
                            value = pin,
                            onValueChange = { viewModel.updatePin(it) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = CobraColors.TextPrimary
                            ),
                            cursorBrush = SolidColor(CobraColors.CobraGreen),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Only run pulse ticker while actively scanning (zero idle GPU/battery draw when stopped)
                    val scanScale = if (isScanning) {
                        val scanPulse = rememberInfiniteTransition(label = "scanPulse")
                        scanPulse.animateFloat(
                            initialValue = 1f,
                            targetValue = 1.045f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(650, easing = FastOutSlowInEasing),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "scanScale"
                        ).value
                    } else {
                        1f
                    }
                    Button(
                        onClick = {
                            CobraHaptics.click(view)
                            if (!hasBlePermissions) {
                                onRequestPermissions()
                            } else if (isScanning) {
                                viewModel.stopScan()
                            } else {
                                viewModel.startScan()
                            }
                        },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isScanning) CobraColors.Amber else CobraColors.CobraGreen,
                            contentColor = CobraColors.OnPrimary
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .graphicsLayer {
                                scaleX = scanScale
                                scaleY = scanScale
                            },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = if (isScanning) Icons.AutoMirrored.Filled.BluetoothSearching else Icons.Default.Bluetooth,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (isScanning) "Stop" else "Scan", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Factory PIN: 1234 · Saved automatically",
                        color = CobraColors.TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (rememberedAddr != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (autoConnect) CobraColors.CobraGreenDark else CobraColors.Background)
                                .border(
                                    1.dp,
                                    if (autoConnect) CobraColors.CobraGreen.copy(alpha = 0.65f) else CobraColors.Border,
                                    RoundedCornerShape(7.dp)
                                )
                                .clickable {
                                    CobraHaptics.tick(view)
                                    viewModel.setAutoConnectLastBlink(!autoConnect)
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (autoConnect) "Auto-Connect ON" else "Auto-Connect",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (autoConnect) CobraColors.CobraGreen else CobraColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // Section Header with clean inline All BLE filter toggle
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (showAll) "NEARBY BLE DEVICES" else "CASTLE B-LINK ADAPTERS",
                    color = CobraColors.TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (showAll) CobraColors.SurfaceHighlight else CobraColors.Surface)
                        .border(1.dp, if (showAll) CobraColors.InfoBlue else CobraColors.Border, RoundedCornerShape(8.dp))
                        .clickable { viewModel.setShowAllBleDevices(!showAll) }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "All BLE (${devices.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (showAll) CobraColors.InfoBlue else CobraColors.TextSecondary
                    )
                }
            }
        }

        if (visibleDevices.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CobraColors.Surface, RoundedCornerShape(14.dp))
                        .border(1.dp, CobraColors.Border, RoundedCornerShape(14.dp))
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (isScanning) "Searching for Castle B-Link…" else "Power on your Cobra 5HV and tap Scan",
                        color = CobraColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Make sure Castle Link 2 is closed so your B-Link dongle advertises.",
                        color = CobraColors.TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            items(visibleDevices, key = { it.address }) { dev ->
                val isLastUsed = rememberedAddr != null && dev.address.equals(rememberedAddr, ignoreCase = true)
                val alias = deviceAliases[DeviceAliasStore.normalizeAddress(dev.address)]
                ScannedDeviceCard(
                    device = dev,
                    alias = alias,
                    isLastUsed = isLastUsed,
                    enabled = !isBusy,
                    onEditAlias = {
                        CobraHaptics.click(view)
                        editingAliasDevice = dev
                    },
                    onConnect = {
                        CobraHaptics.click(view)
                        viewModel.connectAndUnlock(dev)
                    }
                )
            }
        }

        // Clean Offline Preview Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CobraColors.Surface, RoundedCornerShape(14.dp))
                    .border(1.dp, CobraColors.Border, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "OFFLINE PREVIEW",
                    color = CobraColors.TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            viewModel.loadDemoCobra5HvSettings()
                            onNavigateToSettings()
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("5HV Settings", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = CobraColors.CobraGreen, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = {
                            CobraHaptics.click(view)
                            viewModel.loadDemoCobra5HvLog()
                            onNavigateToLogs()
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("8S Data Log", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = CobraColors.InfoBlue, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        // Trackside Pit Tools Card (LiPo Check, Speed & Gearing, Castle Codes)
        item {
            PitToolsLaunchCard(
                onOpenTool = { tabIdx ->
                    CobraHaptics.click(view)
                    pitToolsInitialTab = tabIdx
                    showPitTools = true
                    viewModel.logUiAction("PIT_TOOLS", "Opened tab $tabIdx")
                }
            )
        }
    }

    if (showPitTools) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showPitTools = false },
            sheetState = sheetState,
            containerColor = CobraColors.Surface
        ) {
            PitToolsSheetContent(
                initialTab = pitToolsInitialTab,
                onDismiss = { showPitTools = false }
            )
        }
    }
    val aliasTarget = editingAliasDevice
    if (aliasTarget != null) {
        val existing = deviceAliases[DeviceAliasStore.normalizeAddress(aliasTarget.address)]
        var nickText by remember(aliasTarget.address) { mutableStateOf(existing?.nickname ?: "") }
        var noteText by remember(aliasTarget.address) { mutableStateOf(existing?.note ?: "") }
        AlertDialog(
            onDismissRequest = { editingAliasDevice = null },
            containerColor = CobraColors.Surface,
            title = {
                Text("Name Your Rig", color = CobraColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${aliasTarget.name} (${aliasTarget.address})",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = CobraColors.TextMuted
                    )
                    OutlinedTextField(
                        value = nickText,
                        onValueChange = { nickText = it.take(28) },
                        label = { Text("Rig Nickname (e.g. Kraton 8S EXB)", fontSize = 12.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CobraColors.CobraGreen,
                            unfocusedBorderColor = CobraColors.Border,
                            focusedTextColor = CobraColors.TextPrimary,
                            unfocusedTextColor = CobraColors.TextPrimary
                        )
                    )
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it.take(48) },
                        label = { Text("Gearing / Motor Note (e.g. 23/39 · 1100KV)", fontSize = 12.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CobraColors.CobraGreen,
                            unfocusedBorderColor = CobraColors.Border,
                            focusedTextColor = CobraColors.TextPrimary,
                            unfocusedTextColor = CobraColors.TextPrimary
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        CobraHaptics.confirm(view)
                        viewModel.setDeviceAlias(aliasTarget.address, nickText, noteText)
                        editingAliasDevice = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CobraColors.CobraGreen, contentColor = CobraColors.OnPrimary)
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingAliasDevice = null }) {
                    Text("Cancel", color = CobraColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun QuickJumpTile(
    label: String,
    icon: ImageVector,
    accent: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val view = LocalView.current
    Row(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(accent.copy(alpha = 0.16f))
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .springClickable(enabled = enabled, pressedScale = 0.94f) {
                CobraHaptics.tick(view)
                onClick()
            }
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            color = accent,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ScannedDeviceCard(
    device: ScannedBleDevice,
    alias: DeviceAlias?,
    isLastUsed: Boolean,
    enabled: Boolean,
    onEditAlias: () -> Unit,
    onConnect: () -> Unit
) {
    val borderColor = if (device.isCastleBlink) CobraColors.CobraGreen.copy(alpha = 0.65f) else CobraColors.Border
    val displayTitle = alias?.nickname?.takeIf { it.isNotBlank() } ?: device.name
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CobraColors.Surface, RoundedCornerShape(14.dp))
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (device.isCastleBlink) Icons.Default.BluetoothConnected else Icons.Default.Bluetooth,
            contentDescription = null,
            tint = if (device.isCastleBlink) CobraColors.CobraGreen else CobraColors.TextMuted,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = displayTitle,
                    color = CobraColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (device.isCastleBlink) {
                    Text(
                        text = if (isLastUsed) "LAST USED" else "B-LINK",
                        color = CobraColors.CobraGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(CobraColors.CobraGreenDark, RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            if (!alias?.note.isNullOrBlank()) {
                Text(
                    text = alias!!.note,
                    fontSize = 12.sp,
                    color = CobraColors.CobraGreen,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = buildString {
                    append(device.address)
                    append(" · ${device.rssi} dBm")
                    device.advertisedEscPrefix?.let { append(" · $it") }
                },
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = CobraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (device.isCastleBlink) {
            IconButton(
                onClick = onEditAlias,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = "Rename rig",
                    tint = CobraColors.TextMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        Button(
            onClick = onConnect,
            enabled = enabled,
            modifier = Modifier.heightIn(min = 42.dp),
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (device.isCastleBlink) CobraColors.CobraGreen else CobraColors.SurfaceHighlight,
                contentColor = if (device.isCastleBlink) CobraColors.OnPrimary else CobraColors.TextPrimary
            )
        ) {
            Text("Connect", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}

@Composable
private fun StatusTile(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(CobraColors.SurfaceVariant, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = CobraColors.TextMuted,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp,
            maxLines = 1,
            softWrap = false
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            lineHeight = 14.sp,
            color = color,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
