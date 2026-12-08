@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.vesc

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.core.ui.AppTheme
import com.prabhjot.core.ui.Motion
import com.prabhjot.core.ui.segmentShape
import com.prabhjot.core.ui.ScrollToTopOnBack
import com.prabhjot.core.ui.springPress
import com.prabhjot.core.ui.staggeredEntrance
import com.prabhjot.core.update.UpdateBanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { RideApp() } }
    }
}

@Composable
private fun RideApp() {
    val context = LocalContext.current
    val live by RideService.live.collectAsStateWithLifecycle()
    val store = remember { RideStore.get(context) }
    val rides by store.rides.collectAsStateWithLifecycle()
    var deviceName by remember { mutableStateOf(VescPrefs.deviceName(context)) }
    var showScanner by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val haptics = LocalHapticFeedback.current

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { store.refresh() }
        permissions.launch(
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        )
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(if (live.riding) "Riding" else "Ride Dash") },
                actions = {
                    IconButton(onClick = { showSettings = true }) { Icon(Icons.Filled.Settings, "Settings") }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        val scroll = rememberScrollState()
        ScrollToTopOnBack(scroll)
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .verticalScroll(scroll)
                .padding(bottom = 32.dp)
        ) {
            UpdateBanner(slug = "vesc")
            AnimatedContent(
                targetState = live.riding,
                transitionSpec = {
                    (fadeIn(Motion.smooth()) + scaleIn(Motion.smooth(), initialScale = 0.94f)) togetherWith fadeOut(Motion.snappy())
                },
                label = "mode",
            ) { riding ->
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (riding) {
                        LiveDash(live)
                        val interaction = remember { MutableInteractionSource() }
                        Button(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                RideService.stop(context)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            interactionSource = interaction,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                                .springPress(interaction),
                        ) { Text("End ride", style = MaterialTheme.typography.titleMedium) }
                    } else {
                        StartCard(
                            deviceName = deviceName,
                            onPick = { showScanner = true },
                            onStart = {
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                RideService.start(context)
                            },
                        )
                        RideHistory(rides, onDelete = { id -> store.delete(id) })
                    }
                }
            }
        }
    }

    if (showScanner) {
        ScannerDialog(
            onPicked = { addr, name ->
                VescPrefs.setDevice(context, addr, name)
                deviceName = name
                showScanner = false
            },
            onDismiss = { showScanner = false },
        )
    }
    if (showSettings) {
        SettingsDialog(
            onChangeController = { showSettings = false; showScanner = true },
            onDismiss = { showSettings = false },
        )
    }
}

@Composable
private fun LiveDash(l: RideLive) {
    val scheme = MaterialTheme.colorScheme
    val speed by animateFloatAsState(l.speedKmh, Motion.smooth(), label = "speed")
    val battery by animateFloatAsState((l.batteryPercent.coerceAtLeast(0)) / 100f, Motion.gentle(), label = "batt")
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    val v = l.values

    Card(
        shape = RoundedCornerShape(36.dp),
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    speed.roundToInt().toString(),
                    fontSize = 96.sp,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.displayLarge,
                )
                Text("km/h" + if (!l.gpsOk) " · waiting for GPS" else "", style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant)
            }
            Box(contentAlignment = Alignment.Center) {
                CircularWavyProgressIndicator(progress = { battery }, modifier = Modifier.size(120.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (l.batteryPercent >= 0) "${l.batteryPercent}%" else "—",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(v?.let { "%.1f V".format(it.voltage) } ?: "", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (!l.connected) {
            Row(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                LoadingIndicator(Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Text("Connecting to controller… (bike powered on?)", style = MaterialTheme.typography.bodyMedium)
            }
        }
        v?.fault?.let { VescProtocol.faultName(it) }?.let {
            Text(
                "⚠ $it",
                color = scheme.error,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(start = 24.dp, bottom = 16.dp),
            )
        }
    }

    val elapsedMin = ((now - l.startedAt) / 60_000L).toInt()
    val tiles = listOf(
        "Power" to (v?.let { "${it.powerW.roundToInt()} W" } ?: "—"),
        "Battery current" to (v?.let { "%.1f A".format(it.inputCurrent) } ?: "—"),
        "Distance" to "%.2f km".format(l.distanceKm),
        "Time" to "%d:%02d".format(elapsedMin / 60, elapsedMin % 60),
        "Energy" to "%.0f Wh".format(l.whUsed) + if (l.distanceKm > 0.1f) " · ${(l.whUsed / l.distanceKm).roundToInt()} Wh/km" else "",
        "Top speed" to "${l.maxSpeedKmh.roundToInt()} km/h",
        "Motor temp" to (v?.let { "${it.tempMotor.roundToInt()}°C" } ?: "—"),
        "Controller temp" to (v?.let { "${it.tempFet.roundToInt()}°C" } ?: "—"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        tiles.chunked(2).forEachIndexed { row, pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                pair.forEachIndexed { col, (label, value) ->
                    val rows = (tiles.size + 1) / 2
                    val big = 24.dp
                    val small = 6.dp
                    val shape = RoundedCornerShape(
                        topStart = if (row == 0 && col == 0) big else small,
                        topEnd = if (row == 0 && col == 1) big else small,
                        bottomEnd = if (row == rows - 1 && col == 1) big else small,
                        bottomStart = if (row == rows - 1 && col == 0) big else small,
                    )
                    Surface(
                        shape = shape,
                        color = scheme.surfaceContainer,
                        modifier = Modifier
                            .weight(1f)
                            .staggeredEntrance(row * 2 + col, true),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
    if (l.cellsGuessed && l.cells > 0) {
        Text(
            "Battery % assumes a ${l.cells}S pack. Set the real cell count in Settings.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.outline,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}

@Composable
private fun StartCard(deviceName: String?, onPick: () -> Unit, onStart: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Card(
        shape = RoundedCornerShape(36.dp),
        colors = CardDefaults.cardColors(containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (deviceName == null) {
                Text("Connect your controller", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Works with a VESC that has Bluetooth (VESC Express or a BLE module). Turn the bike on, then find it.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                FilledTonalButton(onClick = onPick) {
                    Icon(Icons.Filled.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Find controller")
                }
            } else {
                Text("Ready to ride", style = MaterialTheme.typography.headlineSmall)
                Text("Controller: $deviceName", style = MaterialTheme.typography.bodyMedium)
                val interaction = remember { MutableInteractionSource() }
                Button(
                    onClick = onStart,
                    interactionSource = interaction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .springPress(interaction),
                ) {
                    Icon(Icons.Filled.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Start ride", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun RideHistory(rides: List<Ride>, onDelete: (Long) -> Unit) {
    if (rides.isEmpty()) return
    val fmt = remember { SimpleDateFormat("EEE MMM d · h:mm a", Locale.getDefault()) }
    var confirm by remember { mutableStateOf<Ride?>(null) }
    Text("Rides", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp, top = 8.dp))
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        rides.forEachIndexed { i, r ->
            Surface(
                shape = segmentShape(i, rides.size),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.staggeredEntrance(i, true),
            ) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(fmt.format(Date(r.start)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text(
                            "%.1f km · %d min · avg %.0f km/h".format(r.distanceKm, r.minutes, r.avgSpeedKmh),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            "%.0f Wh%s · top %.0f km/h · peak %.0f W · motor %.0f°C".format(
                                r.whUsed, if (r.whPerKm > 0) " (%.0f Wh/km)".format(r.whPerKm) else "",
                                r.maxSpeedKmh, r.maxPowerW, r.maxTempMotor,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { confirm = r }) { Icon(Icons.Filled.Delete, "Delete ride") }
                }
            }
        }
    }
    confirm?.let { r ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Delete this ride?") },
            confirmButton = { TextButton(onClick = { onDelete(r.id); confirm = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun ScannerDialog(onPicked: (String, String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val found = remember { mutableStateMapOf<String, Pair<String, Int>>() } // address -> (name, rssi)
    DisposableEffect(Unit) {
        val scanner = context.getSystemService(BluetoothManager::class.java).adapter?.bluetoothLeScanner
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: result.device.name ?: return
                found[result.device.address] = name to result.rssi
            }
        }
        try {
            scanner?.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
        } catch (_: SecurityException) {
        }
        onDispose {
            try {
                scanner?.stopScan(cb)
            } catch (_: Exception) {
            }
        }
    }
    val sorted = found.entries.sortedWith(
        compareByDescending<Map.Entry<String, Pair<String, Int>>> { it.value.first.contains("vesc", ignoreCase = true) }
            .thenByDescending { it.value.second }
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Find controller") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LoadingIndicator(Modifier.size(28.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Scanning… VESC devices show first.", style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                sorted.take(12).forEachIndexed { i, (addr, info) ->
                    Surface(
                        onClick = { onPicked(addr, info.first) },
                        shape = segmentShape(i, sorted.take(12).size),
                        color = if (info.first.contains("vesc", true)) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                            Text(info.first, style = MaterialTheme.typography.titleSmall)
                            Text("$addr · ${info.second} dBm", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SettingsDialog(onChangeController: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var cells by remember { mutableIntStateOf(VescPrefs.cells(context)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Battery cells in series", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(onClick = { cells = (cells - 1).coerceAtLeast(0) }) { Text("−") }
                    Text(
                        if (cells == 0) "Auto" else "${cells}S",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                    FilledTonalIconButton(onClick = { cells = (cells + 1).coerceAtMost(30) }) { Text("+") }
                }
                Text(
                    "E.g. a 72V pack is usually 20S, 52V is 14S. Used for the battery % estimate.",
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = onChangeController) { Text("Change controller") }
            }
        },
        confirmButton = {
            TextButton(onClick = { VescPrefs.setCells(context, cells); onDismiss() }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
