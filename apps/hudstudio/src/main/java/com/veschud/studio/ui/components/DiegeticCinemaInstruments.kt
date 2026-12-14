package com.veschud.studio.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.floor

/**
 * Tasteful Cinema / Broadcast Field Monitor Overlay for the Live HUD Preview Stage.
 * Drawn ONLY in the interactive preview stage (never baked into exported video).
 *
 * Efficiency: Zero idle animation ticker when paused & not exporting!
 */
@Composable
fun CinemaViewfinderOverlay(
    isPlaying: Boolean,
    isExporting: Boolean,
    timeSec: Double,
    fps: Int,
    overGreenScreen: Boolean,
    accentPrimary: Color,
    modifier: Modifier = Modifier
) {
    val shouldPulse = isExporting || isPlaying
    val tallyAlpha = if (shouldPulse) {
        val inf = rememberInfiniteTransition(label = "cinemaTallyPulse")
        inf.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (isExporting) 520 else 900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "tallyAlpha"
        ).value
    } else {
        0.45f
    }

    val tallyColor = when {
        isExporting -> Color(0xFFFF3B30)
        isPlaying -> Color(0xFF30D158)
        else -> Color(0xFF64748B)
    }
    val tallyLabel = when {
        isExporting -> "REC"
        isPlaying -> "PLAY"
        else -> "STBY"
    }
    val bracketColor = if (overGreenScreen) Color.Black.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.24f)

    Box(modifier = modifier.fillMaxSize()) {
        // 4 subtle cinema camera L-shaped crop brackets
        Canvas(modifier = Modifier.fillMaxSize()) {
            val inset = 7.dp.toPx()
            val arm = 10.dp.toPx()
            val stroke = 1.2.dp.toPx()
            val w = size.width
            val h = size.height

            // Top-left
            drawLine(bracketColor, Offset(inset, inset), Offset(inset + arm, inset), stroke, StrokeCap.Square)
            drawLine(bracketColor, Offset(inset, inset), Offset(inset, inset + arm), stroke, StrokeCap.Square)
            // Top-right
            drawLine(bracketColor, Offset(w - inset - arm, inset), Offset(w - inset, inset), stroke, StrokeCap.Square)
            drawLine(bracketColor, Offset(w - inset, inset), Offset(w - inset, inset + arm), stroke, StrokeCap.Square)
            // Bottom-left
            drawLine(bracketColor, Offset(inset, h - inset), Offset(inset + arm, h - inset), stroke, StrokeCap.Square)
            drawLine(bracketColor, Offset(inset, h - inset - arm), Offset(inset, h - inset), stroke, StrokeCap.Square)
            // Bottom-right
            drawLine(bracketColor, Offset(w - inset - arm, h - inset), Offset(w - inset, h - inset), stroke, StrokeCap.Square)
            drawLine(bracketColor, Offset(w - inset, h - inset - arm), Offset(w - inset, h - inset), stroke, StrokeCap.Square)
        }

        // Bottom-left broadcast Tally LED pill (collision-free with TopStart warning & TopEnd audio pills!)
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 12.dp, bottom = 10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Color(0xB807090F))
                .border(0.6.dp, tallyColor.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                .padding(horizontal = 6.dp, vertical = 2.5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Canvas(modifier = Modifier.size(6.dp)) {
                val c = Offset(size.width * 0.5f, size.height * 0.5f)
                val r = size.minDimension * 0.5f
                if (shouldPulse) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(tallyColor.copy(alpha = tallyAlpha * 0.65f), Color.Transparent),
                            center = c,
                            radius = r * 1.6f
                        ),
                        radius = r * 1.6f,
                        center = c
                    )
                }
                drawCircle(tallyColor.copy(alpha = tallyAlpha), radius = r * 0.8f, center = c)
            }
            Text(
                text = tallyLabel,
                fontFamily = com.veschud.studio.ui.theme.StudioFonts.Mono,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.7.sp,
                color = if (shouldPulse) Color.White else Color(0xFF94A3B8),
                maxLines = 1,
                softWrap = false
            )
        }

        // Bottom-right SMPTE Timecode readout (MM:SS:FF)
        val safeT = timeSec.coerceAtLeast(0.0)
        val totalSecInt = floor(safeT).toInt()
        val mins = totalSecInt / 60
        val secs = totalSecInt % 60
        val frameInSec = ((safeT - totalSecInt) * fps.coerceIn(1, 120)).toInt().coerceIn(0, fps.coerceAtLeast(1) - 1)
        Text(
            text = String.format(Locale.US, "TC %02d:%02d:%02d", mins, secs, frameInSec),
            fontFamily = com.veschud.studio.ui.theme.StudioFonts.Mono,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (overGreenScreen) Color.White else accentPrimary.copy(alpha = 0.85f),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 10.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xB807090F))
                .padding(horizontal = 5.dp, vertical = 2.dp)
        )
    }
}

/**
 * Diegetic 28-Segment Hardware LED VU-Meter Bar for GPU Video/PNG Export progress.
 */
@Composable
fun SegmentedLedExportMeter(
    progressFraction: Float,
    accentPrimary: Color,
    accentSecondary: Color,
    modifier: Modifier = Modifier
) {
    val clamped = progressFraction.coerceIn(0f, 1f)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(12.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFF06080E))
            .border(0.75.dp, Color(0xFF1E293B), RoundedCornerShape(4.dp))
            .padding(horizontal = 3.dp, vertical = 2.5.dp)
    ) {
        val segments = 28
        val gap = 2.dp.toPx()
        val segW = ((size.width - gap * (segments - 1)) / segments).coerceAtLeast(2f)
        val litCount = (clamped * segments).toInt()
        val partialFrac = (clamped * segments) - litCount

        for (i in 0 until segments) {
            val x = i * (segW + gap)
            val segColor = if (i >= segments - 4) accentSecondary else accentPrimary
            val alpha = when {
                i < litCount -> 0.95f
                i == litCount && partialFrac > 0.05f -> 0.25f + 0.70f * partialFrac
                else -> 0.10f
            }
            drawRoundRect(
                color = if (alpha > 0.15f) segColor.copy(alpha = alpha) else Color(0xFF1A2332),
                topLeft = Offset(x, 0f),
                size = Size(segW, size.height),
                cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
            )
        }
    }
}
