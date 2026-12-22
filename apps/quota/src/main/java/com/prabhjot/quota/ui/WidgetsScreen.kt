@file:OptIn(ExperimentalMaterial3Api::class)

package com.prabhjot.quota.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.core.ui.ScrollToTopOnBack
import com.prabhjot.quota.data.Store
import com.prabhjot.quota.widget.PreviewSizes
import com.prabhjot.quota.widget.WidgetConfig
import com.prabhjot.quota.widget.WidgetConfigActivity
import com.prabhjot.quota.widget.WidgetKind
import com.prabhjot.quota.widget.WidgetPrefs
import com.prabhjot.quota.widget.WidgetPreview
import com.prabhjot.quota.widget.WidgetStyle
import com.prabhjot.quota.widget.placedOverviews
import com.prabhjot.quota.widget.updateAllWidgets
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * Tap a style and the widget already on the home screen changes to it: nothing to add or set up again.
 * Below that, both widgets at every size with buttons to put one on the home screen.
 */
@Composable
fun WidgetsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val list = rememberLazyListState()
    val hx = haptics()
    val firstThree = remember { Store.get(context).accounts.value.take(3).map { it.id } }
    BackHandler { onBack() }
    ScrollToTopOnBack(list)

    var placed by remember { mutableStateOf(placedOverviews(context)) }
    LifecycleResumeEffect(Unit) { placed = placedOverviews(context); onPauseOrDispose { } }
    val version by WidgetPrefs.changes.collectAsStateWithLifecycle()
    // What's on the home screen now: only "selected" if every widget really uses it.
    val current = remember(version, placed) {
        placed.map { WidgetPrefs.get(context, it.id)?.style ?: WidgetPrefs.style(context) }.distinct().let { if (it.isEmpty()) WidgetPrefs.style(context) else it.singleOrNull() }
    }
    // Previews use the real widget's size, accounts and background, so they look exactly like the home screen.
    val big = placed.firstOrNull { it.size.width >= 200.dp && it.size.height >= 120.dp }
    val size = big?.size?.let { DpSize(minOf(it.width, 365.dp), minOf(it.height, 420.dp)) } ?: DpSize(365.dp, 195.dp)
    val base = remember(version, big) { big?.let { WidgetPrefs.get(context, it.id) ?: WidgetConfig() } ?: WidgetConfig(accountIds = firstThree, opacity = 75) }

    fun apply(style: WidgetStyle) {
        hx.confirm()
        WidgetPrefs.setStyle(context, style)
        val app = context.applicationContext
        MainScope().launch { updateAllWidgets(app) } // finishes even if this screen closes
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Widget style") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { inner ->
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().padding(inner).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("intro") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        when {
                            placed.isEmpty() -> "Pick a look, then add the AI usage widget to your home screen."
                            big == null -> "Tap one to use it. Your widget is smaller than 4×2, so it shows rings until you make it bigger."
                            else -> "Tap one and the AI usage widget on your home screen changes to it."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (placed.isEmpty()) AddButton(WidgetKind.OVERVIEW)
                }
            }
            WidgetStyle.entries.forEach { style ->
                item("style-$style") {
                    StyleCard(style, selected = style == current, onHome = big != null, onPick = { apply(style) }) {
                        WidgetPreview(WidgetKind.OVERVIEW, base.copy(style = style), size, inset = 8.dp)
                    }
                }
            }
            WidgetKind.entries.forEach { kind ->
                item("title-$kind") {
                    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
                        Text(if (kind == WidgetKind.OVERVIEW) "AI usage, every size" else kind.title, style = MaterialTheme.typography.headlineSmall)
                        Text(kind.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AddButton(kind)
                    }
                }
                // 5×2 is what the style cards above already show.
                PreviewSizes.filter { kind == WidgetKind.ACCOUNT || it.first != "5×2" }.forEach { (label, s) ->
                    item("$kind-$label") {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            WidgetPreview(kind, WidgetConfig(), s, Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun AddButton(kind: WidgetKind) {
    val context = LocalContext.current
    val hx = haptics()
    FilledTonalButton(
        onClick = { hx.tap(); context.startActivity(WidgetConfigActivity.pinIntent(context, kind)) },
        modifier = Modifier.padding(top = 8.dp),
    ) {
        Icon(Icons.Default.Add, null)
        Text("  Add to home screen")
    }
}

@Composable
private fun StyleCard(style: WidgetStyle, selected: Boolean, onHome: Boolean, onPick: () -> Unit, preview: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Box {
            Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(style.title, style = MaterialTheme.typography.titleMedium)
                        Text(style.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (selected) {
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(start = 8.dp)) {
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Check, null, Modifier.height(16.dp))
                                Text(if (onHome) " In use" else " Picked", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                preview()
            }
            // On top of the preview, whose own buttons would otherwise take the tap.
            Box(Modifier.matchParentSize().clickable(role = Role.RadioButton, onClick = onPick).semantics { contentDescription = "Use ${style.title}" })
        }
    }
}
