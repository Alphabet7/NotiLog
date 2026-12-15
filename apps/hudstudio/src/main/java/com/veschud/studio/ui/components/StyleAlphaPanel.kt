package com.veschud.studio.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veschud.studio.model.BuiltInThemes
import com.veschud.studio.model.HudStudioConfig
import com.veschud.studio.model.MetricProvenance
import com.veschud.studio.model.TelemetryAnalysisReport
import com.veschud.studio.model.TelemetrySummaryStats
import com.veschud.studio.ui.theme.LocalStudioColors
import java.util.Locale
import androidx.compose.material3.MaterialTheme

@Composable
fun StyleAlphaPanel(
    config: HudStudioConfig,
    stats: TelemetrySummaryStats,
    analysisReport: TelemetryAnalysisReport,
    onUpdateConfig: (rebuildTimeline: Boolean, (HudStudioConfig) -> HudStudioConfig) -> Unit,
    onJumpToFrame: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalStudioColors.current
    val haptics = LocalStudioHaptics.current
    val activeTheme = config.activeHudTheme()

    var analysisExpanded by remember { mutableStateOf(true) }
    var showAllBreakdowns by remember(config.advancedMode) { mutableStateOf(config.advancedMode) }
    var modulesExpanded by remember { mutableStateOf(false) }
    var showPrimaryPicker by remember { mutableStateOf(false) }
    var showSecondaryPicker by remember { mutableStateOf(false) }

    val (maxSpdLabel, peakPowLabel, peakAmpsLabel, voltSagLabel) = remember(
        config.speedUnit,
        config.powerUnit,
        stats
    ) {
        val dispMaxSpd = if (config.speedUnit == "mph") stats.statMaxSpeed * 0.621371 else stats.statMaxSpeed
        val spd = String.format(Locale.US, "%.1f %s", dispMaxSpd, config.speedUnit)
        val pwr = if (config.powerUnit == "W") {
            String.format(Locale.US, "%.0f W", stats.statMaxWatts)
        } else {
            String.format(Locale.US, "%.2f kW", stats.statMaxWatts / 1000.0)
        }
        val amps = String.format(Locale.US, "%.0f A", stats.statMaxBatAmps)
        val sag = String.format(Locale.US, "%.1f V", stats.statMaxVolt)
        arrayOf(spd, pwr, amps, sag)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Ride Highlights (Clean 4-tile summary by default; 12-row technical breakdown expands on demand or in Pro Mode)
        ProgressiveSectionCard(
            title = "Ride highlights",
            summary = "Top $maxSpdLabel • Peak $peakPowLabel",
            expanded = analysisExpanded,
            onToggle = { analysisExpanded = !analysisExpanded },
            accentColor = colors.accentSecondary
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnalysisPeakStatTile(
                        label = "Top speed",
                        value = maxSpdLabel,
                        valueColor = colors.accentPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    AnalysisPeakStatTile(
                        label = "Peak power",
                        value = peakPowLabel,
                        valueColor = colors.accentSecondary,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnalysisPeakStatTile(
                        label = "Peak battery",
                        value = peakAmpsLabel,
                        valueColor = colors.textMain,
                        modifier = Modifier.weight(1f)
                    )
                    AnalysisPeakStatTile(
                        label = "Pack voltage",
                        value = voltSagLabel,
                        valueColor = colors.good,
                        modifier = Modifier.weight(1f)
                    )
                }
                // Trip: how far, how much battery, and what that costs per km/mi.
                val tripMetric = { k: String -> analysisReport.metrics.firstOrNull { it.key == k }?.formattedValue ?: "—" }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnalysisPeakStatTile(
                        label = "Distance",
                        value = tripMetric("trip_distance"),
                        valueColor = colors.textMain,
                        modifier = Modifier.weight(1f)
                    )
                    AnalysisPeakStatTile(
                        label = "Energy",
                        value = tripMetric("energy_used"),
                        valueColor = colors.textMain,
                        modifier = Modifier.weight(1f)
                    )
                    AnalysisPeakStatTile(
                        label = "Efficiency",
                        value = tripMetric("efficiency"),
                        valueColor = colors.good,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (analysisReport.metrics.isNotEmpty()) {
                    OutlinedButton(
                        onClick = {
                            haptics.tick()
                            showAllBreakdowns = !showAllBreakdowns
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (showAllBreakdowns) {
                                "Hide all stats"
                            } else {
                                "Show all ${analysisReport.metrics.size} stats"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.accentSecondary
                        )
                    }

                    AnimatedVisibility(
                        visible = showAllBreakdowns,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Tap any row to jump playhead",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textMuted,
                                letterSpacing = 0.5.sp
                            )
                            analysisReport.metrics.forEach { entry ->
                                val jumpIdx = entry.peakFrameIndex
                                val badgeColor = when (entry.provenance) {
                                    MetricProvenance.MEASURED -> colors.good
                                    MetricProvenance.CALCULATED -> colors.accentSecondary
                                    MetricProvenance.ESTIMATED -> colors.accentPrimary
                                    MetricProvenance.UNAVAILABLE -> colors.textMuted
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = colors.bgDeep.copy(alpha = 0.65f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .then(
                                            if (jumpIdx != null) {
                                                Modifier.clickable {
                                                    haptics.click()
                                                    onJumpToFrame(jumpIdx)
                                                }
                                            } else {
                                                Modifier
                                            }
                                        )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = entry.label,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = colors.textMain,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (entry.secondaryNote.isNotEmpty()) {
                                                Text(
                                                    text = entry.secondaryNote,
                                                    fontSize = 11.sp,
                                                    color = colors.textMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Text(
                                            text = entry.formattedValue,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = com.veschud.studio.ui.theme.StudioFonts.Mono,
                                            color = colors.textMain
                                        )
                                        if (config.advancedMode) {
                                            Surface(
                                                shape = RoundedCornerShape(5.dp),
                                                color = badgeColor.copy(alpha = 0.16f),
                                                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f))
                                            ) {
                                                Text(
                                                    text = entry.provenance.badgeText,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = badgeColor,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Theme & Units
        StudioGroupedSection(
            title = "Theme & units",
            accentColor = colors.accentSecondary,
            trailingHint = activeTheme.name
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BuiltInThemes.list.forEachIndexed { idx, th ->
                    val selected = config.selectedThemeIndex == idx &&
                        config.customAccentArgb == null &&
                        config.customSecondaryArgb == null
                    Surface(
                        color = if (selected) th.primaryColor.copy(alpha = 0.16f) else colors.bgDeep,
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(
                            if (selected) 1.3.dp else 0.75.dp,
                            if (selected) th.primaryColor else colors.borderSubtle
                        ),
                        modifier = Modifier.tactileClickable(pressedScale = 0.96f) {
                            haptics.click()
                            onUpdateConfig(false) {
                                it.copy(
                                    selectedThemeIndex = idx,
                                    customAccentArgb = null,
                                    customSecondaryArgb = null
                                )
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(11.dp)
                                    .clip(CircleShape)
                                    .background(th.primaryColor)
                            )
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(th.secondaryColor)
                            )
                            Text(
                                text = th.name,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = colors.textMain,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val pCol = Color(config.customAccentArgb ?: activeTheme.primaryArgb)
                val sCol = Color(config.customSecondaryArgb ?: activeTheme.secondaryArgb)
                OutlinedButton(
                    onClick = { haptics.click(); showPrimaryPicker = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(modifier = Modifier.size(13.dp).clip(CircleShape).background(pCol).border(0.75.dp, Color.White, CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text("Primary", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = { haptics.click(); showSecondaryPicker = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(modifier = Modifier.size(13.dp).clip(CircleShape).background(sCol).border(0.75.dp, Color.White, CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text("Secondary", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
                if (config.customAccentArgb != null || config.customSecondaryArgb != null) {
                    OutlinedButton(
                        onClick = {
                            haptics.click()
                            onUpdateConfig(false) {
                                it.copy(customAccentArgb = null, customSecondaryArgb = null)
                            }
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = "Reset Custom Colors", modifier = Modifier.size(16.dp))
                    }
                }
            }

            HairlineDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Speed unit", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textMuted)
                    StudioSegmentedControl(
                        options = listOf("km/h", "mph"),
                        selectedIndex = if (config.speedUnit == "mph") 1 else 0,
                        onSelectIndex = { idx ->
                            val u = if (idx == 1) "mph" else "km/h"
                            onUpdateConfig(false) { it.copy(speedUnit = u) }
                        }
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Power unit", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textMuted)
                    StudioSegmentedControl(
                        options = listOf("Watts", "kW"),
                        selectedIndex = if (config.powerUnit == "W") 0 else 1,
                        onSelectIndex = { idx ->
                            val u = if (idx == 0) "W" else "kW"
                            onUpdateConfig(false) { it.copy(powerUnit = u) }
                        }
                    )
                }
            }
        }

        // 3. Appearance & Glass Sliders
        val opacityHint = when {
            config.panelOpacityPct <= 10 -> "Clear"
            config.panelOpacityPct <= 55 -> "Glass"
            else -> "Matte"
        }
        StudioGroupedSection(
            title = "Glass & corners",
            accentColor = colors.accentPrimary,
            trailingHint = opacityHint
        ) {
            ExpressiveSliderRow(
                title = "Background opacity",
                valueBadge = "${config.panelOpacityPct}%",
                value = config.panelOpacityPct.toFloat(),
                valueRange = 0f..95f,
                onValueChange = { v ->
                    onUpdateConfig(false) { it.copy(panelOpacityPct = v.toInt().coerceIn(0, 95)) }
                }
            )
            ExpressiveSliderRow(
                title = "Corner roundness",
                valueBadge = "${config.cornerRadiusPx} px",
                value = config.cornerRadiusPx.toFloat(),
                valueRange = 0f..28f,
                onValueChange = { v ->
                    onUpdateConfig(false) { it.copy(cornerRadiusPx = v.toInt().coerceIn(0, 28)) }
                }
            )
            if (config.advancedMode) {
                ExpressiveSliderRow(
                    title = "Text contrast halo",
                    subtitle = "Edge shadow for bright sunlight readability",
                    valueBadge = "${config.haloStrengthPct}%",
                    value = config.haloStrengthPct.toFloat(),
                    valueRange = 0f..100f,
                    onValueChange = { v ->
                        onUpdateConfig(false) { it.copy(haloStrengthPct = v.toInt().coerceIn(0, 100)) }
                    }
                )
            }
        }

        // 4. Collapsible Customize HUD Elements
        ProgressiveSectionCard(
            title = "Customize HUD elements",
            summary = "${listOf("Bold", "Sans", "Mono").getOrElse(config.fontStyleIndex) { "Bold" }} • ${if (config.useSmoothBars) "Smooth Bars" else "Ticked Bars"}",
            expanded = modulesExpanded,
            onToggle = { modulesExpanded = !modulesExpanded }
        ) {
            Text("Display font", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textMuted)
            StudioSegmentedControl(
                options = listOf("Bold", "Clean Sans", "Tech Mono"),
                selectedIndex = config.fontStyleIndex.coerceIn(0, 2),
                onSelectIndex = { idx -> onUpdateConfig(false) { it.copy(fontStyleIndex = idx) } }
            )

            Text("Gauge bar style", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textMuted)
            StudioSegmentedControl(
                options = listOf("Smooth", "Segmented"),
                selectedIndex = if (config.useSmoothBars) 0 else 1,
                onSelectIndex = { idx -> onUpdateConfig(false) { it.copy(useSmoothBars = idx == 0) } }
            )

            HairlineDivider()

            StudioToggleRow(
                title = "Show battery & sag",
                subtitle = "Pack voltage and sag health bar",
                checked = config.showVoltageSag,
                onCheckedChange = { c -> onUpdateConfig(false) { it.copy(showVoltageSag = c) } }
            )
            StudioToggleRow(
                title = "Show temps & throttle",
                subtitle = "Controller, motor temp & duty pills",
                checked = config.showTempsDuty,
                onCheckedChange = { c -> onUpdateConfig(false) { it.copy(showTempsDuty = c) } }
            )
            StudioToggleRow(
                title = "Peak hold markers",
                checked = config.showPeakHold,
                onCheckedChange = { c -> onUpdateConfig(false) { it.copy(showPeakHold = c) } }
            )

            if (config.advancedMode) {
                HairlineDivider()
                StudioToggleRow(
                    title = "Live ERPM readout",
                    checked = config.showErpm,
                    onCheckedChange = { c -> onUpdateConfig(false) { it.copy(showErpm = c) } }
                )
                StudioToggleRow(
                    title = "Sync peak flash badge",
                    checked = config.showSyncBadge,
                    onCheckedChange = { c -> onUpdateConfig(false) { it.copy(showSyncBadge = c) } }
                )
                StudioToggleRow(
                    title = "Calm number pacing (~7Hz)",
                    subtitle = "Reduces digit flicker at high frame rates",
                    checked = config.animateNumbers,
                    onCheckedChange = { c -> onUpdateConfig(true) { it.copy(animateNumbers = c) } }
                )
            }
        }
    }

    if (showPrimaryPicker) {
        StudioColorPickerDialog(
            title = "Custom primary accent",
            initialArgb = config.customAccentArgb ?: activeTheme.primaryArgb,
            onDismiss = { showPrimaryPicker = false },
            onSelectColor = { argb ->
                onUpdateConfig(false) { it.copy(customAccentArgb = argb) }
                showPrimaryPicker = false
            }
        )
    }
    if (showSecondaryPicker) {
        StudioColorPickerDialog(
            title = "Custom secondary accent",
            initialArgb = config.customSecondaryArgb ?: activeTheme.secondaryArgb,
            onDismiss = { showSecondaryPicker = false },
            onSelectColor = { argb ->
                onUpdateConfig(false) { it.copy(customSecondaryArgb = argb) }
                showSecondaryPicker = false
            }
        )
    }
}

@Composable
private fun AnalysisPeakStatTile(
    label: String,
    value: String,
    @Suppress("UNUSED_PARAMETER") valueColor: Color,
    modifier: Modifier = Modifier
) {
    // A ride stat reads like a scoreboard: the number large, its unit small, the label quiet above.
    val colors = LocalStudioColors.current
    val number = value.substringBefore(' ')
    val unit = value.substringAfter(' ', "")
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.bgDeep,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = number,
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textMain,
                    maxLines = 1
                )
                if (unit.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = unit,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textMuted,
                        maxLines = 1,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
            }
        }
    }
}
