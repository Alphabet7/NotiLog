@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package com.prabhjot.notilog.ui

import com.prabhjot.core.ui.*

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import com.prabhjot.notilog.AskPhase
import com.prabhjot.notilog.service.NotificationParser
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import com.prabhjot.core.update.UpdateBanner
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.notilog.AppLock
import com.prabhjot.notilog.MainViewModel
import com.prabhjot.notilog.learn.AboutViewModel
import com.prabhjot.notilog.service.NotificationLoggerService

@Composable
fun NotiLogApp(vm: MainViewModel, about: AboutViewModel, lock: AppLock) {
    val context = LocalContext.current
    val log by vm.entries.collectAsStateWithLifecycle()
    val entries = log ?: emptyList()
    val lockOn by lock.enabled.collectAsStateWithLifecycle()

    // First the log, then everything it doesn't need: the Ask AI page and the Gemini check.
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(700); warm = true; vm.warmUpAi() }
    val enabled by vm.listenerEnabled.collectAsStateWithLifecycle()
    val aiStatus by vm.aiStatus.collectAsStateWithLifecycle()
    val askState by vm.ask.collectAsStateWithLifecycle()
    val recentQuestions by vm.recentQuestions.collectAsStateWithLifecycle()
    val muted by vm.muted.collectAsStateWithLifecycle()

    val pager = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showMuted by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current
    val imeVisible = WindowInsets.isImeVisible

    // The big title only collapses from scrolling the Log, never from Ask AI's keyboard/answers.
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(canScroll = { pager.currentPage == 0 })

    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.drop(1).collect {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }

    // Ask AI is "active" only while fully on screen and not being swiped.
    val askActive = pager.settledPage == 1 && !pager.isScrollInProgress
    val page = pager.targetPage

    // Back on Ask AI: first clear the answer, then go back to the Log. (The Log handles its own steps.)
    BackHandler(enabled = pager.currentPage == 1) {
        if (askState.phase != AskPhase.Idle) vm.resetAsk()
        else scope.launch { pager.animateScrollToPage(0, animationSpec = Motion.smooth()) }
    }

    val actions = remember(vm) {
        RowActions(
            onTogglePin = { e -> vm.togglePin(e) },
            onDelete = { e ->
                vm.delete(e)
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val r = snackbar.showSnackbar("Deleted", actionLabel = "Undo", withDismissAction = true)
                    if (r == SnackbarResult.ActionPerformed) vm.restore(e)
                }
            },
            onMute = { e ->
                vm.mute(e.pkg)
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val r = snackbar.showSnackbar("Stopped logging ${e.app}", actionLabel = "Undo", withDismissAction = true)
                    if (r == SnackbarResult.ActionPerformed) vm.unmute(e.pkg)
                }
            },
        )
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = if (imeVisible) 0.dp else 80.dp)) },
        topBar = {
            LargeTopAppBar(
                title = {
                    AnimatedContent(
                        targetState = page,
                        transitionSpec = {
                            (fadeIn(Motion.smooth()) + scaleIn(Motion.smooth(), initialScale = 0.96f))
                                .togetherWith(fadeOut(Motion.snappy()))
                        },
                        label = "title",
                    ) { p -> Text(if (p == 0) "Notification log" else "Ask AI") }
                },
                actions = {
                    IconButton(onClick = { showAbout = true }) { Icon(Icons.Filled.Person, contentDescription = "About me") }
                    Box {
                        IconButton(onClick = { showMenu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Muted apps" + if (muted.isNotEmpty()) " (${muted.size})" else "") },
                                onClick = { showMenu = false; showMuted = true },
                            )
                            DropdownMenuItem(
                                text = { Text(if (lockOn) "Turn off app lock" else "Turn on app lock") },
                                onClick = {
                                    showMenu = false
                                    lock.toggle { message -> scope.launch { snackbar.showSnackbar(message) } }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Clear log") },
                                enabled = entries.isNotEmpty(),
                                onClick = { showMenu = false; confirmClear = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Notification access settings") },
                                onClick = { showMenu = false; openListenerSettings(context) },
                            )
                        }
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
        // Slides in only when a newer build is on GitHub; one tap downloads and installs it.
        UpdateBanner(slug = "notilog")
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            HorizontalPager(
                state = pager,
                beyondViewportPageCount = if (warm) 1 else 0,
                modifier = Modifier.fillMaxSize(),
            ) { index ->
                // iOS-style depth while swiping: the page leaving shrinks and dims slightly.
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val offset = ((pager.currentPage - index) + pager.currentPageOffsetFraction)
                                .absoluteValue.coerceIn(0f, 1f)
                            val scale = 1f - 0.06f * offset
                            scaleX = scale
                            scaleY = scale
                            alpha = 1f - 0.35f * offset
                        }
                ) {
                    if (index == 0) {
                        LogScreen(
                            loaded = log != null,
                            entries = entries,
                            enabled = enabled,
                            isCurrent = pager.currentPage == 0 && !showAbout,
                            actions = actions,
                            onGrantAccess = { openListenerSettings(context) },
                            onOpenAppInfo = { openAppInfo(context) },
                        )
                    } else {
                        AskScreen(
                            state = askState,
                            aiStatus = aiStatus,
                            active = askActive,
                            recentQuestions = recentQuestions,
                            actions = actions,
                            onAsk = vm::ask,
                            onClear = vm::resetAsk,
                            onDownload = vm::downloadAi,
                            onRetryAi = vm::checkAi,
                        )
                    }
                }
            }

            // Slides away while typing so it never floats over the keyboard.
            androidx.compose.animation.AnimatedVisibility(
                visible = !imeVisible,
                enter = slideInVertically(Motion.smooth(IntOffset.VisibilityThreshold)) { it * 2 } + fadeIn(Motion.smooth()),
                exit = slideOutVertically(Motion.snappy(IntOffset.VisibilityThreshold)) { it * 2 } + fadeOut(Motion.snappy()),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            ) {
                HorizontalFloatingToolbar(
                    expanded = true,
                    colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
                ) {
                    TabToggle("Log", Icons.Filled.Notifications, page == 0) {
                        scope.launch { pager.animateScrollToPage(0, animationSpec = Motion.smooth()) }
                    }
                    Spacer(Modifier.width(4.dp))
                    TabToggle("Ask AI", Icons.Filled.Star, page == 1) {
                        scope.launch { pager.animateScrollToPage(1, animationSpec = Motion.smooth()) }
                    }
                }
            }
        } // Box
        } // Column
    }

    // Slides over everything, like a pushed screen; back (handled inside) slides it away again.
    AnimatedVisibility(
        visible = showAbout,
        enter = slideInHorizontally(Motion.smooth(IntOffset.VisibilityThreshold)) { it } + fadeIn(Motion.smooth()),
        exit = slideOutHorizontally(Motion.smooth(IntOffset.VisibilityThreshold)) { it } + fadeOut(Motion.smooth()),
    ) {
        AboutScreen(about, onBack = { showAbout = false })
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear the log?") },
            text = { Text("Deletes every logged notification except the ones you saved. Logging keeps running.") },
            confirmButton = {
                TextButton(onClick = { vm.clearLog(); confirmClear = false }) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            },
        )
    }

    if (showMuted) {
        AlertDialog(
            onDismissRequest = { showMuted = false },
            title = { Text("Muted apps") },
            text = {
                if (muted.isEmpty()) {
                    Text("No muted apps. Expand any notification and tap \"Stop logging\" to mute its app.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        muted.sorted().forEach { pkg ->
                            val label = remember(pkg) { NotificationParser.appLabel(context, pkg) }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AppIcon(pkg, label, 28.dp)
                                Spacer(Modifier.width(12.dp))
                                Text(label, modifier = Modifier.weight(1f))
                                TextButton(onClick = { vm.unmute(pkg) }) { Text("Unmute") }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMuted = false }) { Text("Done") } },
        )
    }
}

@Composable
private fun TabToggle(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    ToggleButton(checked = selected, onCheckedChange = { onClick() }) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
        Text(label)
    }
}

private fun openListenerSettings(context: Context) {
    val component = ComponentName(context, NotificationLoggerService::class.java).flattenToString()
    val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(detail)
    } catch (_: Exception) {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun openAppInfo(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}
