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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.ColorProvider as DayNight
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.TextAlign
import androidx.glance.unit.ColorProvider
import com.prabhjot.quota.data.Format
import com.prabhjot.quota.data.Meter
import com.prabhjot.quota.data.Row as QRow
import com.prabhjot.quota.data.problem

/*
 * The "AI usage" widget's styles (4×2 and bigger). Rules, learned from the owner's feedback and glanceability studies:
 *  - The weekly limit matters as much as the 5-hour one: same size, same place, in every style.
 *  - Thick bars or rings first (people read proportions faster from them than from numbers), then big numbers.
 *  - Text has a floor of about 14 dp and grows to fill the space. If something doesn't fit, say less; never shrink below it.
 *  - Every reset shows time left and clock time where there is room, and nothing is ever cut off with "…".
 * Sizes are in dp (already independent of the text-size setting) and measured with the phone's own font.
 */
enum class WidgetStyle(val title: String, val blurb: String) {
    BARS("Big bars", "Thick bars you can read at a glance, with the numbers inside."),
    NUMBERS("Big numbers", "Same layout, with thin bars under large numbers."),
    RINGS("Rings", "Two rings per account: 5-hour and week."),
    PERCENT("Just percentages", "The biggest numbers, with the next reset under each name."),
    ;

    companion object {
        val Default = BARS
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

/** A limit as the widget shows it. [clocks]: clock time of the reset, most detailed first. */
private class Shown(val m: Meter?, now: Long) {
    val pct = pct(m)
    val left: String = m?.resetsAt?.let { Format.resetShort(it, now) }.orEmpty()
    val clocks: List<String> = m?.resetsAt?.let { Format.tight(it, now) }.orEmpty()
}

/** The limit that decides when you can go on: normally the 5-hour one, the week once that's used up. */
private fun mainLimit(row: QRow): Meter? {
    val s = row.session
    val w = row.week
    return when {
        s == null -> w ?: row.snapshot?.tightest
        w != null && w.usedPercent >= 100 -> w
        else -> s
    }
}

private fun limits(row: QRow, now: Long) =
    Shown(row.session ?: if (row.week == null) row.snapshot?.tightest else null, now) to Shown(row.week, now)

private fun label(row: QRow, all: List<QRow>) = nameFor(row, all).removeSuffix(" app")

/** Keep the person's order; when some must be hidden, hide the ones with the most room left. */
private fun choose(all: List<QRow>, fit: Int): List<QRow> {
    if (all.size <= fit) return all
    val keep = all.sortedBy { it.headroom ?: 101.0 }.take(fit.coerceAtLeast(1)).toSet()
    return all.filter { it in keep }
}

/** Largest value from [from] down to [to] that fits, or null. */
private fun largest(from: Float, to: Float, ok: (Float) -> Boolean): Float? {
    var s = from
    while (s >= to) { if (ok(s)) return s; s -= 0.02f }
    return null
}

/** Text size for one string that must fit [room]: [size], or smaller for just this one. */
private fun Ruler.fit(text: String, size: Float, floor: Float, room: Float, bold: Boolean = true): Float {
    var s = size
    while (s > floor && width(text, s, bold) > room) s -= 0.5f
    return s
}

private const val Floor = 0.97f // 1 = the sizes as designed for 5×2; text never goes below this unless a widget is tiny
private const val Foot = 42f

/** Bar fill that keeps the text on top readable: darker than the accent at night, paler by day. */
private fun fill(row: QRow, m: Meter): ColorProvider {
    val c = WidgetColors.fill(row.account.provider, m.usedPercent)
    val k = if (c == WidgetColors.Amber) 0.68f else 0.78f
    return DayNight(day = lerp(c, Color.White, 0.42f), night = Color(c.red * k, c.green * k, c.blue * k))
}

private val Track = DayNight(day = Color.Black.copy(alpha = 0.08f), night = Color.White.copy(alpha = 0.13f))

/** Amber and red as text: dark enough on a light widget, bright enough on a dark one. */
@Composable
private fun warn(m: Meter?): ColorProvider = when {
    m == null || m.usedPercent < 80 -> GlanceTheme.colors.onSurface
    m.usedPercent >= 95 -> DayNight(day = Color(0xFFB3261E), night = Color(0xFFFF8A8A))
    else -> DayNight(day = Color(0xFF8A5200), night = Color(0xFFFFC46B))
}

@Composable
internal fun StyledOverview(style: WidgetStyle, all: List<QRow>, w: Dp, h: Dp, now: Long) {
    val context = LocalContext.current
    val r = remember(context.resources.configuration.fontScale) { Ruler(context) }
    when (style) {
        WidgetStyle.BARS -> Table(r, all, w.value, h.value, now, bars = true)
        WidgetStyle.NUMBERS -> Table(r, all, w.value, h.value, now, bars = false)
        WidgetStyle.RINGS -> RingPairs(r, all, w.value, h.value, now)
        WidgetStyle.PERCENT -> Percentages(r, all, w.value, h.value, now)
    }
}

/** When the numbers are from, and the refresh button in the corner. The whole strip refreshes. */
@Composable
private fun Footer(r: Ruler, all: List<QRow>, now: Long, w: Float, hidden: Int = 0) {
    val state = LocalRefreshState.current
    val last = all.mapNotNull { it.snapshot?.fetchedAt?.takeIf { t -> t > 0 } }.maxOrNull()
    val bad = all.firstOrNull { it.problem(now) != null }
    val room = w - 16 - 14 - 62 - 8
    val more = if (hidden > 0) "+$hidden more" else null
    val options = when {
        state.updating -> listOf("Updating…")
        state.note != null -> listOf(state.note)
        bad != null -> label(bad, all).let { n -> listOf("$n: ${bad.problem(now)!!.replaceFirstChar { c -> c.lowercase() }}", bad.problem(now)!!) }
        last == null -> listOf("Tap to refresh")
        else -> Format.tight(last, now).last().let { t -> listOfNotNull(more?.let { "Updated $t · $it" }, more?.let { "$t · $it" }, more ?: "Updated $t", t) }
    }
    val text = options.firstOrNull { r.width(it, 14f) <= room } ?: options.last()
    Row(
        GlanceModifier.fillMaxWidth().height(Foot.dp).clickable(actionRunCallback<RefreshAction>())
            .padding(start = 16.dp, end = 14.dp, top = 3.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val warnText = bad != null && !state.updating && state.note == null
        L(r, text, 14f, bold = warnText, muted = !warnText, color = if (warnText) GlanceTheme.colors.error else null, modifier = GlanceModifier.defaultWeight())
        RefreshPill(62.dp, 30.dp)
    }
}

// ---- Big bars, Big numbers ------------------------------------------------------------------------

@Composable
private fun Table(r: Ruler, all: List<QRow>, w: Float, h: Float, now: Long, bars: Boolean) {
    val side = if (bars) 12f else 14f
    val gapX = if (bars) 6f else 14f
    val pad = if (bars) 8f else 0f
    fun head(k: Float) = 14f * k * 1.26f
    fun gapY(n: Int) = if (!bars) 0f else if (n > 3) 3f else 4f
    fun cellH(k: Float, n: Int) = (h - 5 - head(k) - Foot - gapY(n) * (n - 1)) / n
    fun need(k: Float, lines: Int) = (if (lines == 2) 14.5f * 2.44f else 17f * 1.36f) * k + if (bars) (if (lines == 2) 5 else 1) else 7

    // Two lines of reset per limit if everyone fits that way, else one line, else the fullest accounts only.
    val lines = if (cellH(Floor, all.size) >= need(Floor, 2)) 2 else 1
    var n = all.size
    while (n > 1 && cellH(Floor, n) < need(Floor, lines)) n--
    val shown = choose(all, n)
    val cells = shown.map { limits(it, now) }

    fun nameW(k: Float) = minOf(shown.maxOf { r.width(label(it, all), 15.5f * k, true) }, 84f * k, w * 0.32f) + 7
    fun total(k: Float) = w - 2 * side - gapX - nameW(k)
    val big = if (lines == 2) 26f else 17f
    val small = if (lines == 2) 14.5f else 14f
    fun timeW(s: Shown, k: Float, long: Boolean): Float = if (s.left.isEmpty()) 0f else {
        val clock = if (long) s.clocks.first() else s.clocks.last()
        6 + if (lines == 2) maxOf(r.width(s.left, small * k, true), r.width(clock, small * k)) else r.width(clock, small * k)
    }
    /** Width a column needs. "100%" may be smaller than the other numbers: by then its reset matters more. */
    fun colNeed(week: Boolean, k: Float, q: Float, long: Boolean, times: Boolean) = 2 * pad + cells.maxOf { c ->
        val s = if (week) c.second else c.first
        r.width(s.pct, big * k * q * if (s.pct.length > 3) 0.74f else 1f, true) + if (times) timeW(s, k, long) else 0f
    }
    fun fits(k: Float, q: Float, long: Boolean, times: Boolean) =
        need(k, lines) <= cellH(k, n) && colNeed(false, k, q, long, times) + colNeed(true, k, q, long, times) <= total(k)
    // The percentages give way a little before the reset times are left out.
    val found = listOf(1f, 0.9f, 0.8f).firstNotNullOfOrNull { q -> largest(1.6f, Floor) { fits(it, q, false, true) }?.let { it to q } }
    val times = found != null
    val (k, q) = found ?: ((largest(1.4f, 0.7f) { fits(it, 1f, false, false) } ?: 0.7f) to 1f)
    val long = times && fits(k, q, true, true)
    val num = big * q
    // Equal columns when both fit in half, otherwise each gets what it needs.
    val needA = colNeed(false, k, q, long, times)
    val needB = colNeed(true, k, q, long, times)
    val cwA = if (maxOf(needA, needB) <= total(k) / 2) total(k) / 2 else needA + (total(k) - needA - needB) / 2
    val cwB = total(k) - cwA
    val ch = cellH(k, n).coerceAtMost(need(k, lines) + 14)

    Column(GlanceModifier.fillMaxSize().padding(top = 5.dp)) {
        Column(GlanceModifier.fillMaxWidth().defaultWeight().padding(horizontal = side.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(GlanceModifier.fillMaxWidth()) {
                Spacer(GlanceModifier.width((nameW(k) + pad).dp))
                L(r, "5-hour", 14 * k, bold = true, em = 1.26f, modifier = GlanceModifier.width((cwA + gapX).dp))
                L(r, "Week", 14 * k, bold = true, em = 1.26f)
            }
            // One child per row, gap included: Glance keeps at most 10 children.
            shown.forEachIndexed { i, row ->
                val (a, b) = cells[i]
                val gap = if (i > 0) gapY(n) else 0f
                Row(GlanceModifier.fillMaxWidth().height((ch + gap).dp).padding(top = gap.dp).clickable(openApp(row)), verticalAlignment = Alignment.CenterVertically) {
                    val name = label(row, all)
                    Column(GlanceModifier.width(nameW(k).dp)) {
                        L(r, name, r.fit(name, 15.5f * k, 12f, nameW(k) - 5), bold = true, em = if (times) Mid else 1.25f, color = if (row.problem(now) != null) GlanceTheme.colors.error else null)
                        // Too narrow for times next to the numbers: the next reset goes under the name.
                        val next = Shown(mainLimit(row), now)
                        if (!times && next.left.isNotEmpty() && ch >= 36 * k) L(r, next.clocks.last(), r.fit(next.clocks.last(), 14 * k, 11f, nameW(k) - 5, false), em = 1.3f)
                    }
                    if (row.snapshot?.meters.isNullOrEmpty()) {
                        Box(GlanceModifier.width((cwA + cwB + gapX).dp), contentAlignment = Alignment.CenterStart) { StatusLine(row, r.sp(15 * k)) }
                    } else {
                        listOf(a, b).forEachIndexed { j, s ->
                            val cw = if (j == 0) cwA else cwB
                            if (j > 0) Spacer(GlanceModifier.width(gapX.dp))
                            if (bars) Pill(row, s, cw, ch) { CellText(r, s, k, num, small, lines, long, times, cw - 2 * pad) }
                            else Column(GlanceModifier.width(cw.dp)) {
                                CellText(r, s, k, num, small, lines, long, times, cw)
                                Bar(s.m, row, height = 6.dp)
                            }
                        }
                    }
                }
            }
        }
        Footer(r, all, now, w, all.size - shown.size)
    }
}

/** A thick bar that fills up behind its own text. */
@Composable
private fun Pill(row: QRow, s: Shown, w: Float, h: Float, content: @Composable () -> Unit) {
    val radius = minOf(13f, h / 2).dp
    Box(GlanceModifier.width(w.dp).height(h.dp).background(Track).cornerRadius(radius), contentAlignment = Alignment.CenterStart) {
        val used = (s.m?.usedPercent ?: 0.0).toFloat().coerceIn(0f, 100f)
        if (s.m != null && used >= 0.5f) {
            Box(GlanceModifier.width((w * used / 100).coerceAtLeast(9f).dp).height(h.dp).background(fill(row, s.m)).cornerRadius(radius)) {}
        }
        Box(GlanceModifier.fillMaxSize().padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) { content() }
    }
}

@Composable
private fun CellText(r: Ruler, s: Shown, k: Float, big: Float, small: Float, lines: Int, long: Boolean, times: Boolean, room: Float) {
    if (s.m == null) { L(r, "—", small * k, muted = true); return }
    val clock = (if (long) s.clocks.firstOrNull() else s.clocks.lastOrNull()).orEmpty()
    val sideW = if (!times || s.left.isEmpty()) 0f else 6 + if (lines == 2) maxOf(r.width(s.left, small * k, true), r.width(clock, small * k)) else r.width(clock, small * k)
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        L(r, s.pct, r.fit(s.pct, big * k, big * k * 0.72f, room - sideW), bold = true, modifier = GlanceModifier.defaultWeight())
        if (sideW > 0f) {
            if (lines == 2) Column(horizontalAlignment = Alignment.End) {
                L(r, s.left, small * k, bold = true, em = 1.14f, align = TextAlign.End)
                L(r, clock, small * k, em = 1.3f, align = TextAlign.End)
            } else L(r, clock, small * k, align = TextAlign.End)
        }
    }
}

// ---- Rings ----------------------------------------------------------------------------------------

@Composable
private fun RingPairs(r: Ruler, all: List<QRow>, w: Float, h: Float, now: Long) {
    val room = h - 8 - Foot
    fun textH(k: Float, two: Boolean) = (15.5f * 1.26f + 14 * 1.22f + 14 * (if (two) 1.18f + 1.3f else 1.3f)) * k
    val perLine = ((w - 8) / 108f).toInt().coerceIn(1, 4)
    val linesMax = (room / (textH(Floor, false) + 46)).toInt().coerceAtLeast(1)
    val shown = choose(all, perLine * linesMax)
    val used = (shown.size + perLine - 1) / perLine
    val cols = (shown.size + used - 1) / used
    val cw = (w - 8) / cols
    val ch = room / used
    val two = ch - textH(Floor, true) >= 46
    // Text grows only while the rings stay as wide as the space allows.
    val k = largest(1.5f, Floor) { ch - textH(it, two) >= minOf((cw - 13) / 2, 46f * it + 8) } ?: Floor
    val ring = minOf((cw - 13) / 2, ch - textH(k, two), 96f)
    // One size per line of text for all accounts, so the rings line up.
    val pairs = shown.map { limits(it, now) }
    val nameSize = shown.minOf { r.fit(label(it, all), 15.5f * k, 12f, cw - 8) }
    val leftSize = pairs.flatMap { it.toList() }.minOf { r.fit(it.left, 14 * k, 12f, ring - 1) }

    Column(GlanceModifier.fillMaxSize().padding(top = 8.dp)) {
        Column(GlanceModifier.fillMaxWidth().defaultWeight().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            shown.chunked(cols).forEach { line ->
                Row(GlanceModifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    line.forEach { row ->
                        val name = label(row, all)
                        Column(GlanceModifier.width(cw.dp).clickable(openApp(row)), horizontalAlignment = Alignment.CenterHorizontally) {
                            L(r, name, nameSize, bold = true, em = 1.26f, align = TextAlign.Center, color = if (row.problem(now) != null) GlanceTheme.colors.error else null)
                            if (row.snapshot?.meters.isNullOrEmpty()) { StatusLine(row, r.sp(14 * k)); return@Column }
                            Row {
                                limits(row, now).toList().forEachIndexed { i, s ->
                                    Column(GlanceModifier.width((ring + 5).dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        L(r, if (i == 0) "5-hour" else "Week", r.fit("5-hour", 14 * k, 12f, ring - 1, false), muted = true, em = 1.22f, align = TextAlign.Center)
                                        RingWithNumber(row, s.m, null, ring.dp, s.m)
                                        val clocks = s.clocks.drop(s.clocks.size - 1) + s.clocks.takeLast(1).map { it.substringBefore(" am").substringBefore(" pm") }
                                        val clock = clocks.firstOrNull { r.width(it, 13 * k) <= ring - 1 } ?: clocks.lastOrNull().orEmpty()
                                        if (two && s.left.isNotEmpty()) L(r, s.left, leftSize, bold = true, em = 1.18f, align = TextAlign.Center)
                                        if (clock.isNotEmpty()) L(r, clock, r.fit(clock, 14 * k, 12f, ring - 1, false), em = 1.3f, align = TextAlign.Center)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Footer(r, all, now, w, all.size - shown.size)
    }
}

// ---- Just percentages -----------------------------------------------------------------------------

@Composable
private fun Percentages(r: Ruler, all: List<QRow>, w: Float, h: Float, now: Long) {
    val inner = w - 34
    fun head(k: Float) = 14.5f * k * 1.26f
    fun rowH(k: Float, n: Int) = (h - 5 - head(k) - Foot) / n
    fun need(k: Float, sub: Boolean) = if (sub) (19 * 1.2f + 14.5f * 1.3f) * k else 24 * 1.36f * k
    val sub = rowH(Floor, all.size) >= need(Floor, true)
    var n = all.size
    while (n > 1 && rowH(0.8f, n) < need(0.8f, sub)) n--
    val shown = choose(all, n)
    val num = if (sub) 36f else 24f
    fun col(k: Float) = r.width("79%", num * k, true) + 14 * k
    fun subs(row: QRow): List<String> = Shown(mainLimit(row), now).let { s ->
        if (s.left.isEmpty()) emptyList() else s.clocks.map { "${s.left} · $it" } + s.clocks.last()
    }
    fun left(k: Float, choice: (List<String>) -> String?) =
        shown.maxOf { q -> maxOf(r.width(label(q, all), 19 * k, true).coerceAtMost(120 * k), if (sub) choice(subs(q))?.let { r.width(it, 14.5f * k) } ?: 0f else 0f) }
    fun fits(k: Float, choice: (List<String>) -> String?) = need(k, sub) <= rowH(k, n) && left(k, choice) + 2 * col(k) <= inner
    // Time left and clock time under the name, or just the clock time when it's narrow.
    val both: (List<String>) -> String? = { if (it.size > 1) it[it.size - 2] else it.lastOrNull() }
    val k1 = largest(1.6f, Floor) { fits(it, both) }
    val pick = if (k1 != null) both else { l: List<String> -> l.lastOrNull() }
    val k = k1 ?: largest(1.4f, 0.7f) { fits(it, pick) } ?: 0.7f
    val cw = maxOf(col(k), minOf((inner - left(k, pick)) / 2, 130f * k))
    val rh = rowH(k, n).coerceAtMost(need(k, sub) + 16)

    Column(GlanceModifier.fillMaxSize().padding(top = 5.dp)) {
        Column(GlanceModifier.fillMaxWidth().defaultWeight().padding(horizontal = 17.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(GlanceModifier.fillMaxWidth()) {
                Spacer(GlanceModifier.defaultWeight())
                listOf("5-hour", "Week").forEach { L(r, it, 14.5f * k, bold = true, em = 1.26f, modifier = GlanceModifier.width(cw.dp), align = TextAlign.End) }
            }
            shown.forEach { row ->
                Row(GlanceModifier.fillMaxWidth().height(rh.dp).clickable(openApp(row)), verticalAlignment = Alignment.CenterVertically) {
                    val name = label(row, all)
                    val room = inner - 2 * cw
                    Column(GlanceModifier.defaultWeight()) {
                        L(r, name, r.fit(name, (if (sub) 19 else 16) * k, 12f, room), bold = true, em = if (sub) 1.2f else Mid, color = if (row.problem(now) != null) GlanceTheme.colors.error else null)
                        if (sub) {
                            if (row.snapshot?.meters.isNullOrEmpty()) StatusLine(row, r.sp(14.5f * k))
                            else pick(subs(row))?.let { L(r, it, 14.5f * k, em = 1.3f) }
                        }
                    }
                    limits(row, now).toList().forEach { s ->
                        L(r, s.pct, r.fit(s.pct, num * k, num * k * 0.6f, cw - 4), bold = true, em = 1.3f, color = warn(s.m), modifier = GlanceModifier.width(cw.dp), align = TextAlign.End)
                    }
                }
            }
        }
        Footer(r, all, now, w, all.size - shown.size)
    }
}
