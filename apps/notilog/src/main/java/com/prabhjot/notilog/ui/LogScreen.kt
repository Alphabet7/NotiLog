@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.prabhjot.notilog.ui

import com.prabhjot.core.ui.*

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.prabhjot.notilog.ai.NotificationSearch
import com.prabhjot.notilog.data.NotificationEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

private data class AppCount(val pkg: String, val label: String, val count: Int)

/** Everything the log list shows, worked out ahead of drawing. */
private class LogView(
    val ready: Boolean = false,
    val savedCount: Int = 0,
    val topApps: List<AppCount> = emptyList(),
    val sections: List<Pair<String, List<NotificationEntry>>> = emptyList(),
)

private fun buildLogView(entries: List<NotificationEntry>, query: String, app: String?, savedOnly: Boolean): LogView {
    val shown = NotificationSearch.filter(entries, query, app).let { l -> if (savedOnly) l.filter { it.pinned } else l }
    return LogView(
        ready = true,
        savedCount = entries.count { it.pinned },
        topApps = entries.groupBy { it.pkg }
            .map { (pkg, list) -> AppCount(pkg, list.first().app, list.size) }
            .sortedByDescending { it.count }
            .take(15),
        sections = when {
            shown.isEmpty() -> emptyList()
            savedOnly -> listOf("Saved" to shown)
            else -> NotificationSearch.byDay(shown)
        },
    )
}

/** Everything a notification row can do; null means "not offered here". */
class RowActions(
    val onTogglePin: (NotificationEntry) -> Unit,
    val onDelete: ((NotificationEntry) -> Unit)? = null,
    val onMute: ((NotificationEntry) -> Unit)? = null,
)

@Composable
fun LogScreen(
    loaded: Boolean,
    entries: List<NotificationEntry>,
    enabled: Boolean,
    isCurrent: Boolean,
    actions: RowActions,
    onGrantAccess: () -> Unit,
    onOpenAppInfo: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var appFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var savedOnly by rememberSaveable { mutableStateOf(false) }
    var expandedId by remember { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Back steps through what you did: collapse -> clear filters -> scroll to top -> (then the system exits).
    BackHandler(
        enabled = isCurrent && (expandedId != null || query.isNotEmpty() || appFilter != null || savedOnly ||
            listState.firstVisibleItemIndex > 0)
    ) {
        when {
            expandedId != null -> expandedId = null
            query.isNotEmpty() || appFilter != null || savedOnly -> {
                query = ""; appFilter = null; savedOnly = false
            }
            else -> scope.launch { listState.animateScrollToItem(0) }
        }
    }

    var intro by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(900)
        intro = false
    }

    // Counting, filtering and grouping happen off the drawing thread; the last result stays up meanwhile.
    val view by produceState(LogView(), entries, query, appFilter, savedOnly) {
        value = withContext(Dispatchers.Default) { buildLogView(entries, query, appFilter, savedOnly) }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "status") {
            StatusCard(enabled, isCurrent, entries, onGrantAccess, onOpenAppInfo)
            Spacer(Modifier.height(14.dp))
        }

        if (entries.isNotEmpty()) {
            item(key = "search") {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Filter by app, person or words") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear") }
                        }
                    },
                    singleLine = true,
                    shape = CircleShape,
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                    ),
                )
                Spacer(Modifier.height(10.dp))
            }
            item(key = "apps") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (view.savedCount > 0) {
                        item(key = "saved") {
                            FilterChip(
                                selected = savedOnly,
                                onClick = { savedOnly = !savedOnly },
                                label = { Text("Saved · ${view.savedCount}") },
                                leadingIcon = { Icon(Icons.Filled.Star, null, Modifier.size(18.dp)) },
                            )
                        }
                    }
                    items(view.topApps, key = { it.pkg }) { app ->
                        FilterChip(
                            selected = appFilter == app.pkg,
                            onClick = { appFilter = if (appFilter == app.pkg) null else app.pkg },
                            label = { Text("${app.label} · ${app.count}") },
                            leadingIcon = { AppIcon(app.pkg, app.label, 18.dp) },
                        )
                    }
                }
            }
            item(key = "hint") {
                Text(
                    "Swipe right to save past 48h · swipe left to delete",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(start = 8.dp, top = 8.dp),
                )
            }
        }

        if (loaded && view.ready && view.sections.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    when {
                        entries.isEmpty() && enabled -> "Nothing logged yet.\nNew notifications will show up here as they arrive."
                        entries.isEmpty() -> "Turn on notification access to start logging."
                        savedOnly -> "Nothing saved yet.\nSwipe a notification right to keep it."
                        else -> "No notifications match that filter."
                    }
                )
            }
        }

        var rowIndex = 0
        view.sections.forEach { (day, list) ->
            item(key = "header_$day") {
                Text(
                    text = "$day · ${list.size}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .animateItem()
                        .padding(start = 8.dp, top = 18.dp, bottom = 8.dp),
                )
            }
            val base = rowIndex
            rowIndex += list.size
            itemsIndexed(list, key = { _, e -> e.id }, contentType = { _, _ -> "row" }) { i, e ->
                val shape = segmentShape(i, list.size)
                SwipeRow(
                    entry = e,
                    shape = shape,
                    actions = actions,
                    modifier = Modifier
                        .animateItem(
                            fadeInSpec = Motion.gentle(),
                            placementSpec = Motion.smooth(IntOffset.VisibilityThreshold),
                            fadeOutSpec = Motion.smooth(),
                        )
                        .staggeredEntrance(base + i, intro),
                ) {
                    NotificationRow(
                        entry = e,
                        shape = shape,
                        expanded = expandedId == e.id,
                        onClick = { expandedId = if (expandedId == e.id) null else e.id },
                        actions = actions,
                    )
                }
            }
        }
    }
}

/** Swipe right = save/unsave (springs back), swipe left = delete (with undo). Like iOS Mail. */
@Composable
private fun SwipeRow(
    entry: NotificationEntry,
    shape: Shape,
    actions: RowActions,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    @Suppress("DEPRECATION")
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                    actions.onTogglePin(entry)
                    false
                }
                SwipeToDismissBoxValue.EndToStart -> {
                    val delete = actions.onDelete
                    if (delete != null) {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        delete(entry)
                        true
                    } else false
                }
                SwipeToDismissBoxValue.Settled -> false
            }
        },
    )
    val scheme = MaterialTheme.colorScheme
    SwipeToDismissBox(
        state = state,
        modifier = modifier.clip(shape),
        enableDismissFromEndToStart = actions.onDelete != null,
        backgroundContent = {
            val toPin = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val bg by animateColorAsState(
                when (state.dismissDirection) {
                    SwipeToDismissBoxValue.StartToEnd -> scheme.tertiaryContainer
                    SwipeToDismissBoxValue.EndToStart -> scheme.errorContainer
                    else -> Color.Transparent
                },
                label = "swipe",
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(bg)
                    .padding(horizontal = 24.dp),
                contentAlignment = if (toPin) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                if (state.dismissDirection != SwipeToDismissBoxValue.Settled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (toPin) Icons.Filled.Star else Icons.Filled.Delete, null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (toPin) (if (entry.pinned) "Unsave" else "Save") else "Delete",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        },
    ) { content() }
}

@Composable
private fun StatusCard(enabled: Boolean, onScreen: Boolean, entries: List<NotificationEntry>, onGrantAccess: () -> Unit, onOpenAppInfo: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(if (enabled) scheme.primaryContainer else scheme.errorContainer, label = "status")
    val onContainer = if (enabled) scheme.onPrimaryContainer else scheme.onErrorContainer
    val recentCount = remember(entries) {
        val cutoff = System.currentTimeMillis() - 48L * 3_600_000
        entries.count { it.postTime >= cutoff }
    }

    // Comes alive when you open the log and whenever a notification lands, then rests: a badge that
    // never stops keeps the screen redrawing for as long as the app is open.
    var lively by remember { mutableStateOf(false) }
    val newest = entries.firstOrNull()?.id
    LaunchedEffect(newest, onScreen) {
        lively = onScreen
        delay(5_000)
        lively = false
    }

    Card(
        shape = RoundedCornerShape(32.dp),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = onContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeBadge(
                icon = if (enabled) Icons.Filled.Notifications else Icons.Filled.Warning,
                spinning = enabled && lively,
                container = if (enabled) scheme.primary else scheme.error,
                content = if (enabled) scheme.onPrimary else scheme.onError,
            )
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (enabled) "Logging is on" else "Logging is off",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (enabled) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        RollingNumber(recentCount)
                        Text(
                            text = " in the last 48h",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                } else {
                    Text(
                        text = "Give NotiLog notification access and it will keep a rolling 48-hour log.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        if (enabled && entries.isNotEmpty()) {
            ActivityBars(entries, scheme.primary, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 18.dp))
        }
        if (!enabled) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onGrantAccess, modifier = Modifier.fillMaxWidth()) { Text("Grant notification access") }
                Text(
                    text = "Switch greyed out or says \"Restricted setting\"? That's Android protecting sideloaded apps. " +
                        "Open App info, tap ⋮ in the top corner, choose \"Allow restricted settings\", then come back and try again.",
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = onOpenAppInfo) { Text("Open App info") }
            }
        }
    }
}

/** 48 hourly bars: when your phone was busiest. Grows in with a spring on first show. */
@Composable
private fun ActivityBars(entries: List<NotificationEntry>, color: Color, modifier: Modifier = Modifier) {
    val buckets = remember(entries) {
        val now = System.currentTimeMillis()
        IntArray(48).also { b ->
            entries.forEach { e ->
                val h = ((now - e.postTime) / 3_600_000L).toInt()
                if (h in 0..47) b[47 - h]++
            }
        }
    }
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, Motion.gentle()) }
    Column(modifier) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(40.dp)
        ) {
            val peak = max(1, buckets.max())
            val w = size.width / buckets.size
            buckets.forEachIndexed { i, c ->
                val h = max(3f, (c.toFloat() / peak) * size.height * grow.value)
                drawRoundRect(
                    color = color.copy(alpha = if (i >= 24) 0.95f else 0.4f),
                    topLeft = Offset(i * w + w * 0.18f, size.height - h),
                    size = Size(w * 0.64f, h),
                    cornerRadius = CornerRadius(w * 0.32f),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text("48h ago", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text("yesterday", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            Text("now", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        }
    }
}

/** Number that rolls up or down like an odometer when it changes. */
@Composable
private fun RollingNumber(value: Int) {
    AnimatedContent(
        targetState = value,
        transitionSpec = {
            val up = targetState > initialState
            (slideInVertically(Motion.smooth(IntOffset.VisibilityThreshold)) { if (up) it else -it } + fadeIn(Motion.smooth()))
                .togetherWith(slideOutVertically(Motion.smooth(IntOffset.VisibilityThreshold)) { if (up) -it else it } + fadeOut(Motion.smooth()))
                .using(SizeTransform(clip = false))
        },
        label = "count",
    ) { n ->
        Text(
            text = n.toString(),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun EmptyState(message: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ShapeBadge(
            icon = Icons.Filled.Search,
            spinning = false,
            container = MaterialTheme.colorScheme.secondaryContainer,
            content = MaterialTheme.colorScheme.onSecondaryContainer,
            size = 88.dp,
            shape = MaterialShapes.Sunny.toShape(),
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
