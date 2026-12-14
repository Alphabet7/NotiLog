package com.veschud.studio.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.veschud.studio.engine.PerformanceMonitor
import com.veschud.studio.engine.SystemPerformanceSnapshot
import com.veschud.studio.model.ExportFormat
import com.veschud.studio.model.ExportJobStatus
import com.veschud.studio.ui.components.AppUpdateDialog
import com.veschud.studio.ui.components.CalibrationPhysicsPanel
import com.veschud.studio.ui.components.ExportStudioPanel
import com.veschud.studio.ui.components.LocalStudioHaptics
import com.veschud.studio.ui.components.QuickPreviewDialog
import com.veschud.studio.ui.components.SettingsStudioPanel
import com.veschud.studio.ui.components.StudioViewportStage
import com.veschud.studio.ui.components.StyleAlphaPanel
import com.veschud.studio.ui.components.rememberFastScrollFlingBehavior
import com.veschud.studio.ui.components.rememberStudioHaptics
import com.veschud.studio.ui.components.scrollVelocityMotionBlur
import com.veschud.studio.ui.components.tactileClickable
import com.veschud.studio.ui.theme.LocalStudioColors
import com.veschud.studio.update.UpdateNotificationManager
import com.veschud.studio.viewmodel.ExportDoneNotice
import com.veschud.studio.viewmodel.HudStudioViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.absoluteValue

private data class StudioDestination(
    val index: Int,
    val label: String,
    val icon: ImageVector
)

private val studioDestinations = listOf(
    StudioDestination(0, "Style", Icons.Default.Palette),
    StudioDestination(1, "Tune", Icons.Default.Tune),
    StudioDestination(2, "Export", Icons.Default.MovieCreation),
    StudioDestination(3, "Settings", Icons.Default.Settings)
)

enum class PageGlideDirection { NONE, FORWARD, BACKWARD }

/**
 * Clean single-fire directional swipe resolver matching CobraLink's proven HorizontalPager pattern.
 */
object PanelSwipeHapticResolver {
    fun resolveGlide(
        previousPage: Int,
        currentPage: Int,
        lastTappedTab: Int
    ): PageGlideDirection {
        if (currentPage == previousPage) return PageGlideDirection.NONE
        if (lastTappedTab == currentPage) return PageGlideDirection.NONE
        return if (currentPage > previousPage) PageGlideDirection.FORWARD else PageGlideDirection.BACKWARD
    }
}

@Composable
fun StudioMainScreen(
    viewModel: HudStudioViewModel,
    windowSizeClass: WindowSizeClass
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LocalStudioColors.current
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var showPhoneStage by rememberSaveable { mutableStateOf(true) }
    var showExportStage by rememberSaveable { mutableStateOf(false) }
    var showAboutDialog by rememberSaveable { mutableStateOf(false) }
    var pendingPostNotifRenderQuick by remember { mutableStateOf<Boolean?>(null) }
    var pendingPostNotifEnqueueQuick by remember { mutableStateOf<Boolean?>(null) }
    val haptics = rememberStudioHaptics(uiState.config.enableHaptics)
    val coroutineScope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = uiState.selectedTabIndex.coerceIn(0, 3),
        pageCount = { studioDestinations.size }
    )
    val selectedTab = pagerState.currentPage
    var lastHapticPage by remember { mutableIntStateOf(pagerState.currentPage) }
    var lastTappedTab by remember { mutableIntStateOf(-1) }

    fun navigateToTabFromTap(index: Int) {
        val target = index.coerceIn(0, studioDestinations.lastIndex)
        if (pagerState.currentPage != target) {
            haptics.tabTap()
            lastTappedTab = target
            viewModel.setSelectedTab(target)
            coroutineScope.launch {
                pagerState.animateScrollToPage(target)
            }
        } else {
            haptics.tick()
        }
    }

    // Sync external tab changes (e.g. deep link / intent extra) into pagerState
    LaunchedEffect(uiState.selectedTabIndex) {
        val target = uiState.selectedTabIndex.coerceIn(0, studioDestinations.lastIndex)
        if (!pagerState.isScrollInProgress && pagerState.currentPage != target && lastTappedTab == -1) {
            lastTappedTab = target
            pagerState.scrollToPage(target)
        }
    }

    // Exact CobraLink single-fire directional swipe glide haptic (zero chatter, zero delay)
    LaunchedEffect(pagerState.currentPage) {
        val page = pagerState.currentPage
        if (page != lastHapticPage) {
            val dir = PanelSwipeHapticResolver.resolveGlide(lastHapticPage, page, lastTappedTab)
            lastHapticPage = page
            when (dir) {
                PageGlideDirection.FORWARD -> haptics.pageGlide(forward = true)
                PageGlideDirection.BACKWARD -> haptics.pageGlide(forward = false)
                PageGlideDirection.NONE -> Unit
            }
            lastTappedTab = -1
            if (viewModel.uiState.value.selectedTabIndex != page) {
                viewModel.setSelectedTab(page)
            }
        }
    }

    val perfMonitor = remember(context) { PerformanceMonitor(context) }
    val perfSnapshotFlow = remember { MutableStateFlow(SystemPerformanceSnapshot()) }

    // Flush atomic auto-save when user backgrounds or stops the app
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.flushAutoSaveNow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.flushAutoSaveNow()
        }
    }

    // Back, most recent thing first (handlers declared later win):
    //   playing -> pause; Export tab's preview open -> close it; any other tab -> Style tab; Style scrolled -> top; exit.
    BackHandler(enabled = pagerState.currentPage != 0) { navigateToTabFromTap(0) }
    BackHandler(enabled = pagerState.currentPage == 2 && showExportStage) { showExportStage = false }
    BackHandler(enabled = uiState.isPlaying) {
        viewModel.pausePlayback()
    }

    // Wake lock during telemetry playback when preference is enabled
    DisposableEffect(uiState.isPlaying, uiState.config.keepScreenOnDuringPlayback) {
        view.keepScreenOn = uiState.isPlaying && uiState.config.keepScreenOnDuringPlayback
        onDispose { view.keepScreenOn = false }
    }

    // Frame-paced live preview playback ticker (-1.0 seeds directly from current scrubbed frame)
    LaunchedEffect(uiState.isPlaying, uiState.playbackRate, uiState.config.previewRenderQuality) {
        if (!uiState.isPlaying) return@LaunchedEffect
        // Advance once per display frame (vsync), so playback is smooth at 60, 90 or 120 Hz instead of
        // drifting against a fixed 8/16 ms timer.
        var carryCursor = -1.0
        var prevNs = -1L
        while (uiState.isPlaying) {
            val nowNs = androidx.compose.runtime.withFrameNanos { it }
            if (prevNs < 0) {
                prevNs = nowNs
                continue
            }
            val dtSec = ((nowNs - prevNs).coerceIn(1_000_000L, 120_000_000L)) / 1_000_000_000.0
            prevNs = nowNs
            carryCursor = viewModel.advancePlaybackByDeltaSeconds(dtSec, carryCursor)
        }
    }

    // Performance Monitor telemetry ticker: runs strictly off the Main thread (Dispatchers.IO)
    // and ONLY while viewing the Export tab or actively exporting, eliminating periodic UI scroll hitches.
    val shouldSamplePerf = uiState.selectedTabIndex == 2 || uiState.exportState.isExporting
    LaunchedEffect(shouldSamplePerf, uiState.exportState.isExporting) {
        if (!shouldSamplePerf) return@LaunchedEffect
        if (uiState.exportState.isExporting) {
            perfMonitor.resetRenderPeaks()
        }
        while (true) {
            val exportSnapshot = viewModel.uiState.value.exportState
            val sampled = withContext(Dispatchers.IO) {
                perfMonitor.sampleNow(exportSnapshot)
            }
            perfSnapshotFlow.value = sampled
            delay(if (exportSnapshot.isExporting) 750L else 1500L)
        }
    }

    // 7-second Upload & Status Banner auto-dismiss + haptic cue
    LaunchedEffect(uiState.bannerMessage) {
        val msg = uiState.bannerMessage ?: return@LaunchedEffect
        if (uiState.isErrorBanner) haptics.error() else haptics.success()
        delay(7000L)
        if (uiState.bannerMessage == msg) {
            viewModel.dismissBanner()
        }
    }

    // 5-second Top "Export Done" Notification + Celebration Haptic Pulse
    LaunchedEffect(uiState.exportDoneBanner?.id) {
        val done = uiState.exportDoneBanner ?: return@LaunchedEffect
        haptics.success()
        delay(5000L)
        viewModel.dismissExportDoneBanner(done.id)
    }

    // Document SAF launchers
    val csvPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.loadCsvFromUri(uri)
        }
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.linkReferenceVideoUri(uri)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        val pendingQuick = pendingPostNotifRenderQuick
        pendingPostNotifRenderQuick = null
        val pendingEnqueue = pendingPostNotifEnqueueQuick
        pendingPostNotifEnqueueQuick = null
        if (pendingQuick != null) {
            viewModel.startExport(quick2SecSample = pendingQuick)
        } else if (pendingEnqueue != null) {
            viewModel.enqueueExportJob(quick2SecSample = pendingEnqueue)
        }
    }

    // Request Android 13+ notification permission politely once so background OTA update alerts can post
    LaunchedEffect(Unit) {
        UpdateNotificationManager.schedulePeriodicChecks(context)
        if (UpdateNotificationManager.shouldPromptNotificationPermissionOnLaunch(context)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun launchRenderWithNotificationCheck(quick2SecSample: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingPostNotifRenderQuick = quick2SecSample
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        viewModel.startExport(quick2SecSample = quick2SecSample)
    }

    fun enqueueWithNotificationCheck(quick2SecSample: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingPostNotifEnqueueQuick = quick2SecSample
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        viewModel.enqueueExportJob(quick2SecSample = quick2SecSample)
    }

    fun cyclePlaybackRate() {
        val rates = listOf(0.25, 0.5, 1.0, 2.0, 4.0)
        val idx = rates.indexOfFirst { kotlin.math.abs(it - uiState.playbackRate) < 0.05 }
        val next = rates[(idx + 1) % rates.size]
        viewModel.setPlaybackRate(next)
    }

    CompositionLocalProvider(LocalStudioHaptics provides haptics) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.bgMain)
        ) {
            val isTabletExpanded = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Expanded ||
                maxWidth >= 840.dp

            val activeQueueCount = uiState.exportQueue.count {
                it.status == ExportJobStatus.RENDERING || it.status == ExportJobStatus.PENDING
            }
            val effectivePhoneStageVisible = when (selectedTab) {
                0, 1 -> showPhoneStage
                2 -> showExportStage
                else -> false
            }

            Scaffold(
                containerColor = colors.bgMain,
                topBar = {
                    StudioCleanTopBar(
                        selectedTabIndex = selectedTab,
                        activeFileName = uiState.stats.activeFileName,
                        sampleRateHz = uiState.stats.avgSampleRateHz,
                        advancedMode = uiState.config.advancedMode,
                        isTabletExpanded = isTabletExpanded,
                        showPhoneStage = effectivePhoneStageVisible,
                        onTogglePhoneStage = {
                            haptics.toggle(!effectivePhoneStageVisible)
                            if (selectedTab == 2) {
                                showExportStage = !showExportStage
                            } else {
                                showPhoneStage = !showPhoneStage
                            }
                        },
                        onQuickUploadCsv = {
                            haptics.click()
                            csvPickerLauncher.launch(arrayOf("text/*", "text/csv", "application/csv", "*/*"))
                        },
                        onSelectTab = { idx ->
                            navigateToTabFromTap(idx)
                        },
                        onOpenAbout = {
                            haptics.click()
                            showAboutDialog = true
                        },
                        updateAvailable = uiState.update.available,
                        activeQueueCount = activeQueueCount,
                        isExporting = uiState.exportState.isExporting
                    )
                },
                bottomBar = {
                    if (!isTabletExpanded) {
                        NavigationBar(
                            containerColor = colors.bgCard,
                            tonalElevation = 0.dp,
                            windowInsets = NavigationBarDefaults.windowInsets
                        ) {
                            studioDestinations.forEach { dest ->
                                val selected = selectedTab == dest.index
                                val navIconScaleState = animateFloatAsState(
                                    targetValue = if (selected) 1.12f else 1f,
                                    animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
                                    label = "navIconScale"
                                )
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        navigateToTabFromTap(dest.index)
                                    },
                                    icon = {
                                        val iconMod = Modifier.graphicsLayer {
                                            val s = navIconScaleState.value
                                            scaleX = s
                                            scaleY = s
                                        }
                                        if (dest.index == 2 && (activeQueueCount > 0 || uiState.exportState.isExporting)) {
                                            BadgedBox(
                                                modifier = iconMod,
                                                badge = {
                                                    Badge(containerColor = colors.accentPrimary) {
                                                        Text(
                                                            text = if (activeQueueCount > 0) "$activeQueueCount" else "•",
                                                            fontSize = 11.sp,
                                                            color = colors.accentOnPrimary
                                                        )
                                                    }
                                                }
                                            ) {
                                                Icon(dest.icon, contentDescription = dest.label)
                                            }
                                        } else {
                                            Icon(dest.icon, contentDescription = dest.label, modifier = iconMod)
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = dest.label,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = colors.accentPrimary,
                                        selectedTextColor = colors.accentPrimary,
                                        indicatorColor = colors.accentPrimary.copy(alpha = 0.16f),
                                        unselectedIconColor = colors.textMuted,
                                        unselectedTextColor = colors.textMuted
                                    )
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    // Auto-dismissing Upload & Event Toast Banner
                    AnimatedVisibility(
                        visible = uiState.bannerMessage != null,
                        enter = fadeIn(tween(180)) + expandVertically(),
                        exit = fadeOut(tween(180)) + shrinkVertically()
                    ) {
                        val bannerTint = if (uiState.isErrorBanner) colors.bad else colors.good
                        Surface(
                            color = bannerTint.copy(alpha = 0.16f),
                            border = BorderStroke(0.85.dp, bannerTint.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = uiState.bannerMessage ?: "",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textMain,
                                    lineHeight = 16.sp,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                )
                                IconButton(
                                    onClick = { haptics.tick(); viewModel.dismissBanner() },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = colors.textMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    if (isTabletExpanded) {
                        // Tablet Two-Pane Studio Layout (Galaxy Tab S9 Ultra & Large Screens)
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            // Left Sticky Live Viewport Stage
                            Column(
                                modifier = Modifier
                                    .weight(0.46f)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                StudioViewportStage(
                                    uiState = uiState,
                                    playbackFrameFlow = viewModel.playbackFrameIndex,
                                    compactMode = false,
                                    onSelectLayout = { layout -> viewModel.updateConfig { it.copy(currentLayout = layout) } },
                                    onToggleBackdrop = {
                                        viewModel.updateConfig { cfg ->
                                            val next = if (cfg.previewBackdrop == "green") "none" else "green"
                                            cfg.copy(previewBackdrop = next, exportBgMode = next)
                                        }
                                    },
                                    onTogglePlay = { haptics.heavyClick(); viewModel.togglePlayPause() },
                                    onStepFrame = { d -> haptics.tick(); viewModel.stepFrame(d) },
                                    onCyclePlaybackRate = { haptics.click(); cyclePlaybackRate() },
                                    onScrubFraction = { f -> viewModel.scrubToFraction(f) },
                                    onSetInPoint = { haptics.heavyClick(); viewModel.setInPointToCurrent() },
                                    onSetOutPoint = { haptics.heavyClick(); viewModel.setOutPointToCurrent() },
                                    onResetTrim = { haptics.click(); viewModel.resetTrimToFullLog() },
                                    onJumpToPeak = { haptics.heavyClick(); viewModel.jumpToSyncPeak() }
                                )
                            }

                            // Right Swipeable Panel Pager (Style <-> Physics <-> Export <-> Settings)
                            HorizontalPager(
                                state = pagerState,
                                beyondViewportPageCount = 1,
                                // Tabs switch from the tab bar; swiping fought the many sliders on these pages.
                                userScrollEnabled = false,
                                modifier = Modifier
                                    .weight(0.54f)
                                    .fillMaxHeight()
                            ) { tabIdx ->
                                val pageScrollState = rememberScrollState()
                                com.prabhjot.core.ui.ScrollToTopOnBack(pageScrollState, enabled = tabIdx == 0 && pagerState.currentPage == 0)
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val pageOffset = ((pagerState.currentPage - tabIdx) + pagerState.currentPageOffsetFraction)
                                                .absoluteValue
                                                .coerceIn(0f, 1f)
                                            val pageScale = 1f - (0.025f * pageOffset)
                                            scaleX = pageScale
                                            scaleY = pageScale
                                            alpha = 1f - (0.14f * pageOffset)
                                        }
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .scrollVelocityMotionBlur(
                                                scrollState = pageScrollState,
                                                enabled = uiState.config.enableScrollMotionBlur,
                                                intensityPct = uiState.config.scrollMotionBlurPct
                                            )
                                            .verticalScroll(
                                                state = pageScrollState,
                                                flingBehavior = rememberFastScrollFlingBehavior(uiState.config.enableScrollMotionBlur)
                                            )
                                            .padding(bottom = 24.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        StepDestinationContent(
                                            selectedTabIndex = tabIdx,
                                            uiState = uiState,
                                            perfSnapshotFlow = perfSnapshotFlow,
                                            viewModel = viewModel,
                                            onPickVideo = { videoPickerLauncher.launch(arrayOf("video/*")) },
                                            onStartRenderWithPermissionCheck = { quick -> launchRenderWithNotificationCheck(quick) },
                                            onEnqueueWithPermissionCheck = { quick -> enqueueWithNotificationCheck(quick) },
                                            onOpenAbout = { showAboutDialog = true },
                                            onOpenUpdate = { viewModel.openUpdateDialog() },
                                            onRequestNotificationPermission = { requestNotificationPermissionIfNeeded() }
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        // Phone Swipeable Panel Pager (CobraLink-style smooth glide with independent page scroll & blur)
                        HorizontalPager(
                            state = pagerState,
                            beyondViewportPageCount = 1,
                                // Tabs switch from the tab bar; swiping fought the many sliders on these pages.
                                userScrollEnabled = false,
                            modifier = Modifier.fillMaxSize()
                        ) { tabIdx ->
                            val pageScrollState = rememberScrollState()
                            com.prabhjot.core.ui.ScrollToTopOnBack(pageScrollState, enabled = tabIdx == 0 && pagerState.currentPage == 0)
                            val pageStageVisible = when (tabIdx) {
                                0, 1 -> showPhoneStage
                                2 -> showExportStage
                                else -> false
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val pageOffset = ((pagerState.currentPage - tabIdx) + pagerState.currentPageOffsetFraction)
                                            .absoluteValue
                                            .coerceIn(0f, 1f)
                                        val pageScale = 1f - (0.025f * pageOffset)
                                        scaleX = pageScale
                                        scaleY = pageScale
                                        alpha = 1f - (0.14f * pageOffset)
                                    }
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .scrollVelocityMotionBlur(
                                            scrollState = pageScrollState,
                                            enabled = uiState.config.enableScrollMotionBlur,
                                            intensityPct = uiState.config.scrollMotionBlurPct
                                        )
                                        .verticalScroll(
                                            state = pageScrollState,
                                            flingBehavior = rememberFastScrollFlingBehavior(uiState.config.enableScrollMotionBlur)
                                        )
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    AnimatedVisibility(
                                        visible = pageStageVisible,
                                        enter = fadeIn(tween(180)) + expandVertically(spring(0.85f, Spring.StiffnessMediumLow)),
                                        exit = fadeOut(tween(140)) + shrinkVertically(tween(180))
                                    ) {
                                        StudioViewportStage(
                                            uiState = uiState,
                                            playbackFrameFlow = viewModel.playbackFrameIndex,
                                            compactMode = true,
                                            allowVideoUnderlay = (tabIdx == pagerState.currentPage),
                                            onSelectLayout = { layout -> viewModel.updateConfig { it.copy(currentLayout = layout) } },
                                            onToggleBackdrop = {
                                                viewModel.updateConfig { cfg ->
                                                    val next = if (cfg.previewBackdrop == "green") "none" else "green"
                                                    cfg.copy(previewBackdrop = next, exportBgMode = next)
                                                }
                                            },
                                            onTogglePlay = { haptics.heavyClick(); viewModel.togglePlayPause() },
                                            onStepFrame = { d -> haptics.tick(); viewModel.stepFrame(d) },
                                            onCyclePlaybackRate = { haptics.click(); cyclePlaybackRate() },
                                            onScrubFraction = { f -> viewModel.scrubToFraction(f) },
                                            onSetInPoint = { haptics.heavyClick(); viewModel.setInPointToCurrent() },
                                            onSetOutPoint = { haptics.heavyClick(); viewModel.setOutPointToCurrent() },
                                            onResetTrim = { haptics.click(); viewModel.resetTrimToFullLog() },
                                            onJumpToPeak = { haptics.heavyClick(); viewModel.jumpToSyncPeak() }
                                        )
                                    }

                                    StepDestinationContent(
                                        selectedTabIndex = tabIdx,
                                        uiState = uiState,
                                        perfSnapshotFlow = perfSnapshotFlow,
                                        viewModel = viewModel,
                                        onPickVideo = { videoPickerLauncher.launch(arrayOf("video/*")) },
                                        onStartRenderWithPermissionCheck = { quick -> launchRenderWithNotificationCheck(quick) },
                                        onEnqueueWithPermissionCheck = { quick -> enqueueWithNotificationCheck(quick) },
                                        onOpenAbout = { showAboutDialog = true },
                                        onOpenUpdate = { viewModel.openUpdateDialog() },
                                        onRequestNotificationPermission = { requestNotificationPermissionIfNeeded() }
                                    )

                                    Spacer(Modifier.height(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Floating Top-of-Page "Export Done" Notification Overlay (stays 5 seconds with Open in Gallery button)
            AnimatedVisibility(
                visible = uiState.exportDoneBanner != null,
                enter = slideInVertically(
                    initialOffsetY = { -it },
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
                ) + scaleIn(initialScale = 0.94f) + fadeIn(tween(180)),
                exit = slideOutVertically(
                    targetOffsetY = { -it },
                    animationSpec = tween(200)
                ) + fadeOut(tween(160)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(25f)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                uiState.exportDoneBanner?.let { done ->
                    ExportDoneTopNotificationCard(
                        notice = done,
                        onOpen = {
                            haptics.click()
                            viewModel.openExportedFile(context, done.item)
                            viewModel.dismissExportDoneBanner(done.id)
                        },
                        onDismiss = {
                            haptics.tick()
                            viewModel.dismissExportDoneBanner(done.id)
                        }
                    )
                }
            }
        }
    }

    // Modal Quick Preview (Single Frame PNG or 1.5s Motion MP4)
    val quickPreview = uiState.quickPreviewResult
    if (quickPreview != null) {
        QuickPreviewDialog(
            result = quickPreview,
            supportsMotionPreview = ExportFormat.fromId(uiState.config.exportFormatId).isVideo,
            onDismiss = { haptics.tick(); viewModel.dismissQuickPreview() },
            onSwitchPreviewMode = { motion -> haptics.click(); viewModel.requestQuickPreview(motion) },
            onStartFullRender = { haptics.heavyClick(); launchRenderWithNotificationCheck(false) }
        )
    }

    if (showAboutDialog) {
        com.veschud.studio.ui.components.AboutStudioDialog(
            onDismiss = { showAboutDialog = false },
            updateAvailable = uiState.update.available,
            updateVersionName = uiState.update.latest?.versionName,
            onCheckUpdates = {
                showAboutDialog = false
                viewModel.openUpdateDialog()
            }
        )
    }

    if (uiState.update.showDialog) {
        AppUpdateDialog(
            update = uiState.update,
            onCheckAgain = {
                haptics.click()
                viewModel.checkForUpdates(silent = false)
            },
            onDownloadAndInstall = {
                haptics.success()
                viewModel.downloadAndInstallUpdate(context)
            },
            onDismiss = {
                haptics.tick()
                viewModel.dismissUpdateDialog()
            }
        )
    }
}

@Composable
private fun ExportDoneTopNotificationCard(
    notice: ExportDoneNotice,
    onOpen: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalStudioColors.current
    val countdown = remember(notice.id) { Animatable(1f) }
    LaunchedEffect(notice.id) {
        countdown.snapTo(1f)
        countdown.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 5000, easing = LinearEasing)
        )
    }

    Surface(
        color = colors.bgCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.2.dp, colors.good.copy(alpha = 0.72f)),
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = colors.good.copy(alpha = 0.18f),
                    shape = CircleShape,
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = colors.good,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = "Export Done",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = colors.textMain,
                        maxLines = 1
                    )
                    Text(
                        text = notice.subtitle,
                        fontSize = 12.sp,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Button(
                    onClick = onOpen,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.good,
                        contentColor = Color(0xFF041409)
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Open",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss",
                        tint = colors.textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth(countdown.value.coerceIn(0f, 1f))
                    .height(2.5.dp)
                    .background(colors.good.copy(alpha = 0.85f))
            )
        }
    }
}

@Composable
private fun StepDestinationContent(
    selectedTabIndex: Int,
    uiState: com.veschud.studio.viewmodel.HudStudioUiState,
    perfSnapshotFlow: StateFlow<SystemPerformanceSnapshot>,
    viewModel: HudStudioViewModel,
    onPickVideo: () -> Unit,
    onStartRenderWithPermissionCheck: (quick2SecSample: Boolean) -> Unit,
    onEnqueueWithPermissionCheck: (quick2SecSample: Boolean) -> Unit,
    onOpenAbout: () -> Unit = {},
    onOpenUpdate: () -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {}
) {
    val context = LocalContext.current
    when (selectedTabIndex) {
        0 -> StyleAlphaPanel(
            config = uiState.config,
            stats = uiState.stats,
            analysisReport = uiState.analysisReport,
            onUpdateConfig = { rebuild, transform -> viewModel.updateConfig(rebuild, transform) },
            onJumpToFrame = { frameIdx -> viewModel.jumpToAnalyzedEvent(frameIdx, switchToSetupTab = false) }
        )
        1 -> CalibrationPhysicsPanel(
            uiState = uiState,
            viewModel = viewModel,
            onPickReferenceVideo = onPickVideo
        )
        2 -> ExportStudioPanel(
            uiState = uiState,
            perfSnapshotFlow = perfSnapshotFlow,
            onUpdateConfig = { rebuild, transform -> viewModel.updateConfig(rebuild, transform) },
            onApplyPreset = { preset -> viewModel.applyExportPreset(preset) },
            onSaveCustomPreset = { name -> viewModel.saveCurrentAsCustomPreset(name) },
            onDeleteCustomPreset = { id -> viewModel.deleteCustomPreset(id) },
            onRequestQuickPreview = { motion -> viewModel.requestQuickPreview(motion) },
            onStartRender = { quick -> onStartRenderWithPermissionCheck(quick) },
            onEnqueueJob = { quick -> onEnqueueWithPermissionCheck(quick) },
            onCancelActiveRender = { viewModel.cancelActiveExport() },
            onRemoveQueueJob = { id -> viewModel.removeQueueJob(id) },
            onRetryQueueJob = { id -> viewModel.retryQueueJob(id) },
            onClearFinishedQueueJobs = { viewModel.clearFinishedQueueJobs() },
            onRefreshHistory = { viewModel.refreshExportHistoryIntegrity() },
            onOpenExportedFile = { item -> viewModel.openExportedFile(context, item) },
            onShareExportedFile = { item -> viewModel.shareExportedFile(context, item) },
            onDeleteExportedFile = { item -> viewModel.deleteExportedFile(item) },
            onConfirmStorageWarning = { viewModel.confirmStorageWarningAndRender() },
            onDismissStorageWarning = { viewModel.dismissStorageWarningDialog() }
        )
        else -> SettingsStudioPanel(
            uiState = uiState,
            onUpdateConfig = { rebuild, transform -> viewModel.updateConfig(rebuild, transform) },
            onFlushAutoSave = { viewModel.flushAutoSaveNow() },
            onLoadSample72V = { viewModel.loadDefaultSamplePull(showBanner = true) },
            onLoadCanyonRegen = { viewModel.loadCanyonRegenDemoRide() },
            onResetAllSettings = { viewModel.resetAllSettingsToDefaults() },
            onOpenAbout = onOpenAbout,
            onOpenUpdate = onOpenUpdate,
            onRequestNotificationPermission = onRequestNotificationPermission
        )
    }
}

@Composable
private fun StudioCleanTopBar(
    selectedTabIndex: Int,
    activeFileName: String,
    sampleRateHz: Double,
    advancedMode: Boolean,
    isTabletExpanded: Boolean,
    showPhoneStage: Boolean,
    onTogglePhoneStage: () -> Unit,
    onQuickUploadCsv: () -> Unit,
    onSelectTab: (Int) -> Unit,
    onOpenAbout: () -> Unit,
    updateAvailable: Boolean,
    activeQueueCount: Int,
    isExporting: Boolean
) {
    val colors = LocalStudioColors.current
    Surface(
        color = colors.bgCard,
        border = BorderStroke(0.5.dp, colors.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Unclipped Brand Title + Active File Subtitle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    color = colors.accentPrimary.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Speed,
                            contentDescription = null,
                            tint = colors.accentPrimary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "VESC HUD Studio",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = colors.textMain,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (advancedMode) {
                            "${activeFileName.ifBlank { "Sample Log" }} • ${String.format(java.util.Locale.US, "%.1f Hz", sampleRateHz)}"
                        } else {
                            activeFileName.ifBlank { "Sample Log" }
                        },
                        fontSize = 12.sp,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isTabletExpanded) {
                // Tablet Integrated 4-Destination Tab Strip in Top Bar
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    studioDestinations.forEach { dest ->
                        val active = selectedTabIndex == dest.index
                        val pillBg by animateColorAsState(
                            targetValue = if (active) colors.accentPrimary else colors.bgDeep,
                            animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium),
                            label = "tabletTabBg"
                        )
                        Surface(
                            color = pillBg,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                0.75.dp,
                                if (active) colors.accentPrimary else colors.borderSubtle
                            ),
                            modifier = Modifier.tactileClickable(pressedScale = 0.95f) {
                                onSelectTab(dest.index)
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = dest.icon,
                                    contentDescription = null,
                                    tint = if (active) colors.accentOnPrimary else colors.textMuted,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = dest.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    color = if (active) colors.accentOnPrimary else colors.textMain,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                if (dest.index == 2 && (activeQueueCount > 0 || isExporting)) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(if (active) Color.White else colors.accentSecondary)
                                    )
                                }
                            }
                        }
                    }
                    Surface(
                        color = colors.bgDeep,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            0.75.dp,
                            if (updateAvailable) colors.good else colors.borderSubtle
                        ),
                        modifier = Modifier
                            .size(34.dp)
                            .tactileClickable(pressedScale = 0.94f, onClick = onOpenAbout)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "About, Donate & Updates",
                                tint = colors.textMain,
                                modifier = Modifier.size(17.dp)
                            )
                            if (updateAvailable) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(colors.good)
                                )
                            }
                        }
                    }
                    Surface(
                        color = colors.accentSecondary,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.tactileClickable(pressedScale = 0.95f, onClick = onQuickUploadCsv)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.FileOpen,
                                contentDescription = "Upload CSV",
                                tint = colors.accentOnSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Upload CSV",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = colors.accentOnSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            } else {
                // Phone: Uncluttered Info (About/Donate/Updates), Eye toggle + Upload CSV
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = colors.bgDeep,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            0.75.dp,
                            if (updateAvailable) colors.good else colors.borderSubtle
                        ),
                        modifier = Modifier
                            .size(34.dp)
                            .tactileClickable(pressedScale = 0.92f, onClick = onOpenAbout)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "About, Donate & Updates",
                                tint = colors.textMain,
                                modifier = Modifier.size(17.dp)
                            )
                            if (updateAvailable) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(colors.good)
                                )
                            }
                        }
                    }

                    if (selectedTabIndex in 0..2) {
                        Surface(
                            color = colors.bgDeep,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.75.dp, colors.borderSubtle),
                            modifier = Modifier
                                .size(34.dp)
                                .tactileClickable(pressedScale = 0.92f, onClick = onTogglePhoneStage)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (showPhoneStage) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showPhoneStage) "Hide Stage" else "Show Stage",
                                    tint = colors.textMain,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        color = colors.accentSecondary,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.tactileClickable(pressedScale = 0.95f, onClick = onQuickUploadCsv)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.FileOpen,
                                contentDescription = "Upload CSV",
                                tint = colors.accentOnSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Upload CSV",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = colors.accentOnSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}
