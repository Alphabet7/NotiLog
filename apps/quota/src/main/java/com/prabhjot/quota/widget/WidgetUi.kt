package com.prabhjot.quota.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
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
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.prabhjot.quota.MainActivity
import com.prabhjot.quota.R
import com.prabhjot.quota.data.Format
import com.prabhjot.quota.data.Meter
import com.prabhjot.quota.data.Pace
import com.prabhjot.quota.data.Row as QRow

/*
 * Widget layouts. Rules every size follows:
 *  - Numbers first and big; labels small. Nothing smaller than 10sp.
 *  - Ring: outer = 5-hour session, inner = week. Bar colour = provider; amber from 80 %, red from 95 %.
 *  - The number shown is "% used", same as the app, so the widget and the app always agree.
 *  - When there are more accounts than fit, the fullest ones win and a "+n" says what's hidden.
 */

val OpenAccountKey = ActionParameters.Key<String>("openAccount")

private fun accent(row: QRow) = ColorProvider(Color(row.account.provider.accent))

private fun pct(m: Meter?) = m?.let { "${it.usedPercent.toInt().coerceIn(0, 100)}%" } ?: "—"

/** "2h", "37m", "3d": first part of the countdown, for tight spots. */
private fun resetTiny(m: Meter?, now: Long) = m?.resetsAt?.let { Format.resetShort(it, now).substringBefore(' ') }

private fun resetFull(m: Meter?, now: Long) = m?.resetsAt?.let { Format.resetShort(it, now) }

/** Provider name, plus the account's short name only when two accounts share a provider. */
private fun nameFor(row: QRow, all: List<QRow>): String {
    val dupes = all.count { it.account.provider == row.account.provider } > 1
    return if (dupes) "${row.account.provider.title.substringBefore(' ')} · ${row.shortName}" else row.account.provider.title
}

@Composable
private fun T(
    text: String,
    size: TextUnit,
    color: ColorProvider = GlanceTheme.colors.onSurface,
    bold: Boolean = false,
    serif: Boolean = false,
    modifier: GlanceModifier = GlanceModifier,
    align: TextAlign = TextAlign.Start,
) = Text(
    text,
    modifier = modifier,
    maxLines = 1,
    style = TextStyle(
        fontSize = size,
        color = color,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        fontFamily = if (serif) FontFamily.Serif else null,
        textAlign = align,
    ),
)

/** True when the background is see-through: secondary text then uses the full-contrast colour. */
val LocalSeeThrough = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
private fun Muted(text: String, size: TextUnit = 10.sp, modifier: GlanceModifier = GlanceModifier, align: TextAlign = TextAlign.Start) =
    T(text, size, if (LocalSeeThrough.current) GlanceTheme.colors.onSurface else GlanceTheme.colors.onSurfaceVariant, modifier = modifier, align = align)

@Composable
private fun Bar(m: Meter?, row: QRow, modifier: GlanceModifier = GlanceModifier.fillMaxWidth(), height: Dp = 5.dp) {
    LinearProgressIndicator(
        progress = ((m?.usedPercent ?: 0.0) / 100).toFloat().coerceIn(0f, 1f),
        modifier = modifier.height(height),
        color = ColorProvider(WidgetColors.fill(row.account.provider, m?.usedPercent ?: 0.0)),
        backgroundColor = ColorProvider(Color(row.account.provider.accent).copy(alpha = 0.22f)),
    )
}

/** Ring with the main number in the middle. */
@Composable
private fun RingWithNumber(row: QRow, outer: Meter?, inner: Meter?, ring: Dp, center: Meter?, caption: String? = null) {
    val context = LocalContext.current
    Box(GlanceModifier.size(ring), contentAlignment = Alignment.Center) {
        Image(
            ImageProvider(Rings.draw(context, ring.value, row.account.provider, outer, inner)),
            contentDescription = null,
            modifier = GlanceModifier.size(ring),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val num = (ring.value * if (outer != null && inner != null) 0.24f else 0.28f).coerceIn(10f, 30f)
            T(
                if (center == null) "—" else if (ring < 48.dp) "${center.usedPercent.toInt()}" else pct(center),
                num.sp, bold = true, align = TextAlign.Center,
            )
            if (caption != null && ring >= 64.dp) Muted(caption, (num * 0.42f).coerceAtLeast(9f).sp, align = TextAlign.Center)
        }
    }
}

@Composable
private fun Root(onClick: Action, bg: ColorProvider?, content: @Composable () -> Unit) {
    Box(
        GlanceModifier.fillMaxSize().appWidgetBackground()
            .background(bg ?: GlanceTheme.colors.widgetBackground)
            .cornerRadius(android.R.dimen.system_app_widget_background_radius)
            .clickable(onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

private fun openApp(row: QRow? = null): Action =
    if (row == null) actionStartActivity<MainActivity>()
    else actionStartActivity<MainActivity>(actionParametersOf(OpenAccountKey to row.account.id))

@Composable
private fun StatusLine(row: QRow, size: TextUnit = 10.sp): Boolean {
    val text = when (row.status) {
        QRow.Status.SIGN_IN -> "Sign in again"
        QRow.Status.ERROR -> "Couldn't refresh"
        QRow.Status.WAITING -> "Loading…"
        QRow.Status.OK -> return false
    }
    T(text, size, if (row.status == QRow.Status.WAITING) GlanceTheme.colors.onSurfaceVariant else GlanceTheme.colors.error)
    return true
}

private fun captionFor(m: Meter?): String? = when {
    m == null -> null
    (m.windowMinutes ?: 0) in 1..720 -> "5h"
    (m.windowMinutes ?: 0) >= 1440 -> "week"
    else -> null
}

// =================================================================================================
// "AI usage": all accounts
// =================================================================================================

@Composable
fun OverviewContent(all: List<QRow>, now: Long, bg: ColorProvider? = null) {
    val size = LocalSize.current
    Root(openApp(), bg) {
        when {
            all.isEmpty() -> Column(GlanceModifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T("Quota", 16.sp, serif = true, align = TextAlign.Center)
                Muted("Tap to connect an account", align = TextAlign.Center)
            }
            size.width < 120.dp -> OverviewSingle(all, size.height)
            size.height < 120.dp -> RingStrip(all, size.width, size.height)
            size.width < 200.dp -> RingGrid(all, size.width, size.height)
            else -> OverviewList(all, size.width, size.height, now)
        }
    }
}

/** 1×1 "all accounts": the account closest to its limit. */
@Composable
private fun OverviewSingle(all: List<QRow>, h: Dp) {
    val row = all.filter { it.headroom != null }.minByOrNull { it.headroom!! } ?: all.first()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val ring = if (h >= 100.dp) 54.dp else 46.dp
        RingWithNumber(row, row.session ?: row.snapshot?.tightest, row.week.takeIf { row.session != null }, ring, row.session ?: row.snapshot?.tightest)
        Spacer(GlanceModifier.height(3.dp))
        T(row.account.provider.title.substringBefore(' '), 10.sp, accent(row), bold = true, align = TextAlign.Center)
    }
}

/** One row of rings (2×1, 4×1). */
@Composable
private fun RingStrip(all: List<QRow>, w: Dp, h: Dp) {
    val labels = h >= 90.dp
    val slot = ((w.value - 12) / all.size).coerceIn(50f, 84f)
    val fit = ((w.value - 12) / slot).toInt().coerceAtLeast(1)
    val shown = pick(all, fit)
    val ring = minOf(slot - 8, h.value - (if (labels) 30 else 14), 62f).dp
    Row(GlanceModifier.fillMaxSize().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
        shown.rows.forEach { row ->
            Column(GlanceModifier.width(slot.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                RingWithNumber(row, row.session ?: row.snapshot?.tightest, row.week.takeIf { row.session != null }, ring, row.session ?: row.snapshot?.tightest)
                if (labels) {
                    Spacer(GlanceModifier.height(3.dp))
                    T(shortLabel(row, all), 10.sp, accent(row), bold = true, align = TextAlign.Center)
                }
            }
        }
        if (shown.hidden > 0) MoreChip(shown.hidden)
    }
}

/** Rings in a grid (2×2, 2×3). */
@Composable
private fun RingGrid(all: List<QRow>, w: Dp, h: Dp) {
    // Try 2 and 3 columns; use whichever shows everyone with the biggest rings (label + gap = 24dp per row).
    val labelH = 24f
    fun ringFor(cols: Int, count: Int): Float {
        val rowsN = (count + cols - 1) / cols
        return minOf((w.value - 16) / cols - 10, (h.value - 16) / rowsN - labelH, 68f)
    }
    val cols = listOf(2, 3).maxBy { ringFor(it, all.size) }
    var ring = ringFor(cols, all.size)
    var fit = all.size
    while (ring < 38f && fit > 2) { fit--; ring = ringFor(cols, fit) } // too small to read: hide the roomiest
    val cellW = (w.value - 16) / cols
    val shown = pick(all, fit)
    val cells: List<QRow?> = shown.rows + if (shown.hidden > 0) listOf(null) else emptyList()
    Column(GlanceModifier.fillMaxSize().padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
        cells.chunked(cols).forEach { line ->
            Row(GlanceModifier.fillMaxWidth().padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                line.forEach { row ->
                    Column(GlanceModifier.width(cellW.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (row == null) {
                            Box(GlanceModifier.size(ring.dp), contentAlignment = Alignment.Center) { T("+${shown.hidden}", 16.sp, GlanceTheme.colors.onSurfaceVariant, bold = true) }
                            Spacer(GlanceModifier.height(16.dp))
                        } else {
                            RingWithNumber(row, row.session ?: row.snapshot?.tightest, row.week.takeIf { row.session != null }, ring.dp, row.session ?: row.snapshot?.tightest)
                            Spacer(GlanceModifier.height(2.dp))
                            T(shortLabel(row, all), 10.sp, accent(row), bold = true, align = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

/** 4×2 and taller: one line per account with both limits as numbers, bars and reset times. */
@Composable
private fun OverviewList(all: List<QRow>, w: Dp, h: Dp, now: Long) {
    val padH = 16f
    val padV = 12f
    val labelsH = 16f
    val body = h.value - 2 * padV - labelsH
    // The title row only appears when every account still gets a comfortable row under it.
    val header = h >= 170.dp && (body - 32f) / all.size.coerceAtMost(7) >= 34f
    val headerH = if (header) 32f else 0f
    val avail = body - headerH
    val maxRows = (avail / 28f).toInt().coerceIn(1, 7)
    val shown = pick(all, maxRows)
    val n = shown.rows.size + if (shown.hidden > 0) 1 else 0
    // Rows share the height evenly, so nothing bunches at the top.
    val rowH = (avail / n.coerceAtLeast(1)).coerceIn(28f, 58f)
    val big = rowH >= 42
    // Name column gets what's left after two limit columns.
    val nameMin = if (big) 104f else 92f
    val block = ((w.value - 2 * padH - 16 - nameMin) / 2).coerceIn(64f, 130f)
    val fullReset = block >= 104

    Column(
        GlanceModifier.fillMaxSize().padding(horizontal = padH.dp, vertical = padV.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (header) {
            Row(GlanceModifier.fillMaxWidth().height(headerH.dp), verticalAlignment = Alignment.CenterVertically) {
                T("AI usage", 16.sp, serif = true)
                Spacer(GlanceModifier.width(6.dp))
                val last = all.mapNotNull { it.snapshot?.fetchedAt?.takeIf { t -> t > 0 } }.minOrNull()
                Muted("· " + Format.ago(last ?: 0, now), modifier = GlanceModifier.defaultWeight())
                Image(
                    ImageProvider(R.drawable.ic_refresh),
                    contentDescription = "Refresh",
                    colorFilter = ColorFilter.tint(GlanceTheme.colors.primary),
                    modifier = GlanceModifier.size(28.dp).padding(3.dp).clickable(actionRunCallback<RefreshAction>()),
                )
            }
        }
        Row(GlanceModifier.fillMaxWidth().height(labelsH.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(GlanceModifier.defaultWeight())
            Muted("5-hour", modifier = GlanceModifier.width(block.dp).padding(start = 8.dp))
            Muted("Week", modifier = GlanceModifier.width(block.dp).padding(start = 8.dp))
        }
        shown.rows.forEach { row ->
            Row(GlanceModifier.fillMaxWidth().height(rowH.dp).clickable(openApp(row)), verticalAlignment = Alignment.CenterVertically) {
                Box(GlanceModifier.size(if (big) 10.dp else 8.dp).background(accent(row)).cornerRadius(5.dp)) {}
                Spacer(GlanceModifier.width(8.dp))
                Column(GlanceModifier.defaultWeight()) {
                    T(if (big) row.account.provider.title else nameFor(row, all), if (big) 14.sp else 12.sp, bold = true)
                    if (big) Muted(row.shortName, 11.sp)
                }
                if (row.status != QRow.Status.OK && row.snapshot?.meters.isNullOrEmpty()) {
                    Box(GlanceModifier.width((block * 2).dp), contentAlignment = Alignment.CenterEnd) { StatusLine(row, 11.sp) }
                } else {
                    val first = row.session ?: if (row.week == null) row.snapshot?.tightest else null
                    LimitBlock(first, row, now, block.dp, big, fullReset)
                    LimitBlock(row.week, row, now, block.dp, big, fullReset)
                }
            }
        }
        if (shown.hidden > 0) {
            Row(GlanceModifier.fillMaxWidth().height(rowH.coerceAtMost(30f).dp), verticalAlignment = Alignment.CenterVertically) {
                Muted("+${shown.hidden} more · open Quota", 11.sp, modifier = GlanceModifier.padding(start = 16.dp))
            }
        }
    }
}

@Composable
private fun LimitBlock(m: Meter?, row: QRow, now: Long, width: Dp, big: Boolean, fullReset: Boolean) {
    Column(GlanceModifier.width(width).padding(start = 8.dp)) {
        if (m == null) { Muted("—", 12.sp); return@Column }
        Row(verticalAlignment = Alignment.Bottom) {
            T(pct(m), if (big) 16.sp else 13.sp, bold = true)
            val r = if (fullReset) resetFull(m, now) else resetTiny(m, now)
            if (r != null) Muted(" · $r", if (big) 11.sp else 10.sp)
        }
        Spacer(GlanceModifier.height(if (big) 4.dp else 2.dp))
        Bar(m, row, height = if (big) 5.dp else 4.dp)
    }
}

@Composable
private fun MoreChip(n: Int) {
    Box(GlanceModifier.size(36.dp).background(GlanceTheme.colors.secondaryContainer).cornerRadius(18.dp), contentAlignment = Alignment.Center) {
        T("+$n", 12.sp, GlanceTheme.colors.onSecondaryContainer, bold = true)
    }
}

private fun shortLabel(row: QRow, all: List<QRow>): String {
    val dupes = all.count { it.account.provider == row.account.provider } > 1
    val p = row.account.provider.title.substringBefore(' ')
    return if (dupes) row.shortName.take(9) else p
}

private class Picked(val rows: List<QRow>, val hidden: Int)

/** Keep the user's order, but if some must be hidden, hide the ones with the most room left. */
private fun pick(all: List<QRow>, fit: Int): Picked {
    if (all.size <= fit) return Picked(all, 0)
    val slots = (fit - 1).coerceAtLeast(1)
    val keep = all.sortedBy { it.headroom ?: 101.0 }.take(slots).toSet()
    return Picked(all.filter { it in keep }, all.size - slots)
}

// =================================================================================================
// "One account"
// =================================================================================================

@Composable
fun AccountContent(row: QRow?, mode: WidgetConfig.Mode, now: Long, appWidgetId: Int, all: List<QRow>, bg: ColorProvider? = null) {
    val size = LocalSize.current
    val context = LocalContext.current
    if (row == null) {
        Root(androidx.glance.appwidget.action.actionStartActivity(configIntent(context, appWidgetId)), bg) {
            Column(GlanceModifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T("Quota", 14.sp, serif = true, align = TextAlign.Center)
                Muted("Tap to pick an account", align = TextAlign.Center)
            }
        }
        return
    }
    val s = row.session
    val wk = row.week
    val fallback = row.snapshot?.tightest
    // What the compact sizes show, per the widget's setting.
    val (outer, inner) = when (mode) {
        WidgetConfig.Mode.BOTH -> if (s != null || wk != null) (s ?: wk) to (if (s != null) wk else null) else fallback to null
        WidgetConfig.Mode.SESSION -> (s ?: fallback) to null
        WidgetConfig.Mode.WEEK -> (wk ?: fallback) to null
    }
    Root(openApp(row), bg) {
        when {
            size.width < 120.dp -> AccountTiny(row, outer, inner, size.height, all)
            size.width < 200.dp && size.height < 120.dp -> AccountSmallWide(row, outer, inner, size.height, now, all)
            size.width < 200.dp -> AccountSquare(row, outer, inner, size.width, size.height, now, all)
            size.height < 120.dp -> AccountBar(row, outer, inner, size.height, now, all)
            else -> AccountFull(row, mode, size.height, now, all)
        }
    }
}

fun configIntent(context: Context, appWidgetId: Int): Intent =
    Intent(context, WidgetConfigActivity::class.java)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** 1×1: ring, number, and whose it is. */
@Composable
private fun AccountTiny(row: QRow, outer: Meter?, inner: Meter?, h: Dp, all: List<QRow>) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val ring = if (h >= 100.dp) 58.dp else 48.dp
        RingWithNumber(row, outer, inner, ring, outer)
        Spacer(GlanceModifier.height(3.dp))
        T(shortLabel(row, all), 10.sp, accent(row), bold = true, align = TextAlign.Center)
    }
}

/** 2×1: ring on the left, both limits spelled out on the right. */
@Composable
private fun AccountSmallWide(row: QRow, outer: Meter?, inner: Meter?, h: Dp, now: Long, all: List<QRow>) {
    val ring = (h.value - 24).coerceIn(40f, 60f).dp
    Row(GlanceModifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        RingWithNumber(row, outer, inner, ring, outer)
        Spacer(GlanceModifier.width(12.dp))
        Column(GlanceModifier.defaultWeight()) {
            T(shortLabel(row, all), 12.sp, accent(row), bold = true)
            if (!StatusLine(row)) {
                listOfNotNull(outer, inner).forEach { m ->
                    Row(verticalAlignment = Alignment.Bottom) {
                        Muted("${captionFor(m) ?: ""} ", 10.sp)
                        T(pct(m), 13.sp, bold = true)
                        resetTiny(m, now)?.let { Muted(" $it", 10.sp) }
                    }
                }
            }
        }
    }
}

/** 2×2: big ring, name, and a line per limit. */
@Composable
private fun AccountSquare(row: QRow, outer: Meter?, inner: Meter?, w: Dp, h: Dp, now: Long, all: List<QRow>) {
    val lines = listOfNotNull(outer, inner)
    val ring = minOf(w.value - 30, h.value - 28 - lines.size * 15f, 110f).dp
    Column(GlanceModifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
        RingWithNumber(row, outer, inner, ring, outer, captionFor(outer))
        Spacer(GlanceModifier.height(4.dp))
        T(nameFor(row, all), 11.sp, accent(row), bold = true, align = TextAlign.Center)
        if (!StatusLine(row)) {
            lines.forEach { m ->
                Muted("${captionFor(m)?.replaceFirstChar { it.uppercase() } ?: m.title} ${pct(m)}${resetTiny(m, now)?.let { " · $it" } ?: ""}", align = TextAlign.Center)
            }
        }
    }
}

/** 4×1: name, then each limit as big number + bar + reset. */
@Composable
private fun AccountBar(row: QRow, outer: Meter?, inner: Meter?, h: Dp, now: Long, all: List<QRow>) {
    val ring = (h.value - 18).coerceAtMost(64f).dp
    Row(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        RingWithNumber(row, outer, inner, ring, outer)
        Spacer(GlanceModifier.width(10.dp))
        Column(GlanceModifier.width(78.dp)) {
            T(row.account.provider.title, 13.sp, accent(row), bold = true)
            Muted(row.snapshot?.plan ?: row.shortName)
        }
        if (StatusLine(row, 12.sp)) return@Row
        listOfNotNull(outer, inner).forEach { m ->
            Column(GlanceModifier.defaultWeight().padding(start = 8.dp)) {
                Muted("${captionFor(m)?.replaceFirstChar { it.uppercase() } ?: m.title.take(12)}${resetFull(m, now)?.let { " · $it" } ?: ""}")
                T(pct(m), 17.sp, bold = true)
                Bar(m, row)
            }
        }
    }
}

/** 4×2 and up: every limit for this account, with reset times and the pace warning. */
@Composable
private fun AccountFull(row: QRow, mode: WidgetConfig.Mode, h: Dp, now: Long, all: List<QRow>) {
    val meters = row.snapshot?.meters.orEmpty().let { ms ->
        when (mode) {
            WidgetConfig.Mode.BOTH -> ms
            WidgetConfig.Mode.SESSION -> listOfNotNull(row.session ?: row.snapshot?.tightest)
            WidgetConfig.Mode.WEEK -> listOfNotNull(row.week ?: row.snapshot?.tightest)
        }
    }
    val avail = h.value - 24 - 40
    val fit = (avail / 34f).toInt().coerceIn(1, 7)
    val shown = meters.take(fit)
    val itemH = (avail / shown.size.coerceAtLeast(1)).coerceIn(34f, 46f)
    Column(GlanceModifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(GlanceModifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            RingWithNumber(row, row.session ?: row.snapshot?.tightest, row.week.takeIf { row.session != null }, 36.dp, row.session ?: row.snapshot?.tightest)
            Spacer(GlanceModifier.width(10.dp))
            Column(GlanceModifier.defaultWeight()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(row.account.provider.title, 15.sp, serif = true)
                    row.snapshot?.plan?.let { Muted("  $it", 11.sp) }
                }
                Muted(row.account.displayName)
            }
            Muted(Format.ago(row.snapshot?.fetchedAt ?: 0, now))
        }
        if (StatusLine(row, 12.sp) && shown.isEmpty()) return@Column
        shown.forEach { m ->
            Column(GlanceModifier.fillMaxWidth().height(itemH.dp).padding(top = 4.dp)) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    T(m.title, 12.sp, modifier = GlanceModifier.defaultWeight())
                    T(pct(m), 13.sp, bold = true)
                    val r = resetFull(m, now)
                    val pace = Pace.of(m, now)
                    val tail = when {
                        pace is Pace.RunsOut -> " · out ${Format.duration(pace.earlyMs)} early"
                        r != null -> " · $r"
                        else -> ""
                    }
                    T(tail, 11.sp, if (pace is Pace.RunsOut) ColorProvider(WidgetColors.Amber) else GlanceTheme.colors.onSurfaceVariant)
                }
                Spacer(GlanceModifier.height(3.dp))
                Bar(m, row, height = 6.dp)
            }
        }
        if (meters.size > shown.size) Muted("+${meters.size - shown.size} more in the app")
    }
}
