package com.prabhjot.quota.widget

import android.content.Context
import android.content.res.Resources
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.ColorProvider as DayNight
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
import androidx.glance.text.TextAlign
import androidx.glance.unit.ColorProvider
import com.prabhjot.quota.data.Format
import com.prabhjot.quota.data.Meter
import com.prabhjot.quota.data.Row as QRow
import com.prabhjot.quota.data.problem

/*
 * The "AI usage" widget's styles (4×2 and bigger). All of them show the same data and follow one rule:
 * every reset is shown as time left AND clock time, and is never cut off. Text is measured with the
 * phone's own font first; if it doesn't fit, all of the style's text shrinks a little, then far-away
 * dates shorten ("Mon 9:12 AM" to "Mon"). Sizes below are in dp and already include the text-size setting.
 */
enum class WidgetStyle(val title: String, val blurb: String) {
    RESETS("Reset times", "Time left and clock time get their own column. Easiest to read."),
    BOTH("Both limits", "5-hour and weekly side by side, each with its own reset."),
    TILES("Tiles", "A card per account with a big number."),
    RINGS("Rings", "Outer ring is the 5-hour limit, inner ring is the week."),
    FOCUS("Focus", "The account closest to its limit, big. The others beside it."),
    TIMELINE("Timeline", "What resets next, in order."),
    ;

    companion object {
        val Default = RESETS
        fun of(name: String?): WidgetStyle? = entries.firstOrNull { it.name == name }
    }
}

// ---- measuring ------------------------------------------------------------------------------------

/** Measures text with the font the launcher draws widgets in, and converts dp to the matching sp. */
internal class Ruler(context: Context) {
    private val dm = context.resources.displayMetrics
    private val fonts: List<Typeface> = buildList {
        add(Typeface.DEFAULT)
        val res = Resources.getSystem()
        val id = res.getIdentifier("config_bodyFontFamily", "string", "android")
        runCatching { res.getString(id) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { add(Typeface.create(it, Typeface.NORMAL)) }
    }
    private val paints = fonts.map { f ->
        Paint().apply { typeface = f; textSize = 100f } to Paint().apply { typeface = Typeface.create(f, Typeface.BOLD); textSize = 100f }
    }
    private val cache = HashMap<String, Float>()

    fun width(text: String, size: Float, bold: Boolean = false): Float =
        cache.getOrPut(if (bold) "b$text" else "n$text") {
            paints.maxOf { (n, b) -> (if (bold) b else n).measureText(text) }
        } * size / 100f * 1.03f + 1f

    /** The sp value that comes out as [size] dp on this phone (Android 14+ scales big text less than small text). */
    fun sp(size: Float): TextUnit {
        val px = size * dm.density
        @Suppress("DEPRECATION")
        val v = if (Build.VERSION.SDK_INT >= 34) TypedValue.deriveDimension(TypedValue.COMPLEX_UNIT_SP, px, dm) else px / dm.scaledDensity
        return v.sp
    }
}

private const val Mid = 1.36f // line height that centres the letters (cap top at .34 em, baseline at 1.02 em)
private const val Tight = 1.12f // digits only: ends just under the baseline

/** One line of text, [size] dp tall letters in a box of [em] times that. */
@Composable
private fun L(
    r: Ruler, text: String, size: Float, bold: Boolean = false, muted: Boolean = false, em: Float = Mid,
    color: ColorProvider? = null, modifier: GlanceModifier = GlanceModifier, align: TextAlign = TextAlign.Start,
) {
    val m = modifier.height((size * em).dp)
    if (muted && color == null) Muted(text, r.sp(size), m, align)
    else T(text, r.sp(size), color ?: GlanceTheme.colors.onSurface, bold, modifier = m, align = align)
}

/** Time left and clock time of one limit's reset. */
internal class Reset(val left: String, val clock: String)

private fun resetOf(m: Meter?, now: Long, short: Boolean = false): Reset {
    val at = m?.resetsAt ?: return Reset(if (m != null && m.usedPercent < 1) "Ready" else "—", "")
    val left = Format.resetShort(at, now)
    return Reset(if (short) left.substringBefore(' ') else left, Format.at(at, now, short))
}

/** The limit that decides when you can go on, and the other one. Normally the 5-hour limit; the week once that's used up. */
internal fun mainAndOther(row: QRow): Pair<Meter?, Meter?> {
    val s = row.session
    val w = row.week
    return when {
        s == null && w == null -> row.snapshot?.tightest to null
        s == null -> w to null
        w != null && w.usedPercent >= 100 -> w to s
        else -> s to w
    }
}

private fun kind(m: Meter): String = when {
    (m.windowMinutes ?: 0) in 1..720 -> "5-hour"
    (m.windowMinutes ?: 0) >= 1440 -> "Week"
    else -> m.title
}

private fun otherLine(m: Meter?, now: Long, full: Boolean): String {
    if (m == null) return ""
    val t = m.resetsAt?.let { Format.resetShort(it, now) }?.let { if (full) it else it.substringBefore(' ') }
    return "${kind(m)} ${pct(m)}" + (t?.let { " · $it" } ?: "")
}

/** Keep the person's order; when some must be hidden, hide the ones with the most room left. */
private fun choose(all: List<QRow>, fit: Int): List<QRow> {
    if (all.size <= fit) return all
    val keep = all.sortedBy { it.headroom ?: 101.0 }.take(fit.coerceAtLeast(1)).toSet()
    return all.filter { it in keep }
}

/** Smallest text a style may shrink to before it hides accounts instead. */
private fun lowest(fs: Float) = minOf(fs, maxOf(0.92f, fs * 0.8f))

private fun shrink(from: Float, to: Float, ok: (Float) -> Boolean): Float {
    var s = from
    while (s > to && !ok(s)) s -= 0.02f
    return s.coerceAtLeast(to)
}

private fun hidden(all: List<QRow>, shown: List<QRow>) = (all.size - shown.size).takeIf { it > 0 }?.let { "+$it more" }

private const val Strip = 48f

@Composable
internal fun StyledOverview(style: WidgetStyle, all: List<QRow>, w: Dp, h: Dp, now: Long) {
    val context = LocalContext.current
    val r = remember(context.resources.configuration.fontScale) { Ruler(context) }
    when (style) {
        WidgetStyle.RESETS -> ResetTimes(r, all, w.value, h.value, now)
        WidgetStyle.BOTH -> BothLimits(r, all, w.value, h.value, now)
        WidgetStyle.TILES -> Tiles(r, all, w.value, h.value, now)
        WidgetStyle.RINGS -> RingsStyle(r, all, w.value, h.value, now)
        WidgetStyle.FOCUS -> Focus(r, all, w.value, h.value, now)
        WidgetStyle.TIMELINE -> Timeline(r, all, w.value, h.value, now)
    }
}

@Composable
private fun Dot(row: QRow, now: Long, size: Dp = 10.dp) {
    Box(GlanceModifier.size(size).background(if (row.problem(now) != null) GlanceTheme.colors.error else accent(row)).cornerRadius(size / 2)) {}
}

// ---- 1. Reset times -------------------------------------------------------------------------------

@Composable
private fun ResetTimes(r: Ruler, all: List<QRow>, w: Float, h: Float, now: Long) {
    val fs = fontScale()
    val lo = lowest(fs)
    val inner = w - 32
    val avail = h - 12 - Strip
    val two = avail / all.size >= 33 * lo + 2 // name over week; otherwise one line per account
    val shown = if (two) all else choose(all, (avail / (18f * lo + 3)).toInt())
    val rowH = (avail / shown.size).coerceAtMost(66f)
    val main = shown.map { mainAndOther(it).first }

    fun names(s: Float) = shown.maxOf { r.width(nameFor(it, all), 14 * s, true) }.coerceAtMost(inner * 0.42f)
    fun others(s: Float, full: Boolean) = shown.maxOf { r.width(it.problem(now) ?: otherLine(mainAndOther(it).second, now, full), 10.5f * s) }
    fun lefts(s: Float) = main.maxOf { r.width(resetOf(it, now).left, 13 * s, true) }
    fun clocks(s: Float) = main.maxOf { r.width(resetOf(it, now).clock, 11 * s) }
    fun pcts(s: Float) = main.maxOf { r.width(pct(it), 16 * s, true) }

    if (two) {
        fun mid(s: Float, full: Boolean) = inner - 18 - maxOf(names(s), others(s, full)) - 28 - maxOf(lefts(s), clocks(s))
        val s = shrink(fs, lo) { 33 * it + 2 <= rowH && mid(it, false) >= pcts(it) }
        val full = mid(s, true) >= pcts(s) + 12
        val midW = mid(s, full).coerceIn(pcts(s), 110f)
        val rightW = maxOf(lefts(s), clocks(s))
        StyleFrame(all, shown, now, rowH) { row ->
            val (m, o) = mainAndOther(row)
            val t = resetOf(m, now)
            Dot(row, now)
            Spacer(GlanceModifier.width(8.dp))
            Column(GlanceModifier.defaultWeight()) {
                L(r, nameFor(row, all), 14 * s, bold = true, em = 1.25f)
                val problem = row.problem(now)
                if (problem != null) L(r, problem, 10.5f * s, color = GlanceTheme.colors.error)
                else L(r, otherLine(o, now, full), 10.5f * s, muted = true)
            }
            Spacer(GlanceModifier.width(14.dp))
            if (m == null) {
                Box(GlanceModifier.width((midW + 14 + rightW).dp), contentAlignment = Alignment.CenterEnd) { StatusLine(row, r.sp(11 * s)) }
            } else {
                Column(GlanceModifier.width(midW.dp)) {
                    L(r, pct(m), 16 * s, bold = true, em = Tight)
                    Spacer(GlanceModifier.height(3.dp))
                    Bar(m, row)
                    Spacer(GlanceModifier.height((5 * s).dp))
                }
                Spacer(GlanceModifier.width(14.dp))
                Column(GlanceModifier.width(rightW.dp), horizontalAlignment = Alignment.End) {
                    L(r, t.left, 13 * s, bold = true, em = if (t.clock.isEmpty()) Mid else 1.25f, align = TextAlign.End)
                    if (t.clock.isNotEmpty()) L(r, t.clock, 11 * s, muted = true, align = TextAlign.End)
                }
            }
        }
    } else {
        fun bar(s: Float) = inner - 18 - names(s * 0.9f) - pcts(s * 0.8f) - lefts(s * 0.95f) - clocks(s) - 40
        val s = shrink(fs, lo) { 18 * it + 3 <= rowH && bar(it) >= 14 }
        StyleFrame(all, shown, now, rowH) { row ->
            val m = mainAndOther(row).first
            val t = resetOf(m, now)
            Dot(row, now, 8.dp)
            Spacer(GlanceModifier.width(8.dp))
            L(r, nameFor(row, all), 12.6f * s, bold = true, modifier = GlanceModifier.width(names(s * 0.9f).dp))
            Spacer(GlanceModifier.width(10.dp))
            if (m == null) {
                Box(GlanceModifier.defaultWeight(), contentAlignment = Alignment.CenterEnd) { StatusLine(row, r.sp(11 * s)) }
            } else {
                Bar(m, row, GlanceModifier.defaultWeight(), 4.dp)
                // Gaps are part of the right-aligned columns: Glance drops anything past 10 children in a row.
                L(r, pct(m), 12.8f * s, bold = true, modifier = GlanceModifier.width((pcts(s * 0.8f) + 10).dp), align = TextAlign.End)
                L(r, t.left, 12.35f * s, bold = true, modifier = GlanceModifier.width((lefts(s * 0.95f) + 10).dp), align = TextAlign.End)
                L(r, t.clock, 11 * s, muted = true, modifier = GlanceModifier.width((clocks(s) + 8).dp), align = TextAlign.End)
            }
        }
    }
}

/** Rows of equal height, centred above the refresh strip; a tap on a row opens that account. */
@Composable
private fun StyleFrame(
    all: List<QRow>, shown: List<QRow>, now: Long, rowH: Float,
    header: (@Composable () -> Unit)? = null, top: Float = 12f,
    row: @Composable androidx.glance.layout.RowScope.(QRow) -> Unit,
) {
    Column(GlanceModifier.fillMaxSize().padding(top = top.dp)) {
        if (header != null) header()
        Column(GlanceModifier.fillMaxWidth().defaultWeight().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            shown.forEach { q ->
                Row(GlanceModifier.fillMaxWidth().height(rowH.dp).clickable(openApp(q)), verticalAlignment = Alignment.CenterVertically) { row(q) }
            }
        }
        RefreshStrip(all, now, Strip.dp, hidden(all, shown))
    }
}

// ---- 2. Both limits -------------------------------------------------------------------------------

@Composable
private fun BothLimits(r: Ruler, all: List<QRow>, w: Float, h: Float, now: Long) {
    val fs = fontScale()
    val lo = lowest(fs)
    val inner = w - 32
    val gap = 12f
    fun head(s: Float) = 11 * s * Mid + 1
    fun need(s: Float) = 24.5f * s + 9
    val room = h - 10 - Strip
    val shown = choose(all, ((room - head(lo)) / need(lo)).toInt())
    fun first(q: QRow) = q.session ?: if (q.week == null) q.snapshot?.tightest else null
    fun small(s: Float) = maxOf(9.5f * s, 10f)
    fun names(s: Float) = shown.maxOf { r.width(nameFor(it, all), 12.5f * s, true) }.coerceAtMost(inner * 0.36f)
    fun block(s: Float) = (inner - 17 - names(s)) / 2 - gap
    fun fits(s: Float, short: Boolean) = need(s) <= (room - head(s)) / shown.size && shown.all { q ->
        listOf(first(q), q.week).all { m ->
            val t = resetOf(m, now, short && m === q.week)
            m == null || r.width(pct(m), 15 * s, true) + 6 + maxOf(r.width(t.left, small(s), true), r.width(t.clock, small(s))) <= block(s)
        }
    }
    val full = shrink(fs, lo) { fits(it, false) }
    val short = !fits(full, false)
    val s = if (short) shrink(fs, lo) { fits(it, true) } else full
    val blockW = block(s)
    val rowH = ((room - head(s)) / shown.size).coerceAtMost(62f)

    StyleFrame(all, shown, now, rowH, top = 10f, header = {
        Row(GlanceModifier.fillMaxWidth().height(head(s).dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            L(r, "AI usage", 11 * s, bold = true, modifier = GlanceModifier.defaultWeight())
            listOf("5-hour", "Week").forEach {
                Spacer(GlanceModifier.width(gap.dp))
                L(r, it, 10 * s, muted = true, modifier = GlanceModifier.width(blockW.dp))
            }
        }
    }) { row ->
        Dot(row, now, 9.dp)
        Spacer(GlanceModifier.width(8.dp))
        L(r, nameFor(row, all), 12.5f * s, bold = true, modifier = GlanceModifier.defaultWeight())
        if (row.snapshot?.meters.isNullOrEmpty()) {
            Box(GlanceModifier.width((blockW * 2 + gap * 2).dp), contentAlignment = Alignment.CenterEnd) { StatusLine(row, r.sp(11 * s)) }
        } else {
            listOf(first(row), row.week).forEach { m ->
                Spacer(GlanceModifier.width(gap.dp))
                Column(GlanceModifier.width(blockW.dp)) {
                    if (m == null) L(r, "—", 12 * s, muted = true)
                    else {
                        val t = resetOf(m, now, short && m === row.week)
                        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            L(r, pct(m), 15 * s, bold = true, modifier = GlanceModifier.defaultWeight())
                            Column(horizontalAlignment = Alignment.End) {
                                L(r, t.left, small(s), bold = true, em = if (t.clock.isEmpty()) Mid else 1.13f, align = TextAlign.End)
                                if (t.clock.isNotEmpty()) L(r, t.clock, small(s), muted = true, em = 1.3f, align = TextAlign.End)
                            }
                        }
                        Bar(m, row, height = 4.dp)
                    }
                }
            }
        }
    }
}

// ---- 3. Tiles -------------------------------------------------------------------------------------

private val TileColor = DayNight(day = Color.Black.copy(alpha = 0.07f), night = Color.White.copy(alpha = 0.09f))

@Composable
private fun Tiles(r: Ruler, all: List<QRow>, w: Float, h: Float, now: Long) {
    val fs = fontScale()
    val lo = lowest(fs)
    val gap = 7f
    val room = h - 12 - Strip
    fun need(s: Float) = 80f * s + 10 + 14
    val lines = ((room + gap) / (need(lo) + gap)).toInt().coerceAtLeast(1)
    val maxCols = ((w - 24 + gap) / (74f * lo + 20 + gap)).toInt().coerceIn(1, 4)
    val shown = choose(all, lines * maxCols)
    val cols = ((shown.size + lines - 1) / lines).coerceIn(1, maxCols)
    val used = (shown.size + cols - 1) / cols
    val tileW = (w - 24 - gap * (cols - 1)) / cols
    val tileH = ((room - gap * (used - 1)) / used).coerceAtMost(150f)
    val text = tileW - 20
    fun fits(s: Float, short: Boolean) = need(s) <= tileH && shown.all { q ->
        val (m, _) = mainAndOther(q)
        val t = resetOf(m, now, short)
        maxOf(r.width("in ${t.left}", 11 * s, true), r.width(t.clock, 11 * s), r.width(pct(m), 22 * s, true)) <= text
    }
    val full = shrink(fs, lo) { fits(it, false) }
    val short = !fits(full, false)
    val s = if (short) shrink(fs, lo) { fits(it, true) } else full

    Column(GlanceModifier.fillMaxSize().padding(top = 12.dp)) {
        Column(GlanceModifier.fillMaxWidth().defaultWeight().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            shown.chunked(cols).forEachIndexed { i, line ->
                if (i > 0) Spacer(GlanceModifier.height(gap.dp))
                Row {
                    line.forEachIndexed { j, row ->
                        if (j > 0) Spacer(GlanceModifier.width(gap.dp))
                        val (m, o) = mainAndOther(row)
                        val t = resetOf(m, now, short)
                        Column(
                            GlanceModifier.width(tileW.dp).height(tileH.dp).background(TileColor).cornerRadius(16.dp)
                                .clickable(openApp(row)).padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // A long account name shrinks on its own rather than shrinking everything.
                            val name = nameFor(row, all)
                            val nameSize = shrink(11.5f * s, 10f) { r.width(name, it, true) <= text }
                            L(r, name, nameSize, bold = true, em = 1.2f)
                            if (m == null) { StatusLine(row, r.sp(11 * s)); return@Column }
                            L(r, pct(m), 22 * s, bold = true, em = Tight)
                            Spacer(GlanceModifier.height(3.dp))
                            Bar(m, row)
                            Spacer(GlanceModifier.height(2.dp))
                            L(r, if (m.resetsAt != null && t.left != "now") "in ${t.left}" else t.left, 11 * s, bold = true, em = 1.25f)
                            if (t.clock.isNotEmpty()) L(r, t.clock, 11 * s, muted = true, em = 1.25f)
                            val problem = row.problem(now)
                            val last = listOf(otherLine(o, now, true), otherLine(o, now, false), otherLine(o, now, false).substringBefore(" ·"))
                                .let { c -> c.firstOrNull { r.width(it, 10 * s) <= text } ?: c.last() }
                            if (problem != null) L(r, problem, 10 * s, em = 1.3f, color = GlanceTheme.colors.error)
                            else if (last.isNotEmpty()) L(r, last, 10 * s, muted = true, em = 1.3f)
                        }
                    }
                }
            }
        }
        RefreshStrip(all, now, Strip.dp, hidden(all, shown))
    }
}

// ---- 4. Rings -------------------------------------------------------------------------------------

@Composable
private fun RingsStyle(r: Ruler, all: List<QRow>, w: Float, h: Float, now: Long) {
    val fs = fontScale()
    val lo = lowest(fs)
    val room = h - 10 - Strip
    fun textH(s: Float) = (12 * 1.25f + 11 * 1.25f + 10.5f * 1.3f) * s + 5
    val lines = (room / (textH(lo) + 60)).toInt().coerceAtLeast(1)
    val maxCols = ((w - 16) / (52f * lo + 6)).toInt().coerceIn(1, 5)
    val shown = choose(all, lines * maxCols)
    val cols = ((shown.size + lines - 1) / lines).coerceIn(1, maxCols)
    val used = (shown.size + cols - 1) / cols
    val cell = (w - 16) / cols
    val cellH = room / used
    fun fits(s: Float, short: Boolean) = cellH - textH(s) >= 56 && shown.all { q ->
        val t = resetOf(mainAndOther(q).first, now, short)
        maxOf(r.width(t.left, 11 * s, true), r.width(t.clock, 10.5f * s)) <= cell - 4
    }
    val full = shrink(fs, lo) { fits(it, false) }
    val short = !fits(full, false)
    val s = if (short) shrink(fs, lo) { fits(it, true) } else full
    val ring = minOf(cell - 10, cellH - textH(s), 104f)

    Column(GlanceModifier.fillMaxSize().padding(top = 10.dp)) {
        Column(GlanceModifier.fillMaxWidth().defaultWeight().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            shown.chunked(cols).forEach { line ->
                Row(GlanceModifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    line.forEach { row ->
                        val main = mainAndOther(row).first
                        val t = resetOf(main, now, short)
                        val name = nameFor(row, all)
                        val nameSize = shrink(12 * s, 10f) { r.width(name, it, true) <= cell - 4 }
                        Column(GlanceModifier.width(cell.dp).height(cellH.dp).clickable(openApp(row)), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                            RingWithNumber(row, row.session ?: row.snapshot?.tightest, row.week.takeIf { row.session != null }, ring.dp, main, "week".takeIf { main != null && main === row.week })
                            Spacer(GlanceModifier.height(3.dp))
                            L(r, name, nameSize, bold = true, em = 1.25f, align = TextAlign.Center)
                            if (main == null) StatusLine(row, r.sp(10.5f * s))
                            else {
                                L(r, t.left, 11 * s, bold = true, em = 1.25f, align = TextAlign.Center)
                                if (t.clock.isNotEmpty()) L(r, t.clock, 10.5f * s, muted = true, em = 1.3f, align = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
        RefreshStrip(all, now, Strip.dp, hidden(all, shown))
    }
}

// ---- 5. Focus -------------------------------------------------------------------------------------

private class Side(val row: QRow, val name: String, val m: Meter?)

@Composable
private fun Focus(r: Ruler, all: List<QRow>, w: Float, h: Float, now: Long) {
    val fs = fontScale()
    val lo = lowest(fs)
    val hero = all.maxByOrNull { mainAndOther(it).first?.usedPercent ?: -1.0 } ?: all.first()
    val (m, o) = mainAndOther(hero)
    val t = resetOf(m, now)
    val clock = if (t.clock.isEmpty()) "" else "at ${t.clock}"
    val left = if (m?.resetsAt != null) "Resets in ${t.left}" else t.left
    val cardH = h - 24
    fun cardNeed(s: Float) = (14 * 1.25f + 34 * Tight + 11.5f * 1.25f * 2 + 10.5f * 1.3f) * s + 14 + 14
    fun cardText(s: Float) = maxOf(r.width(left, 11.5f * s, true), r.width(clock, 11.5f * s), r.width(pct(m), 34 * s, true))
    val s = shrink(fs, lo) { cardNeed(it) <= cardH && cardText(it) + 26 <= w * 0.47f }
    val cardW = maxOf(cardText(s) + 26, w * 0.4f)
    val sideW = w - 12 - cardW - 14 - 16

    // With one account, the side lists its other limits instead of other accounts.
    val sides = if (all.size > 1) all.filter { it !== hero }.map { Side(it, nameFor(it, all), mainAndOther(it).first) }
    else hero.snapshot?.meters.orEmpty().filter { it !== m }.map { Side(hero, it.title, it) }
    val room = h - 12 - Strip
    fun need(x: Float) = (12.5f * 1.25f + 10.5f * 1.3f) * x + 9
    val fit = ((room + 6) / (need(lo) + 6)).toInt().coerceAtLeast(1)
    val list = if (sides.size <= fit) sides else sides.sortedByDescending { it.m?.usedPercent ?: -1.0 }.take(fit).toSet().let { k -> sides.filter { it in k } }
    fun times(q: Side, short: Boolean) = resetOf(q.m, now, short).let { if (it.clock.isEmpty()) it.left else "${it.left} · ${it.clock}" }
    val x = shrink(s, lo) { k -> list.isEmpty() || need(k) * list.size + 6 * (list.size - 1) <= room && list.all { r.width(times(it, false), 10.5f * k) <= sideW } }

    Row(GlanceModifier.fillMaxSize()) {
        Box(GlanceModifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp)) {
            Column(
                GlanceModifier.width(cardW.dp).fillMaxHeight().background(TileColor).cornerRadius(18.dp).clickable(openApp(hero)).padding(horizontal = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(hero, now)
                    Spacer(GlanceModifier.width(7.dp))
                    val name = nameFor(hero, all)
                    L(r, name, shrink(14 * s, 10f) { r.width(name, it, true) <= cardW - 43 }, bold = true, em = 1.25f)
                }
                if (m == null) { StatusLine(hero, r.sp(12 * s)); return@Column }
                L(r, pct(m), 34 * s, bold = true, em = Tight)
                Spacer(GlanceModifier.height(4.dp))
                Bar(m, hero, height = 7.dp)
                Spacer(GlanceModifier.height(3.dp))
                L(r, left, 11.5f * s, bold = true, em = 1.25f)
                if (clock.isNotEmpty()) L(r, clock, 11.5f * s, em = 1.25f)
                val problem = hero.problem(now)
                val other = otherLine(o, now, true).let { if (r.width(it, 10.5f * s) <= cardW - 26) it else otherLine(o, now, false) }
                if (problem != null) L(r, problem, 10.5f * s, em = 1.3f, color = GlanceTheme.colors.error)
                else if (other.isNotEmpty()) L(r, other, 10.5f * s, muted = true, em = 1.3f)
            }
        }
        Column(GlanceModifier.defaultWeight().fillMaxHeight().padding(top = 12.dp)) {
            Column(GlanceModifier.fillMaxWidth().defaultWeight().padding(start = 14.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                list.forEachIndexed { i, q ->
                    if (i > 0) Spacer(GlanceModifier.height(6.dp))
                    Column(GlanceModifier.fillMaxWidth().clickable(openApp(q.row))) {
                        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            L(r, q.name, 12.5f * x, bold = true, em = 1.25f, modifier = GlanceModifier.defaultWeight())
                            if (q.m != null) L(r, pct(q.m), 12.5f * x, bold = true, em = 1.25f)
                        }
                        val problem = if (all.size > 1) q.row.problem(now) else null
                        if (q.m == null) StatusLine(q.row, r.sp(10.5f * x))
                        else {
                            Spacer(GlanceModifier.height(2.dp))
                            Bar(q.m, q.row, height = 4.dp)
                            val text = times(q, false).let { if (r.width(it, 10.5f * x) <= sideW) it else times(q, true) }
                            if (problem != null) L(r, problem, 10.5f * x, em = 1.3f, color = GlanceTheme.colors.error)
                            else L(r, text, 10.5f * x, muted = true, em = 1.3f)
                        }
                    }
                }
            }
            RefreshStrip(all, now, Strip.dp, if (sides.size > list.size) "+${sides.size - list.size}" else null, start = 14.dp, brief = true)
        }
    }
}

// ---- 6. Timeline ----------------------------------------------------------------------------------

private class Event(val row: QRow, val m: Meter, val at: Long)

@Composable
private fun Timeline(r: Ruler, all: List<QRow>, w: Float, h: Float, now: Long) {
    val fs = fontScale()
    val lo = lowest(fs)
    val inner = w - 32
    val room = h - 12 - Strip
    val events = all.flatMap { q -> listOfNotNull(q.session, q.week).mapNotNull { m -> m.resetsAt?.let { Event(q, m, it) } } }
        .filter { it.at > now }.let { e -> e.filter { it.m.usedPercent >= 1 }.ifEmpty { e } }.sortedBy { it.at }
    val shown = events.take((room / (12.5f * Mid * lo + 3)).toInt().coerceAtLeast(1))
    if (shown.isEmpty()) {
        StyleFrame(all, all.take(1), now, 40f) { row -> if (!StatusLine(row, 12.sp)) Muted("Nothing to reset: every limit is unused", 12.sp) }
        return
    }
    val rowH = (room / shown.size).coerceAtMost(40f)
    fun name(e: Event) = nameFor(e.row, all).removeSuffix(" app")
    fun kindText(e: Event, long: Boolean) = if (long) " ${kind(e.m).lowercase()}" else if (kind(e.m) == "Week") " wk" else " 5h"
    fun lefts(s: Float, long: Boolean) = shown.maxOf { r.width(resetOf(it.m, now).left.let { t -> if (long) t else t.substringBefore(' ') }, 11 * s) }
    fun clocks(s: Float) = shown.maxOf { r.width(resetOf(it.m, now).clock, 12.5f * s, true) }
    fun pcts(s: Float) = shown.maxOf { r.width(pct(it.m), 12.5f * s, true) }
    fun fits(s: Float, longKind: Boolean, longLeft: Boolean) = 12.5f * Mid * s + 3 <= rowH &&
        clocks(s) + 10 + 16 + shown.maxOf { r.width(name(it), 12.5f * s, true) + r.width(kindText(it, longKind), 11 * s) } + 8 + lefts(s, longLeft) + 8 + pcts(s) <= inner
    // Give up words before size: "5-hour" to "5h", then "6d 4h" to "6d".
    val (longKind, longLeft) = listOf(true to true, false to true, false to false).firstOrNull { (k, l) -> fits(maxOf(lo, fs * 0.9f), k, l) } ?: (false to false)
    val s = shrink(fs, lo) { fits(it, longKind, longLeft) }

    Column(GlanceModifier.fillMaxSize().padding(top = 12.dp)) {
        Column(GlanceModifier.fillMaxWidth().defaultWeight().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            shown.forEach { e ->
                val t = resetOf(e.m, now)
                Row(GlanceModifier.fillMaxWidth().height(rowH.dp).clickable(openApp(e.row)), verticalAlignment = Alignment.CenterVertically) {
                    L(r, t.clock, 12.5f * s, bold = true, modifier = GlanceModifier.width(clocks(s).dp))
                    Spacer(GlanceModifier.width(10.dp))
                    Dot(e.row, now, 9.dp)
                    Spacer(GlanceModifier.width(7.dp))
                    L(r, name(e), 12.5f * s, bold = true)
                    L(r, kindText(e, longKind), 11 * s, muted = true, modifier = GlanceModifier.defaultWeight())
                    L(r, if (longLeft) t.left else t.left.substringBefore(' '), 11 * s, muted = true, modifier = GlanceModifier.width(lefts(s, longLeft).dp), align = TextAlign.End)
                    Spacer(GlanceModifier.width(8.dp))
                    L(r, pct(e.m), 12.5f * s, bold = true, modifier = GlanceModifier.width(pcts(s).dp), align = TextAlign.End)
                }
            }
        }
        RefreshStrip(all, now, Strip.dp, null)
    }
}
