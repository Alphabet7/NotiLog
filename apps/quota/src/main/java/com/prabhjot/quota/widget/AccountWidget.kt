package com.prabhjot.quota.widget

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import com.prabhjot.quota.data.Store
import com.prabhjot.quota.data.rows

internal val AccountSizes = setOf(
    DpSize(60.dp, 60.dp), DpSize(60.dp, 100.dp),
    DpSize(130.dp, 60.dp), DpSize(130.dp, 100.dp), DpSize(130.dp, 150.dp),
    DpSize(250.dp, 60.dp), DpSize(250.dp, 100.dp), DpSize(250.dp, 150.dp), DpSize(250.dp, 220.dp), DpSize(250.dp, 300.dp),
)

/** "One account": a single service/account, set up when the widget is added (long-press > settings to change). */
class AccountWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = runCatching { GlanceAppWidgetManager(context).getAppWidgetId(id) }.getOrDefault(-1)
        val store = Store.get(context)
        provideContent {
            // Live: settings, theme and data are followed inside the composition (see QuotaWidget).
            val accounts by store.accounts.collectAsState()
            val snapshots by store.snapshots.collectAsState()
            val settings by store.settings.collectAsState()
            val version by WidgetPrefs.changes.collectAsState()
            val cfg = remember(version) { WidgetPrefs.get(context, appWidgetId) }
            val all = rows(accounts, snapshots)
            // No setting yet (e.g. pinned before choosing): the account with the least room left.
            val row = cfg?.accountIds?.firstOrNull()?.let { want -> all.firstOrNull { it.account.id == want } }
                ?: if (cfg == null) all.filter { it.headroom != null }.minByOrNull { it.headroom!! } ?: all.firstOrNull() else null
            val opacity = cfg?.opacity ?: 100
            val bg = widgetBackground(context, settings.themeStyle, opacity)
            WidgetTheme(settings.themeStyle) {
                CompositionLocalProvider(LocalSeeThrough provides (opacity < 70), LocalRefreshState provides refreshState()) {
                    AccountContent(row, cfg?.mode ?: WidgetConfig.Mode.BOTH, System.currentTimeMillis(), appWidgetId, all, bg)
                }
            }
        }
    }
}

class AccountWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AccountWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetPrefs.remove(context, appWidgetIds)
    }
}
