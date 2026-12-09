@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.bambu

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.core.live.LiveUpdates
import com.prabhjot.core.ui.AppTheme
import com.prabhjot.core.ui.Motion
import com.prabhjot.core.ui.ShapeBadge
import com.prabhjot.core.ui.segmentShape
import com.prabhjot.core.ui.ScrollToTopOnBack
import com.prabhjot.core.ui.keepVisibleWhenFocused
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.prabhjot.core.ui.staggeredEntrance
import com.prabhjot.core.update.UpdateBanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { BambuApp() } }
    }

    override fun onStart() {
        super.onStart()
        MonitorService.setAppVisible(this, true)
    }

    override fun onResume() {
        super.onResume()
        MonitorService.start(this)
    }

    override fun onStop() {
        MonitorService.setAppVisible(this, false)
        super.onStop()
    }
}

@Composable
private fun BambuApp() {
    val context = LocalContext.current
    var configured by remember { mutableStateOf(PrinterConfig.load(context) != null) }
    var editing by remember { mutableStateOf(false) }
    val status by MonitorService.status.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    // Back from printer settings returns to the dashboard instead of leaving the app.
    androidx.activity.compose.BackHandler(enabled = configured && editing) { editing = false }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        MonitorService.start(context)
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(if (!configured || editing) "Set up printer" else "Print Monitor") },
                actions = {
                    if (configured && !editing) {
                        IconButton(onClick = { editing = true }) { Icon(Icons.Filled.Settings, "Printer settings") }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
        ) {
            UpdateBanner(slug = "bambu")
            AnimatedContent(
                targetState = !configured || editing,
                transitionSpec = {
                    (fadeIn(Motion.smooth()) + scaleIn(Motion.smooth(), initialScale = 0.96f)) togetherWith fadeOut(Motion.snappy())
                },
                label = "screen",
            ) { setup ->
                if (setup) {
                    SetupScreen(
                        isEditing = configured,
                        onSaved = {
                            configured = true
                            editing = false
                            MonitorService.restart(context)
                        },
                        onCancel = { editing = false },
                        onForget = {
                            context.stopService(android.content.Intent(context, MonitorService::class.java))
                            PrinterConfig.forget(context)
                            configured = false
                            editing = false
                        },
                    )
                } else {
                    Dashboard(status)
                }
            }
        }
    }
}

@Composable
private fun Dashboard(s: PrinterStatus) {
    val scheme = MaterialTheme.colorScheme
    val progress by animateFloatAsState(s.percent / 100f, Motion.gentle(), label = "progress")
    val scroll = rememberScrollState()
    ScrollToTopOnBack(scroll)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Hero: wavy progress ring
        Card(
            shape = RoundedCornerShape(36.dp),
            colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerHigh),
            modifier = Modifier
                .fillMaxWidth()
                .staggeredEntrance(0, true),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (s.isPrinting) {
                        CircularWavyProgressIndicator(progress = { progress }, modifier = Modifier.size(220.dp))
                    } else {
                        ShapeBadge(
                            icon = if (s.connected) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                            spinning = s.connected,
                            container = if (s.connected) scheme.primaryContainer else scheme.errorContainer,
                            content = if (s.connected) scheme.onPrimaryContainer else scheme.onErrorContainer,
                            size = 180.dp,
                            shape = MaterialShapes.Cookie9Sided.toShape(),
                        )
                    }
                    if (s.isPrinting) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            AnimatedContent(targetState = s.percent, label = "pct") { pct ->
                                Text("$pct%", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.SemiBold)
                            }
                            Text(s.stateLabel, style = MaterialTheme.typography.titleMedium, color = scheme.primary)
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    text = if (s.isPrinting) s.jobName.ifBlank { "Untitled print" } else s.stateLabel,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = buildList {
                    if (s.isPrinting && s.remainingMin > 0) add("${formatMinutes(s.remainingMin)} left")
                    if (s.isPrinting && s.totalLayers > 0) add("Layer ${s.layer} of ${s.totalLayers}")
                    if (!s.isPrinting && s.connected) add("Connected. You'll get a Live Update when a print starts.")
                }.joinToString(" · ")
                if (sub.isNotEmpty()) {
                    Text(sub, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
        }

        AnimatedVisibility(visible = !s.connected && s.error != null) {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = scheme.errorContainer, contentColor = scheme.onErrorContainer),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    LoadingIndicator(Modifier.size(36.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(s.error ?: "", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        // Temperatures
        Text("Temperatures", style = MaterialTheme.typography.titleSmall, color = scheme.primary, modifier = Modifier.padding(start = 8.dp, top = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            val temps = listOf(
                Triple("Nozzle", s.nozzle, s.nozzleTarget),
                Triple("Bed", s.bed, s.bedTarget),
                Triple("Chamber", s.chamber, null),
            )
            temps.forEachIndexed { i, (label, cur, target) ->
                val shape = when (i) {
                    0 -> RoundedCornerShape(24.dp, 6.dp, 6.dp, 24.dp)
                    temps.lastIndex -> RoundedCornerShape(6.dp, 24.dp, 24.dp, 6.dp)
                    else -> RoundedCornerShape(6.dp)
                }
                Surface(
                    shape = shape,
                    color = scheme.surfaceContainer,
                    modifier = Modifier
                        .weight(1f)
                        .staggeredEntrance(i + 1, true),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                        Text(
                            cur?.let { "${it.toInt()}°" } ?: "—",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (target != null && target > 0f) {
                            Text("→ ${target.toInt()}°", style = MaterialTheme.typography.labelSmall, color = scheme.outline)
                        }
                    }
                }
            }
        }

        NotificationAndWidget(s)
        ReliabilityChecks()
    }
}

/** Notification style (Live Update / Compact / Hidden) and a one-tap "add widget". */
@Composable
private fun NotificationAndWidget(s: PrinterStatus) {
    val context = LocalContext.current
    var style by remember { mutableStateOf(NotifPrefs.default(context)) }
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose { }
    }
    val override = remember(tick, s.jobKey) { if (s.isPrinting) NotifPrefs.override(context, s.jobKey) else null }

    Text("Notification", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp, top = 4.dp))
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                NotifStyle.entries.forEachIndexed { i, option ->
                    SegmentedButton(
                        selected = style == option,
                        onClick = {
                            style = option
                            NotifPrefs.setDefault(context, option)
                        },
                        shape = SegmentedButtonDefaults.itemShape(i, NotifStyle.entries.size),
                    ) { Text(option.label, maxLines = 1) }
                }
            }
            Text(
                when (style) {
                    NotifStyle.LIVE -> "Status-bar chip with a live countdown, lock screen and the top of your notifications."
                    NotifStyle.COMPACT -> "A quiet notification with the progress bar, no chip."
                    NotifStyle.HIDDEN -> "Just a tiny line at the bottom of your notifications. You still get an alert when it finishes or fails."
                },
                style = MaterialTheme.typography.bodySmall,
            )
            if (override != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (override == NotifPrefs.DISMISSED) "You dismissed it for this print." else "Changed to ${override.lowercase()} for this print.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        NotifPrefs.setOverride(context, s.jobKey, null)
                        tick++
                    }) { Text("Show again") }
                }
            }
            Text("When nothing is printing", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
            var idle by remember { mutableStateOf(NotifPrefs.idleMode(context)) }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                IdleMode.entries.forEachIndexed { i, option ->
                    SegmentedButton(
                        selected = idle == option,
                        onClick = {
                            idle = option
                            NotifPrefs.setIdleMode(context, option)
                        },
                        shape = SegmentedButtonDefaults.itemShape(i, IdleMode.entries.size),
                    ) { Text(option.label, maxLines = 1) }
                }
            }
            Text(
                when (idle) {
                    IdleMode.HIDE -> "No notification while the printer is idle. It comes back by itself when a print starts (the app checks every few minutes, instantly when you open it)."
                    IdleMode.QUIET -> "A tiny \"Watching your printer\" line stays at the bottom. Swipe it away and it stays gone until the next print."
                },
                style = MaterialTheme.typography.bodySmall,
            )
            val manager = remember { context.getSystemService(android.appwidget.AppWidgetManager::class.java) }
            if (manager?.isRequestPinAppWidgetSupported == true) {
                FilledTonalButton(onClick = {
                    manager.requestPinAppWidget(android.content.ComponentName(context, PrintWidget::class.java), null, null)
                }) { Text("Add progress widget to home screen") }
            }
        }
    }
}

/** The three switches that make background monitoring rock-solid; each disappears once done. */
@Composable
private fun ReliabilityChecks() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose { }
    }
    val checks = remember(tick) {
        buildList {
            if (!LiveUpdates.canPostPromoted(context)) {
                add(Triple("Allow Live Updates", "Shows print progress as a chip in the status bar and on the lock screen.") { LiveUpdates.openPromotionSettings(context) })
            }
            if (!LiveUpdates.isBatteryUnrestricted(context)) {
                add(Triple("Keep connected in the background", "Lets the print notification come back by itself when a print starts, and stops Android pausing the connection overnight.") { LiveUpdates.requestBatteryUnrestricted(context) })
            }
        }
    }
    if (checks.isEmpty()) return
    Text("Finish setup", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp, top = 4.dp))
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        checks.forEachIndexed { i, (title, body, action) ->
            Surface(shape = segmentShape(i, checks.size), color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        Text(body, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.width(12.dp))
                    FilledTonalButton(onClick = action) { Text("Fix") }
                }
            }
        }
    }
}

@Composable
private fun SetupScreen(isEditing: Boolean, onSaved: () -> Unit, onCancel: () -> Unit, onForget: () -> Unit) {
    val context = LocalContext.current
    val existing = remember { PrinterConfig.load(context) }
    var ip by remember { mutableStateOf(existing?.ip ?: "") }
    var serial by remember { mutableStateOf(existing?.serial ?: "") }
    var code by remember { mutableStateOf(existing?.accessCode ?: "") }
    var scanning by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<FoundPrinter>?>(null) }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    ScrollToTopOnBack(scroll)
    // Back clears a discovery result list before leaving setup.
    androidx.activity.compose.BackHandler(enabled = found != null && scroll.value == 0) { found = null }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding() // keep the field you're typing in above the keyboard
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Build, null)
                    Spacer(Modifier.width(10.dp))
                    Text("No printer changes needed", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    "This app only reads status, which Bambu allows in normal cloud mode, so Bambu Handy keeps " +
                        "working. You just need the printer's 8-digit access code from its Settings → Network " +
                        "(WLAN) screen. Only if it can't connect: turn on LAN Only mode, then Developer Mode.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        Button(
            onClick = {
                scanning = true
                scope.launch {
                    found = withContext(Dispatchers.IO) {
                        try {
                            Discovery.scan(context)
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }
                    scanning = false
                    found?.singleOrNull()?.let { ip = it.ip; serial = it.serial }
                }
            },
            enabled = !scanning,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (scanning) LoadingIndicator(Modifier.size(24.dp)) else Icon(Icons.Filled.Search, null)
            Spacer(Modifier.width(8.dp))
            Text(if (scanning) "Listening on Wi-Fi…" else "Find my printer on Wi-Fi")
        }

        found?.let { list ->
            if (list.isEmpty()) {
                Text(
                    "No printer heard. Make sure the phone is on the same Wi-Fi, or type the details below.",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    list.forEachIndexed { i, p ->
                        Surface(
                            onClick = { ip = p.ip; serial = p.serial },
                            shape = segmentShape(i, list.size),
                            color = if (serial == p.serial) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                Text(p.name, style = MaterialTheme.typography.titleSmall)
                                Text("${p.ip} · ${p.serial}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }

        // Next / Done on the keyboard walk through the form; the active field always stays visible.
        OutlinedTextField(
            value = ip, onValueChange = { ip = it }, label = { Text("Printer IP address") },
            singleLine = true, modifier = Modifier.fillMaxWidth().keepVisibleWhenFocused(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )
        OutlinedTextField(
            value = serial, onValueChange = { serial = it }, label = { Text("Serial number") },
            singleLine = true, modifier = Modifier.fillMaxWidth().keepVisibleWhenFocused(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Next),
        )
        OutlinedTextField(
            value = code, onValueChange = { code = it }, label = { Text("Access code") },
            singleLine = true, modifier = Modifier.fillMaxWidth().keepVisibleWhenFocused(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
        )

        Button(
            onClick = {
                PrinterConfig.save(context, PrinterConfig(ip, serial, code))
                onSaved()
            },
            enabled = ip.isNotBlank() && serial.isNotBlank() && code.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save and connect") }

        if (isEditing) {
            Row {
                TextButton(onClick = onCancel) { Text("Cancel") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onForget) { Text("Forget printer") }
            }
        }
    }
}
