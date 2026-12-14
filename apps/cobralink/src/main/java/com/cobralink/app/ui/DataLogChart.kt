package com.cobralink.app.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cobralink.app.decoder.ParsedLogSession
import com.cobralink.app.decoder.TelemetryPoint
import com.cobralink.app.ui.theme.CobraColors
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class TelemetryChannel(
    val shortLabel: String,
    val fullLabel: String,
    val color: Color,
    val defaultEnabled: Boolean = false
) {
    VOLTAGE("Volts", "Battery Voltage", CobraColors.ChartVoltage, true),
    CURRENT("Amps", "Current Draw", CobraColors.ChartCurrent, true),
    POWER("Watts", "Power", CobraColors.ChartPower, false),
    RPM("RPM", "Motor RPM", CobraColors.ChartRpm, true),
    ESC_TEMP("ESC °", "ESC Temp", CobraColors.ChartEscTemp, true),
    MOTOR_TEMP("Mot °", "Motor Temp", CobraColors.ChartMotorTemp, false),
    RIPPLE("Ripple", "Voltage Ripple", CobraColors.ChartRipple, false),
    BEC("BEC V", "BEC Voltage", CobraColors.ChartBec, false),
    THROTTLE("Throt", "Throttle In", CobraColors.ChartThrottle, false),
    POWER_OUT("Out %", "Motor Out %", CobraColors.ChartPowerOut, false),
    MAH("mAh", "Capacity Used", CobraColors.ChartMah, false);

    fun valueOf(p: TelemetryPoint, poleCount: Int, useFahrenheit: Boolean): Double = when (this) {
        VOLTAGE -> p.voltageV
        CURRENT -> p.currentA
        POWER -> p.powerW
        RPM -> p.mechanicalRpm(poleCount)
        ESC_TEMP -> if (useFahrenheit) p.escTempF else p.escTempC
        MOTOR_TEMP -> if (useFahrenheit) p.motorTempF else p.motorTempC
        RIPPLE -> p.rippleV
        BEC -> p.becVoltageV
        THROTTLE -> p.throttleMs
        POWER_OUT -> p.powerOutPct
        MAH -> p.cumulativeMah
    }

    fun unit(useFahrenheit: Boolean): String = when (this) {
        VOLTAGE -> "V"
        CURRENT -> "A"
        POWER -> "W"
        RPM -> "RPM"
        ESC_TEMP -> if (useFahrenheit) "°F" else "°C"
        MOTOR_TEMP -> if (useFahrenheit) "°F" else "°C"
        RIPPLE -> "V"
        BEC -> "V"
        THROTTLE -> "ms"
        POWER_OUT -> "%"
        MAH -> "mAh"
    }

    fun formatValue(v: Double, useFahrenheit: Boolean): String = when (this) {
        RPM -> String.format(Locale.US, "%.0f", v)
        POWER -> String.format(Locale.US, "%.0fW", v)
        VOLTAGE, RIPPLE, BEC -> String.format(Locale.US, "%.2fV", v)
        CURRENT -> String.format(Locale.US, "%.1fA", v)
        ESC_TEMP, MOTOR_TEMP -> String.format(Locale.US, "%.1f%s", v, unit(useFahrenheit))
        THROTTLE -> String.format(Locale.US, "%.2fms", v)
        POWER_OUT -> String.format(Locale.US, "%.0f%%", v)
        MAH -> String.format(Locale.US, "%.0fmAh", v)
    }
}

/**
 * Density-scaled native Compose Canvas multi-channel telemetry chart with:
 * - Pinch-to-zoom & horizontal pan + double-tap reset
 * - Tap/drag crosshair scrubber with scrollable live telemetry HUD
 * - Optional Run B dashed ghost overlay on shared Y-axis bounds for run-vs-run comparison
 */
@Composable
fun InteractiveTelemetryChart(
    session: ParsedLogSession,
    enabledChannels: Set<TelemetryChannel>,
    poleCount: Int,
    useFahrenheit: Boolean,
    compareSession: ParsedLogSession? = null,
    jumpToIdx: Int = -1,
    jumpToken: Int = 0,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val points = session.points
    var zoom by remember(session.id) { mutableFloatStateOf(1f) }
    var panFraction by remember(session.id) { mutableFloatStateOf(0f) }
    var selectedIdx by remember(session.id) { mutableIntStateOf(-1) }

    LaunchedEffect(jumpToken) {
        if (jumpToken > 0 && jumpToIdx in points.indices) {
            selectedIdx = jumpToIdx
            if (zoom > 1.05f && points.size > 2) {
                val vis = max(2, (points.size / zoom).roundToInt().coerceAtMost(points.size))
                val maxS = max(1, points.size - vis)
                val targetStart = (jumpToIdx - vis / 2).coerceIn(0, maxS)
                panFraction = (targetStart.toFloat() / maxS.toFloat()).coerceIn(0f, 1f)
            }
        }
    }

    val totalCount = points.size
    val visibleCount = max(2, (totalCount / zoom).roundToInt().coerceAtMost(totalCount))
    val maxStart = max(0, totalCount - visibleCount)
    val startIdx = (panFraction * maxStart).roundToInt().coerceIn(0, maxStart)
    val endIdx = (startIdx + visibleCount - 1).coerceIn(startIdx, max(0, totalCount - 1))

    // Shared min/max Y bounds across Run A and optional Run B so overlay comparison is apples-to-apples
    val channelBounds = remember(session.id, compareSession?.id, poleCount, useFahrenheit) {
        TelemetryChannel.entries.associateWith { ch ->
            val stA = session.stats { ch.valueOf(it, poleCount, useFahrenheit) }
            val stB = compareSession?.takeIf { it.points.isNotEmpty() }
                ?.stats { ch.valueOf(it, poleCount, useFahrenheit) }
            val rawMin = if (stB != null) min(stA.min, stB.min) else stA.min
            val rawMax = if (stB != null) max(stA.max, stB.max) else stA.max
            val pad = max(0.05, (rawMax - rawMin) * 0.08)
            val lo = max(0.0, rawMin - pad)
            val hi = max(lo + 0.1, rawMax + pad)
            lo to hi
        }
    }

    val labelColor = CobraColors.TextSecondary
    val chartBgColor = CobraColors.SurfaceDeep
    val chartGridColor = CobraColors.ChartGrid
    val crosshairColor = CobraColors.TextPrimary.copy(alpha = 0.65f)
    val timeLabelPaint = remember(density, labelColor) {
        Paint().apply {
            isAntiAlias = true
            color = labelColor.toArgb()
            textSize = with(density) { 9.5.sp.toPx() }
            typeface = Typeface.MONOSPACE
        }
    }
    // Pre-allocated Path & Stroke objects to keep pinch-zoom and scrubbing zero-allocation at 120fps
    val reusablePath = remember { Path() }
    val mainStrokeStyle = remember(density) {
        Stroke(width = with(density) { 2.0.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val compareStrokeStyle = remember(density) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(with(density) { 6.dp.toPx() }, with(density) { 4.dp.toPx() }))
        Stroke(width = with(density) { 1.4.dp.toPx() }, cap = StrokeCap.Round, pathEffect = dash)
    }
    val crosshairDash = remember(density) {
        PathEffect.dashPathEffect(floatArrayOf(with(density) { 5.dp.toPx() }, with(density) { 4.dp.toPx() }))
    }

    // Helper: compute normalized height (0..1) of the lead active channel at [index] for adaptive graph haptics
    fun emitGraphHapticForIndex(index: Int) {
        if (index !in points.indices || enabledChannels.isEmpty()) return
        val leadCh = listOf(
            TelemetryChannel.CURRENT,
            TelemetryChannel.POWER,
            TelemetryChannel.RPM,
            TelemetryChannel.ESC_TEMP,
            TelemetryChannel.VOLTAGE,
            TelemetryChannel.RIPPLE
        ).firstOrNull { it in enabledChannels } ?: enabledChannels.first()
        val (lo, hi) = channelBounds[leadCh] ?: (0.0 to 1.0)
        val range = max(0.0001, hi - lo)
        val normY = ((leadCh.valueOf(points[index], poleCount, useFahrenheit) - lo) / range)
            .toFloat()
            .coerceIn(0f, 1f)
        CobraHaptics.graphFeel(view, normY)
    }

    val activePoint = if (selectedIdx in points.indices) points[selectedIdx] else null

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(chartBgColor)
            .machinedTopHighlight(tint = CobraColors.CobraGreen, alpha = 0.16f)
            .border(1.dp, CobraColors.Border, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        // Live crosshair / window header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (activePoint != null) {
                    String.format(Locale.US, "T = %.2fs (#%d)", activePoint.timeSec, selectedIdx + 1)
                } else {
                    String.format(
                        Locale.US,
                        "%.1fs – %.1fs (%.1fx)",
                        points.getOrNull(startIdx)?.timeSec ?: 0.0,
                        points.getOrNull(endIdx)?.timeSec ?: 0.0,
                        zoom
                    )
                },
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = if (activePoint != null) CobraColors.CobraGreen else CobraColors.TextSecondary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (compareSession != null) "Solid: Run A · Dashed: Run B" else "Tap scrub · Pinch zoom · 2x reset",
                fontSize = 11.sp,
                color = CobraColors.TextMuted
            )
        }

        if (activePoint != null) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                enabledChannels.forEach { ch ->
                    val v = ch.valueOf(activePoint, poleCount, useFahrenheit)
                    Text(
                        text = "${ch.shortLabel} ${ch.formatValue(v, useFahrenheit)}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = ch.color
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(226.dp)
                .pointerInput(session.id, totalCount, enabledChannels, poleCount, useFahrenheit) {
                    detectTapGestures(
                        onDoubleTap = {
                            CobraHaptics.reject(view)
                            zoom = 1f
                            panFraction = 0f
                            selectedIdx = -1
                        },
                        onTap = { offset ->
                            if (totalCount > 1 && size.width > 0) {
                                val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val vis = max(2, (totalCount / zoom).roundToInt().coerceAtMost(totalCount))
                                val mStart = max(0, totalCount - vis)
                                val sIdx = (panFraction * mStart).roundToInt().coerceIn(0, mStart)
                                val nextIdx = (sIdx + (frac * (vis - 1)).roundToInt()).coerceIn(0, totalCount - 1)
                                selectedIdx = nextIdx
                                emitGraphHapticForIndex(nextIdx)
                            }
                        }
                    )
                }
                .pointerInput(session.id, totalCount, enabledChannels, poleCount, useFahrenheit) {
                    val slop = viewConfiguration.touchSlop
                    var lastZoomStep = -1
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (totalCount <= 2) return@awaitEachGesture

                        val startPos = down.position
                        var mode = 0 // 0 = undecided, 1 = horizontal scrub/pan, 2 = pinch zoom
                        while (true) {
                            val event = awaitPointerEvent()
                            val activePointers = event.changes.count { it.pressed }
                            if (activePointers == 0) break

                            if (activePointers >= 2) {
                                mode = 2
                            } else if (mode == 0) {
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                val dx = change.position.x - startPos.x
                                val dy = change.position.y - startPos.y
                                if (kotlin.math.hypot(dx, dy) > slop) {
                                    if (kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.15f) {
                                        // Vertical drag over telemetry chart -> pass through to parent LazyColumn!
                                        return@awaitEachGesture
                                    } else {
                                        mode = 1
                                    }
                                } else {
                                    continue
                                }
                            }

                            if (mode == 2) {
                                val gestureZoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                if (gestureZoom != 1f) {
                                    val maxZoom = max(1f, totalCount / 15f)
                                    zoom = (zoom * gestureZoom).coerceIn(1f, maxZoom)
                                    val zNorm = ((zoom - 1f) / max(0.5f, maxZoom - 1f)).coerceIn(0f, 1f)
                                    val zStep = (zNorm * 16f).roundToInt()
                                    if (zStep != lastZoomStep) {
                                        lastZoomStep = zStep
                                        CobraHaptics.sliderDetent(view, zNorm)
                                    }
                                }
                                if (zoom > 1.01f && size.width > 0) {
                                    val deltaFrac = -pan.x / size.width.toFloat() / zoom
                                    panFraction = (panFraction + deltaFrac).coerceIn(0f, 1f)
                                }
                                event.changes.forEach { it.consume() }
                            } else if (mode == 1) {
                                val pan = event.calculatePan()
                                val centroid = event.calculateCentroid(useCurrent = true)
                                if (zoom > 1.01f && size.width > 0) {
                                    val deltaFrac = -pan.x / size.width.toFloat() / zoom
                                    panFraction = (panFraction + deltaFrac).coerceIn(0f, 1f)
                                } else if (size.width > 0 && centroid != Offset.Unspecified) {
                                    val frac = (centroid.x / size.width.toFloat()).coerceIn(0f, 1f)
                                    val nextIdx = (frac * (totalCount - 1)).roundToInt().coerceIn(0, totalCount - 1)
                                    if (nextIdx != selectedIdx) {
                                        selectedIdx = nextIdx
                                        emitGraphHapticForIndex(nextIdx)
                                    }
                                }
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val topPad = 6.dp.toPx()
                val bottomPad = 18.dp.toPx()
                val plotH = max(1f, h - topPad - bottomPad)
                val gridStroke = 0.8.dp.toPx()
                val dotOuter = 5.5.dp.toPx()
                val dotInner = 3.8.dp.toPx()

                // Telemetry grid
                val gridColor = chartGridColor
                for (g in 0..4) {
                    val y = topPad + plotH * (g / 4f)
                    drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = gridStroke)
                }
                for (g in 1..3) {
                    val x = w * (g / 4f)
                    drawLine(gridColor.copy(alpha = 0.65f), Offset(x, topPad), Offset(x, topPad + plotH), strokeWidth = gridStroke)
                }

                // Bottom X time labels
                if (totalCount >= 2) {
                    val tStart = points[startIdx].timeSec
                    val tEnd = points[endIdx].timeSec
                    val tMid = (tStart + tEnd) * 0.5
                    val labelY = topPad + plotH + 13.dp.toPx()
                    timeLabelPaint.textAlign = Paint.Align.LEFT
                    drawContext.canvas.nativeCanvas.drawText(String.format(Locale.US, "%.1fs", tStart), 2f, labelY, timeLabelPaint)
                    timeLabelPaint.textAlign = Paint.Align.CENTER
                    drawContext.canvas.nativeCanvas.drawText(String.format(Locale.US, "%.1fs", tMid), w / 2f, labelY, timeLabelPaint)
                    timeLabelPaint.textAlign = Paint.Align.RIGHT
                    drawContext.canvas.nativeCanvas.drawText(String.format(Locale.US, "%.1fs", tEnd), w - 2f, labelY, timeLabelPaint)
                }

                if (totalCount < 2 || enabledChannels.isEmpty()) return@Canvas

                // Optional Run B dashed ghost overlay (aligned across visible window fraction)
                val cmpPoints = compareSession?.points
                if (cmpPoints != null && cmpPoints.size >= 2) {
                    val cmpTotal = cmpPoints.size
                    val cmpVis = max(2, (cmpTotal / zoom).roundToInt().coerceAtMost(cmpTotal))
                    val cmpMaxStart = max(0, cmpTotal - cmpVis)
                    val cmpStart = (panFraction * cmpMaxStart).roundToInt().coerceIn(0, cmpMaxStart)
                    val cmpEnd = (cmpStart + cmpVis - 1).coerceIn(cmpStart, cmpTotal - 1)
                    val cmpSpan = max(1, cmpEnd - cmpStart)
                    val cmpStride = max(1, cmpSpan / max(120, (w / 2.0f).toInt()))

                    for (ch in enabledChannels) {
                        val (lo, hi) = channelBounds[ch] ?: (0.0 to 1.0)
                        val range = max(0.0001, hi - lo)
                        reusablePath.reset()
                        var first = true
                        var idx = cmpStart
                        while (idx <= cmpEnd) {
                            val p = cmpPoints[idx]
                            val x = ((idx - cmpStart).toFloat() / cmpSpan.toFloat()) * w
                            val normY = ((ch.valueOf(p, poleCount, useFahrenheit) - lo) / range)
                                .toFloat()
                                .coerceIn(0f, 1f)
                            val y = topPad + plotH * (1f - normY)
                            if (first) {
                                reusablePath.moveTo(x, y)
                                first = false
                            } else {
                                reusablePath.lineTo(x, y)
                            }
                            idx = if (idx < cmpEnd && idx + cmpStride > cmpEnd) cmpEnd else idx + cmpStride
                        }
                        drawPath(
                            path = reusablePath,
                            color = ch.color.copy(alpha = 0.48f),
                            style = compareStrokeStyle
                        )
                    }
                }

                // Primary Run A traces
                val span = max(1, endIdx - startIdx)
                val maxVertices = max(120, (w / 1.5f).toInt())
                val stride = max(1, span / maxVertices)

                for (ch in enabledChannels) {
                    val (lo, hi) = channelBounds[ch] ?: (0.0 to 1.0)
                    val range = max(0.0001, hi - lo)
                    reusablePath.reset()
                    var first = true
                    var idx = startIdx
                    while (idx <= endIdx) {
                        val p = points[idx]
                        val x = ((idx - startIdx).toFloat() / span.toFloat()) * w
                        val normY = ((ch.valueOf(p, poleCount, useFahrenheit) - lo) / range)
                            .toFloat()
                            .coerceIn(0f, 1f)
                        val y = topPad + plotH * (1f - normY)
                        if (first) {
                            reusablePath.moveTo(x, y)
                            first = false
                        } else {
                            reusablePath.lineTo(x, y)
                        }
                        idx = if (idx < endIdx && idx + stride > endIdx) endIdx else idx + stride
                    }
                    drawPath(
                        path = reusablePath,
                        color = ch.color,
                        style = mainStrokeStyle
                    )
                }

                // Crosshair cursor
                if (selectedIdx in startIdx..endIdx) {
                    val cx = ((selectedIdx - startIdx).toFloat() / span.toFloat()) * w
                    drawLine(
                        color = crosshairColor,
                        start = Offset(cx, topPad),
                        end = Offset(cx, topPad + plotH),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = crosshairDash
                    )
                    val p = points[selectedIdx]
                    for (ch in enabledChannels) {
                        val (lo, hi) = channelBounds[ch] ?: (0.0 to 1.0)
                        val normY = ((ch.valueOf(p, poleCount, useFahrenheit) - lo) / max(0.0001, hi - lo))
                            .toFloat()
                            .coerceIn(0f, 1f)
                        val cy = topPad + plotH * (1f - normY)
                        drawCircle(color = chartBgColor, radius = dotOuter, center = Offset(cx, cy))
                        drawCircle(color = ch.color, radius = dotInner, center = Offset(cx, cy))
                    }
                }
            }
        }
    }
}
