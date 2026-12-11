@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.quota.ui

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.graphics.lerp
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
        used >= 80 -> lerp(base, Color(0xFFE0A030), ((used - 80) / 15).toFloat().coerceIn(0f, 1f))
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

/** Rounded track with an animated fill and a small gap before the remaining part (M3 Expressive style). */
@Composable
fun MeterBar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    val animated by animateFloatAsState(fraction.coerceIn(0f, 1f), Motion.gentle(), label = "meter")
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        val gap = 4.dp.toPx()
        val fillW = size.width * animated
        if (fillW < size.width - gap) {
            val start = if (animated > 0.005f) fillW + gap else 0f
            drawRoundRect(track, Offset(start, 0f), Size(size.width - start, size.height), r)
        }
        if (animated > 0.005f) drawRoundRect(color, Offset.Zero, Size(fillW.coerceAtLeast(size.height), size.height), r)
    }
}

@Composable
fun MeterRow(meter: Meter, provider: Provider, modifier: Modifier = Modifier, big: Boolean = false) {
    val color = meterColor(provider, meter.usedPercent)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                meter.title,
                style = if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                Format.percent(meter.usedPercent) + " used",
                style = MaterialTheme.typography.labelLarge,
                color = if (meter.usedPercent >= 80) color else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        MeterBar((meter.usedPercent / 100).toFloat(), color, height = if (big) 12.dp else 8.dp)
        meter.resetsAt?.let {
            Text(
                "Resets ${Format.resetIn(it)} · ${Format.clock(it)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
