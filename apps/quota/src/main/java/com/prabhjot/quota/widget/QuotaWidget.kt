package com.prabhjot.quota.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.material3.ColorProviders
import com.prabhjot.quota.data.Refresher
import com.prabhjot.quota.data.Row
import com.prabhjot.quota.data.Store
import com.prabhjot.quota.data.ThemeStyle
import com.prabhjot.quota.data.rows
import com.prabhjot.quota.ui.BrandDark
import com.prabhjot.quota.ui.BrandLight

private val BrandColors = ColorProviders(light = BrandLight, dark = BrandDark)

/** App theme for widgets: Claude × Perplexity colours, or the wallpaper's Material You colours. */
@Composable
fun WidgetTheme(style: ThemeStyle, content: @Composable () -> Unit) {
    // (Background colour with the widget's own opacity is set in Root via LocalWidgetBackground.)
    if (style == ThemeStyle.BRAND) GlanceTheme(colors = BrandColors, content = content) else GlanceTheme(content = content)
}

/** Breakpoints: 1×1, 2×1, 2×2, 2×3, 4×1, 4×2 … 4×5 (Pixel launcher cells). Glance picks the biggest that fits. */
internal val OverviewSizes = setOf(
    DpSize(60.dp, 60.dp), DpSize(60.dp, 100.dp),
    DpSize(130.dp, 60.dp), DpSize(130.dp, 100.dp),
    DpSize(130.dp, 150.dp), DpSize(130.dp, 220.dp),
    DpSize(250.dp, 60.dp), DpSize(250.dp, 100.dp),
    DpSize(250.dp, 150.dp), DpSize(250.dp, 220.dp), DpSize(250.dp, 300.dp), DpSize(250.dp, 400.dp),
)

/**
 * The widget's background at its chosen opacity, for light and dark mode. Same colours the theme
 * would use (brand teal/ivory, or the wallpaper's Material You tone), just see-through.
 */
fun widgetBackground(context: Context, style: ThemeStyle, opacity: Int): androidx.glance.unit.ColorProvider {
    val a = (opacity.coerceIn(0, 100) / 100f)
    val (day, night) = if (style == ThemeStyle.BRAND) {
        BrandLight.secondaryContainer to BrandDark.secondaryContainer
    } else {
        androidx.compose.ui.graphics.Color(context.getColor(android.R.color.system_accent2_100)) to
            androidx.compose.ui.graphics.Color(context.getColor(android.R.color.system_neutral2_800))
    }
    return androidx.glance.color.ColorProvider(day = day.copy(alpha = day.alpha * a), night = night.copy(alpha = night.alpha * a))
}

/** Accounts a widget shows, in the app's order: all of them unless the widget picked some. */
internal fun widgetRows(context: Context, cfg: WidgetConfig?): List<Row> {
    val store = Store.get(context)
    return filterRows(rows(store.accounts.value, store.snapshots.value), cfg)
}

internal fun filterRows(all: List<Row>, cfg: WidgetConfig?): List<Row> {
    val ids = cfg?.accountIds.orEmpty()
    return if (ids.isEmpty()) all else all.filter { it.account.id in ids }.ifEmpty { all }
}

/** "AI usage": every account (or a chosen few), in whatever size the widget is. */
class QuotaWidget : GlanceAppWidget() {
    // Exact: lay out for the widget's real size (every resize re-lays it out), not the nearest preset.
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = runCatching { GlanceAppWidgetManager(context).getAppWidgetId(id) }.getOrDefault(-1)
        val store = Store.get(context)
        provideContent {
            // Read everything inside the composition and follow it: a widget's session outlives a single
            // update, so values read once up front (settings, data) went stale until the session ended.
            val accounts by store.accounts.collectAsState()
            val snapshots by store.snapshots.collectAsState()
            val settings by store.settings.collectAsState()
            val version by WidgetPrefs.changes.collectAsState()
            val cfg = remember(version) { WidgetPrefs.get(context, appWidgetId) }
            val list = filterRows(rows(accounts, snapshots), cfg)
            val opacity = cfg?.opacity ?: 100
            val bg = widgetBackground(context, settings.themeStyle, opacity)
            WidgetTheme(settings.themeStyle) {
                CompositionLocalProvider(LocalSeeThrough provides (opacity < 70), LocalRefreshState provides refreshState()) { OverviewContent(list, System.currentTimeMillis(), bg) }
            }
        }
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val online = context.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork != null
        Refresher.widgetNote.value = if (online) null else "No connection"
        Refresher.requested.value = online
        if (online) Refresher.refreshSoon(context)
        updateAllWidgets(context) // show "Updating…" (or why not) straight away
    }
}

class QuotaWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuotaWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetPrefs.remove(context, appWidgetIds)
    }
}
