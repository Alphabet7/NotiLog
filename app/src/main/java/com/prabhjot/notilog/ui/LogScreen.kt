@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.notilog.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.prabhjot.notilog.ai.NotificationSearch
import com.prabhjot.notilog.data.NotificationEntry

private data class AppCount(val pkg: String, val label: String, val count: Int)

@Composable
fun LogScreen(
    entries: List<NotificationEntry>,
    enabled: Boolean,
    onGrantAccess: () -> Unit,
    onOpenAppInfo: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var appFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var expandedId by remember { mutableStateOf<Long?>(null) }

    val topApps = remember(entries) {
        entries.groupBy { it.pkg }
            .map { (pkg, list) -> AppCount(pkg, list.first().app, list.size) }
            .sortedByDescending { it.count }
            .take(15)
    }
    val filtered = remember(entries, query, appFilter) { NotificationSearch.filter(entries, query, appFilter) }
    val sections = remember(filtered) { filtered.groupBy { NotificationSearch.dayLabel(it.postTime) } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "status") {
            StatusCard(enabled, entries.size, onGrantAccess, onOpenAppInfo)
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
                    items(topApps, key = { it.pkg }) { app ->
                        FilterChip(
                            selected = appFilter == app.pkg,
                            onClick = { appFilter = if (appFilter == app.pkg) null else app.pkg },
                            label = { Text("${app.label} · ${app.count}") },
                            leadingIcon = { AppIcon(app.pkg, app.label, 18.dp) },
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    if (entries.isEmpty()) {
                        if (enabled) "Nothing logged yet.\nNew notifications will show up here as they arrive."
                        else "Turn on notification access to start logging."
                    } else "No notifications match that filter."
                )
            }
        }

        sections.forEach { (day, list) ->
            item(key = "header_$day") {
                Text(
                    text = "$day · ${list.size}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp, top = 18.dp, bottom = 8.dp),
                )
            }
            itemsIndexed(list, key = { _, e -> e.id }) { i, e ->
                NotificationRow(
                    entry = e,
                    shape = segmentShape(i, list.size),
                    expanded = expandedId == e.id,
                    onClick = { expandedId = if (expandedId == e.id) null else e.id },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun StatusCard(enabled: Boolean, count: Int, onGrantAccess: () -> Unit, onOpenAppInfo: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(if (enabled) scheme.primaryContainer else scheme.errorContainer, label = "status")
    val onContainer = if (enabled) scheme.onPrimaryContainer else scheme.onErrorContainer

    Card(
        shape = RoundedCornerShape(32.dp),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = onContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeBadge(
                icon = if (enabled) Icons.Filled.Notifications else Icons.Filled.Warning,
                spinning = enabled,
                container = if (enabled) scheme.primary else scheme.error,
                content = if (enabled) scheme.onPrimary else scheme.onError,
            )
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (enabled) "Logging is on" else "Logging is off",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = if (enabled) "$count notification${if (count == 1) "" else "s"} from the last 48 hours. " +
                        "You can close the app; it keeps logging in the background."
                    else "Give NotiLog notification access and it will keep a rolling 48-hour log.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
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

@Composable
private fun EmptyState(message: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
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
