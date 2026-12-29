package com.prabhjot.lipo

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val dayFormat = DateTimeFormatter.ofPattern("MMM d", Locale.CANADA)
private fun dayText(day: Long) = LocalDate.ofEpochDay(day).format(dayFormat)

/** Daily lowest price as a stepped line (a price holds until it changes), with the usual price dashed. Drag to read a day. */
@Composable
fun PriceChart(history: List<DayPrice>, usual: Int?, today: Long) {
    val scheme = MaterialTheme.colorScheme
    val muted = scheme.onSurfaceVariant
    if (history.size < 2) {
        Text(
            if (history.isEmpty()) "The chart starts with the first price." else "Logging since ${dayText(history[0].day)}. The chart appears tomorrow.",
            style = MaterialTheme.typography.bodyLarge, color = muted,
        )
        return
    }
    val view = LocalView.current
    var picked by remember(history.size) { mutableStateOf<DayPrice?>(null) }
    val first = history.first().day
    val span = (today - first).coerceAtLeast(1)
    val low = history.minBy { it.low }
    val high = history.maxBy { it.low }
    val shown = picked ?: low
    Text(
        (if (picked == null) "Lowest: " else "") + "${money(shown.low)} on ${dayText(shown.day)}",
        style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
    )
    fun pick(x: Float, width: Int) {
        val day = first + (x / width * span).toDouble()
        val next = history.minBy { abs(it.day - day) }
        if (next != picked) { picked = next; view.performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK) }
    }
    Canvas(
        Modifier.fillMaxWidth().height(160.dp)
            .semantics { contentDescription = "Price from ${dayText(first)} to today, lowest ${money(low.low)}, highest ${money(high.low)}" }
            .pointerInput(history) { detectTapGestures { pick(it.x, size.width) } }
            .pointerInput(history) { detectHorizontalDragGestures { change, _ -> pick(change.position.x, size.width) } },
    ) {
        val pad = 10.dp.toPx()
        // At least a 10% window, so exchange-rate wobble doesn't look like a cliff.
        val middle = (low.low + high.low) / 2f
        val half = maxOf((high.low - low.low) / 2f, middle * 0.05f)
        fun x(day: Long) = pad + (day - first).toFloat() / span * (size.width - 2 * pad)
        fun y(p: Int) = size.height - pad - (p - (middle - half)) / (2 * half) * (size.height - 2 * pad)
        usual?.let {
            drawLine(
                scheme.outline, Offset(0f, y(it).coerceIn(0f, size.height)), Offset(size.width, y(it).coerceIn(0f, size.height)),
                1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())),
            )
        }
        val path = Path().apply {
            moveTo(x(first), y(history[0].low))
            history.zipWithNext().forEach { (a, b) -> lineTo(x(b.day), y(a.low)); lineTo(x(b.day), y(b.low)) }
        }
        drawPath(path, scheme.primary, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val dot = Offset(x(shown.day), y(shown.low))
        drawCircle(scheme.surfaceContainer, 8.dp.toPx(), dot)
        drawCircle(scheme.primary, 5.5.dp.toPx(), dot)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(dayText(first), style = MaterialTheme.typography.bodyMedium, color = muted)
        Text("Today", style = MaterialTheme.typography.bodyMedium, color = muted)
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        usual?.let { Text("Usual price ${money(it)} (dashed)", style = MaterialTheme.typography.bodyMedium, color = muted) }
        Text("Highest ${money(high.low)}", style = MaterialTheme.typography.bodyMedium, color = muted)
    }
}
