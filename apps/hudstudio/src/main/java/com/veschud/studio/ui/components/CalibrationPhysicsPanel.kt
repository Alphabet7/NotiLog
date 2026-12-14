package com.veschud.studio.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.width
import com.veschud.studio.ui.theme.LocalStudioColors
import com.veschud.studio.viewmodel.HudStudioUiState
import com.veschud.studio.viewmodel.HudStudioViewModel
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun CalibrationPhysicsPanel(
    uiState: HudStudioUiState,
    viewModel: HudStudioViewModel,
    onPickReferenceVideo: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = LocalStudioColors.current
    val haptics = LocalStudioHaptics.current
    val cfg = uiState.config
    val stats = uiState.stats
    val refVideo = uiState.referenceVideo
    val fd = uiState.currentFrame

    var videoSyncExpanded by remember(refVideo != null) { mutableStateOf(refVideo != null) }
    var advancedPhysicsExpanded by remember(cfg.advancedMode) { mutableStateOf(cfg.advancedMode) }
    var channelsExpanded by remember { mutableStateOf(false) }

    val doHaptic = {
        haptics.click()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Simple Everyday Setup: Battery Pack Size
        StudioGroupedSection(
            title = "Battery Pack",
            accentColor = colors.statusGood,
            trailingHint = "${cfg.seriesCells}S • ${(cfg.seriesCells * 3.6).roundToInt()}V"
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "Battery Cells in Series",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textMain
                    )
                    Text(
                        text = if (cfg.advancedMode) {
                            String.format(
                                Locale.US,
                                "Nom %.0fV • Full %.1fV • Empty %.1fV",
                                cfg.seriesCells * 3.6,
                                cfg.seriesCells * 4.2,
                                cfg.seriesCells * 3.15
                            )
                        } else {
                            String.format(Locale.US, "%.0fV nominal pack", cfg.seriesCells * 3.6)
                        },
                        fontSize = 11.5.sp,
                        color = colors.statusGood
                    )
                }

                TouchStepperField(
                    valueText = "${cfg.seriesCells}S",
                    onDecrement = {
                        doHaptic()
                        viewModel.updateConfig(rebuildTimeline = true) {
                            it.copy(seriesCells = (it.seriesCells - 1).coerceIn(4, 36))
                        }
                    },
                    onIncrement = {
                        doHaptic()
                        viewModel.updateConfig(rebuildTimeline = true) {
                            it.copy(seriesCells = (it.seriesCells + 1).coerceIn(4, 36))
                        }
                    }
                )
            }
        }

        // 2. Contextual Video Overlay & Sync (Sync offset nudge buttons ONLY appear when a video is linked)
        ProgressiveSectionCard(
            title = "Ride Video Overlay",
            summary = if (refVideo == null) {
                "Optional • Sync gauge with POV video"
            } else if (!refVideo.isAccessible) {
                "Video missing — tap to relink"
            } else {
                String.format(Locale.US, "%s (%+.2fs)", refVideo.displayName, uiState.telemetrySyncOffsetSec)
            },
            expanded = videoSyncExpanded,
            onToggle = { videoSyncExpanded = !videoSyncExpanded }
        ) {
            if (refVideo == null) {
                OutlinedButton(
                    onClick = onPickReferenceVideo,
                    border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Videocam, contentDescription = null, tint = colors.accentPrimary, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Choose Ride Video", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = colors.accentPrimary)
                }
            } else {
                Surface(
                    color = colors.bgDeep,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.75.dp, if (refVideo.isAccessible) colors.borderSubtle else colors.warn),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (refVideo.isAccessible) Icons.Default.Videocam else Icons.Default.Warning,
                                contentDescription = null,
                                tint = if (refVideo.isAccessible) colors.accentPrimary else colors.warn,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = refVideo.displayName,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textMain,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Text(
                            text = if (refVideo.isAccessible) {
                                String.format(Locale.US, "%dx%d • %.1fs", refVideo.width, refVideo.height, refVideo.durationSec)
                            } else {
                                refVideo.statusNote.ifBlank { "Video permission expired — tap Relink." }
                            },
                            fontSize = 11.sp,
                            color = if (refVideo.isAccessible) colors.textMuted else colors.warn
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onPickReferenceVideo,
                                shape = RoundedCornerShape(9.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (refVideo.isAccessible) "Change" else "Relink", fontSize = 11.5.sp, color = colors.accentPrimary)
                            }
                            OutlinedButton(
                                onClick = { viewModel.clearReferenceVideo() },
                                shape = RoundedCornerShape(9.dp)
                            ) {
                                Icon(Icons.Default.Clear, contentDescription = "Remove Video", tint = colors.bad, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Remove", fontSize = 11.5.sp, color = colors.bad)
                            }
                        }
                    }
                }
            }

            // Contextual: fine audio/video sync controls only pop up when a video is linked or manually offset
            if (refVideo != null || kotlin.math.abs(uiState.telemetrySyncOffsetSec) > 0.001 || cfg.advancedMode) {
                HairlineDivider()
                CleanMetricRow("Timing Offset", String.format(Locale.US, "%+.2f s", uiState.telemetrySyncOffsetSec))
                if (cfg.advancedMode) {
                    CleanMetricRow("Mapped Log Time", String.format(Locale.US, "%.2f s", fd.t - uiState.telemetrySyncOffsetSec))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(-1.0 to "-1.0s", -0.1 to "-0.1s", -0.01 to "-0.01s").forEach { (delta, label) ->
                        OutlinedButton(
                            onClick = { doHaptic(); viewModel.nudgeTelemetrySyncOffset(delta) },
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(label, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0.01 to "+0.01s", 0.1 to "+0.1s", 1.0 to "+1.0s").forEach { (delta, label) ->
                        OutlinedButton(
                            onClick = { doHaptic(); viewModel.nudgeTelemetrySyncOffset(delta) },
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(label, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { doHaptic(); viewModel.alignCsvPeakToCurrentPlayhead() },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary, contentColor = colors.accentOnPrimary),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Align Peak to Here", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { doHaptic(); viewModel.setTelemetrySyncOffset(0.0) },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Reset", fontSize = 11.5.sp)
                    }
                }
            }
        }

        // 3. Pro Calibration & Technical Tuning Wall (Hidden behind clean collapsible Pro gate unless unlocked)
        val emaPct = (cfg.emaSmoothing * 100).roundToInt()
        ProgressiveSectionCard(
            title = "Pro Calibration & Physics",
            summary = if (advancedPhysicsExpanded) {
                "${cfg.targetFps} FPS • Smoothing $emaPct% • ${if (cfg.speedOverrideEnabled) "ERPM Speed" else "Logged Speed"}"
            } else {
                "Drivetrain ERPM, gauge limits, smoothing & thermal alerts"
            },
            levelTag = "PRO",
            expanded = advancedPhysicsExpanded,
            onToggle = { advancedPhysicsExpanded = !advancedPhysicsExpanded }
        ) {
            Text(
                text = "Frame Rate",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted
            )
            StudioSegmentedControl(
                options = listOf(
                    30 to "30 FPS",
                    60 to "60 FPS",
                    120 to "120 FPS"
                ),
                selected = cfg.targetFps,
                onSelect = { fps ->
                    doHaptic()
                    viewModel.updateConfig(rebuildTimeline = true) { it.copy(targetFps = fps) }
                }
            )

            ExpressiveSliderRow(
                title = "Data Smoothing (EMA)",
                subtitle = "Smooths noisy current & speed spikes",
                valueBadge = "$emaPct%",
                value = emaPct.toFloat(),
                valueRange = 0f..85f,
                onValueChange = { v ->
                    viewModel.updateConfig(rebuildTimeline = true) {
                        it.copy(emaSmoothing = (v.roundToInt() / 100.0))
                    }
                }
            )

            HairlineDivider()

            StudioToggleRow(
                title = "Calculate Speed from ERPM",
                subtitle = "Override logged GPS speed using wheel & gear ratio",
                checked = cfg.speedOverrideEnabled,
                onCheckedChange = { v ->
                    doHaptic()
                    viewModel.updateConfig(rebuildTimeline = true) { it.copy(speedOverrideEnabled = v) }
                }
            )

            // Drivetrain math controls ONLY appear when ERPM override is enabled
            AnimatedVisibility(
                visible = cfg.speedOverrideEnabled,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumericStepperRow(
                        label = "Wheel Diameter (mm)",
                        valueText = String.format(Locale.US, "%.0f mm", cfg.wheelDiameterMm),
                        onDecrement = {
                            doHaptic()
                            viewModel.updateConfig(rebuildTimeline = true) {
                                it.copy(wheelDiameterMm = (it.wheelDiameterMm - 5.0).coerceIn(50.0, 900.0))
                            }
                        },
                        onIncrement = {
                            doHaptic()
                            viewModel.updateConfig(rebuildTimeline = true) {
                                it.copy(wheelDiameterMm = (it.wheelDiameterMm + 5.0).coerceIn(50.0, 900.0))
                            }
                        }
                    )
                    NumericStepperRow(
                        label = "Gear Ratio",
                        valueText = String.format(Locale.US, "%.2f : 1", cfg.gearRatio),
                        onDecrement = {
                            doHaptic()
                            viewModel.updateConfig(rebuildTimeline = true) {
                                it.copy(gearRatio = (((it.gearRatio - 0.25) * 100.0).roundToInt() / 100.0).coerceIn(0.20, 50.0))
                            }
                        },
                        onIncrement = {
                            doHaptic()
                            viewModel.updateConfig(rebuildTimeline = true) {
                                it.copy(gearRatio = (((it.gearRatio + 0.25) * 100.0).roundToInt() / 100.0).coerceIn(0.20, 50.0))
                            }
                        }
                    )
                    NumericStepperRow(
                        label = "Motor Poles",
                        valueText = "${cfg.motorPoles}p",
                        onDecrement = {
                            doHaptic()
                            viewModel.updateConfig(rebuildTimeline = true) {
                                it.copy(motorPoles = (it.motorPoles - 2).coerceIn(2, 120))
                            }
                        },
                        onIncrement = {
                            doHaptic()
                            viewModel.updateConfig(rebuildTimeline = true) {
                                it.copy(motorPoles = (it.motorPoles + 2).coerceIn(2, 120))
                            }
                        }
                    )
                }
            }

            HairlineDivider()

            Text("Gauge Peak Scales (0 = Auto)", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = colors.accentPrimary)
            NumericStepperRow(
                label = "Max Speed Scale",
                valueText = if (cfg.manualScaleMaxSpeed == 0) "AUTO (${stats.statMaxSpeed.roundToInt()})" else "${cfg.manualScaleMaxSpeed} ${cfg.speedUnit}",
                onDecrement = {
                    doHaptic()
                    viewModel.updateConfig {
                        it.copy(manualScaleMaxSpeed = (it.manualScaleMaxSpeed - 10).coerceIn(0, 300))
                    }
                },
                onIncrement = {
                    doHaptic()
                    viewModel.updateConfig {
                        it.copy(manualScaleMaxSpeed = (it.manualScaleMaxSpeed + 10).coerceIn(0, 300))
                    }
                }
            )
            NumericStepperRow(
                label = "Max Battery Amps",
                valueText = if (cfg.manualScaleMaxBat == 0) "AUTO (${stats.statMaxBatAmps.roundToInt()}A)" else "${cfg.manualScaleMaxBat}A",
                onDecrement = {
                    doHaptic()
                    viewModel.updateConfig {
                        it.copy(manualScaleMaxBat = (it.manualScaleMaxBat - 10).coerceIn(0, 1000))
                    }
                },
                onIncrement = {
                    doHaptic()
                    viewModel.updateConfig {
                        it.copy(manualScaleMaxBat = (it.manualScaleMaxBat + 10).coerceIn(0, 1000))
                    }
                }
            )
            NumericStepperRow(
                label = "Max Phase Amps",
                valueText = if (cfg.manualScaleMaxPhase == 0) "AUTO (${stats.statMaxMotAmps.roundToInt()}A)" else "${cfg.manualScaleMaxPhase}A",
                onDecrement = {
                    doHaptic()
                    viewModel.updateConfig {
                        it.copy(manualScaleMaxPhase = (it.manualScaleMaxPhase - 20).coerceIn(0, 2000))
                    }
                },
                onIncrement = {
                    doHaptic()
                    viewModel.updateConfig {
                        it.copy(manualScaleMaxPhase = (it.manualScaleMaxPhase + 20).coerceIn(0, 2000))
                    }
                }
            )

            HairlineDivider()

            Text("Thermal & Duty Alerts", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = colors.accentSecondary)
            NumericStepperRow(
                label = "Controller Warning",
                valueText = String.format(Locale.US, "%.0f °C", cfg.mosTempWarn),
                onDecrement = {
                    doHaptic()
                    viewModel.updateConfig { it.copy(mosTempWarn = (it.mosTempWarn - 5.0).coerceIn(30.0, 130.0)) }
                },
                onIncrement = {
                    doHaptic()
                    viewModel.updateConfig { it.copy(mosTempWarn = (it.mosTempWarn + 5.0).coerceIn(30.0, 130.0)) }
                }
            )
            NumericStepperRow(
                label = "Motor Warning",
                valueText = String.format(Locale.US, "%.0f °C", cfg.motTempWarn),
                onDecrement = {
                    doHaptic()
                    viewModel.updateConfig { it.copy(motTempWarn = (it.motTempWarn - 5.0).coerceIn(30.0, 150.0)) }
                },
                onIncrement = {
                    doHaptic()
                    viewModel.updateConfig { it.copy(motTempWarn = (it.motTempWarn + 5.0).coerceIn(30.0, 150.0)) }
                }
            )
            NumericStepperRow(
                label = "Duty Cycle Warning",
                valueText = String.format(Locale.US, "%.0f %%", cfg.dutyWarn),
                onDecrement = {
                    doHaptic()
                    viewModel.updateConfig { it.copy(dutyWarn = (it.dutyWarn - 5.0).coerceIn(50.0, 100.0)) }
                },
                onIncrement = {
                    doHaptic()
                    viewModel.updateConfig { it.copy(dutyWarn = (it.dutyWarn + 5.0).coerceIn(50.0, 100.0)) }
                }
            )
        }

        // 4. Detected CSV Channels (Only shown in Pro Mode so raw column names stay out of the way)
        if (cfg.advancedMode) {
            ProgressiveSectionCard(
                title = "Detected CSV Channels",
                summary = "${stats.rowCount} rows • Delimiter '${stats.activeDelimiter}'",
                levelTag = "PRO",
                expanded = channelsExpanded,
                onToggle = { channelsExpanded = !channelsExpanded }
            ) {
                val channelSummary = if (stats.detectedHeaderSummary.isNotEmpty()) {
                    stats.detectedHeaderSummary.joinToString("  •  ")
                } else {
                    "Standard VESC CSV channels mapped."
                }
                Text(
                    text = channelSummary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    color = colors.textMain
                )
            }
        }
    }
}

@Composable
fun NumericStepperRow(
    label: String,
    valueText: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit
) {
    val colors = LocalStudioColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.textMain,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        TouchStepperField(
            valueText = valueText,
            onDecrement = onDecrement,
            onIncrement = onIncrement
        )
    }
}

@Composable
fun TouchStepperField(
    valueText: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit
) {
    val colors = LocalStudioColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        IconButton(
            onClick = onDecrement,
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.bgDeep)
                .border(0.6.dp, colors.borderSubtle, RoundedCornerShape(10.dp))
        ) {
            Icon(Icons.Default.Remove, contentDescription = "Decrease", tint = colors.textMain, modifier = Modifier.size(17.dp))
        }

        Surface(
            color = colors.bgDeep,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(0.6.dp, colors.borderSubtle),
            modifier = Modifier.heightIn(min = 40.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = valueText,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = colors.textMain,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        IconButton(
            onClick = onIncrement,
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.bgDeep)
                .border(0.6.dp, colors.borderSubtle, RoundedCornerShape(10.dp))
        ) {
            Icon(Icons.Default.Add, contentDescription = "Increase", tint = colors.textMain, modifier = Modifier.size(17.dp))
        }
    }
}
