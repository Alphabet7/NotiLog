package com.prabhjot.quota.widget

import android.content.Context
import androidx.compose.runtime.Composable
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

/** Accounts a widget shows, in the app's order: all of them unless the widget picked some. */
internal fun widgetRows(context: Context, cfg: WidgetConfig?): List<Row> {
    val store = Store.get(context)
    val all = rows(store.accounts.value, store.snapshots.value)
    val ids = cfg?.accountIds.orEmpty()
    return if (ids.isEmpty()) all else all.filter { it.account.id in ids }.ifEmpty { all }
}

/** "AI usage": every account (or a chosen few), in whatever size the widget is. */
class QuotaWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(OverviewSizes)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = runCatching { GlanceAppWidgetManager(context).getAppWidgetId(id) }.getOrDefault(-1)
        val cfg = WidgetPrefs.get(context, appWidgetId)
        val list = widgetRows(context, cfg)
        val style = Store.get(context).settings.value.themeStyle
        provideContent {
            WidgetTheme(style) { OverviewContent(list, System.currentTimeMillis()) }
        }
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Refresher.refreshSoon(context)
    }
}

class QuotaWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuotaWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetPrefs.remove(context, appWidgetIds)
    }
}
