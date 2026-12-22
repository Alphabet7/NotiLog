package com.prabhjot.quota.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.prabhjot.quota.data.Provider
import com.prabhjot.quota.data.UsageHistory
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** How much of the weekly (or session) limit was used on each of the last seven days. Tap a day to read it. */
@Composable
fun HistoryChart(history: UsageHistory?, provider: Provider, modifier: Modifier = Modifier) {
    val today = LocalDate.now()
    val week = (history ?: UsageHistory()).lastWeek(today)
    val total = week.sumOf { it.second ?: 0.0 }
    val limit = if (history?.weekly != false) "weekly limit" else "session limit"
    val hx = haptics()
    var picked by remember { mutableStateOf<Int?>(null) }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Last 7 days", style = MaterialTheme.typography.titleMedium)
        if (total < 1) {
            Text(
                "Your daily use shows up here as Quota keeps checking. Give it a day.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        val peak = week.indices.maxBy { week[it].second ?: -1.0 }
        val shown = picked ?: peak
        fun dayName(d: LocalDate) = when (d) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
        }
        Text(
            week[shown].second.let { v ->
                if (v == null) "${dayName(week[shown].first)}: no readings"
                else (if (picked == null) "Busiest: " else "") + "${dayName(week[shown].first)}, ${v.roundToInt()}% of the $limit"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val max = week.maxOf { it.second ?: 0.0 }.coerceAtLeast(1.0)
        val color = provider.color()
        val baseline = MaterialTheme.colorScheme.outlineVariant
        val fill = animatedFill(1f)
        val summary = week.joinToString { (d, v) -> "${dayName(d)} ${v?.roundToInt()?.let { "$it%" } ?: "no readings"}" }
        Canvas(
            Modifier.fillMaxWidth().height(72.dp).padding(top = 4.dp)
                .semantics { contentDescription = "Share of the $limit used per day: $summary" }
                .pointerInput(Unit) {
                    detectTapGestures { p ->
                        val i = (p.x / (size.width / 7f)).toInt().coerceIn(0, 6)
                        picked = if (picked == i) null else i
                        hx.segment()
                    }
                },
        ) {
            val slot = size.width / 7
            val barW = minOf(slot - 8.dp.toPx(), 26.dp.toPx())
            val base = size.height - 1.dp.toPx()
            week.forEachIndexed { i, (_, v) ->
                val x = slot * i + (slot - barW) / 2
                val barH = ((v ?: 0.0) / max).toFloat() * (base - 2.dp.toPx()) * fill
                if (barH > 0.5f) {
                    // Rounded at the top only, square on the baseline.
                    val r = CornerRadius(minOf(4.dp.toPx(), barH))
                    val path = Path().apply { addRoundRect(RoundRect(Rect(Offset(x, base - barH), Size(barW, barH)), topLeft = r, topRight = r)) }
                    drawPath(path, if (i == shown) color else color.copy(alpha = 0.45f))
                }
            }
            drawLine(baseline, Offset(0f, base), Offset(size.width, base), 1.dp.toPx())
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            week.forEachIndexed { i, (d, _) ->
                Text(
                    d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (i == shown) FontWeight.Bold else FontWeight.Normal,
                    color = if (i == shown) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
