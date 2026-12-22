@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.quota.widget

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.core.ui.ScrollToTopOnBack
import com.prabhjot.core.ui.segmentShape
import com.prabhjot.core.ui.springPress
import com.prabhjot.quota.data.Store
import com.prabhjot.quota.data.rows
import com.prabhjot.quota.ui.LocalHaptics
import com.prabhjot.quota.ui.ProviderBadge
import com.prabhjot.quota.ui.QuotaTheme
import com.prabhjot.quota.ui.haptics
import com.prabhjot.quota.ui.rememberHaptics
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.launch

/**
 * Widget setup with a live preview. Opened three ways:
 *  - by the launcher when a widget is added or long-press > "Widget settings" (has an appWidgetId);
 *  - from Quota's Widgets page to add one to the home screen (EXTRA_KIND, no id): saving pins it.
 */
class WidgetConfigActivity : ComponentActivity() {
    companion object {
        const val EXTRA_KIND = "kind"

        fun pinIntent(context: Context, kind: WidgetKind) =
            Intent(context, WidgetConfigActivity::class.java).putExtra(EXTRA_KIND, kind.name)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // Cancelled until saved: a new widget that's backed out of isn't added.
        setResult(Activity.RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        val kind = intent.getStringExtra(EXTRA_KIND)?.let { runCatching { WidgetKind.valueOf(it) }.getOrNull() }
            ?: run {
                val cls = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className.orEmpty()
                if (cls.endsWith("AccountWidgetReceiver")) WidgetKind.ACCOUNT else WidgetKind.OVERVIEW
            }
        val start = WidgetPrefs.get(this, id) ?: WidgetConfig()
        val store = Store.get(this)
        setContent {
            val settings by store.settings.collectAsStateWithLifecycle()
            QuotaTheme(settings.themeStyle) {
                val hx = rememberHaptics { store.settings.value.haptics }
                CompositionLocalProvider(LocalHaptics provides hx) {
                    ConfigScreen(
                        kind = kind,
                        start = start,
                        pinning = id == AppWidgetManager.INVALID_APPWIDGET_ID,
                        onCancel = { finish() },
                        onSave = { cfg -> save(kind, id, cfg) },
                    )
                }
            }
        }
    }

    private fun save(kind: WidgetKind, id: Int, cfg: WidgetConfig) {
        val scope = kotlinx.coroutines.MainScope()
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
            WidgetPrefs.put(this, id, cfg)
            scope.launch {
                updateAllWidgets(applicationContext)
                setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                finish()
            }
            return
        }
        // Pin to the home screen; the launcher reports the new id to PinnedReceiver, which stores cfg.
        val mgr = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, if (kind == WidgetKind.ACCOUNT) AccountWidgetReceiver::class.java else QuotaWidgetReceiver::class.java)
        val callback = PendingIntent.getBroadcast(
            this, kind.ordinal,
            Intent(this, PinnedReceiver::class.java)
                .putExtra("ids", cfg.accountIds.joinToString(","))
                .putExtra("mode", cfg.mode.name)
                .putExtra("opacity", cfg.opacity)
                .putExtra("style", cfg.style?.name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        if (mgr.isRequestPinAppWidgetSupported) mgr.requestPinAppWidget(provider, null, callback)
        finish()
    }
}

/** Receives the id of a widget pinned from inside Quota and applies the settings chosen before pinning. */
class PinnedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        WidgetPrefs.put(
            context, id,
            WidgetConfig(
                intent.getStringExtra("ids").orEmpty().split(',').filter { it.isNotBlank() },
                runCatching { WidgetConfig.Mode.valueOf(intent.getStringExtra("mode")!!) }.getOrDefault(WidgetConfig.Mode.BOTH),
                intent.getIntExtra("opacity", 100),
                WidgetStyle.of(intent.getStringExtra("style")),
            ),
        )
        val pending = goAsync()
        kotlinx.coroutines.MainScope().launch {
            try { updateAllWidgets(context.applicationContext) } finally { pending.finish() }
        }
    }
}

@Composable
private fun ConfigScreen(kind: WidgetKind, start: WidgetConfig, pinning: Boolean, onCancel: () -> Unit, onSave: (WidgetConfig) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { Store.get(context) }
    val accounts by store.accounts.collectAsStateWithLifecycle()
    val snapshots by store.snapshots.collectAsStateWithLifecycle()
    val all = rows(accounts, snapshots)
    val hx = haptics()
    val scroll = rememberScrollState()

    // Overview: checked accounts (empty start = all). Account: the single choice.
    val checked = remember {
        (start.accountIds.ifEmpty { accounts.map { it.id } }).toMutableStateList()
    }
    var single by rememberSaveable { mutableStateOf(start.accountIds.firstOrNull() ?: all.minByOrNull { it.headroom ?: 101.0 }?.account?.id) }
    var mode by rememberSaveable { mutableStateOf(start.mode) }
    var opacity by rememberSaveable { mutableStateOf(start.opacity) }
    var style by rememberSaveable { mutableStateOf(start.style ?: WidgetPrefs.style(context)) }
    var previewSize by rememberSaveable { mutableStateOf(if (kind == WidgetKind.ACCOUNT) "2×2" else "4×2") }

    val cfg = when (kind) {
        WidgetKind.OVERVIEW -> WidgetConfig(
            // All ticked = "all", so accounts added later show up automatically.
            if (checked.size == accounts.size) emptyList() else accounts.map { it.id }.filter { it in checked },
            mode,
            opacity,
            style,
        )
        WidgetKind.ACCOUNT -> WidgetConfig(listOfNotNull(single), mode, opacity)
    }

    // Back: scroll to top first, then leave without saving.
    BackHandler { onCancel() }
    ScrollToTopOnBack(scroll)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(if (pinning) "Add ${kind.title} widget" else "${kind.title} widget") },
                navigationIcon = { IconButton(onClick = onCancel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                Button(
                    onClick = { hx.confirm(); onSave(cfg) },
                    enabled = kind == WidgetKind.OVERVIEW && (checked.isNotEmpty() || accounts.isEmpty()) || kind == WidgetKind.ACCOUNT && single != null,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) { Text(if (pinning) "Add to home screen" else "Save") }
            }
        },
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(scroll).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(kind.blurb, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            // Live preview at a chosen size.
            val size = PreviewSizes.first { it.first == previewSize }.second
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                WidgetPreview(kind, cfg, size)
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PreviewSizes.forEach { (label, _) ->
                    FilterChip(selected = previewSize == label, onClick = { hx.segment(); previewSize = label }, label = { Text(label) })
                }
            }
            Text(
                "Preview only: on the home screen, drag the widget's edges to resize it. Every size has its own layout.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (kind == WidgetKind.OVERVIEW) {
                Text("Style", style = MaterialTheme.typography.titleLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WidgetStyle.entries.forEach { s ->
                        FilterChip(selected = style == s, onClick = { hx.segment(); style = s }, label = { Text(s.title) })
                    }
                }
                Text("${style.blurb} Styles show at 4×2 and bigger.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Text("Background", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Solid" to 100, "Frosted" to 75, "Glass" to 45, "Clear" to 0).forEach { (label, v) ->
                    FilterChip(selected = opacity == v, onClick = { hx.segment(); opacity = v }, label = { Text(label) })
                }
            }
            androidx.compose.material3.Slider(
                value = opacity.toFloat(),
                onValueChange = { v -> if (v.toInt() / 10 != opacity / 10) hx.tick(); opacity = v.toInt() },
                valueRange = 0f..100f,
            )
            Text(
                "Opacity $opacity%. Android launchers don't let apps blur what's behind a widget, so \"Frosted\" and \"Glass\" " +
                    "let the wallpaper show through instead. On a busy wallpaper, Frosted keeps the numbers easiest to read.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(if (kind == WidgetKind.ACCOUNT) "Account" else "Accounts to show", style = MaterialTheme.typography.titleLarge)
            if (all.isEmpty()) Text("Connect an account in Quota first.", style = MaterialTheme.typography.bodyMedium)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                all.forEachIndexed { i, row ->
                    val id = row.account.id
                    val on = if (kind == WidgetKind.ACCOUNT) single == id else id in checked
                    val interaction = remember { MutableInteractionSource() }
                    Surface(
                        onClick = {
                            hx.tap()
                            if (kind == WidgetKind.ACCOUNT) single = id else if (!checked.remove(id)) checked.add(id)
                        },
                        interactionSource = interaction,
                        shape = segmentShape(i, all.size),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth().springPress(interaction),
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            ProviderBadge(row.account.provider, 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(row.account.provider.title, style = MaterialTheme.typography.titleMedium)
                                Text(row.account.displayName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (kind == WidgetKind.ACCOUNT) RadioButton(selected = on, onClick = null)
                            else Checkbox(checked = on, onCheckedChange = null)
                        }
                    }
                }
            }

            if (kind == WidgetKind.ACCOUNT) {
                Text("Small sizes show", style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    WidgetConfig.Mode.entries.forEach { m ->
                        ToggleButton(
                            checked = mode == m,
                            onCheckedChange = { hx.segment(); mode = m },
                            modifier = Modifier.weight(1f),
                        ) { Text(when (m) { WidgetConfig.Mode.BOTH -> "Both"; WidgetConfig.Mode.SESSION -> "5-hour"; WidgetConfig.Mode.WEEK -> "Weekly" }) }
                    }
                }
                Text(
                    "Both: outer ring is the 5-hour session, inner ring is the week. Large sizes list every limit unless you pick one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "If there isn't room for everyone, the accounts closest to their limits are shown.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
