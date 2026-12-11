package com.prabhjot.quota.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider as FixedColor
import com.prabhjot.quota.MainActivity
import com.prabhjot.quota.R
import com.prabhjot.quota.data.Format
import com.prabhjot.quota.data.Meter
import com.prabhjot.quota.data.Refresher
import com.prabhjot.quota.data.Row as QRow
import com.prabhjot.quota.data.Store
import com.prabhjot.quota.data.ThemeStyle
import com.prabhjot.quota.data.rows
import com.prabhjot.quota.ui.BrandDark
import com.prabhjot.quota.ui.BrandLight

private val BrandColors = ColorProviders(light = BrandLight, dark = BrandDark)

/**
 * Home-screen widget. Small: the account with the least room left, big number.
 * Wider/taller: every account with its session and weekly bars and when they reset.
 */
class QuotaWidget : GlanceAppWidget() {
    companion object {
        private val SMALL = DpSize(110.dp, 110.dp)
        private val WIDE = DpSize(250.dp, 110.dp)
        private val TALL = DpSize(250.dp, 260.dp)
    }

    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE, TALL))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = Store.get(context)
        val list = rows(store.accounts.value, store.snapshots.value)
        val style = store.settings.value.themeStyle
        provideContent {
            if (style == ThemeStyle.BRAND) GlanceTheme(colors = BrandColors) { Content(list) }
            else GlanceTheme { Content(list) }
        }
    }

    @Composable
    private fun Content(list: List<QRow>) {
        val size = LocalSize.current
        Box(
            GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(28.dp)
                .clickable(actionStartActivity<MainActivity>()),
        ) {
            when {
                list.isEmpty() -> Empty()
                size.width < 200.dp -> Small(list)
                else -> Full(list, maxRows = if (size.height >= 250.dp) 6 else 2)
            }
        }
    }

    @Composable
    private fun Empty() {
        Column(GlanceModifier.fillMaxSize().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Quota", style = TextStyle(fontFamily = FontFamily.Serif, fontSize = 20.sp, color = GlanceTheme.colors.onSurface))
            Text("Tap to connect an account", style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onSurfaceVariant))
        }
    }

    @Composable
    private fun Small(list: List<QRow>) {
        val row = list.filter { it.headroom != null }.minByOrNull { it.headroom!! } ?: list.first()
        val m = row.snapshot?.tightest
        val accent = FixedColor(Color(row.account.provider.accent))
        Column(GlanceModifier.fillMaxSize().padding(14.dp)) {
            Text(row.account.provider.title, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = accent), maxLines = 1)
            Spacer(GlanceModifier.defaultWeight())
            Text(
                m?.let { Format.percent(it.leftPercent) } ?: "—",
                style = TextStyle(fontFamily = FontFamily.Serif, fontSize = 34.sp, color = GlanceTheme.colors.onSurface),
            )
            Text("left", style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.onSurfaceVariant))
            Spacer(GlanceModifier.height(6.dp))
            LinearProgressIndicator(
                progress = ((m?.usedPercent ?: 0.0) / 100).toFloat(),
                modifier = GlanceModifier.fillMaxWidth().height(6.dp),
                color = barColor(row, m),
                backgroundColor = GlanceTheme.colors.surfaceVariant,
            )
            Spacer(GlanceModifier.height(4.dp))
            Text(
                m?.resetsAt?.let { "resets ${Format.resetShort(it)}" } ?: row.account.displayName,
                style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.onSurfaceVariant),
                maxLines = 1,
            )
        }
    }

    @Composable
    private fun Full(list: List<QRow>, maxRows: Int) {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "AI usage",
                    style = TextStyle(fontFamily = FontFamily.Serif, fontSize = 18.sp, color = GlanceTheme.colors.onSurface),
                    modifier = GlanceModifier.defaultWeight(),
                )
                val last = list.mapNotNull { it.snapshot?.fetchedAt?.takeIf { t -> t > 0 } }.minOrNull()
                Text(Format.ago(last ?: 0), style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.onSurfaceVariant))
                Spacer(GlanceModifier.width(8.dp))
                Image(
                    ImageProvider(R.drawable.ic_refresh),
                    contentDescription = "Refresh",
                    colorFilter = androidx.glance.ColorFilter.tint(GlanceTheme.colors.primary),
                    modifier = GlanceModifier.size(22.dp).clickable(actionRunCallback<RefreshAction>()),
                )
            }
            Spacer(GlanceModifier.height(8.dp))
            list.take(maxRows).forEach { row ->
                AccountRow(row)
                Spacer(GlanceModifier.height(8.dp))
            }
            if (list.size > maxRows) {
                Text("+${list.size - maxRows} more", style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.secondary))
            }
        }
    }

    @Composable
    private fun AccountRow(row: QRow) {
        val accent = FixedColor(Color(row.account.provider.accent))
        Column(GlanceModifier.fillMaxWidth().background(GlanceTheme.colors.surface).cornerRadius(16.dp).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(row.account.provider.title, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = accent))
                Spacer(GlanceModifier.width(6.dp))
                Text(
                    row.account.displayName,
                    style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.onSurfaceVariant),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                when (row.status) {
                    QRow.Status.SIGN_IN -> Text("Sign in", style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.error))
                    QRow.Status.ERROR -> Text("Error", style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.error))
                    else -> Unit
                }
            }
            val meters = row.headline
            if (meters.isEmpty()) {
                Text("Waiting for first reading", style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.onSurfaceVariant))
            }
            meters.forEach { m ->
                Spacer(GlanceModifier.height(4.dp))
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(shortTitle(m), style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.onSurface), modifier = GlanceModifier.width(56.dp), maxLines = 1)
                    LinearProgressIndicator(
                        progress = (m.usedPercent / 100).toFloat(),
                        modifier = GlanceModifier.defaultWeight().height(6.dp),
                        color = barColor(row, m),
                        backgroundColor = GlanceTheme.colors.surfaceVariant,
                    )
                    Spacer(GlanceModifier.width(8.dp))
                    Text(
                        Format.percent(m.usedPercent) + (m.resetsAt?.let { " · ${Format.resetShort(it)}" } ?: ""),
                        style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.onSurfaceVariant),
                        maxLines = 1,
                    )
                }
            }
        }
    }

    private fun shortTitle(m: Meter): String = when {
        (m.windowMinutes ?: 0) in 1..720 -> "Session"
        (m.windowMinutes ?: 0) >= 10_000 -> "Week"
        (m.windowMinutes ?: 0) >= 1_440 -> "Day"
        else -> m.title.substringBefore(" ·").take(10)
    }

    @Composable
    private fun barColor(row: QRow, m: Meter?) = when {
        m == null -> FixedColor(Color(row.account.provider.accent))
        m.usedPercent >= 95 -> GlanceTheme.colors.error
        m.usedPercent >= 80 -> FixedColor(Color(0xFFE0A030))
        else -> FixedColor(Color(row.account.provider.accent))
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Refresher.refreshSoon(context)
    }
}

class QuotaWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuotaWidget()
}
