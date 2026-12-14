package com.cobralink.app.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cobralink.app.ble.BleConnectionState
import com.cobralink.app.decoder.CobraCurveCodec
import com.cobralink.app.decoder.CobraCurveKind
import com.cobralink.app.decoder.CurveControlPoint
import com.cobralink.app.decoder.CurveDiffSummary
import com.cobralink.app.decoder.CurveInterpolation
import com.cobralink.app.decoder.CurvePreset
import com.cobralink.app.ui.theme.CobraColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private fun curveAccentColor(kind: CobraCurveKind): Color = when (kind) {
    CobraCurveKind.FORWARD -> CobraColors.CobraGreen
    CobraCurveKind.BRAKE -> CobraColors.InfoBlue
    CobraCurveKind.REVERSE -> CobraColors.Danger
}

@Composable
fun CurvesScreen(viewModel: CobraLinkViewModel) {
    val connState by viewModel.connectionState.collectAsState()
    val isBusy by viewModel.isBusy.collectAsState()
    val view = LocalView.current
    val busyMsg by viewModel.busyMessage.collectAsState()
    val baselineBytes by viewModel.baselineCurveBytes.collectAsState()
    val draftBytes by viewModel.draftCurveBytes.collectAsState()
    val controlPointsMap by viewModel.curveControlPoints.collectAsState()
    val interpMap by viewModel.curveInterpolation.collectAsState()
    val pendingDiffs by viewModel.pendingCurveDiffs.collectAsState()
    val isPreview by viewModel.isCurvesPreviewMode.collectAsState()
    val transferFrac by viewModel.curveTransferFraction.collectAsState()
    val curveError by viewModel.curveErrorMessage.collectAsState()
    val matched by viewModel.matchedController.collectAsState()
    val writeBlocked by viewModel.writeBlockedReason.collectAsState()
    val swipeLock = LocalPagerSwipeLock.current

    var selectedKind by remember { mutableStateOf(CobraCurveKind.FORWARD) }
    var selectedPointIdx by remember(selectedKind) { mutableIntStateOf(-1) }
    var showConfirmWrite by remember { mutableStateOf(false) }
    var isGraphTouching by remember { mutableStateOf(false) }
    var expoSliderVal by remember(selectedKind) { mutableFloatStateOf(0f) }

    val activeAccent = curveAccentColor(selectedKind)
    val activeInterp = interpMap[selectedKind] ?: CurveInterpolation.SMOOTH_SPLINE
    val activePoints = controlPointsMap[selectedKind] ?: listOf(
        CurveControlPoint(0f, 0f),
        CurveControlPoint(1f, 1f)
    )

    val baselineSamples = remember(baselineBytes, selectedKind) {
        CobraCurveCodec.decodeAllCurvesOrNull(baselineBytes)?.get(selectedKind)
    }
    val draftSamples = remember(draftBytes, selectedKind) {
        CobraCurveCodec.decodeAllCurvesOrNull(draftBytes)?.get(selectedKind)
    }

    val safeSelectedIdx = if (selectedPointIdx in activePoints.indices) selectedPointIdx else -1
    val scrollState = rememberScrollState()

    // Back: deselect the active point first; the app-level handler then returns to the Connect tab.
    val pageActive = LocalPageBackEnabled.current
    androidx.activity.compose.BackHandler(enabled = pageActive && safeSelectedIdx >= 0) { selectedPointIdx = -1 }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CobraColors.Background)
    ) {
        // Constant bottom padding + scroll locked while finger is inside the curve plot => ZERO vertical jump!
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState, enabled = !isGraphTouching)
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header with fixed top Apply Curves button (lights up green when edited — never covers the graph!)
            val hasCurveEdits = pendingDiffs.isNotEmpty()
            val canApplyCurves = hasCurveEdits && !isBusy && !isPreview && connState == BleConnectionState.READY && writeBlocked == null
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Curves",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = CobraColors.TextPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = when {
                            hasCurveEdits && isPreview -> "${pendingDiffs.size} edited (preview)"
                            hasCurveEdits -> "${pendingDiffs.size} curve${if (pendingDiffs.size == 1) "" else "s"} modified"
                            isPreview -> "Preview mode"
                            draftBytes != null -> "1536B table loaded"
                            else -> "Not loaded"
                        },
                        fontSize = 12.sp,
                        color = if (hasCurveEdits) CobraColors.CobraGreen else CobraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (hasCurveEdits) {
                    IconButton(
                        onClick = {
                            CobraHaptics.reject(view)
                            selectedPointIdx = -1
                            expoSliderVal = 0f
                            viewModel.discardAllCurveChanges()
                        },
                        enabled = !isBusy,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            Icons.Default.RestartAlt,
                            contentDescription = "Discard all curve edits",
                            tint = CobraColors.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                if (draftBytes != null) {
                    Button(
                        onClick = {
                            CobraHaptics.confirm(view)
                            showConfirmWrite = true
                        },
                        enabled = canApplyCurves,
                        modifier = Modifier.heightIn(min = 38.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CobraColors.CobraGreen,
                            contentColor = CobraColors.OnPrimary,
                            disabledContainerColor = if (hasCurveEdits) CobraColors.SurfaceHighlight else CobraColors.SurfaceVariant,
                            disabledContentColor = if (hasCurveEdits) CobraColors.TextSecondary else CobraColors.TextMuted
                        )
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (hasCurveEdits) "Apply (${pendingDiffs.size})" else "Apply",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                    }
                }

                IconButton(
                    onClick = { viewModel.readCurvesFromEsc() },
                    enabled = connState == BleConnectionState.READY && !isBusy,
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = "Read Curves from ESC",
                        tint = if (connState == BleConnectionState.READY) CobraColors.CobraGreen else CobraColors.TextMuted,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            // Active Transfer Progress Bar
            EscSafetyPanel(viewModel, showBlocked = draftBytes != null && !isPreview)

            if (isBusy && (busyMsg != null || transferFrac != null)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CobraColors.CobraGreenDark.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .border(1.dp, CobraColors.CobraGreen.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp,
                                color = CobraColors.CobraGreen
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = busyMsg ?: "Transferring curve table…",
                                color = CobraColors.CobraGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                        if (transferFrac != null) {
                            Text(
                                text = "${(transferFrac!! * 100f).roundToInt()}%",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = CobraColors.CobraGreen
                            )
                        }
                    }
                    if (transferFrac != null) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { transferFrac!! },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = CobraColors.CobraGreen,
                            trackColor = CobraColors.SurfaceVariant
                        )
                    }
                }
            }

            if (curveError != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CobraColors.DangerDark.copy(alpha = 0.75f), RoundedCornerShape(10.dp))
                        .border(1.dp, CobraColors.Danger.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = curveError!!,
                        color = CobraColors.Danger,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 17.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (connState == BleConnectionState.READY && !isBusy) {
                            OutlinedButton(
                                onClick = {
                                    CobraHaptics.click(view)
                                    viewModel.readCurvesFromEsc()
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text("Retry Read", color = CobraColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        TextButton(onClick = { viewModel.dismissCurveError() }) {
                            Text("Dismiss", color = CobraColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }

            if (draftBytes == null || draftSamples == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CobraColors.Surface, RoundedCornerShape(14.dp))
                        .border(1.dp, CobraColors.Border, RoundedCornerShape(14.dp))
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.Timeline,
                        contentDescription = null,
                        tint = CobraColors.CobraGreen,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "No Curve Table Loaded",
                        color = CobraColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Reads all 3 Cobra 5HV 16-bit curves (Forward, Brake & Reverse · 1,536 B) over High-Priority BLE.",
                        color = CobraColors.TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(14.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Button(
                            onClick = {
                                CobraHaptics.click(view)
                                viewModel.readCurvesFromEsc()
                            },
                            enabled = connState == BleConnectionState.READY && !isBusy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CobraColors.CobraGreen,
                                contentColor = CobraColors.OnPrimary
                            )
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Read ESC Curves", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                CobraHaptics.click(view)
                                viewModel.loadDemoLinearCurves()
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Preview Editor", color = CobraColors.InfoBlue, fontSize = 14.sp)
                        }
                    }
                }
            } else {

            // Segmented Curve Switcher (Forward / Brake / Reverse)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CobraColors.Surface, RoundedCornerShape(12.dp))
                    .border(1.dp, CobraColors.Border, RoundedCornerShape(12.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (kind in CobraCurveKind.entries) {
                    val isSelected = kind == selectedKind
                    val accent = curveAccentColor(kind)
                    val hasEdit = pendingDiffs.any { it.kind == kind }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (isSelected) accent.copy(alpha = 0.22f) else Color.Transparent)
                            .border(
                                width = if (isSelected) 1.dp else 0.dp,
                                color = if (isSelected) accent.copy(alpha = 0.75f) else Color.Transparent,
                                shape = RoundedCornerShape(9.dp)
                            )
                            .springClickable(pressedScale = 0.94f) {
                                CobraHaptics.tick(view)
                                selectedKind = kind
                                selectedPointIdx = -1
                                viewModel.logUiAction("CURVE", "Switched curve tab to ${kind.shortLabel}")
                            }
                            .padding(vertical = 11.dp, horizontal = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(accent)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = kind.shortLabel,
                            color = if (isSelected) accent else CobraColors.TextSecondary,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (hasEdit) {
                            Spacer(Modifier.width(4.dp))
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(CobraColors.Amber)
                            )
                        }
                    }
                }
            }

            // Zero-Jump Touch-Locked Pro Curve Canvas
            InteractiveCurveCanvas(
                kind = selectedKind,
                accentColor = activeAccent,
                draftSamples = draftSamples ?: IntArray(256) { (it / 255.0 * 65535).roundToInt() },
                baselineSamples = baselineSamples,
                controlPoints = activePoints,
                selectedPointIdx = safeSelectedIdx,
                enabled = !isBusy,
                onTouchStateChanged = { touching ->
                    isGraphTouching = touching
                    swipeLock.value = touching
                },
                onSelectPoint = { selectedPointIdx = it },
                onPointsChanged = { newPts, newSelIdx ->
                    selectedPointIdx = newSelIdx
                    viewModel.updateCurveControlPoints(selectedKind, newPts)
                }
            )

            // FIXED-HEIGHT Precision Nudge Bar (ALWAYS visible => ZERO vertical layout jumping!)
            val selPt = activePoints.getOrNull(safeSelectedIdx)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .background(CobraColors.Surface, RoundedCornerShape(12.dp))
                    .border(
                        1.dp,
                        if (selPt != null) activeAccent.copy(alpha = 0.5f) else CobraColors.Border,
                        RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selPt != null) {
                    val isEndpoint = safeSelectedIdx == 0 || safeSelectedIdx == activePoints.lastIndex
                    val xPct = (selPt.x * 100f).roundToInt()
                    val yPct = (selPt.y * 100f).roundToInt()

                    fun nudgePoint(dxPct: Int, dyPct: Int) {
                        val updated = activePoints.toMutableList()
                        val newX = if (isEndpoint) {
                            selPt.x
                        } else {
                            val minX = (activePoints[safeSelectedIdx - 1].x + 0.03f).coerceAtMost(0.96f)
                            val maxX = (activePoints[safeSelectedIdx + 1].x - 0.03f).coerceAtLeast(minX)
                            ((xPct + dxPct) / 100f).coerceIn(minX, maxX)
                        }
                        val newY = ((yPct + dyPct) / 100f).coerceIn(0f, 1f)
                        updated[safeSelectedIdx] = CurveControlPoint(newX, newY)
                        viewModel.updateCurveControlPoints(selectedKind, updated)
                    }

                    Text(
                        text = "PT ${safeSelectedIdx + 1}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = activeAccent
                    )
                    NudgeStepper(
                        label = "In",
                        valueText = "$xPct%",
                        enabled = !isBusy && !isEndpoint,
                        onMinus = { CobraHaptics.sliderDetent(view, (xPct / 100f)); nudgePoint(-1, 0) },
                        onPlus = { CobraHaptics.sliderDetent(view, (xPct / 100f)); nudgePoint(1, 0) }
                    )
                    NudgeStepper(
                        label = "Out",
                        valueText = "$yPct%",
                        enabled = !isBusy,
                        onMinus = { CobraHaptics.sliderDetent(view, (yPct / 100f)); nudgePoint(0, -1) },
                        onPlus = { CobraHaptics.sliderDetent(view, (yPct / 100f)); nudgePoint(0, 1) }
                    )
                    if (!isEndpoint) {
                        IconButton(
                            onClick = {
                                CobraHaptics.reject(view)
                                val next = activePoints.toMutableList().apply { removeAt(safeSelectedIdx) }
                                selectedPointIdx = -1
                                viewModel.updateCurveControlPoints(selectedKind, next)
                                viewModel.logUiAction("CURVE", "Removed point #${safeSelectedIdx + 1} on ${selectedKind.shortLabel}")
                            },
                            enabled = !isBusy,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "Remove point",
                                tint = CobraColors.Danger,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        Spacer(Modifier.width(8.dp))
                    }
                } else {
                    Text(
                        text = "Drag any dot or touch inside the graph to add & position a point smoothly",
                        fontSize = 12.sp,
                        color = CobraColors.TextSecondary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center
                    )
                }
            }

            // 1-Finger Quick Expo Slider + Mode + Presets Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CobraColors.Surface, RoundedCornerShape(12.dp))
                    .border(1.dp, CobraColors.Border, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Quick Expo Slider
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "QUICK EXPO",
                            color = CobraColors.TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.7.sp
                        )
                        val expoPct = (expoSliderVal * 100f).roundToInt()
                        Text(
                            text = when {
                                expoPct < -2 -> "${expoPct}% (Softer)"
                                expoPct > 2 -> "+${expoPct}% (Punchier)"
                                else -> "0% (Linear)"
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = activeAccent
                        )
                    }
                    Slider(
                        value = expoSliderVal,
                        onValueChange = { v ->
                            val snapped = (v * 20f).roundToInt() / 20f // 5% steps
                            if (snapped != expoSliderVal) {
                                // Progressive intensity: whisper-soft at 0% linear, crisper toward ±80%
                                val intensity = (kotlin.math.abs(snapped) / 0.80f).coerceIn(0f, 1f)
                                CobraHaptics.sliderDetent(view, intensity)
                                expoSliderVal = snapped
                                selectedPointIdx = -1
                                viewModel.applyCurveExpo(selectedKind, snapped)
                            }
                        },
                        valueRange = -0.80f..0.80f,
                        enabled = !isBusy,
                        colors = SliderDefaults.colors(
                            thumbColor = activeAccent,
                            activeTrackColor = activeAccent,
                            inactiveTrackColor = CobraColors.SurfaceVariant
                        )
                    )
                }

                // Mode + Revert Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "MODE",
                            color = CobraColors.TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp
                        )
                        for (mode in CurveInterpolation.entries) {
                            val sel = activeInterp == mode
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) activeAccent.copy(alpha = 0.22f) else CobraColors.SurfaceVariant)
                                    .border(
                                        1.dp,
                                        if (sel) activeAccent else CobraColors.Border,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        CobraHaptics.tick(view)
                                        viewModel.setCurveInterpolation(selectedKind, mode)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = mode.label,
                                    fontSize = 13.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                    color = if (sel) activeAccent else CobraColors.TextSecondary
                                )
                            }
                        }
                    }

                    val curveModified = pendingDiffs.any { it.kind == selectedKind }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (curveModified) CobraColors.AmberDark.copy(alpha = 0.7f) else Color.Transparent)
                            .clickable(enabled = !isBusy && curveModified) {
                                selectedPointIdx = -1
                                expoSliderVal = 0f
                                viewModel.resetCurveToBaseline(selectedKind)
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.RestartAlt,
                            contentDescription = "Revert",
                            tint = if (curveModified) CobraColors.Amber else CobraColors.TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Revert",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (curveModified) CobraColors.Amber else CobraColors.TextMuted
                        )
                    }
                }

                // Quick Presets Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "PRESETS",
                        color = CobraColors.TextMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                    for (preset in CurvePreset.entries) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(CobraColors.SurfaceVariant)
                                .border(1.dp, CobraColors.Border, RoundedCornerShape(8.dp))
                                .springClickable(enabled = !isBusy, pressedScale = 0.93f) {
                                    CobraHaptics.tick(view)
                                    selectedPointIdx = -1
                                    expoSliderVal = 0f
                                    viewModel.applyCurvePreset(selectedKind, preset)
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = preset.label,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = CobraColors.TextPrimary
                            )
                        }
                    }
                }
            }
            } // End of else (draftBytes != null)
            // End of scrollable curve editor content
        }
    }

    if (showConfirmWrite && pendingDiffs.isNotEmpty()) {
        CurveWriteConfirmDialog(
            controllerName = matched?.controller?.name ?: "Cobra 5HV",
            diffs = pendingDiffs,
            onDismiss = { showConfirmWrite = false },
            onConfirm = {
                showConfirmWrite = false
                viewModel.commitStagedCurvesToEsc()
            }
        )
    }
}

@Composable
private fun NudgeStepper(
    label: String,
    valueText: String,
    enabled: Boolean,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, fontSize = 12.sp, color = CobraColors.TextMuted, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        Box(
            modifier = Modifier
                .size(29.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(if (enabled) CobraColors.SurfaceVariant else CobraColors.Surface)
                .border(1.dp, CobraColors.Border, RoundedCornerShape(7.dp))
                .springClickable(enabled = enabled, pressedScale = 0.88f) { onMinus() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Remove,
                contentDescription = "Decrease $label",
                tint = if (enabled) CobraColors.TextPrimary else CobraColors.TextMuted,
                modifier = Modifier.size(15.dp)
            )
        }
        Text(
            text = valueText,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = if (enabled) CobraColors.TextPrimary else CobraColors.TextSecondary,
            modifier = Modifier.width(34.dp),
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false
        )
        Box(
            modifier = Modifier
                .size(29.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(if (enabled) CobraColors.SurfaceVariant else CobraColors.Surface)
                .border(1.dp, CobraColors.Border, RoundedCornerShape(7.dp))
                .springClickable(enabled = enabled, pressedScale = 0.88f) { onPlus() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Add,
                contentDescription = "Increase $label",
                tint = if (enabled) CobraColors.TextPrimary else CobraColors.TextMuted,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun InteractiveCurveCanvas(
    kind: CobraCurveKind,
    accentColor: Color,
    draftSamples: IntArray,
    baselineSamples: IntArray?,
    controlPoints: List<CurveControlPoint>,
    selectedPointIdx: Int,
    enabled: Boolean,
    onTouchStateChanged: (Boolean) -> Unit,
    onSelectPoint: (Int) -> Unit,
    onPointsChanged: (List<CurveControlPoint>, Int) -> Unit
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val latestPoints by rememberUpdatedState(controlPoints)
    val latestSelectedIdx by rememberUpdatedState(selectedPointIdx)
    val latestEnabled by rememberUpdatedState(enabled)
    var isDragging by remember(kind) { mutableStateOf(false) }

    val padLeftPx = with(density) { 38.dp.toPx() }
    val padRightPx = with(density) { 16.dp.toPx() }
    val padTopPx = with(density) { 16.dp.toPx() }
    val padBottomPx = with(density) { 26.dp.toPx() }
    val hitRadiusPx = with(density) { 42.dp.toPx() }

    val axisColor = CobraColors.TextSecondary
    val calloutTextColor = CobraColors.TextPrimary
    val plotBgColor = CobraColors.SurfaceDeep
    val plotGridColor = CobraColors.ChartGrid
    val calloutBgColor = CobraColors.Surface.copy(alpha = 0.94f)
    val axisPaint = remember(density, axisColor) {
        Paint().apply {
            isAntiAlias = true
            color = axisColor.toArgb()
            textSize = with(density) { 10.5.sp.toPx() }
            typeface = Typeface.MONOSPACE
        }
    }
    val calloutPaint = remember(density, calloutTextColor) {
        Paint().apply {
            isAntiAlias = true
            color = calloutTextColor.toArgb()
            textSize = with(density) { 12.sp.toPx() }
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
    }

    val selPt = controlPoints.getOrNull(selectedPointIdx)
    // Pre-allocated Path & Stroke objects for zero-allocation 120fps oscilloscope curve rendering
    val basePath = remember { Path() }
    val curvePath = remember { Path() }
    val fillPath = remember { Path() }
    val diagDash = remember(density) {
        PathEffect.dashPathEffect(floatArrayOf(with(density) { 6.dp.toPx() }, with(density) { 6.dp.toPx() }))
    }
    val baseStrokeStyle = remember(density) {
        Stroke(
            width = with(density) { 1.6.dp.toPx() },
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(with(density) { 6.dp.toPx() }, with(density) { 5.dp.toPx() }))
        )
    }
    val phosphorGlowStyle = remember(density) {
        Stroke(width = with(density) { 7.5.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }
    val activeCurveStyle = remember(density) {
        Stroke(width = with(density) { 3.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(plotBgColor)
            .machinedTopHighlight(tint = accentColor, alpha = if (isDragging) 0.42f else 0.14f)
            .border(1.2.dp, if (isDragging) accentColor else CobraColors.Border, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (selPt != null) {
                    String.format(
                        Locale.US,
                        "Pt #%d  In %d%% → Out %d%%",
                        selectedPointIdx + 1,
                        (selPt.x * 100f).roundToInt(),
                        (selPt.y * 100f).roundToInt()
                    )
                } else {
                    "${kind.label} · ${controlPoints.size} pts"
                },
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                color = if (selPt != null) accentColor else CobraColors.TextSecondary
            )
            Text(
                text = if (isDragging) "EDITING" else "READY",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                color = if (isDragging) accentColor else CobraColors.TextMuted
            )
        }

        Spacer(Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .pointerInput(kind) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!latestEnabled) return@awaitEachGesture

                        val plotW = (size.width - padLeftPx - padRightPx).coerceAtLeast(1f)
                        val plotH = (size.height - padTopPx - padBottomPx).coerceAtLeast(1f)
                        val startPos = down.position
                        val ptsAtDown = latestPoints

                        // 1. Check if finger landed within generous 42dp radius of an existing control point
                        var activeIdx = -1
                        var bestDist = hitRadiusPx
                        ptsAtDown.forEachIndexed { idx, p ->
                            val px = padLeftPx + p.x * plotW
                            val py = padTopPx + (1f - p.y) * plotH
                            val d = hypot(startPos.x - px, startPos.y - py)
                            if (d < bestDist) {
                                bestDist = d
                                activeIdx = idx
                            }
                        }

                        // If finger grabbed an existing dot, lock parent scroll immediately for zero-lag dragging.
                        // If finger touched empty space, wait for touchSlop so vertical swipes still scroll the page!
                        var lockedScroll = false
                        if (activeIdx >= 0) {
                            down.consume()
                            onTouchStateChanged(true)
                            lockedScroll = true
                            onSelectPoint(activeIdx)
                            CobraHaptics.pointGrab(view)
                        } else {
                            var decided = false
                            while (!decided) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                                if (!change.pressed) {
                                    // Clean tap on empty graph space -> add a new control point!
                                    if (ptsAtDown.size < 10) {
                                        val nx = ((((startPos.x - padLeftPx) / plotW).coerceIn(0.04f, 0.96f)) * 100f).roundToInt() / 100f
                                        val ny = (((1f - (startPos.y - padTopPx) / plotH).coerceIn(0f, 1f)) * 100f).roundToInt() / 100f
                                        val tooClose = ptsAtDown.any { abs(it.x - nx) < 0.03f }
                                        if (!tooClose) {
                                            val added = (ptsAtDown + CurveControlPoint(nx, ny)).sortedBy { it.x }
                                            val newIdx = added.indexOfFirst { abs(it.x - nx) < 0.005f }
                                            onPointsChanged(added, newIdx)
                                            CobraHaptics.pointGrab(view)
                                        }
                                    }
                                    return@awaitEachGesture
                                }
                                val dx = change.position.x - startPos.x
                                val dy = change.position.y - startPos.y
                                if (hypot(dx, dy) > slop) {
                                    if (abs(dy) > abs(dx) * 1.15f) {
                                        // Vertical swipe over empty graph space -> let parent Column scroll smoothly!
                                        return@awaitEachGesture
                                    } else {
                                        // Horizontal drag -> add & immediately drag a new point
                                        if (ptsAtDown.size < 10) {
                                            val nx = ((((startPos.x - padLeftPx) / plotW).coerceIn(0.04f, 0.96f)) * 100f).roundToInt() / 100f
                                            val ny = (((1f - (startPos.y - padTopPx) / plotH).coerceIn(0f, 1f)) * 100f).roundToInt() / 100f
                                            val tooClose = ptsAtDown.any { abs(it.x - nx) < 0.03f }
                                            if (!tooClose) {
                                                val added = (ptsAtDown + CurveControlPoint(nx, ny)).sortedBy { it.x }
                                                activeIdx = added.indexOfFirst { abs(it.x - nx) < 0.005f }
                                                onPointsChanged(added, activeIdx)
                                                CobraHaptics.pointGrab(view)
                                            }
                                        }
                                        change.consume()
                                        onTouchStateChanged(true)
                                        lockedScroll = true
                                        decided = true
                                    }
                                }
                            }
                        }

                        var lastMilestoneY = -1
                        var lastFeelY = -10
                        var lastFeelX = -10
                        var wasAtEdge = false
                        isDragging = activeIdx >= 0
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                if (!change.pressed) break
                                if (activeIdx < 0) continue

                                val curPts = latestPoints
                                if (activeIdx !in curPts.indices) break

                                val rawX = ((change.position.x - padLeftPx) / plotW).coerceIn(0f, 1f)
                                val rawY = (1f - (change.position.y - padTopPx) / plotH).coerceIn(0f, 1f)
                                val yPctInt = (rawY * 100f).roundToInt()
                                val snappedX = (rawX * 100f).roundToInt() / 100f
                                val snappedY = yPctInt / 100f

                                val clampedX = when (activeIdx) {
                                    0 -> 0f
                                    curPts.lastIndex -> 1f
                                    else -> {
                                        val minX = (curPts[activeIdx - 1].x + 0.03f).coerceAtMost(0.96f)
                                        val maxX = (curPts[activeIdx + 1].x - 0.03f).coerceAtLeast(minX)
                                        snappedX.coerceIn(minX, maxX)
                                    }
                                }
                                val xPctInt = (clampedX * 100f).roundToInt()

                                // Adaptive Taptic Engine graph haptics:
                                // - Solid stop at 0% floor / 100% ceiling
                                // - Crisp micro double-tick crossing 25%, 50%, 75% grid lines
                                // - Escalating Taptic ticks every 2% Y (higher on graph = stronger, crisper tick!)
                                val atEdge = yPctInt == 0 || yPctInt == 100
                                if (atEdge && !wasAtEdge) {
                                    wasAtEdge = true
                                    lastFeelY = yPctInt
                                    CobraHaptics.boundaryStop(view)
                                } else {
                                    if (!atEdge) wasAtEdge = false
                                    if ((yPctInt == 25 || yPctInt == 50 || yPctInt == 75) && yPctInt != lastMilestoneY) {
                                        lastMilestoneY = yPctInt
                                        lastFeelY = yPctInt
                                        CobraHaptics.gridMilestone(view, snappedY)
                                    } else if (abs(yPctInt - lastFeelY) >= 2 || abs(xPctInt - lastFeelX) >= 4) {
                                        lastFeelY = yPctInt
                                        lastFeelX = xPctInt
                                        CobraHaptics.graphFeel(view, snappedY)
                                    }
                                }

                                val prev = curPts[activeIdx]
                                if (abs(prev.x - clampedX) >= 0.005f || abs(prev.y - snappedY) >= 0.005f) {
                                    val updated = curPts.toMutableList()
                                    updated[activeIdx] = CurveControlPoint(clampedX, snappedY)
                                    onPointsChanged(updated, activeIdx)
                                }
                            }
                        } finally {
                            isDragging = false
                            if (lockedScroll) onTouchStateChanged(false)
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val plotW = (size.width - padLeftPx - padRightPx).coerceAtLeast(1f)
                val plotH = (size.height - padTopPx - padBottomPx).coerceAtLeast(1f)
                val gridStroke = 1.dp.toPx()
                val curveStroke = 3.dp.toPx()
                val baseStroke = 1.6.dp.toPx()
                val dotOuterSel = 17.dp.toPx()
                val dotBgSel = 10.dp.toPx()
                val dotBg = 8.dp.toPx()
                val dotCoreSel = 7.dp.toPx()
                val dotCore = 5.5.dp.toPx()

                // Grid lines + Axis labels
                val gridColor = plotGridColor
                val labels = arrayOf("0", "25", "50", "75", "100")
                for (i in 0..4) {
                    val frac = i / 4f
                    val y = padTopPx + plotH * (1f - frac)
                    val x = padLeftPx + plotW * frac
                    drawLine(gridColor, Offset(padLeftPx, y), Offset(padLeftPx + plotW, y), strokeWidth = gridStroke)
                    drawLine(gridColor, Offset(x, padTopPx), Offset(x, padTopPx + plotH), strokeWidth = gridStroke)

                    axisPaint.textAlign = Paint.Align.RIGHT
                    drawContext.canvas.nativeCanvas.drawText(
                        "${labels[i]}%",
                        padLeftPx - 6.dp.toPx(),
                        y + 3.8.dp.toPx(),
                        axisPaint
                    )
                    axisPaint.textAlign = Paint.Align.CENTER
                    drawContext.canvas.nativeCanvas.drawText(
                        "${labels[i]}%",
                        x,
                        padTopPx + plotH + 17.dp.toPx(),
                        axisPaint
                    )
                }

                // 1:1 Linear diagonal reference
                drawLine(
                    color = Color(0xFF334155),
                    start = Offset(padLeftPx, padTopPx + plotH),
                    end = Offset(padLeftPx + plotW, padTopPx),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = diagDash
                )

                // Original ESC baseline ghost curve
                if (baselineSamples != null && baselineSamples.size == 256) {
                    basePath.reset()
                    for (i in 0 until 256 step 2) {
                        val x = padLeftPx + (i / 255f) * plotW
                        val y = padTopPx + (1f - (baselineSamples[i] / 65535f).coerceIn(0f, 1f)) * plotH
                        if (i == 0) basePath.moveTo(x, y) else basePath.lineTo(x, y)
                    }
                    basePath.lineTo(
                        padLeftPx + plotW,
                        padTopPx + (1f - (baselineSamples[255] / 65535f).coerceIn(0f, 1f)) * plotH
                    )
                    drawPath(
                        path = basePath,
                        color = Color.White.copy(alpha = 0.26f),
                        style = baseStrokeStyle
                    )
                }

                // Active curve path + oscilloscope phosphor bloom + glowing fill
                if (draftSamples.size == 256) {
                    curvePath.reset()
                    fillPath.reset()
                    for (i in 0 until 256) {
                        val x = padLeftPx + (i / 255f) * plotW
                        val y = padTopPx + (1f - (draftSamples[i] / 65535f).coerceIn(0f, 1f)) * plotH
                        if (i == 0) {
                            curvePath.moveTo(x, y)
                            fillPath.moveTo(x, padTopPx + plotH)
                            fillPath.lineTo(x, y)
                        } else {
                            curvePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    fillPath.lineTo(padLeftPx + plotW, padTopPx + plotH)
                    fillPath.close()

                    drawPath(
                        path = curvePath,
                        color = accentColor.copy(alpha = if (isDragging) 0.28f else 0.16f),
                        style = phosphorGlowStyle
                    )

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(accentColor.copy(alpha = 0.28f), Color.Transparent),
                            startY = padTopPx,
                            endY = padTopPx + plotH
                        )
                    )
                    drawPath(
                        path = curvePath,
                        color = accentColor,
                        style = activeCurveStyle
                    )
                }

                // Crosshair guidelines for selected point
                val activeSel = controlPoints.getOrNull(latestSelectedIdx)
                if (activeSel != null) {
                    val sx = padLeftPx + activeSel.x * plotW
                    val sy = padTopPx + (1f - activeSel.y) * plotH
                    drawLine(accentColor.copy(alpha = 0.45f), Offset(sx, padTopPx), Offset(sx, padTopPx + plotH), 1.dp.toPx(), pathEffect = diagDash)
                    drawLine(accentColor.copy(alpha = 0.45f), Offset(padLeftPx, sy), Offset(padLeftPx + plotW, sy), 1.dp.toPx(), pathEffect = diagDash)
                }

                // Control point handles
                controlPoints.forEachIndexed { idx, p ->
                    val cx = padLeftPx + p.x * plotW
                    val cy = padTopPx + (1f - p.y) * plotH
                    val isSel = idx == latestSelectedIdx
                    if (isSel) {
                        drawCircle(color = accentColor.copy(alpha = 0.26f), radius = dotOuterSel, center = Offset(cx, cy))
                    }
                    drawCircle(color = plotBgColor, radius = if (isSel) dotBgSel else dotBg, center = Offset(cx, cy))
                    drawCircle(
                        color = if (isSel) calloutTextColor else accentColor,
                        radius = if (isSel) dotCoreSel else dotCore,
                        center = Offset(cx, cy)
                    )
                }

                // Floating live callout badge above thumb while dragging
                if (isDragging && activeSel != null) {
                    val sx = padLeftPx + activeSel.x * plotW
                    val sy = padTopPx + (1f - activeSel.y) * plotH
                    val label = "${(activeSel.x * 100f).roundToInt()}%→${(activeSel.y * 100f).roundToInt()}%"
                    val pillW = 86.dp.toPx()
                    val pillH = 25.dp.toPx()
                    val pillX = (sx - pillW / 2f).coerceIn(padLeftPx, padLeftPx + plotW - pillW)
                    val aboveY = sy - 38.dp.toPx()
                    val pillY = if (aboveY >= padTopPx) aboveY else sy + 20.dp.toPx()
                    drawRoundRect(
                        color = calloutBgColor,
                        topLeft = Offset(pillX, pillY),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx())
                    )
                    drawRoundRect(
                        color = accentColor,
                        topLeft = Offset(pillX, pillY),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx()),
                        style = Stroke(width = 1.4.dp.toPx())
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        label,
                        pillX + pillW / 2f,
                        pillY + pillH * 0.68f,
                        calloutPaint
                    )
                }
            }
        }

        VirtualThrottleTriggerBar(
            inputFraction = selPt?.x,
            outputFraction = selPt?.y,
            accentColor = accentColor,
            axisLabel = kind.shortLabel.uppercase(Locale.US)
        )
    }
}

@Composable
private fun CurveWriteConfirmDialog(
    controllerName: String,
    diffs: List<CurveDiffSummary>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CobraColors.Surface,
        title = {
            Text(
                text = "Write Curves to $controllerName?",
                color = CobraColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "CobraLink will auto-save a 1536B pre-write backup to Downloads/CobraLink/, write the curve table (0x0C → 0x0D), and verify all 1,536 bytes byte-for-byte.",
                    color = CobraColors.TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
                for (d in diffs) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CobraColors.SurfaceVariant, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = d.kind.label,
                            color = curveAccentColor(d.kind),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = String.format(Locale.US, "%d pts · max Δ %.1f%%", d.changedSamples, d.maxDeltaPct),
                            fontFamily = FontFamily.Monospace,
                            color = CobraColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CobraColors.CobraGreen,
                    contentColor = CobraColors.OnPrimary
                )
            ) {
                Text("Write Curves", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = CobraColors.TextSecondary)
            }
        }
    )
}
