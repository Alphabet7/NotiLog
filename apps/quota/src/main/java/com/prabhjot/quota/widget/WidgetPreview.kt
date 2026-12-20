package com.prabhjot.quota.widget

import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.quota.data.Store
import com.prabhjot.quota.data.rows

enum class WidgetKind(val title: String, val blurb: String) {
    OVERVIEW("AI usage", "All your accounts at once. Rings when small, full rows with resets when big."),
    ACCOUNT("One account", "A single account: both limits as a ring, or every limit with resets when big."),
}

/** Pixel launcher cell sizes (portrait) used for previews: label to size. */
val PreviewSizes = listOf(
    "1×1" to DpSize(76.dp, 96.dp),
    "2×1" to DpSize(170.dp, 96.dp),
    "2×2" to DpSize(170.dp, 200.dp),
    "4×1" to DpSize(350.dp, 96.dp),
    "4×2" to DpSize(350.dp, 200.dp),
    "4×3" to DpSize(350.dp, 300.dp),
    "5×2" to DpSize(376.dp, 190.dp),
)

/** Picks the breakpoint Glance would use for a real widget of [size]. */
private fun breakpoint(sizes: Set<DpSize>, size: DpSize): DpSize =
    sizes.filter { it.width <= size.width && it.height <= size.height }.maxByOrNull { it.width.value * 1000 + it.height.value }
        ?: sizes.minBy { it.width.value * 1000 + it.height.value }

/**
 * Renders the real widget layout (same Glance code the home screen runs) into the app, so the setup
 * screen shows a live preview and CI can screenshot every size.
 */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@Composable
fun WidgetPreview(kind: WidgetKind, cfg: WidgetConfig, size: DpSize, modifier: Modifier = Modifier, wallpaper: Boolean = true) {
    val context = LocalContext.current
    val store = remember { Store.get(context) }
    val accounts by store.accounts.collectAsStateWithLifecycle()
    val snapshots by store.snapshots.collectAsStateWithLifecycle()
    val settings by store.settings.collectAsStateWithLifecycle()
    var views by remember { mutableStateOf<RemoteViews?>(null) }
    LaunchedEffect(kind, cfg, size, accounts, snapshots, settings.themeStyle, settings.hideEmails) {
        val all = rows(accounts, snapshots)
        val bp = size // widgets lay out for their exact size
        val bg = widgetBackground(context, settings.themeStyle, cfg.opacity)
        views = runCatching {
            GlanceRemoteViews().compose(context, bp) {
                WidgetTheme(settings.themeStyle) {
                  androidx.compose.runtime.CompositionLocalProvider(LocalSeeThrough provides (cfg.opacity < 70)) {
                    when (kind) {
                        WidgetKind.OVERVIEW -> OverviewContent(widgetRows(context, cfg), System.currentTimeMillis(), bg)
                        WidgetKind.ACCOUNT -> AccountContent(
                            all.firstOrNull { it.account.id == cfg.accountIds.firstOrNull() } ?: all.firstOrNull(),
                            cfg.mode, System.currentTimeMillis(), -1, all, bg,
                        )
                    }
                  }
                }
            }.remoteViews
        }.getOrNull()
    }
    val back = if (wallpaper) Brush.linearGradient(listOf(Color(0xFF2F5D3A), Color(0xFF6C8F4E), Color(0xFF1E3A26), Color(0xFF8A6A5C))) else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
    Box(modifier.clip(RoundedCornerShape(20.dp)).background(back).padding(if (wallpaper) 12.dp else 0.dp)) {
        AndroidView(
            modifier = Modifier.size(size),
            factory = { FrameLayout(it) },
            update = { frame ->
                val rv = views ?: return@AndroidView
                frame.removeAllViews()
                runCatching {
                    val v = rv.apply(frame.context, frame)
                    frame.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            },
        )
    }
}
