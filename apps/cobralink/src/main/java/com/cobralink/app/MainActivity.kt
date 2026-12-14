package com.cobralink.app

import android.widget.Toast
import com.cobralink.app.ui.LocalPageBackEnabled
import com.cobralink.app.ui.LocalPagerSwipeLock
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import com.cobralink.app.ble.BleConnectionState
import com.cobralink.app.hobbywing.HobbyWingViewModel
import com.cobralink.app.ui.AppIconManager
import com.cobralink.app.ui.AppSettingsScreen
import com.cobralink.app.ui.CobraHaptics
import com.cobralink.app.ui.CobraLaunchOverlay
import com.cobralink.app.ui.CobraLinkViewModel
import com.cobralink.app.ui.ConnectScreen
import com.cobralink.app.ui.ConsoleScreen
import com.cobralink.app.ui.CurvesScreen
import com.cobralink.app.ui.DataLogScreen
import com.cobralink.app.ui.HobbyWingLabScreen
import com.cobralink.app.ui.SettingsScreen
import com.cobralink.app.ui.springClickable
import com.cobralink.app.ui.SupportProjectDialog
import com.cobralink.app.ui.theme.CobraColors
import com.cobralink.app.ui.theme.CobraLinkTheme
import com.cobralink.app.ui.theme.CobraThemeConfig
import com.cobralink.app.ui.theme.CobraThemePrefs
import com.cobralink.app.update.UpdateNotifier
import kotlin.math.absoluteValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.MaterialTheme

class MainActivity : ComponentActivity() {

    private val viewModel: CobraLinkViewModel by viewModels()
    private val hwViewModel: HobbyWingViewModel by viewModels()
    private val openUpdateDialogRequest = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Edge-to-edge with transparent system bars so the bottom gesture bar blends
        // cleanly into CobraLink's dark bottom bar while keeping instant 1-swipe home!
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        CobraThemePrefs.init(applicationContext)
        AppIconManager.init(applicationContext)
        UpdateNotifier.schedulePeriodicChecks(applicationContext)
        handleUpdateIntent(intent)
        setContent {
            val themeConfig by CobraThemePrefs.config.collectAsState()
            CobraLinkTheme(config = themeConfig) {
                CobraLinkRoot(
                    viewModel = viewModel,
                    hwViewModel = hwViewModel,
                    themeConfig = themeConfig,
                    onUpdateTheme = { transform -> CobraThemePrefs.update(applicationContext, transform) },
                    openUpdateDialogRequest = openUpdateDialogRequest
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleUpdateIntent(intent)
    }

    private fun handleUpdateIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(UpdateNotifier.EXTRA_OPEN_UPDATE_DIALOG, false) == true) {
            UpdateNotifier.cancelNotification(this)
            openUpdateDialogRequest.value = true
            intent.removeExtra(UpdateNotifier.EXTRA_OPEN_UPDATE_DIALOG)
        }
    }
}

private data class NavTab(val label: String, val icon: ImageVector)

@Composable
private fun CobraLinkRoot(
    viewModel: CobraLinkViewModel,
    hwViewModel: HobbyWingViewModel,
    themeConfig: CobraThemeConfig,
    onUpdateTheme: ((CobraThemeConfig) -> CobraThemeConfig) -> Unit,
    openUpdateDialogRequest: MutableStateFlow<Boolean>
) {
    val context = LocalContext.current
    val view = LocalView.current
    val requiredPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN
            )
        }
    }

    fun checkPermissions(): Boolean = requiredPermissions.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    var hasBlePermissions by remember { mutableStateOf(checkPermissions()) }
    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasBlePermissions = checkPermissions()
        if (hasBlePermissions) {
            viewModel.postBanner("Bluetooth permissions granted")
        }
    }

    val tabs = remember {
        listOf(
            NavTab("Connect", Icons.Default.Bluetooth),
            NavTab("Settings", Icons.Default.Tune),
            NavTab("Curves", Icons.Default.Timeline),
            NavTab("Logs", Icons.AutoMirrored.Filled.ShowChart),
            NavTab("Console", Icons.Default.Terminal)
        )
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val coroutineScope = rememberCoroutineScope()
    val selectedTab = pagerState.currentPage
    var lastLoggedTab by remember { mutableIntStateOf(0) }
    var lastTappedTab by remember { mutableIntStateOf(-1) }
    LaunchedEffect(pagerState.currentPage) {
        val page = pagerState.currentPage
        if (page != lastLoggedTab) {
            val forward = page > lastLoggedTab
            lastLoggedTab = page
            if (lastTappedTab != page) {
                CobraHaptics.pageGlide(view, forward = forward)
            }
            lastTappedTab = -1
            viewModel.logUiAction("TAB", "Opened ${tabs[page].label}")
        }
    }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showAboutDonateDialog by remember { mutableStateOf(false) }
    var showAppSettings by remember { mutableStateOf(false) }
    var showHobbyWingLab by remember { mutableStateOf(false) }
    val activeIcon by AppIconManager.selectedIcon.collectAsState()
    val autoMatchIcon by AppIconManager.autoMatchTheme.collectAsState()
    val isDarkTheme = CobraColors.IsDark
    LaunchedEffect(isDarkTheme, autoMatchIcon) {
        if (autoMatchIcon) {
            AppIconManager.syncWithTheme(context, isDarkTheme)
        }
    }
    val pendingOpenUpdate by openUpdateDialogRequest.collectAsState()
    val banner by viewModel.statusBanner.collectAsState()

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {}

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(pendingOpenUpdate) {
        if (pendingOpenUpdate) {
            openUpdateDialogRequest.value = false
            UpdateNotifier.cancelNotification(context)
            viewModel.checkForAppUpdate(silent = false)
            showUpdateDialog = true
        }
    }

    LaunchedEffect(banner) {
        val msg = banner ?: return@LaunchedEffect
        val isPersistent = msg.startsWith("Error", ignoreCase = true) ||
            msg.contains("power cycle", ignoreCase = true) ||
            msg.contains("replug", ignoreCase = true)
        if (!isPersistent) {
            delay(4500L)
            if (viewModel.statusBanner.value == msg) {
                viewModel.dismissBanner()
            }
        }
    }

    val connState by viewModel.connectionState.collectAsState()
    val isBusy by viewModel.isBusy.collectAsState()
    val hapticsEnabled by viewModel.hapticsEnabled.collectAsState()

    // Keep screen awake automatically while reading/writing BLE settings, curves, or data logs
    DisposableEffect(isBusy) {
        view.keepScreenOn = isBusy
        onDispose { view.keepScreenOn = false }
    }

    // Optional Auto-Connect to last-used Castle B-Link on launch
    LaunchedEffect(hasBlePermissions) {
        if (hasBlePermissions) {
            viewModel.tryAutoConnectLastBlink()
        }
    }

    LaunchedEffect(connState) {
        if (connState == BleConnectionState.READY) {
            CobraHaptics.confirm(view)
        }
    }
    val pendingChanges by viewModel.pendingChanges.collectAsState()
    val pendingCurveDiffs by viewModel.pendingCurveDiffs.collectAsState()
    val autoScanOnLaunch by viewModel.autoScanOnLaunch.collectAsState()
    val remoteUpdate by viewModel.remoteUpdate.collectAsState()
    val isCheckingUpdate by viewModel.isCheckingUpdate.collectAsState()
    val updateProgress by viewModel.updateDownloadFraction.collectAsState()
    val hasUpdate = remoteUpdate?.isNewerThanInstalled == true
    var showLaunchSequence by remember { mutableStateOf(themeConfig.launchSequenceEnabled) }
    var appSettled by remember { mutableStateOf(!themeConfig.launchSequenceEnabled) }
    val appSettleScale by animateFloatAsState(
        targetValue = if (appSettled) 1f else 1.02f,
        animationSpec = tween(durationMillis = 240),
        label = "appSettleScale"
    )

    Box(modifier = Modifier.fillMaxSize().background(CobraColors.Background)) {
    Scaffold(
        modifier = Modifier.graphicsLayer {
            scaleX = appSettleScale
            scaleY = appSettleScale
        },
        containerColor = CobraColors.Background,
        topBar = {
            val lockOpen by viewModel.lockState.collectAsState()
            val link by viewModel.linkState.collectAsState()
            val escMatched by viewModel.matchedController.collectAsState()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CobraColors.Background)
                    .statusBarsPadding()
                    .heightIn(min = 64.dp)
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = activeIcon.previewResId),
                    contentDescription = "App settings",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .springClickable(pressedScale = 0.94f) {
                            CobraHaptics.click(view)
                            showAppSettings = true
                        }
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "CobraLink",
                        style = MaterialTheme.typography.titleLarge,
                        color = CobraColors.TextPrimary,
                        maxLines = 1
                    )
                    // Where the link stands, in words: the same three steps as the Connect screen.
                    val (statusText, statusColor) = when {
                        connState == BleConnectionState.READY && link == com.cobralink.app.ble.LinkState.ESTABLISHED ->
                            (escMatched?.controller?.name ?: "ESC") + " linked" to CobraColors.InfoBlue
                        connState == BleConnectionState.READY && lockOpen != com.cobralink.app.ble.LockState.OPEN ->
                            "B-Link locked" to CobraColors.Amber
                        connState == BleConnectionState.READY -> "B-Link connected" to CobraColors.InfoBlue
                        connState == BleConnectionState.DISCONNECTED -> "Not connected" to CobraColors.TextMuted
                        else -> "Connecting…" to CobraColors.Primary
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                        Spacer(Modifier.width(6.dp))
                        Text(statusText, style = MaterialTheme.typography.labelMedium, color = statusColor, maxLines = 1)
                    }
                }
                AnimatedVisibility(visible = hasUpdate, enter = fadeIn(), exit = fadeOut()) {
                    TextButton(onClick = { CobraHaptics.click(view); showUpdateDialog = true }) {
                        Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = CobraColors.Primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Update ${remoteUpdate?.versionName ?: ""}", color = CobraColors.Primary, style = MaterialTheme.typography.labelLarge)
                    }
                }
                IconButton(onClick = {
                    CobraHaptics.click(view)
                    showAboutDonateDialog = true
                }) {
                    Icon(Icons.Default.Favorite, contentDescription = "About and support", tint = CobraColors.TextSecondary)
                }
                IconButton(onClick = {
                    CobraHaptics.click(view)
                    showAppSettings = true
                    viewModel.logUiAction("APP_SETTINGS", "Opened App Settings")
                }) {
                    Icon(Icons.Default.Settings, contentDescription = "App settings", tint = CobraColors.TextSecondary)
                }
            }
        },
        bottomBar = {
            NavigationBar(
                containerColor = CobraColors.Surface,
                tonalElevation = 0.dp
            ) {
                tabs.forEachIndexed { idx, tab ->
                    val selected = selectedTab == idx
                    val badgeCount = when (idx) {
                        1 -> pendingChanges.size
                        2 -> pendingCurveDiffs.size
                        else -> 0
                    }
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            if (pagerState.currentPage != idx) {
                                CobraHaptics.tabTap(view)
                                lastTappedTab = idx
                                coroutineScope.launch { pagerState.animateScrollToPage(idx) }
                            } else {
                                CobraHaptics.tick(view)
                            }
                        },
                        icon = {
                            if (badgeCount > 0) {
                                BadgedBox(badge = {
                                    // Yellow = staged for writing to the ESC
                                    Badge(containerColor = CobraColors.Amber, contentColor = Color(0xFF1A1500)) { Text("$badgeCount") }
                                }) { Icon(tab.icon, contentDescription = null) }
                            } else {
                                Icon(tab.icon, contentDescription = null)
                            }
                        },
                        label = { Text(tab.label, style = MaterialTheme.typography.labelLarge, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = CobraColors.Primary,
                            selectedTextColor = CobraColors.Primary,
                            indicatorColor = CobraColors.PrimaryContainer,
                            unselectedIconColor = CobraColors.TextSecondary,
                            unselectedTextColor = CobraColors.TextSecondary
                        )
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            AnimatedVisibility(
                visible = banner != null,
                enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(160))
            ) {
                val msg = banner ?: ""
                val isErr = msg.startsWith("Error", ignoreCase = true)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (isErr) CobraColors.DangerDark else CobraColors.SurfaceHighlight)
                        .clickable {
                            CobraHaptics.tick(view)
                            viewModel.dismissBanner()
                        }
                        .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isErr) CobraColors.Danger else CobraColors.TextPrimary,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = CobraColors.TextMuted, modifier = Modifier.size(18.dp))
                }
            }

            val pagerSwipeLocked = remember { mutableStateOf(false) }
            // Back from any other tab returns to Connect (the app's main screen) before the app exits.
            BackHandler(enabled = pagerState.currentPage != 0 && !showAppSettings && !showHobbyWingLab) {
                coroutineScope.launch { pagerState.animateScrollToPage(0) }
            }
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f),
                beyondViewportPageCount = 1,
                // Swipe between tabs, except while a finger is on the curve graph (that drag edits the curve).
                userScrollEnabled = !pagerSwipeLocked.value
            ) { page ->
                // Read pager offset inside graphicsLayer so swiping runs in the Render/Draw phase with ZERO recompositions!
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                                .absoluteValue
                                .coerceIn(0f, 1f)
                            alpha = 1f - (0.12f * pageOffset)
                        }
                ) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalPageBackEnabled provides (page == pagerState.currentPage && !showAppSettings && !showHobbyWingLab),
                        LocalPagerSwipeLock provides pagerSwipeLocked
                    ) {
                    when (page) {
                        0 -> ConnectScreen(
                            viewModel = viewModel,
                            hasBlePermissions = hasBlePermissions,
                            onRequestPermissions = { permLauncher.launch(requiredPermissions) },
                            onNavigateToSettings = { coroutineScope.launch { pagerState.animateScrollToPage(1) } },
                            onNavigateToCurves = { coroutineScope.launch { pagerState.animateScrollToPage(2) } },
                            onNavigateToLogs = { coroutineScope.launch { pagerState.animateScrollToPage(3) } }
                        )
                        1 -> SettingsScreen(viewModel = viewModel)
                        2 -> CurvesScreen(viewModel = viewModel)
                        3 -> DataLogScreen(viewModel = viewModel)
                        4 -> ConsoleScreen(viewModel = viewModel)
                    }
                    }
                }
            }
        }
    }

    // While talking to the ESC (especially erase → write → verify), back must not leave the app.
    androidx.compose.runtime.key(isBusy) {
        BackHandler(enabled = isBusy) {
            Toast.makeText(context, "Please wait — CobraLink is still talking to the ESC", Toast.LENGTH_SHORT).show()
        }
    }

    BackHandler(enabled = showAppSettings) {
        CobraHaptics.click(view)
        showAppSettings = false
    }

    AnimatedVisibility(
        visible = showAppSettings,
        enter = slideInHorizontally(initialOffsetX = { it / 4 }, animationSpec = tween(240)) + fadeIn(tween(200)),
        exit = slideOutHorizontally(targetOffsetX = { it / 4 }, animationSpec = tween(200)) + fadeOut(tween(170))
    ) {
        AppSettingsScreen(
            themeConfig = themeConfig,
            onUpdateTheme = onUpdateTheme,
            activeIcon = activeIcon,
            autoMatchIconWithTheme = autoMatchIcon,
            onToggleAutoMatchIcon = { enabled ->
                AppIconManager.setAutoMatchTheme(context, enabled)
                if (enabled) {
                    AppIconManager.syncWithTheme(context, isDarkTheme)
                }
            },
            onSelectIcon = { chosen ->
                val ok = AppIconManager.applyIcon(context, chosen, disableAutoMatch = true)
                if (ok) {
                    CobraHaptics.confirm(view)
                    viewModel.postBanner("App icon set to ${chosen.displayName}")
                    viewModel.logUiAction("ICON", "Changed app icon to ${chosen.id}")
                } else {
                    CobraHaptics.reject(view)
                    viewModel.postBanner("Error: Could not update launcher icon")
                }
            },
            hapticsEnabled = hapticsEnabled,
            onToggleHaptics = { enabled ->
                viewModel.setHapticsEnabled(enabled)
                if (enabled) CobraHaptics.switchToggle(view, true)
            },
            autoScanOnLaunch = autoScanOnLaunch,
            onToggleAutoScanOnLaunch = { enabled ->
                viewModel.setAutoScanOnLaunch(enabled)
                CobraHaptics.switchToggle(view, enabled)
            },
            hasUpdate = hasUpdate,
            latestVersionName = remoteUpdate?.versionName,
            onOpenUpdates = {
                if (!hasUpdate) {
                    viewModel.checkForAppUpdate(silent = false)
                }
                showUpdateDialog = true
            },
            onCopyDebugReport = {
                val report = viewModel.buildFullDiagnosticReport()
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("CobraLink debug report", report))
                viewModel.postBanner("Debug report copied to clipboard")
            },
            onOpenAboutDonate = {
                showAboutDonateDialog = true
                viewModel.logUiAction("SUPPORT", "Opened About & PayPal Donate modal")
            },
            onOpenHobbyWingLab = {
                showHobbyWingLab = true
                viewModel.logUiAction("LAB", "Opened Experimental HobbyWing ESC Lab")
            },
            onBack = { showAppSettings = false }
        )
    }

    BackHandler(enabled = showHobbyWingLab) {
        CobraHaptics.click(view)
        showHobbyWingLab = false
    }

    AnimatedVisibility(
        visible = showHobbyWingLab,
        enter = slideInHorizontally(initialOffsetX = { it / 4 }, animationSpec = tween(240)) + fadeIn(tween(200)),
        exit = slideOutHorizontally(targetOffsetX = { it / 4 }, animationSpec = tween(200)) + fadeOut(tween(170))
    ) {
        HobbyWingLabScreen(
            hwViewModel = hwViewModel,
            hasBlePermissions = hasBlePermissions,
            onRequestBlePermissions = { permLauncher.launch(requiredPermissions) },
            onToast = { msg -> viewModel.postBanner(msg) },
            onBack = { showHobbyWingLab = false }
        )
    }

    if (showLaunchSequence) {
        CobraLaunchOverlay(
            onAppSettleProgress = { appSettled = true },
            onFinished = {
                appSettled = true
                showLaunchSequence = false
            }
        )
    }
    } // end root Box

    if (showAboutDonateDialog) {
        SupportProjectDialog(
            onDismiss = { showAboutDonateDialog = false },
            onCopiedLink = { viewModel.postBanner("Copied PayPal donation link") },
            updateAvailable = hasUpdate,
            updateVersionName = remoteUpdate?.versionName,
            hapticsEnabled = hapticsEnabled,
            onToggleHaptics = { enabled ->
                viewModel.setHapticsEnabled(enabled)
                if (enabled) CobraHaptics.switchToggle(view, true)
            },
            onCheckUpdates = {
                showAboutDonateDialog = false
                viewModel.checkForAppUpdate(silent = false)
                showUpdateDialog = true
            }
        )
    }

    if (showUpdateDialog) {
        val info = remoteUpdate
        var fastDevMode by remember { mutableStateOf(UpdateNotifier.isFastPollEnabled(context)) }
        AlertDialog(
            onDismissRequest = { if (updateProgress == null) showUpdateDialog = false },
            containerColor = CobraColors.Surface,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = if (hasUpdate) CobraColors.CobraGreen else CobraColors.InfoBlue,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = if (hasUpdate && info != null) {
                            "Update Available: v${info.versionName}"
                        } else {
                            "CobraLink Updates"
                        },
                        color = CobraColors.TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Installed: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                        color = CobraColors.TextSecondary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )

                    if (info != null && info.versionName.isNotBlank()) {
                        Text(
                            text = "Latest online: v${info.versionName} (build ${info.versionCode})",
                            color = if (hasUpdate) CobraColors.CobraGreen else CobraColors.TextPrimary,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (info.notes.isNotBlank()) {
                            Surface(
                                color = CobraColors.Background,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(0.75.dp, CobraColors.Border),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "WHAT'S NEW",
                                        color = CobraColors.CobraGreen,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.8.sp
                                    )
                                    Text(
                                        text = info.notes,
                                        color = CobraColors.TextPrimary,
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp
                                    )
                                }
                            }
                        }
                    }

                    if (isCheckingUpdate) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = CobraColors.InfoBlue,
                            trackColor = CobraColors.Background
                        )
                        Text(
                            text = "Checking for latest build…",
                            color = CobraColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }

                    val downloadFrac = updateProgress
                    if (downloadFrac != null) {
                        val pct = (downloadFrac * 100f).toInt().coerceIn(0, 100)
                        LinearProgressIndicator(
                            // Read the state again at draw time, never with !!: it turns null the moment the
                            // download finishes, and the indicator can still draw once before it's removed.
                            progress = { (updateProgress ?: 1f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = CobraColors.CobraGreen,
                            trackColor = CobraColors.Background
                        )
                        Text(
                            text = "Downloading APK… $pct%",
                            color = CobraColors.CobraGreen,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    Surface(
                        color = CobraColors.Background,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(0.75.dp, CobraColors.Border),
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
                                    color = CobraColors.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "App also checks automatically on every launch",
                                    color = CobraColors.TextMuted,
                                    fontSize = 11.sp
                                )
                            }
                            Switch(
                                checked = fastDevMode,
                                onCheckedChange = { enabled ->
                                    CobraHaptics.switchToggle(view, enabled)
                                    fastDevMode = enabled
                                    UpdateNotifier.setFastPollEnabled(context, enabled)
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = CobraColors.OnPrimary,
                                    checkedTrackColor = CobraColors.CobraGreen
                                )
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (hasUpdate && info != null) {
                    Button(
                        onClick = { viewModel.downloadAndInstallAppUpdate(context) },
                        enabled = updateProgress == null && !isCheckingUpdate,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CobraColors.CobraGreen,
                            contentColor = CobraColors.OnPrimary
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SystemUpdate,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (updateProgress != null) "Downloading…" else "Download & Install",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.5.sp
                        )
                    }
                } else {
                    TextButton(
                        onClick = { viewModel.checkForAppUpdate(silent = false) },
                        enabled = !isCheckingUpdate && updateProgress == null
                    ) {
                        Text(
                            text = if (isCheckingUpdate) "Checking…" else "Check Again",
                            color = CobraColors.CobraGreen,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showUpdateDialog = false },
                    enabled = updateProgress == null
                ) {
                    Text("Close", color = CobraColors.TextSecondary)
                }
            }
        )
    }
}
