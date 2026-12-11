@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.quota.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.prabhjot.quota.data.Pace
import com.prabhjot.quota.data.describe
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prabhjot.core.ui.Motion
import com.prabhjot.quota.data.Format
import com.prabhjot.quota.data.Meter
import com.prabhjot.quota.data.Provider

/** Provider colour, nudged so it reads on both the ivory and the night background. */
@Composable
fun Provider.color(): Color = Color(accent)

/** Severity colour for a fill level: provider colour normally, warm amber near the cap, red at the cap. */
@Composable
fun meterColor(provider: Provider, used: Double): Color {
    val base = provider.color()
    return when {
        used >= 95 -> MaterialTheme.colorScheme.error
        used >= 80 -> Color(0xFFE8A33D)
        else -> base
    }
}

/** A soft expressive shape with the provider's initial; no logos, just colour and type. */
@Composable
fun ProviderBadge(provider: Provider, size: Dp = 44.dp) {
    val shape = when (provider) {
        Provider.CLAUDE -> MaterialShapes.Sunny
        Provider.CHATGPT -> MaterialShapes.Cookie9Sided
        Provider.GEMINI -> MaterialShapes.Gem
        Provider.ANTIGRAVITY -> MaterialShapes.Pill
    }.toShape()
    Box(
        Modifier.size(size).clip(shape).background(provider.color().copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            provider.short,
            color = provider.color(),
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.SemiBold,
            fontSize = (size.value * 0.42f).sp,
        )
    }
}

/**
 * Animates from 0 the first time it's shown (staggered by [index]) and springs to every later value.
 * Shared by bars, rings and the numbers next to them so they always move together.
 */
@Composable
fun animatedFill(target: Float, index: Int = 0): Float {
    val anim = remember { Animatable(0f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(target) {
        if (first) {
            delay(80L + index.coerceAtMost(8) * 70L)
            first = false
        }
        anim.animateTo(target.coerceIn(0f, 1f), Motion.gentle())
    }
    return anim.value
}

/** Rounded track with a fill and a small gap before the remaining part (M3 Expressive style). */
@Composable
fun MeterBar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        val gap = 4.dp.toPx()
        val fillW = size.width * fraction
        if (fillW < size.width - gap) {
            val start = if (fraction > 0.005f) fillW + gap else 0f
            drawRoundRect(track, Offset(start, 0f), Size(size.width - start, size.height), r)
            // Stop dot at the end of the track, like M3 Expressive progress bars.
            drawCircle(color.copy(alpha = 0.6f), size.height / 4, Offset(size.width - size.height / 2, size.height / 2))
        }
        if (fraction > 0.005f) drawRoundRect(color, Offset.Zero, Size(fillW.coerceAtLeast(size.height), size.height), r)
    }
}

/** Circular gauge with the same fill animation; [label] sits in the middle. */
@Composable
fun Ring(fraction: Float, color: Color, modifier: Modifier = Modifier, stroke: Dp = 8.dp, content: @Composable () -> Unit) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val w = stroke.toPx()
            val inset = w / 2
            val arcSize = Size(size.width - w, size.height - w)
            val gapDeg = if (fraction in 0.01f..0.97f) 14f else 0f
            val sweep = 360f * fraction
            drawArc(track, -90f + sweep + gapDeg / 2, 360f - sweep - gapDeg, false, Offset(inset, inset), arcSize, style = Stroke(w, cap = StrokeCap.Round))
            if (fraction > 0.005f) drawArc(color, -90f, sweep.coerceAtLeast(1f), false, Offset(inset, inset), arcSize, style = Stroke(w, cap = StrokeCap.Round))
        }
        content()
    }
}

@Composable
fun MeterRow(meter: Meter, provider: Provider, modifier: Modifier = Modifier, big: Boolean = false, index: Int = 0, now: Long = System.currentTimeMillis()) {
    val color by animateColorAsState(meterColor(provider, meter.usedPercent), Motion.smooth(), label = "meterColor")
    val fill = animatedFill((meter.usedPercent / 100).toFloat(), index)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                meter.title,
                style = if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // The number counts up with the bar.
            Text(
                "${(fill * 100).roundToInt()}% used",
                style = MaterialTheme.typography.labelLarge,
                color = if (meter.usedPercent >= 80) color else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        MeterBar(fill, color, height = if (big) 12.dp else 8.dp)
        val pace = Pace.of(meter, now)
        val parts = listOfNotNull(
            meter.resetsAt?.let { "Resets ${Format.resetIn(it, now)} · ${Format.clock(it)}" },
        )
        if (parts.isNotEmpty()) {
            Text(parts.joinToString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (pace != null && pace !is Pace.Maxed && (big || pace is Pace.RunsOut)) {
            Text(
                pace.describe(),
                style = MaterialTheme.typography.labelMedium,
                color = if (pace is Pace.RunsOut) Color(0xFFD08A1E) else MaterialTheme.colorScheme.secondary,
            )
        }
    }
}

@Composable
fun Pill(text: String, container: Color, content: Color, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(50)).background(container).padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = content, maxLines = 1)
    }
}
