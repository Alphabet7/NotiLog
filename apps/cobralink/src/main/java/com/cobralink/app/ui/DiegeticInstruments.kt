package com.cobralink.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cobralink.app.ble.BleConnectionState
import com.cobralink.app.ble.LinkState
import com.cobralink.app.ble.LockState
import com.cobralink.app.ui.theme.CobraColors
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Subtle machined-anodized instrument bezel modifier:
 * crisp 1px top specular highlight + hairline dark inner edge, zero heavy gradients.
 */
fun Modifier.machinedTopHighlight(
    tint: Color = Color.White,
    alpha: Float = 0.08f
): Modifier = this.drawBehind {
    val strokePx = 1.dp.toPx()
    drawLine(
        brush = Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                tint.copy(alpha = alpha),
                tint.copy(alpha = alpha * 1.4f),
                tint.copy(alpha = alpha),
                Color.Transparent
            )
        ),
        start = Offset(12.dp.toPx(), strokePx * 0.5f),
        end = Offset(size.width - 12.dp.toPx(), strokePx * 0.5f),
        strokeWidth = strokePx
    )
}

/**
 * Diegetic Castle Creations 3-LED Hardware Status Strip (Green / Amber / Red) recessed
 * into a machined dark housing. Mirrors actual Castle ESC & B-Link indicator states.
 *
 * Efficiency: Zero idle animation ticker when disconnected & not scanning!
 */
@Composable
fun CastleHardwareLedCluster(
    connState: BleConnectionState,
    lockState: LockState,
    linkState: LinkState,
    isScanning: Boolean,
    awaitingPowerCycle: Boolean,
    modifier: Modifier = Modifier
) {
    val shouldAnimate = isScanning || awaitingPowerCycle ||
        (connState != BleConnectionState.DISCONNECTED && connState != BleConnectionState.READY)

    val phase = if (shouldAnimate) {
        val inf = rememberInfiniteTransition(label = "castleLedPulse")
        inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(850, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "ledPhase"
        ).value
    } else {
        1f
    }

    // Green = Linked & Open; Amber = Scanning / Unlocking / Power-Cycle wait; Red = Locked/Error/Standby
    val greenIntensity = when {
        connState == BleConnectionState.READY && lockState == LockState.OPEN && linkState == LinkState.ESTABLISHED -> 1.0f
        connState == BleConnectionState.READY && lockState == LockState.OPEN -> 0.75f
        isScanning -> 0.15f + 0.55f * phase
        else -> 0.08f
    }
    val amberIntensity = when {
        awaitingPowerCycle -> 0.25f + 0.75f * phase
        connState == BleConnectionState.READY && lockState != LockState.OPEN -> 0.90f
        connState == BleConnectionState.CONNECTING || connState == BleConnectionState.DISCOVERING_SERVICES -> 0.30f + 0.70f * phase
        else -> 0.08f
    }
    val redIntensity = when {
        connState == BleConnectionState.DISCONNECTED && !isScanning && !awaitingPowerCycle -> 0.28f
        else -> 0.06f
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(Color(0xFF06090F))
            .border(1.dp, Color(0xFF1F2B3D), RoundedCornerShape(7.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DiegeticLedLens(color = CobraColors.CobraGreen, intensity = greenIntensity)
        DiegeticLedLens(color = CobraColors.Amber, intensity = amberIntensity)
        DiegeticLedLens(color = CobraColors.Danger, intensity = redIntensity)
    }
}

@Composable
private fun DiegeticLedLens(
    color: Color,
    intensity: Float
) {
    val clamped = intensity.coerceIn(0.05f, 1f)
    Canvas(modifier = Modifier.size(9.dp)) {
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        val r = size.minDimension * 0.5f
        // Outer recessed metallic bezel ring
        drawCircle(color = Color(0xFF1A2230), radius = r, center = center)
        // Soft phosphor bloom halo when illuminated
        if (clamped > 0.22f) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = clamped * 0.55f), Color.Transparent),
                    center = center,
                    radius = r * 1.45f
                ),
                radius = r * 1.45f,
                center = center
            )
        }
        // Core LED emitter
        drawCircle(
            color = color.copy(alpha = (0.14f + clamped * 0.86f).coerceIn(0f, 1f)),
            radius = r * 0.68f,
            center = center
        )
        // Tiny glass specular pinpoint
        drawCircle(
            color = Color.White.copy(alpha = (0.12f + clamped * 0.55f).coerceIn(0f, 0.7f)),
            radius = r * 0.22f,
            center = Offset(center.x - r * 0.18f, center.y - r * 0.18f)
        )
    }
}

/**
 * Diegetic Virtual Throttle/Brake Trigger Travel Bar beneath the Curve Editor.
 * Shows live TX Input travel vs ESC Output response on a recessed graduated hardware scale.
 */
@Composable
fun VirtualThrottleTriggerBar(
    inputFraction: Float?,
    outputFraction: Float?,
    accentColor: Color,
    axisLabel: String,
    modifier: Modifier = Modifier
) {
    val animIn by animateFloatAsState(
        targetValue = (inputFraction ?: 0f).coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 420f),
        label = "triggerIn"
    )
    val animOut by animateFloatAsState(
        targetValue = (outputFraction ?: 0f).coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 420f),
        label = "triggerOut"
    )
    val active = inputFraction != null && outputFraction != null

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "TX TRIGGER · $axisLabel",
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                color = CobraColors.TextMuted
            )
            Text(
                text = if (active) {
                    String.format(
                        Locale.US,
                        "IN %d%%  ▶  ESC %d%%",
                        (inputFraction!! * 100f).roundToInt(),
                        (outputFraction!! * 100f).roundToInt()
                    )
                } else {
                    "IDLE ──────── FULL"
                },
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (active) accentColor else CobraColors.TextMuted
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFF04070B))
                .border(0.75.dp, Color(0xFF1B2638), RoundedCornerShape(4.dp))
        ) {
            val w = size.width
            val h = size.height
            // Graduated 10% scale ticks along recessed rail
            for (i in 1..9) {
                val tx = w * (i / 10f)
                val major = i == 5
                drawLine(
                    color = Color(0xFF283548),
                    start = Offset(tx, if (major) 1.dp.toPx() else h * 0.25f),
                    end = Offset(tx, if (major) h - 1.dp.toPx() else h * 0.75f),
                    strokeWidth = if (major) 1.1.dp.toPx() else 0.7.dp.toPx()
                )
            }
            if (active) {
                // ESC Output phosphor bar fill
                val outW = (w * animOut).coerceAtLeast(2f)
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(accentColor.copy(alpha = 0.25f), accentColor.copy(alpha = 0.85f)),
                        startX = 0f,
                        endX = outW
                    ),
                    topLeft = Offset(0f, 2.dp.toPx()),
                    size = Size(outW, h - 4.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
                // Crisp white TX input cursor needle
                val inX = (w * animIn).coerceIn(2f, w - 2f)
                drawLine(
                    color = Color.White,
                    start = Offset(inX, 1.dp.toPx()),
                    end = Offset(inX, h - 1.dp.toPx()),
                    strokeWidth = 2.dp.toPx()
                )
            }
        }
    }
}

/**
 * Tasteful thermal top-edge indicator bar for Run Health Diagnosis (heatsink warning rail).
 */
@Composable
fun ThermalHeatsinkGlowBar(
    maxEscTempC: Double,
    modifier: Modifier = Modifier
) {
    val barColor = when {
        maxEscTempC >= 90.0 -> CobraColors.Danger
        maxEscTempC >= 75.0 -> CobraColors.Amber
        else -> CobraColors.CobraGreen
    }
    val fillFrac = ((maxEscTempC - 20.0) / 85.0).toFloat().coerceIn(0.08f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0xFF141C28))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fillFrac)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(barColor.copy(alpha = 0.4f), barColor)
                    )
                )
        )
    }
}
