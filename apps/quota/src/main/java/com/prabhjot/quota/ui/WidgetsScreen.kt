@file:OptIn(ExperimentalMaterial3Api::class)

package com.prabhjot.quota.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.prabhjot.core.ui.ScrollToTopOnBack
import com.prabhjot.quota.widget.PreviewSizes
import com.prabhjot.quota.widget.WidgetConfig
import com.prabhjot.quota.widget.WidgetConfigActivity
import com.prabhjot.quota.widget.WidgetKind
import com.prabhjot.quota.widget.WidgetPreview

/** Every widget at every size, rendered live, with buttons to put one on the home screen. */
@Composable
fun WidgetsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val list = rememberLazyListState()
    val hx = haptics()
    val firstThree = androidx.compose.runtime.remember { com.prabhjot.quota.data.Store.get(context).accounts.value.take(3).map { it.id } }
    BackHandler { onBack() }
    ScrollToTopOnBack(list)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Home-screen widgets") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { inner ->
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().padding(inner).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Text(
                    "Two widgets, each with a layout for every size. Add as many as you like, resize them by dragging their edges, " +
                        "and long-press one > Widget settings to change what it shows.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            WidgetKind.entries.forEach { kind ->
                item("title-$kind") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                        Text(kind.title, style = MaterialTheme.typography.headlineSmall)
                        Text(kind.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FilledTonalButton(
                            onClick = { hx.tap(); context.startActivity(WidgetConfigActivity.pinIntent(context, kind)) },
                            modifier = Modifier.padding(top = 8.dp),
                        ) {
                            Icon(Icons.Default.Add, null)
                            Text("  Add to home screen")
                        }
                    }
                }
                PreviewSizes.forEach { (label, size) ->
                    item("$kind-$label") {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            // The widest one shows three accounts on the see-through "Frosted" background.
                            WidgetPreview(kind, if (label == "5×2") WidgetConfig(accountIds = firstThree, opacity = 75) else WidgetConfig(), size, Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.height(24.dp)) }
        }
    }
}
