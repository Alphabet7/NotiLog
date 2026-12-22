package com.prabhjot.quota.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.glance.appwidget.CircularProgressIndicator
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
import androidx.glance.layout.fillMaxHeight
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
import com.prabhjot.quota.data.Refresher
import com.prabhjot.quota.data.Row as QRow
import com.prabhjot.quota.data.distinctName
import com.prabhjot.quota.data.problem

/*
 * Widget layouts. Rules every size follows:
 *  - Numbers first and big; labels small. Nothing smaller than 10sp.
 *  - Ring: outer = 5-hour session, inner = week. Bar colour = provider; amber from 80 %, red from 95 %.
 *  - The number shown is "% used", same as the app, so the widget and the app always agree.
 *  - When there are more accounts than fit, the fullest ones win and a "+n" says what's hidden.
 */

val OpenAccountKey = ActionParameters.Key<String>("openAccount")

internal fun accent(row: QRow) = ColorProvider(Color(row.account.provider.accent))

internal fun pct(m: Meter?) = m?.let { "${it.usedPercent.toInt().coerceIn(0, 100)}%" } ?: "—"

/** "2h", "37m", "3d": first part of the countdown, for tight spots. */
private fun resetTiny(m: Meter?, now: Long) = m?.resetsAt?.let { Format.resetShort(it, now).substringBefore(' ') }

private fun resetFull(m: Meter?, now: Long) = m?.resetsAt?.let { Format.resetShort(it, now) }

/** Provider name, plus the account's own part of its name only when two accounts share a provider. */
internal fun nameFor(row: QRow, all: List<QRow>): String {
    val dupes = all.count { it.account.provider == row.account.provider } > 1
    if (!dupes) return row.account.provider.title
    val both = "${row.account.provider.title.substringBefore(' ')} · ${row.distinctName(all)}"
    // The dot's colour already says which service; the account's name is the part that must not be cut off.
    return if (both.length <= 13) both else row.distinctName(all).replaceFirstChar { it.uppercase() }
}

/** The phone's text-size setting. Row heights and column widths are computed from it, so bigger text never clips. */
@Composable
internal fun fontScale(): Float = LocalContext.current.resources.configuration.fontScale.coerceIn(0.85f, 1.6f)

/** Height in dp of one full line of [sp] text at font scale [fs]. Google Sans on the Pixel needs 1.41 (Roboto only 1.3). */
private fun line(sp: Float, fs: Float) = sp * fs * 1.42f

// ---- refresh button ------------------------------------------------------------------------------

data class RefreshState(val updating: Boolean = false, val note: String? = null)

val LocalRefreshState = androidx.compose.runtime.compositionLocalOf { RefreshState() }

@Composable
fun refreshState(): RefreshState {
    val busy by Refresher.busy.collectAsState()
    val requested by Refresher.requested.collectAsState()
    val note by Refresher.widgetNote.collectAsState()
    return RefreshState(busy || requested, note)
}

private const val StripGap = 5f
private const val StripBottom = 12f

/** The visible button. Always wrapped in something bigger that takes the tap. */
@Composable
internal fun RefreshPill(w: Dp, h: Dp) {
    Box(GlanceModifier.width(w).height(h).background(GlanceTheme.colors.primary).cornerRadius(h / 2), contentAlignment = Alignment.Center) {
        if (LocalRefreshState.current.updating) {
            CircularProgressIndicator(GlanceModifier.size(18.dp), color = GlanceTheme.colors.onPrimary)
        } else {
            Image(
                ImageProvider(R.drawable.ic_refresh),
                contentDescription = "Refresh",
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimary),
                modifier = GlanceModifier.size(20.dp),
            )
        }
    }
}

/**
 * Bottom strip: when the numbers are from on the left, the button in the bottom-right corner.
 * The whole strip, edge to edge, refreshes, so a tap near the button can't open the app.
 */
@Composable
internal fun RefreshStrip(rows: List<QRow>, now: Long, height: Dp, extra: String? = null) {
    val state = LocalRefreshState.current
    val last = rows.mapNotNull { it.snapshot?.fetchedAt?.takeIf { t -> t > 0 } }.maxOrNull()
    val signIn = rows.firstOrNull { it.snapshot?.needsSignIn == true }
    val text = when {
        state.updating -> "Updating…"
        state.note != null -> state.note
        signIn != null -> "${signIn.account.provider.title}: sign in again"
        last == null -> "Tap to refresh"
        else -> "Updated ${Format.stamp(last, now)}"
    }
    Row(
        GlanceModifier.fillMaxWidth().height(height).clickable(actionRunCallback<RefreshAction>())
            .padding(start = 16.dp, end = 16.dp, top = StripGap.dp, bottom = StripBottom.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val modifier = GlanceModifier.defaultWeight()
        if (signIn != null && !state.updating && state.note == null) T(text, 11.sp, GlanceTheme.colors.error, modifier = modifier)
        else Muted(text + (extra?.let { " · $it" } ?: ""), 11.sp, modifier = modifier)
        RefreshPill(56.dp, height - (StripGap + StripBottom).dp)
    }
}

@Composable
internal fun T(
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
internal fun Muted(text: String, size: TextUnit = 10.sp, modifier: GlanceModifier = GlanceModifier, align: TextAlign = TextAlign.Start) =
    T(text, size, if (LocalSeeThrough.current) GlanceTheme.colors.onSurface else GlanceTheme.colors.onSurfaceVariant, modifier = modifier, align = align)

@Composable
internal fun Bar(m: Meter?, row: QRow, modifier: GlanceModifier = GlanceModifier.fillMaxWidth(), height: Dp = 5.dp) {
    LinearProgressIndicator(
        progress = ((m?.usedPercent ?: 0.0) / 100).toFloat().coerceIn(0f, 1f),
        modifier = modifier.height(height),
        color = ColorProvider(WidgetColors.fill(row.account.provider, m?.usedPercent ?: 0.0)),
        backgroundColor = ColorProvider(Color(row.account.provider.accent).copy(alpha = 0.22f)),
    )
}

/** Ring with the main number in the middle. */
@Composable
internal fun RingWithNumber(row: QRow, outer: Meter?, inner: Meter?, ring: Dp, center: Meter?, caption: String? = null) {
    val context = LocalContext.current
    Box(GlanceModifier.size(ring), contentAlignment = Alignment.Center) {
        Image(
            ImageProvider(Rings.draw(context, ring.value, row.account.provider, outer, inner)),
            contentDescription = null,
            modifier = GlanceModifier.size(ring),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Sized to fit the ring, so the phone's text-size setting must not blow it up.
            val num = (ring.value * if (outer != null && inner != null) 0.24f else 0.28f).coerceIn(10f, 30f) / fontScale()
            T(
                if (center == null) "—" else if (ring < 48.dp) "${center.usedPercent.toInt()}" else pct(center),
                num.sp, bold = true, align = TextAlign.Center,
            )
            if (caption != null && ring >= 64.dp) Muted(caption, (num * 0.44f).sp, align = TextAlign.Center)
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

internal fun openApp(row: QRow? = null): Action =
    if (row == null) actionStartActivity<MainActivity>()
    else actionStartActivity<MainActivity>(actionParametersOf(OpenAccountKey to row.account.id))

@Composable
internal fun StatusLine(row: QRow, size: TextUnit = 10.sp): Boolean {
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
fun OverviewContent(all: List<QRow>, now: Long, bg: ColorProvider? = null, style: WidgetStyle = WidgetStyle.Default) {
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
            else -> StyledOverview(style, all, size.width, size.height, now)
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
        T(row.account.provider.title.substringBefore(' '), 10.sp, bold = true, align = TextAlign.Center)
    }
}

/** One row of rings (2×1, 4×1). */
@Composable
private fun RingStrip(all: List<QRow>, w: Dp, h: Dp) {
    val labelH = line(10f, fontScale()) + 5
    val labels = h.value - labelH >= 60
    // Refresh gets the right end when the rings stay readable next to it.
    val button = (w.value - 12 - 50) / all.size >= 58
    val room = w.value - 12 - if (button) 50 else 0
    val slot = (room / all.size).coerceIn(50f, 84f)
    val fit = (room / slot).toInt().coerceAtLeast(1)
    val shown = pick(all, fit)
    val ring = minOf(slot - 8, h.value - 14 - (if (labels) labelH else 0f), 62f).dp
    Row(GlanceModifier.fillMaxSize().padding(start = 6.dp, end = if (button) 0.dp else 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
        if (button) Spacer(GlanceModifier.defaultWeight())
        shown.rows.forEach { row ->
            Column(GlanceModifier.width(slot.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                RingWithNumber(row, row.session ?: row.snapshot?.tightest, row.week.takeIf { row.session != null }, ring, row.session ?: row.snapshot?.tightest)
                if (labels) {
                    Spacer(GlanceModifier.height(3.dp))
                    T(shortLabel(row, all), ringLabel(slot), bold = true, align = TextAlign.Center)
                }
            }
        }
        if (shown.hidden > 0) MoreChip(shown.hidden)
        if (button) {
            Spacer(GlanceModifier.defaultWeight())
            Box(GlanceModifier.width(56.dp).fillMaxHeight().clickable(actionRunCallback<RefreshAction>()), contentAlignment = Alignment.Center) {
                RefreshPill(38.dp, 38.dp)
            }
        }
    }
}

/** Rings in a grid (2×2, 2×3). */
@Composable
private fun RingGrid(all: List<QRow>, w: Dp, h: Dp) {
    // Try 2 and 3 columns; use whichever shows everyone with the biggest rings.
    val labelH = line(10f, fontScale()) + 11
    fun ringFor(cols: Int, count: Int): Float {
        val rowsN = (count + cols - 1) / cols
        return minOf((w.value - 16) / cols - 10, (h.value - 16) / rowsN - labelH, 68f)
    }
    // One extra cell for the refresh button (bottom right), if the rings stay a good size with it.
    val withButton = listOf(2, 3).maxBy { ringFor(it, all.size + 1) }
    val without = listOf(2, 3).maxBy { ringFor(it, all.size) }
    val button = ringFor(withButton, all.size + 1).let { it >= 44f || it >= ringFor(without, all.size) - 1f }
    val cols = if (button) withButton else without
    val extra = if (button) 1 else 0
    var fit = all.size
    var ring = ringFor(cols, fit + extra)
    while (ring < 38f && fit > 2) { fit--; ring = ringFor(cols, fit + extra) } // too small to read: hide the roomiest
    val cellW = (w.value - 16) / cols
    val shown = pick(all, fit)

    val cells = shown.rows.map { GridCell(row = it) }.toMutableList()
    if (shown.hidden > 0) cells += GridCell(more = shown.hidden)
    if (button) {
        while (cells.size % cols != cols - 1) cells += GridCell()
        cells += GridCell(refresh = true)
    }
    Column(GlanceModifier.fillMaxSize().padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
        cells.chunked(cols).forEach { cellsInLine ->
            Row(GlanceModifier.fillMaxWidth().padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                cellsInLine.forEach { cell ->
                    val row = cell.row
                    var cellMod: GlanceModifier = GlanceModifier.width(cellW.dp)
                    if (cell.refresh) cellMod = cellMod.height((ring + labelH - 5).dp).clickable(actionRunCallback<RefreshAction>())
                    Column(cellMod, horizontalAlignment = Alignment.CenterHorizontally) {
                        when {
                            row != null -> {
                                RingWithNumber(row, row.session ?: row.snapshot?.tightest, row.week.takeIf { row.session != null }, ring.dp, row.session ?: row.snapshot?.tightest)
                                Spacer(GlanceModifier.height(2.dp))
                                T(shortLabel(row, all), ringLabel(cellW), bold = true, align = TextAlign.Center)
                            }
                            cell.refresh -> Box(GlanceModifier.size(ring.dp), contentAlignment = Alignment.Center) {
                                val d = (ring * 0.72f).coerceIn(34f, 48f).dp
                                RefreshPill(d, d)
                            }
                            cell.more > 0 -> Box(GlanceModifier.size(ring.dp), contentAlignment = Alignment.Center) {
                                T("+${cell.more}", 16.sp, GlanceTheme.colors.onSurfaceVariant, bold = true)
                            }
                            else -> Spacer(GlanceModifier.size(ring.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Follows the phone's text size where the cell is wide enough, otherwise stays small enough to fit. */
@Composable
private fun ringLabel(cell: Float): TextUnit = if (cell >= 66f) 10.sp else (10.5f / fontScale()).sp

private class GridCell(val row: QRow? = null, val more: Int = 0, val refresh: Boolean = false)

@Composable
private fun MoreChip(n: Int) {
    Box(GlanceModifier.size(36.dp).background(GlanceTheme.colors.secondaryContainer).cornerRadius(18.dp), contentAlignment = Alignment.Center) {
        T("+$n", 12.sp, GlanceTheme.colors.onSecondaryContainer, bold = true)
    }
}

private fun shortLabel(row: QRow, all: List<QRow>): String {
    val dupes = all.count { it.account.provider == row.account.provider } > 1
    val p = row.account.provider.title.substringBefore(' ')
    return if (dupes) row.distinctName(all).take(9) else p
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
            size.width < 200.dp && size.height < 120.dp -> AccountSmallWide(row, outer, inner, size.width, size.height, now, all)
            size.width < 200.dp -> AccountSquare(row, outer, inner, size.width, size.height, now, all)
            size.height < 120.dp -> AccountBar(row, outer, inner, size.height, now, all)
            else -> AccountFull(row, mode, size.width, size.height, now, all)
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
        T(shortLabel(row, all), 10.sp, bold = true, align = TextAlign.Center)
    }
}

/** 2×1: ring on the left, both limits spelled out on the right. */
@Composable
private fun AccountSmallWide(row: QRow, outer: Meter?, inner: Meter?, w: Dp, h: Dp, now: Long, all: List<QRow>) {
    val fs = fontScale()
    val context = LocalContext.current
    val ruler = androidx.compose.runtime.remember(fs) { Ruler(context) }
    val ring = (h.value - 24).coerceIn(40f, 60f).dp
    Row(GlanceModifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        RingWithNumber(row, outer, inner, ring, outer)
        Spacer(GlanceModifier.width(12.dp))
        Column(GlanceModifier.defaultWeight()) {
            T(shortLabel(row, all), 12.sp, bold = true)
            if (!StatusLine(row)) {
                listOfNotNull(outer, inner).forEach { m ->
                    Row(verticalAlignment = Alignment.Bottom) {
                        // The reset time must never be cut off: at "100%" the label gives way instead.
                        val cap = "${captionFor(m)?.replace("week", "wk") ?: ""} "
                        val need = ruler.width(cap, 10 * fs) + ruler.width(pct(m), 13 * fs, true) + ruler.width(" ${resetTiny(m, now).orEmpty()}", 10 * fs)
                        if (need <= w.value - 36 - ring.value) Muted(cap, 10.sp)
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
    val fs = fontScale()
    val ring = minOf(w.value - 30, h.value - 20 - line(11f, fs) - lines.size * line(10f, fs), 110f).dp
    Column(GlanceModifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
        RingWithNumber(row, outer, inner, ring, outer, captionFor(outer))
        Spacer(GlanceModifier.height(4.dp))
        T(nameFor(row, all), 11.sp, bold = true, align = TextAlign.Center)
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
            T(row.account.provider.title, 13.sp, bold = true)
            Muted(row.snapshot?.plan ?: row.shortName)
        }
        if (StatusLine(row, 12.sp)) return@Row
        listOfNotNull(outer, inner).forEach { m ->
            Column(GlanceModifier.defaultWeight().padding(start = 8.dp)) {
                Muted("${captionFor(m)?.replaceFirstChar { it.uppercase() } ?: m.title.take(12)}${(if (fontScale() > 1.1f) resetTiny(m, now) else resetFull(m, now))?.let { " · $it" } ?: ""}")
                T(pct(m), 17.sp, bold = true)
                Bar(m, row)
            }
        }
    }
}

/** 4×2 and up: every limit for this account, with reset times and the pace warning. */
@Composable
private fun AccountFull(row: QRow, mode: WidgetConfig.Mode, w: Dp, h: Dp, now: Long, all: List<QRow>) {
    val meters = row.snapshot?.meters.orEmpty().let { ms ->
        when (mode) {
            WidgetConfig.Mode.BOTH -> ms
            WidgetConfig.Mode.SESSION -> listOfNotNull(row.session ?: row.snapshot?.tightest)
            WidgetConfig.Mode.WEEK -> listOfNotNull(row.week ?: row.snapshot?.tightest)
        }
    }
    val fs = fontScale()
    val context = LocalContext.current
    val ruler = androidx.compose.runtime.remember(fs) { Ruler(context) }
    val headH = maxOf(42f, line(15f, fs) + line(11f, fs) - 4)
    val textH = 13f * fs * 1.3f // keeps the descenders of "Weekly", drops the blank space under them
    val minItem = textH + 11
    fun fitIn(strip: Float) = ((h.value - 10 - headH - strip) / minItem).toInt().coerceIn(1, 8)
    // The strip along the bottom, unless it would push a limit off; then refresh sits in the header.
    val strip = when {
        fitIn(52f) >= meters.size || fitIn(52f) == fitIn(14f) -> 52f
        fitIn(44f) >= meters.size -> 44f
        else -> 0f
    }
    val avail = h.value - 10 - headH - if (strip > 0) strip else 14f
    val shown = meters.take(fitIn(if (strip > 0) strip else 14f))
    val itemH = (avail / shown.size.coerceAtLeast(1)).coerceIn(minItem, 50f)
    val problem = row.problem(now)
    Column(GlanceModifier.fillMaxSize().padding(top = 10.dp)) {
        Row(GlanceModifier.fillMaxWidth().height(headH.dp).padding(start = 16.dp, end = if (strip > 0) 16.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
            RingWithNumber(row, row.session ?: row.snapshot?.tightest, row.week.takeIf { row.session != null }, 38.dp, row.session ?: row.snapshot?.tightest)
            Spacer(GlanceModifier.width(10.dp))
            Column(GlanceModifier.defaultWeight()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(row.account.provider.title, 15.sp, serif = true)
                    row.snapshot?.plan?.let { Muted("  $it", 11.sp) }
                }
                if (problem != null) T(problem, 11.sp, GlanceTheme.colors.error)
                else if (strip == 0f && meters.size > shown.size) Muted("${shown.size} of ${meters.size} limits")
                else Muted(row.account.displayName)
            }
            if (strip == 0f) {
                Box(GlanceModifier.width(74.dp).fillMaxHeight().clickable(actionRunCallback<RefreshAction>()), contentAlignment = Alignment.Center) {
                    RefreshPill(46.dp, 32.dp)
                }
            }
        }
        Column(GlanceModifier.fillMaxWidth().defaultWeight().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (shown.isEmpty()) StatusLine(row, 12.sp)
            shown.forEach { m ->
                Column(GlanceModifier.fillMaxWidth().height(itemH.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(GlanceModifier.fillMaxWidth().height(textH.dp), verticalAlignment = Alignment.Top) {
                        T(m.title, 12.sp, modifier = GlanceModifier.defaultWeight())
                        T(pct(m), 13.sp, bold = true)
                        val pace = Pace.of(m, now)
                        when {
                            pace is Pace.RunsOut -> T(" · out ${Format.duration(pace.earlyMs)} early", 11.sp, ColorProvider(WidgetColors.Amber))
                            else -> m.resetsAt?.let { at ->
                                // Time left and clock time; only the time left if the limit's name needs the room.
                                val short = " · ${Format.resetShort(at, now)}"
                                val long = "$short · ${Format.at(at, now)}"
                                val need = ruler.width(m.title, 12 * fs) + ruler.width(pct(m), 13 * fs, true) + ruler.width(long, 11 * fs) + 8
                                Muted(if (need <= w.value - 32) long else short, 11.sp)
                            }
                        }
                    }
                    Spacer(GlanceModifier.height(3.dp))
                    Bar(m, row, height = 6.dp)
                }
            }
        }
        val more = if (meters.size > shown.size) "+${meters.size - shown.size} more" else null
        if (strip > 0) RefreshStrip(listOf(row), now, strip.dp, more)
        else Spacer(GlanceModifier.height(14.dp))
    }
}
