@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import com.prabhjot.core.update.UpdateBanner
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.notilog.MainViewModel
import com.prabhjot.notilog.service.NotificationLoggerService

@Composable
fun NotiLogApp(vm: MainViewModel) {
    val context = LocalContext.current
    val entries by vm.entries.collectAsStateWithLifecycle()
    val enabled by vm.listenerEnabled.collectAsStateWithLifecycle()
    val aiStatus by vm.aiStatus.collectAsStateWithLifecycle()
    val askState by vm.ask.collectAsStateWithLifecycle()

    val pager = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val haptics = LocalHapticFeedback.current

    // Haptic tick whenever the page you're on changes, whether by swipe or by tapping the toolbar.
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.drop(1).collect {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }

    // Ask AI is "active" only while it's fully on screen and not being swiped.
    // Starting a swipe away drops the keyboard immediately.
    val askActive = pager.settledPage == 1 && !pager.isScrollInProgress
    val page = pager.targetPage

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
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
                    if (page == 0 && entries.isNotEmpty()) {
                        IconButton(onClick = { confirmClear = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Clear log")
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
                beyondViewportPageCount = 1,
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
                            entries = entries,
                            enabled = enabled,
                            onGrantAccess = { openListenerSettings(context) },
                            onOpenAppInfo = { openAppInfo(context) },
                        )
                    } else {
                        AskScreen(
                            state = askState,
                            aiStatus = aiStatus,
                            active = askActive,
                            onAsk = vm::ask,
                            onClear = vm::resetAsk,
                            onDownload = vm::downloadAi,
                            onRetryAi = vm::checkAi,
                        )
                    }
                }
            }

            HorizontalFloatingToolbar(
                expanded = true,
                colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            ) {
                TabToggle("Log", Icons.Filled.Notifications, page == 0) {
                    scope.launch { pager.animateScrollToPage(0, animationSpec = Motion.smooth()) }
                }
                Spacer(Modifier.width(4.dp))
                TabToggle("Ask AI", Icons.Filled.Star, page == 1) {
                    scope.launch { pager.animateScrollToPage(1, animationSpec = Motion.smooth()) }
                }
            }
        } // Box
        } // Column
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear the log?") },
            text = { Text("Deletes every logged notification. Logging keeps running.") },
            confirmButton = {
                TextButton(onClick = { vm.clearLog(); confirmClear = false }) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            },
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
