@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.quota.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import kotlin.math.roundToInt
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.core.ui.ScrollToTopOnBack
import com.prabhjot.core.ui.ShapeBadge
import com.prabhjot.core.ui.springPress
import com.prabhjot.core.ui.staggeredEntrance
import com.prabhjot.core.update.UpdateBanner
import com.prabhjot.quota.data.CostReading
import com.prabhjot.quota.data.Format
import com.prabhjot.quota.data.Row as QRow
import com.prabhjot.quota.data.rows
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    vm: QuotaViewModel,
    onSettings: () -> Unit,
    onAdd: () -> Unit,
    onReSignIn: (QRow) -> Unit,
    focusAccount: String? = null,
    onFocusHandled: () -> Unit = {},
) {
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val snapshots by vm.snapshots.collectAsStateWithLifecycle()
    val costs by vm.costs.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val haptic = haptics()
    val pullState = rememberPullToRefreshState()
    // Haptics: a click when the pull passes the trigger point, then Confirm/Reject when the refresh lands.
    LaunchedEffect(pullState) {
        var armed = false
        snapshotFlow { pullState.distanceFraction >= 1f }.collect { past ->
            if (past && !armed) haptic.threshold()
            armed = past
        }
    }
    var wasBusy by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (wasBusy && !busy) {
            if (vm.snapshots.value.values.any { it.error != null }) haptic.reject() else haptic.confirm()
        }
        wasBusy = busy
    }
    val list = rows(accounts, snapshots)
    val listState = rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val expanded = rememberSaveable(saver = listSaver()) { mutableListOf<String>().toMutableStateList() }
    // Opened from a one-account widget: open that account's card and bring it into view.
    LaunchedEffect(focusAccount, list.size) {
        val i = list.indexOfFirst { it.account.id == focusAccount }
        if (focusAccount != null && i >= 0) {
            if (focusAccount !in expanded) expanded.add(focusAccount)
            listState.animateScrollToItem(4 + i)
            onFocusHandled()
        }
    }
    var renaming by remember { mutableStateOf<QRow?>(null) }
    var removing by remember { mutableStateOf<QRow?>(null) }

    // Tick once a minute so "resets in" and "updated" stay current.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }

    // Back: expanded card first, then scroll to top, then exit (registered later = runs first).
    ScrollToTopOnBack(listState)
    BackHandler(enabled = expanded.isNotEmpty()) { expanded.clear() }

    val atTop = listState.firstVisibleItemIndex == 0
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { haptic.tap(); onAdd() },
                expanded = atTop || list.isEmpty(),
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Add account") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars).semantics { contentDescription = "Add account" },
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { inner ->
        PullToRefreshBox(
            isRefreshing = busy,
            onRefresh = { vm.refresh() },
            state = pullState,
            modifier = Modifier.fillMaxSize().padding(inner),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("banner") { UpdateBanner(slug = "quota") }
                item("header") { Header(list, busy, now, onRefresh = { vm.refresh() }, onSettings = onSettings) }
                if (list.isEmpty()) {
                    item("empty") { EmptyState(onAdd) }
                } else {
                    item("glance") {
                        GlanceBoard(list, now) { i ->
                            // Jump to that account's full card and open it.
                            val id = list[i].account.id
                            if (id !in expanded) expanded.add(id)
                            scope.launch { listState.animateScrollToItem(4 + i) }
                        }
                    }
                    item("details") {
                        Text(
                            "Details",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(start = 6.dp, top = 8.dp),
                        )
                    }
                    itemsIndexed(list, key = { _, r -> r.account.id }) { i, row ->
                        AccountCard(
                            row = row,
                            index = i,
                            count = list.size,
                            expanded = row.account.id in expanded,
                            now = now,
                            onToggle = { haptic.tap(); if (!expanded.remove(row.account.id)) expanded.add(row.account.id) },
                            onRefresh = { vm.refresh(row.account.id) },
                            onRename = { renaming = row },
                            onRemove = { removing = row },
                            onMove = { d -> vm.move(row.account.id, d) },
                            onReSignIn = { onReSignIn(row) },
                            modifier = Modifier.animateItem().staggeredEntrance(i, enabled = true),
                        )
                    }
                }
                if (settings.showApiCosts) item("costs") { CostsCard(costs, settings.anthropicAdminKey.isBlank() && settings.openAiAdminKey.isBlank(), onSettings) }
            }
        }
    }

    renaming?.let { row -> RenameDialog(row, onDone = { vm.rename(row.account.id, it); renaming = null }, onDismiss = { renaming = null }) }
    removing?.let { row -> RemoveDialog(row, onConfirm = { haptic.reject(); vm.remove(row.account.id); expanded.remove(row.account.id); removing = null }, onDismiss = { removing = null }) }
}

private fun listSaver() = androidx.compose.runtime.saveable.listSaver<SnapshotStateList<String>, String>(
    save = { it.toList() },
    restore = { it.toMutableStateList() },
)

@Composable
private fun Header(list: List<QRow>, busy: Boolean, now: Long, onRefresh: () -> Unit, onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Usage", style = MaterialTheme.typography.headlineLarge)
            val last = list.mapNotNull { it.snapshot?.fetchedAt?.takeIf { t -> t > 0 } }.minOrNull()
            Text(
                when {
                    busy -> "Refreshing…"
                    list.isEmpty() -> "Claude, ChatGPT, Gemini and Antigravity in one place"
                    else -> "Updated ${Format.ago(last ?: 0, now)}"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val hx = haptics()
        androidx.compose.animation.AnimatedContent(busy, label = "refresh") { spinning ->
            if (spinning) LoadingIndicator(Modifier.size(48.dp))
            else if (list.isNotEmpty()) IconButton(onClick = { hx.tap(); onRefresh() }) { Icon(Icons.Default.Refresh, contentDescription = "Refresh") }
        }
        IconButton(onClick = { hx.tap(); onSettings() }) { Icon(Icons.Default.Settings, contentDescription = "Settings") }
    }
}

/** One glance answer: where is there room right now? */
@Composable
private fun Overview(list: List<QRow>) {
    val withData = list.filter { it.headroom != null }
    if (withData.isEmpty()) return
    val best = withData.maxBy { it.headroom!! }
    val worst = withData.minBy { it.headroom!! }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Most room right now", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProviderBadge(best.account.provider, 36.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        "${best.account.provider.title} · ${Format.percent(best.headroom!!)} left",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(best.account.displayName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (withData.size > 1 && worst.headroom!! < 25) {
                val m = worst.snapshot!!.tightest!!
                Text(
                    "Tightest: ${worst.account.provider.title} ${m.title.lowercase()} at ${Format.percent(m.usedPercent)}" +
                        (m.resetsAt?.let { ", resets ${Format.resetIn(it)}" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun AccountCard(
    row: QRow,
    index: Int,
    count: Int,
    expanded: Boolean,
    now: Long,
    onToggle: () -> Unit,
    onRefresh: () -> Unit,
    onRename: () -> Unit,
    onRemove: () -> Unit,
    onMove: (Int) -> Unit,
    onReSignIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snap = row.snapshot
    val hx = haptics()
    val interaction = remember { MutableInteractionSource() }
    var menu by remember { mutableStateOf(false) }
    Card(
        onClick = onToggle,
        interactionSource = interaction,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier.fillMaxWidth().springPress(interaction).animateContentSize(com.prabhjot.core.ui.Motion.smooth()),
    ) {
        Column(Modifier.padding(start = 18.dp, end = 8.dp, top = 16.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProviderBadge(row.account.provider)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(row.account.provider.title, style = MaterialTheme.typography.titleLarge)
                        snap?.plan?.let { Pill(it, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer) }
                    }
                    Text(
                        row.account.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box {
                    IconButton(onClick = { hx.tap(); menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "Account options") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Refresh") }, onClick = { menu = false; onRefresh() })
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                        DropdownMenuItem(text = { Text("Sign in again") }, onClick = { menu = false; onReSignIn() })
                        if (index > 0) DropdownMenuItem(text = { Text("Move up") }, onClick = { menu = false; onMove(-1) })
                        if (index < count - 1) DropdownMenuItem(text = { Text("Move down") }, onClick = { menu = false; onMove(1) })
                        DropdownMenuItem(text = { Text("Remove") }, onClick = { menu = false; onRemove() })
                    }
                }
            }

            Column(Modifier.padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (row.status) {
                    QRow.Status.WAITING -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LoadingIndicator(Modifier.size(32.dp))
                        Text("Reading limits…", style = MaterialTheme.typography.bodyMedium)
                    }
                    else -> {
                        val shown = if (expanded) snap?.meters.orEmpty() else row.headline
                        shown.forEachIndexed { mi, m -> MeterRow(m, row.account.provider, big = m.primary && !expanded, index = index + mi, now = now) }
                        val hidden = (snap?.meters?.size ?: 0) - row.headline.size
                        if (hidden > 0) {
                            val turn by animateFloatAsState(if (expanded) 180f else 0f, com.prabhjot.core.ui.Motion.snappy(), label = "chevron")
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (expanded) "Show less" else "+$hidden more limit${if (hidden > 1) "s" else ""}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                                Icon(
                                    Icons.Default.KeyboardArrowDown, null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = turn },
                                )
                            }
                        }
                    }
                }
                AnimatedVisibility(expanded && snap?.note != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    Text(snap?.note.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                snap?.error?.let { err ->
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            if (snap.meters.isNotEmpty() && snap.fetchedAt > 0) {
                                Text("Showing numbers from ${Format.ago(snap.fetchedAt, now)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (snap.needsSignIn) FilledTonalButton(onClick = onReSignIn) { Text("Sign in again") }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(onAdd: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ShapeBadge(
            icon = Icons.Default.Add,
            spinning = true,
            container = MaterialTheme.colorScheme.primaryContainer,
            content = MaterialTheme.colorScheme.onPrimaryContainer,
            size = 112.dp,
        )
        Text("Nothing connected yet", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Connect your Claude, ChatGPT, Gemini and Antigravity accounts. Add as many accounts per service as you have.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Button(onClick = onAdd) { Text("Connect an account") }
    }
}

@Composable
private fun CostsCard(costs: List<CostReading>, noKeys: Boolean, onSettings: () -> Unit) {
    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(20.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("API spend this month", style = MaterialTheme.typography.titleLarge)
            if (noKeys) {
                Text("Add an Anthropic or OpenAI admin key in Settings to see API costs.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilledTonalButton(onClick = onSettings) { Text("Open settings") }
            } else if (costs.isEmpty()) {
                Text("Pull down to load costs.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            costs.forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.source, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    if (c.usd != null) Text("$%,.2f".format(c.usd), style = MaterialTheme.typography.titleMedium)
                    else Text(c.error ?: "—", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 2)
                }
            }
        }
    }
}

@Composable
private fun RenameDialog(row: QRow, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(row.account.label) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename account") },
        text = {
            androidx.compose.material3.OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Name") },
                placeholder = { Text(row.account.email.ifBlank { row.account.provider.title }) },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone(text) }),
            )
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onDone(text) }) { Text("Save") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun RemoveDialog(row: QRow, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove ${row.account.provider.title} account?") },
        text = { Text("${row.account.displayName} will be disconnected and its saved sign-in deleted from this phone.") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onConfirm) { Text("Remove") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Every account as a ring: how full its tightest limit is, with what's left in the middle. */
@Composable
private fun RingsRow(list: List<QRow>) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        list.forEachIndexed { i, row ->
            val m = row.snapshot?.tightest
            val fill = animatedFill(((m?.usedPercent ?: 0.0) / 100).toFloat(), i)
            Card(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(
                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp).width(84.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Ring(fill, meterColor(row.account.provider, m?.usedPercent ?: 0.0), Modifier.size(72.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                if (m == null) "—" else "${100 - (fill * 100).roundToInt()}%",
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Serif,
                            )
                            Text("left", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(row.account.provider.title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    Text(
                        row.account.displayName.substringBefore('@'),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * The quick-glance banner: every account on one line with its session and weekly bars and when each
 * resets. Tap a line to jump to that account's full card below.
 */
@Composable
private fun GlanceBoard(list: List<QRow>, now: Long, onOpen: (Int) -> Unit) {
    val withData = list.filter { it.headroom != null }
    val best = withData.maxByOrNull { it.headroom!! }
    val hx = haptics()
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
    ) {
        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.padding(horizontal = 18.dp).fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text("At a glance", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f))
                Text("Session", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.width(76.dp))
                Text("Week", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.width(76.dp))
            }
            if (best != null) {
                Text(
                    "Most room: ${best.account.provider.title} (${best.account.displayName.substringBefore('@')}) · ${Format.percent(best.headroom!!)} left",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 18.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            list.forEachIndexed { i, row ->
                val meters = row.snapshot?.meters.orEmpty()
                val session = meters.filter { (it.windowMinutes ?: 0) in 1..720 }.maxByOrNull { it.usedPercent }
                val week = meters.filter { (it.windowMinutes ?: 0) >= 1440 && it.primary }.maxByOrNull { it.usedPercent }
                    ?: meters.filter { (it.windowMinutes ?: 0) >= 1440 }.maxByOrNull { it.usedPercent }
                // Accounts with neither (e.g. per-model quotas) show their fullest limit in the first column.
                val first = session ?: if (week == null) row.snapshot?.tightest else null
                Row(
                    Modifier.fillMaxWidth()
                        .clickable { hx.tap(); onOpen(i) }
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProviderBadge(row.account.provider, 30.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(row.account.provider.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1)
                        Text(
                            when (row.status) {
                                QRow.Status.SIGN_IN -> "Sign in again"
                                QRow.Status.ERROR -> "Couldn't refresh"
                                QRow.Status.WAITING -> "Loading…"
                                QRow.Status.OK -> row.account.displayName.substringBefore('@')
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (row.status == QRow.Status.SIGN_IN || row.status == QRow.Status.ERROR) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    MiniMeter(first, row, now, i * 2)
                    MiniMeter(week, row, now, i * 2 + 1)
                }
            }
        }
    }
}

@Composable
private fun MiniMeter(m: com.prabhjot.quota.data.Meter?, row: QRow, now: Long, index: Int) {
    Column(Modifier.width(76.dp).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (m == null) {
            Text("—", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.5f))
            return@Column
        }
        val fill = animatedFill((m.usedPercent / 100).toFloat(), index)
        val color = meterColor(row.account.provider, m.usedPercent)
        Text(
            "${(fill * 100).roundToInt()}%" + (m.resetsAt?.let { " · ${Format.resetShort(it, now).substringBefore(' ')}" } ?: ""),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
        )
        MeterBar(fill, color, height = 6.dp)
    }
}
