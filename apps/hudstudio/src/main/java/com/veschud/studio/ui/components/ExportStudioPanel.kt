package com.veschud.studio.ui.components

import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.veschud.studio.engine.ExportProgressState
import com.veschud.studio.engine.HudCanvasRenderer
import com.veschud.studio.engine.HudExportEngine
import com.veschud.studio.engine.SystemPerformanceSnapshot
import kotlinx.coroutines.flow.StateFlow
import com.veschud.studio.model.ExportFormat
import com.veschud.studio.model.ExportHistoryStatus
import com.veschud.studio.model.ExportJob
import com.veschud.studio.model.ExportJobStatus
import com.veschud.studio.model.ExportPreset
import com.veschud.studio.model.ExportedFileItem
import com.veschud.studio.model.HudStudioConfig
import com.veschud.studio.ui.theme.LocalStudioColors
import com.veschud.studio.viewmodel.HudStudioUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun ExportStudioPanel(
    uiState: HudStudioUiState,
    perfSnapshotFlow: StateFlow<SystemPerformanceSnapshot>,
    onUpdateConfig: (rebuildTimeline: Boolean, (HudStudioConfig) -> HudStudioConfig) -> Unit,
    onApplyPreset: (ExportPreset) -> Unit,
    onSaveCustomPreset: (String) -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    onRequestQuickPreview: (asMotionVideo: Boolean) -> Unit,
    onStartRender: (quick2SecSample: Boolean) -> Unit,
    onEnqueueJob: (quick2SecSample: Boolean) -> Unit,
    onCancelActiveRender: () -> Unit,
    onRemoveQueueJob: (String) -> Unit,
    onRetryQueueJob: (String) -> Unit,
    onClearFinishedQueueJobs: () -> Unit,
    onRefreshHistory: () -> Unit,
    onOpenExportedFile: (ExportedFileItem) -> Unit,
    onShareExportedFile: (ExportedFileItem) -> Unit,
    onDeleteExportedFile: (ExportedFileItem) -> Unit,
    onConfirmStorageWarning: () -> Unit,
    onDismissStorageWarning: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalStudioColors.current
    val context = LocalContext.current
    val haptics = LocalStudioHaptics.current
    val config = uiState.config
    val exportState = uiState.exportState
    val fmt = ExportFormat.fromId(config.exportFormatId)
    val clipDurationSec = max(0.2, uiState.outTime - uiState.inTime)
    val renderer = remember { HudCanvasRenderer() }

    val outDim = remember(
        config.currentLayout,
        config.exportScope,
        config.panelResMode,
        config.customExportW,
        config.customExportH,
        config.fullCanvasW,
        config.fullCanvasH,
        config.showVoltageSag,
        config.showTempsDuty,
        config.showErpm
    ) {
        if (config.exportScope == "full_frame") {
            Pair(config.fullCanvasW, config.fullCanvasH)
        } else {
            val d = HudCanvasRenderer.getEffectiveExportDimensions(config)
            Pair(d.width, d.height)
        }
    }

    var perfDetailsExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(exportState.isExporting) {
        if (exportState.isExporting) {
            perfDetailsExpanded = true
        }
    }
    var exportsManagerExpanded by remember { mutableStateOf(false) }
    var advancedFormatExpanded by remember { mutableStateOf(false) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var newPresetName by remember { mutableStateOf("") }
    var locatePathDialogItem by remember { mutableStateOf<ExportedFileItem?>(null) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Top Export Output Summary & Render Card (v2.1 clean visual layout)
        StudioGroupedSection(
            title = "Render & Export",
            accentColor = colors.accentPrimary,
            trailingHint = if (config.exportBgMode == "green") "Green Screen" else "No BG"
        ) {
            val sc = uiState.storageCheck
            val storageWarningTint = when {
                sc.isCriticallyInsufficient -> colors.bad
                sc.isLowStorageWarning -> colors.warn
                else -> colors.textMuted
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Compact live HUD thumbnail preview
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(106.dp)
                        .height(60.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (config.exportBgMode == "green") Color(0xFF00FF00) else Color(0xFF07070B)
                        )
                        .border(0.75.dp, colors.borderSubtle, RoundedCornerShape(10.dp))
                        .clickable { onRequestQuickPreview(false) }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
                        val logical = HudCanvasRenderer.getLogicalPanelSize(config)
                        val scale = min(
                            size.width / logical.width.toFloat(),
                            size.height / logical.height.toFloat()
                        )
                        val dx = (size.width - logical.width * scale) * 0.5f
                        val dy = (size.height - logical.height * scale) * 0.5f
                        val nc = drawContext.canvas.nativeCanvas
                        nc.save()
                        nc.translate(dx, dy)
                        nc.scale(scale, scale)
                        renderer.renderHudPanelCore(
                            canvas = nc,
                            panelSize = logical,
                            fd = uiState.currentFrame,
                            config = config,
                            stats = uiState.stats,
                            forceHighQuality = true
                        )
                        nc.restore()
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (config.advancedMode) "${outDim.first} × ${outDim.second} px" else fmt.shortBadge + " Output",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = colors.accentSecondary
                    )
                    Text(
                        text = if (config.advancedMode) fmt.label else String.format(Locale.US, "%.1fs clip • ~%s", clipDurationSec, HudExportEngine.formatBytes(sc.estimatedBytes)),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textMain,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (config.advancedMode) {
                        Text(
                            text = "${config.targetFps} FPS • ${if (fmt.isVideo) "${config.videoBitrateMbps} Mbps • " else ""}Est. ${HudExportEngine.formatBytes(sc.estimatedBytes)}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (sc.isLowStorageWarning || sc.isCriticallyInsufficient || config.advancedMode) {
                        Text(
                            text = if (sc.isLowStorageWarning || sc.isCriticallyInsufficient) {
                                "Low storage: ${HudExportEngine.formatBytes(sc.availableBytes)} free"
                            } else {
                                "${HudExportEngine.formatBytes(sc.availableBytes)} free on device"
                            },
                            fontSize = 10.5.sp,
                            fontWeight = if (sc.isLowStorageWarning || sc.isCriticallyInsufficient) FontWeight.Bold else FontWeight.Medium,
                            color = storageWarningTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            AnimatedContent(
                targetState = exportState.isExporting,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "exportPrimaryAction"
            ) { isRendering ->
                if (isRendering) {
                    val cancelInteraction = remember { MutableInteractionSource() }
                    Button(
                        onClick = {
                            haptics.heavyClick()
                            onCancelActiveRender()
                        },
                        interactionSource = cancelInteraction,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.bad,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .studioPressScale(0.96f, cancelInteraction)
                    ) {
                        Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Cancel Active Render (${exportState.progressPct}%)",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val exportInteraction = remember { MutableInteractionSource() }
                        Button(
                            onClick = {
                                haptics.heavyClick()
                                onStartRender(false)
                            },
                            interactionSource = exportInteraction,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentPrimary,
                                contentColor = colors.accentOnPrimary
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .studioPressScale(0.96f, exportInteraction)
                        ) {
                            Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (fmt.isVideo) {
                                    String.format(Locale.US, "Export Clip (%.1fs @ %d FPS)", clipDurationSec, config.targetFps)
                                } else {
                                    "Export ${fmt.shortBadge}"
                                },
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (fmt.isVideo) {
                                val peakInteraction = remember { MutableInteractionSource() }
                                OutlinedButton(
                                    onClick = {
                                        haptics.heavyClick()
                                        onStartRender(true)
                                    },
                                    interactionSource = peakInteraction,
                                    border = BorderStroke(1.dp, colors.accentSecondary.copy(alpha = 0.65f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    shape = RoundedCornerShape(11.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .studioPressScale(0.95f, peakInteraction)
                                ) {
                                    Icon(Icons.Default.Bolt, contentDescription = null, tint = colors.accentSecondary, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "Quick 2s Peak",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.accentSecondary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            val previewInteraction = remember { MutableInteractionSource() }
                            OutlinedButton(
                                onClick = {
                                    haptics.click()
                                    onRequestQuickPreview(false)
                                },
                                interactionSource = previewInteraction,
                                enabled = !uiState.quickPreviewLoading,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(11.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .studioPressScale(0.95f, previewInteraction)
                            ) {
                                if (uiState.quickPreviewLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(15.dp))
                                }
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = "Preview",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }

                            if (config.advancedMode || uiState.exportQueue.isNotEmpty()) {
                                val queueInteraction = remember { MutableInteractionSource() }
                                OutlinedButton(
                                    onClick = {
                                        haptics.click()
                                        onEnqueueJob(false)
                                    },
                                    interactionSource = queueInteraction,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    shape = RoundedCornerShape(11.dp),
                                    modifier = Modifier.studioPressScale(0.95f, queueInteraction)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Add to Queue", modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Queue", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }

            if (exportState.isExporting || exportState.statusMessage != "Ready to export") {
                val animatedProgress by animateFloatAsState(
                    targetValue = (exportState.progressPct / 100f).coerceIn(0f, 1f),
                    animationSpec = tween(220),
                    label = "exportProgFill"
                )
                Surface(
                    color = colors.bgDeep,
                    shape = RoundedCornerShape(11.dp),
                    border = BorderStroke(
                        0.75.dp,
                        if (exportState.isError) colors.bad.copy(alpha = 0.6f) else colors.borderSubtle
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = exportState.statusMessage,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (exportState.isError) colors.bad else colors.textMain,
                                modifier = Modifier.weight(1f)
                            )
                            if (exportState.isExporting) {
                                Text(
                                    text = "${exportState.progressPct}%",
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.accentPrimary
                                )
                            }
                        }
                        if (exportState.isExporting) {
                            SegmentedLedExportMeter(
                                progressFraction = animatedProgress,
                                accentPrimary = colors.accentPrimary,
                                accentSecondary = colors.accentSecondary
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%d / %d frames • %.1f FPS • %.1fs elapsed • ETA %.1fs",
                                    exportState.framesDone,
                                    exportState.totalFrames,
                                    exportState.currentFps,
                                    exportState.elapsedSec,
                                    exportState.etaSec
                                ),
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = colors.textMuted
                            )
                        }
                    }
                }
            }
        }

        // 2. Live Performance Details (Automatically reveals during an active export or in Pro Mode)
        if (exportState.isExporting || config.advancedMode) {
            LivePerformanceDetailsSection(
                perfSnapshotFlow = perfSnapshotFlow,
                exportState = exportState,
                config = config,
                expanded = perfDetailsExpanded,
                onToggle = { perfDetailsExpanded = !perfDetailsExpanded }
            )
        }

        // 3. One-Tap Export Presets Carousel (v2.1 Style)
        val allPresets = remember(config.customPresets) {
            ExportPreset.builtInPresets + config.customPresets
        }
        StudioGroupedSection(
            title = "Export Presets",
            accentColor = colors.accentPrimary,
            trailingHint = allPresets.firstOrNull { it.id == config.selectedPresetId }?.name ?: fmt.shortBadge
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                allPresets.forEach { preset ->
                    val selected = config.selectedPresetId == preset.id
                    val presetBg by animateColorAsState(
                        targetValue = if (selected) colors.accentPrimary else colors.bgDeep,
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium),
                        label = "presetBg"
                    )
                    Surface(
                        color = presetBg,
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(
                            0.85.dp,
                            if (selected) colors.accentPrimary else colors.borderSubtle
                        ),
                        modifier = Modifier.tactileClickable(pressedScale = 0.95f) {
                            haptics.click()
                            onApplyPreset(preset)
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = preset.name,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                color = if (selected) colors.accentOnPrimary else colors.textMain,
                                maxLines = 1,
                                softWrap = false
                            )
                            if (!preset.isBuiltIn) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete Preset",
                                    tint = if (selected) colors.accentOnPrimary else colors.bad,
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable { onDeleteCustomPreset(preset.id) }
                                )
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        newPresetName = "My ${fmt.shortBadge}"
                        showSavePresetDialog = true
                    },
                    shape = RoundedCornerShape(11.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Save", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
        }

        // 4. Unified Queue & Export History (keeps Export calm when idle)
        val pendingCount = uiState.exportQueue.count { it.status == ExportJobStatus.PENDING }
        val renderingCount = uiState.exportQueue.count { it.status == ExportJobStatus.RENDERING }
        val readyHistoryCount = uiState.exportedFiles.count { !it.isFileMissing }
        val combinedSummary = when {
            renderingCount > 0 || pendingCount > 0 ->
                "$renderingCount rendering • $pendingCount queued • $readyHistoryCount saved"
            uiState.exportedFiles.isNotEmpty() ->
                "$readyHistoryCount saved on device"
            else -> "Your rendered videos and images appear here"
        }
        ProgressiveSectionCard(
            title = if (renderingCount > 0 || pendingCount > 0) "Render Queue & Exports" else "Saved Exports",
            summary = combinedSummary,
            expanded = exportsManagerExpanded || renderingCount > 0 || pendingCount > 0,
            onToggle = { exportsManagerExpanded = !exportsManagerExpanded }
        ) {
            if (uiState.exportQueue.isNotEmpty()) {
                Text("Render Queue", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.accentPrimary)
                uiState.exportQueue.forEach { job ->
                    QueueJobRowCard(
                        job = job,
                        onCancel = onCancelActiveRender,
                        onRemove = { onRemoveQueueJob(job.id) },
                        onRetry = { onRetryQueueJob(job.id) }
                    )
                }
                if (uiState.exportQueue.any {
                        it.status == ExportJobStatus.COMPLETED ||
                            it.status == ExportJobStatus.FAILED ||
                            it.status == ExportJobStatus.CANCELLED
                    }
                ) {
                    OutlinedButton(
                        onClick = onClearFinishedQueueJobs,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Clear Finished Jobs", fontSize = 11.5.sp)
                    }
                }
                HairlineDivider()
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Downloads / VESC_HUD_Studio",
                    fontSize = 11.sp,
                    color = colors.textMuted,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onRefreshHistory) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Verify Files", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (uiState.exportedFiles.isEmpty()) {
                Text(
                    text = "Completed videos and snapshots appear here with Open and Share actions.",
                    fontSize = 11.5.sp,
                    color = colors.textMuted
                )
            } else {
                uiState.exportedFiles.take(15).forEach { item ->
                    ExportHistoryRowCard(
                        item = item,
                        onOpen = { onOpenExportedFile(item) },
                        onShare = { onShareExportedFile(item) },
                        onLocate = { locatePathDialogItem = item },
                        onDelete = { onDeleteExportedFile(item) }
                    )
                }
            }
        }

        // 5. Pro Format, Scope & Quality Settings
        ProgressiveSectionCard(
            title = "Pro Format & Quality",
            summary = if (config.advancedMode) {
                "${fmt.shortBadge} • ${config.panelResMode.uppercase(Locale.US)} • ${config.videoBitrateMbps} Mbps • AA ${config.antiAliasingLevel}x"
            } else {
                "Codec, resolution, bitrate & edge quality"
            },
            levelTag = "PRO",
            expanded = advancedFormatExpanded,
            onToggle = { advancedFormatExpanded = !advancedFormatExpanded }
        ) {
            val allFormats = ExportFormat.entries
            var formatMenuExpanded by remember { mutableStateOf(false) }
            val activeFormatIdx = allFormats.indexOfFirst { it.id == config.exportFormatId }.coerceAtLeast(0)
            StudioDropdownRow(
                label = "File Format & Codec",
                selectedText = allFormats[activeFormatIdx].label,
                expanded = formatMenuExpanded,
                onExpandedChange = { formatMenuExpanded = it },
                options = allFormats.map { it.label },
                onSelectIndex = { idx ->
                    val chosen = allFormats[idx]
                    onUpdateConfig(false) { it.copy(exportFormatId = chosen.id) }
                }
            )

            if (allFormats[activeFormatIdx].isVideo) {
                StudioToggleRow(
                    title = "Also export alpha matte",
                    subtitle = "Adds a matching _MATTE.mp4 (white = HUD, black = clear). In DaVinci Resolve, use it as the overlay's " +
                        "matte for clean transparency — no green fringes or washed-out colours. Doubles render time.",
                    checked = config.exportAlphaMatte,
                    onCheckedChange = { on -> onUpdateConfig(false) { it.copy(exportAlphaMatte = on) } }
                )
            }

            Text("Export Scope", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textMuted)
            StudioSegmentedControl(
                options = listOf("Tight Panel Crop", "Full 16:9 Canvas"),
                selectedIndex = if (config.exportScope == "full_frame") 1 else 0,
                onSelectIndex = { idx ->
                    onUpdateConfig(false) { it.copy(exportScope = if (idx == 1) "full_frame" else "panel_only") }
                }
            )

            if (config.exportScope == "panel_only") {
                Text("Panel Resolution Mode", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textMuted)
                val resModes = listOf("1080p" to "1080p Fit", "2x" to "2x Hi-DPI", "native" to "1x Native", "custom" to "Custom")
                StudioSegmentedControl(
                    options = resModes.map { it.second },
                    selectedIndex = resModes.indexOfFirst { it.first == config.panelResMode }.coerceAtLeast(0),
                    onSelectIndex = { idx ->
                        onUpdateConfig(false) { it.copy(panelResMode = resModes[idx].first) }
                    }
                )
                if (config.panelResMode == "custom") {
                    NumericStepperRow(
                        label = "Custom Width (px)",
                        valueText = "${config.customExportW} px",
                        onDecrement = { onUpdateConfig(false) { it.copy(customExportW = (it.customExportW - 64).coerceIn(320, 3840)) } },
                        onIncrement = { onUpdateConfig(false) { it.copy(customExportW = (it.customExportW + 64).coerceIn(320, 3840)) } }
                    )
                    NumericStepperRow(
                        label = "Custom Height (px)",
                        valueText = "${config.customExportH} px",
                        onDecrement = { onUpdateConfig(false) { it.copy(customExportH = (it.customExportH - 32).coerceIn(160, 2160)) } },
                        onIncrement = { onUpdateConfig(false) { it.copy(customExportH = (it.customExportH + 32).coerceIn(160, 2160)) } }
                    )
                }
            } else {
                NumericStepperRow(
                    label = "Full Canvas Width",
                    valueText = "${config.fullCanvasW} px",
                    onDecrement = { onUpdateConfig(false) { it.copy(fullCanvasW = (it.fullCanvasW - 128).coerceIn(640, 3840)) } },
                    onIncrement = { onUpdateConfig(false) { it.copy(fullCanvasW = (it.fullCanvasW + 128).coerceIn(640, 3840)) } }
                )
                NumericStepperRow(
                    label = "Full Canvas Height",
                    valueText = "${config.fullCanvasH} px",
                    onDecrement = { onUpdateConfig(false) { it.copy(fullCanvasH = (it.fullCanvasH - 64).coerceIn(360, 2160)) } },
                    onIncrement = { onUpdateConfig(false) { it.copy(fullCanvasH = (it.fullCanvasH + 64).coerceIn(360, 2160)) } }
                )
            }

            if (fmt.isVideo) {
                ExpressiveSliderRow(
                    title = "Target Video Bitrate",
                    valueBadge = "${config.videoBitrateMbps} Mbps",
                    value = config.videoBitrateMbps.toFloat(),
                    valueRange = 4f..60f,
                    onValueChange = { v -> onUpdateConfig(false) { it.copy(videoBitrateMbps = v.roundToInt().coerceIn(4, 60)) } }
                )
            }

            ExpressiveSliderRow(
                title = "Render Quality",
                valueBadge = "${config.exportQualityPct}%",
                value = config.exportQualityPct.toFloat(),
                valueRange = 60f..100f,
                onValueChange = { v -> onUpdateConfig(false) { it.copy(exportQualityPct = v.roundToInt().coerceIn(60, 100)) } }
            )

            Text("Anti-Aliasing", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textMuted)
            StudioSegmentedControl(
                options = listOf("Fast", "1x AA", "2x Subpixel AA"),
                selectedIndex = config.antiAliasingLevel.coerceIn(0, 2),
                onSelectIndex = { idx -> onUpdateConfig(false) { it.copy(antiAliasingLevel = idx) } }
            )

            StudioToggleRow(
                title = "Lossless Alpha / Crisp Edges",
                checked = config.exportLossless,
                onCheckedChange = { c -> onUpdateConfig(false) { it.copy(exportLossless = c) } }
            )

            StudioToggleRow(
                title = "Open Share Sheet After Export",
                checked = config.autoShareAfterExport,
                onCheckedChange = { c -> onUpdateConfig(false) { it.copy(autoShareAfterExport = c) } }
            )

            OutlinedTextField(
                value = config.fileNamingPrefix,
                onValueChange = { typed ->
                    val cleaned = typed.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(24)
                    onUpdateConfig(false) { it.copy(fileNamingPrefix = cleaned.ifBlank { "VESC_HUD" }) }
                },
                label = { Text("Export Filename Prefix", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            containerColor = colors.bgCard,
            title = { Text("Save Custom Output Preset", fontWeight = FontWeight.Bold, color = colors.textMain) },
            text = {
                OutlinedTextField(
                    value = newPresetName,
                    onValueChange = { newPresetName = it.take(36) },
                    label = { Text("Preset Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveCustomPreset(newPresetName.ifBlank { "Custom Preset" })
                    showSavePresetDialog = false
                }) {
                    Text("Save Preset", color = colors.accentPrimary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) {
                    Text("Cancel", color = colors.textMuted)
                }
            }
        )
    }

    if (uiState.pendingStorageWarningQuickSample != null) {
        val sc = uiState.storageCheck
        AlertDialog(
            onDismissRequest = onDismissStorageWarning,
            containerColor = colors.bgCard,
            title = { Text("Low Storage Space Warning", fontWeight = FontWeight.ExtraBold, color = colors.warn) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Free storage on this device is tight for the estimated render size.",
                        fontSize = 13.sp,
                        color = colors.textMain
                    )
                    CleanMetricRow("Estimated Output Size", HudExportEngine.formatBytes(sc.estimatedBytes))
                    CleanMetricRow("Recommended Free Space", HudExportEngine.formatBytes(sc.requiredWithHeadroomBytes), colors.warn)
                    CleanMetricRow("Currently Available", HudExportEngine.formatBytes(sc.availableBytes), colors.bad)
                }
            },
            confirmButton = {
                TextButton(onClick = onConfirmStorageWarning) {
                    Text("Render Anyway", color = colors.warn, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissStorageWarning) {
                    Text("Cancel", color = colors.textMain)
                }
            }
        )
    }

    if (locatePathDialogItem != null) {
        val item = locatePathDialogItem!!
        AlertDialog(
            onDismissRequest = { locatePathDialogItem = null },
            containerColor = colors.bgCard,
            title = { Text("Export File Location", fontWeight = FontWeight.Bold, color = colors.textMain) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CleanMetricRow("Filename", item.name, monospaceValue = false)
                    CleanMetricRow("Saved Folder", "Downloads / VESC_HUD_Studio", monospaceValue = false)
                    CleanMetricRow("File Path", item.path, monospaceValue = true)
                    CleanMetricRow("Status", item.status.label, if (item.isFileMissing) colors.bad else colors.good)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val p = item.path
                    Toast.makeText(context, "Open Files app -> Downloads -> VESC_HUD_Studio\n$p", Toast.LENGTH_LONG).show()
                    locatePathDialogItem = null
                }) {
                    Text("Done", color = colors.accentPrimary, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun QueueJobRowCard(
    job: ExportJob,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    onRetry: () -> Unit
) {
    val colors = LocalStudioColors.current
    val badgeColor = when (job.status) {
        ExportJobStatus.RENDERING -> colors.accentPrimary
        ExportJobStatus.PENDING -> colors.accentSecondary
        ExportJobStatus.COMPLETED -> colors.good
        ExportJobStatus.FAILED -> colors.bad
        ExportJobStatus.CANCELLED -> colors.textMuted
    }

    Surface(
        color = colors.bgDeep,
        shape = RoundedCornerShape(11.dp),
        border = BorderStroke(0.65.dp, colors.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = job.title,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Text(
                    text = job.status.label.uppercase(Locale.US),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = badgeColor,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Text(
                text = String.format(
                    Locale.US,
                    "%s • %.1fs–%.1fs • Est. %s",
                    ExportFormat.fromId(job.configSnapshot.exportFormatId).shortBadge,
                    job.inTime,
                    job.outTime,
                    HudExportEngine.formatBytes(job.estimatedBytes)
                ),
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.textMuted
            )

            if (job.status == ExportJobStatus.RENDERING) {
                LinearProgressIndicator(
                    progress = { (job.progressPct / 100f).coerceIn(0f, 1f) },
                    color = colors.accentPrimary,
                    trackColor = colors.borderSubtle,
                    modifier = Modifier.fillMaxWidth().height(5.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${job.progressPct}% • ${job.framesDone}/${job.totalFrames}f • ETA ${String.format(Locale.US, "%.1fs", job.etaSec)}",
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.textMuted
                    )
                    TextButton(onClick = onCancel) {
                        Text("Cancel", fontSize = 11.5.sp, color = colors.bad, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                if (!job.errorMessage.isNullOrBlank()) {
                    Text(job.errorMessage, fontSize = 11.sp, color = colors.bad)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (job.status == ExportJobStatus.FAILED || job.status == ExportJobStatus.CANCELLED) {
                        TextButton(onClick = onRetry) {
                            Text("Retry", fontSize = 11.5.sp, color = colors.accentPrimary, fontWeight = FontWeight.Bold)
                        }
                    }
                    TextButton(onClick = onRemove) {
                        Text("Remove", fontSize = 11.5.sp, color = colors.textMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportHistoryRowCard(
    item: ExportedFileItem,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onLocate: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalStudioColors.current
    val statusColor = when {
        item.status == ExportHistoryStatus.FAILED -> colors.bad
        item.isFileMissing || item.status == ExportHistoryStatus.MISSING -> colors.warn
        else -> colors.good
    }
    val dateStr = remember(item.timestampMs) {
        SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(item.timestampMs))
    }

    Surface(
        color = colors.bgDeep,
        shape = RoundedCornerShape(11.dp),
        border = BorderStroke(0.65.dp, colors.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.name,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Text(
                    text = item.status.label.uppercase(Locale.US),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = statusColor,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Text(
                text = buildString {
                    append("${item.codecLabel} • ${item.dimensions}")
                    if (item.fps > 0) append(" • ${item.fps} FPS")
                    append(" • ${HudExportEngine.formatBytes(item.sizeBytes)}")
                    if (item.durationSec > 0.05) {
                        append(String.format(Locale.US, " • %.1fs", item.durationSec))
                    }
                    append(" • $dateStr")
                },
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.textMuted
            )

            if (item.isFileMissing) {
                Text(
                    text = "This file was moved or deleted externally.",
                    fontSize = 11.sp,
                    color = colors.warn
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDelete) {
                        Text("Remove Entry", fontSize = 11.5.sp, color = colors.bad)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpen,
                        shape = RoundedCornerShape(9.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Open", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = onShare,
                        shape = RoundedCornerShape(9.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                    }
                    IconButton(onClick = onLocate) {
                        Icon(Icons.Default.FolderOpen, contentDescription = "Locate File", tint = colors.textMuted, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete File", tint = colors.bad, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun LivePerformanceDetailsSection(
    perfSnapshotFlow: StateFlow<SystemPerformanceSnapshot>,
    exportState: ExportProgressState,
    config: HudStudioConfig,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val colors = LocalStudioColors.current
    val perfSnapshot by perfSnapshotFlow.collectAsStateWithLifecycle()
    val perfSummary = if (exportState.isExporting) {
        String.format(
            Locale.US,
            "Live %.1f FPS • App CPU %.1f%% • %.0f MB",
            exportState.currentFps,
            perfSnapshot.appCpuUsagePct,
            perfSnapshot.appPssMb
        )
    } else {
        String.format(
            Locale.US,
            "App CPU %.1f%% • %.0f MB RAM • %d Cores • %s",
            perfSnapshot.appCpuUsagePct,
            perfSnapshot.appPssMb,
            perfSnapshot.coreCount,
            perfSnapshot.thermalStatusLabel
        )
    }
    ProgressiveSectionCard(
        title = "Performance Details",
        summary = perfSummary,
        accentColor = colors.accentSecondary,
        expanded = expanded,
        onToggle = onToggle
    ) {
        PerformanceDiagnosticsSubCards(
            perfSnapshot = perfSnapshot,
            exportState = exportState,
            config = config
        )
    }
}

@Composable
private fun PerformanceDiagnosticsSubCards(
    perfSnapshot: SystemPerformanceSnapshot,
    exportState: com.veschud.studio.engine.ExportProgressState,
    config: HudStudioConfig
) {
    val colors = LocalStudioColors.current

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 1. Rendering Pipeline Metrics
        DiagnosticSubCard(
            title = "RENDERING PIPELINE",
            badgeText = if (exportState.isExporting) "ACTIVE" else "STANDBY",
            badgeColor = if (exportState.isExporting) colors.good else colors.accentPrimary
        ) {
            CleanMetricRow("Current Render Speed", String.format(Locale.US, "%.2f FPS", exportState.currentFps))
            CleanMetricRow("Average Render Speed", String.format(Locale.US, "%.2f FPS", exportState.averageFps))
            CleanMetricRow(
                "Frame Processing Time",
                String.format(Locale.US, "%.2f ms/f (Avg %.2f ms)", exportState.currentFrameTimeMs, exportState.avgFrameTimeMs)
            )
            CleanMetricRow(
                "Frames Rendered",
                "${exportState.framesDone} done / ${max(0, exportState.totalFrames - exportState.framesDone)} left (${exportState.totalFrames} total)"
            )
            CleanMetricRow(
                "Elapsed / ETA",
                String.format(Locale.US, "%.2fs elapsed • ETA %.2fs", exportState.elapsedSec, exportState.etaSec)
            )
            CleanMetricRow(
                "Rendering Efficiency",
                if (exportState.isExporting) {
                    String.format(Locale.US, "%.1f%% Realtime (${config.targetFps}fps)", exportState.efficiencyPct)
                } else {
                    "Standby (0.0%)"
                }
            )
        }

        // 2. CPU Utilization & Clocks
        DiagnosticSubCard(
            title = "CPU UTILIZATION & CLOCKS",
            badgeText = "${perfSnapshot.coreCount}-CORE SOC",
            badgeColor = colors.accentSecondary
        ) {
            CleanMetricRow(
                "App Process CPU Usage",
                String.format(Locale.US, "%.1f%% (Peak %.1f%%)", perfSnapshot.appCpuUsagePct, perfSnapshot.peakRenderCpuPct),
                valueColor = if (perfSnapshot.appCpuUsagePct > 75.0) colors.warn else colors.textMain
            )
            CleanMetricRow("Device-Wide CPU", perfSnapshot.deviceCpuUsageText)
            CleanMetricRow("CPU Core Clocks", perfSnapshot.coreFrequenciesSummary)
            CleanMetricRow(
                "App CPU Time",
                String.format(Locale.US, "%.2f s cumulative", perfSnapshot.appCpuTimeSec)
            )
            CleanMetricRow("Pipeline Workload", perfSnapshot.renderWorkloadLabel, monospaceValue = false)
        }

        // 3. GPU & Hardware Encoder (API < 31 safe SOC_MODEL access)
        val conciseSocBadge = remember {
            val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Build.SOC_MODEL.takeIf { it.isNotBlank() && it != "unknown" }
            } else {
                null
            }
            soc ?: Build.HARDWARE?.takeIf { it.isNotBlank() } ?: "SoC"
        }
        DiagnosticSubCard(
            title = "GPU & HARDWARE ENCODER",
            badgeText = conciseSocBadge,
            badgeColor = colors.accentPrimary
        ) {
            CleanMetricRow("SoC Hardware", perfSnapshot.gpuHardwareLabel, monospaceValue = false)
            CleanMetricRow(
                "GPU / Codec Pipeline",
                if (exportState.activeEncoderName.isNotBlank()) {
                    "${exportState.activeEncoderName} (${exportState.activePipelineMode})"
                } else {
                    perfSnapshot.gpuPipelineMode
                },
                monospaceValue = false
            )
            CleanMetricRow("SoC GPU Load", perfSnapshot.gpuUtilizationText)
            CleanMetricRow(
                "Graphics Surface Memory",
                String.format(Locale.US, "%.1f MB (PSS Gfx)", perfSnapshot.graphicsMemoryMb)
            )
            CleanMetricRow("Dedicated VRAM", perfSnapshot.dedicatedVramText)
            CleanMetricRow(
                "Bottleneck Status",
                perfSnapshot.gpuBottleneckStatus,
                valueColor = if (exportState.isExporting) colors.good else colors.textMain,
                monospaceValue = false
            )
        }

        // 4. Memory & Heap Allocation
        DiagnosticSubCard(
            title = "MEMORY & HEAP ALLOCATION",
            badgeText = "${String.format(Locale.US, "%.0f", perfSnapshot.appPssMb)} MB PSS",
            badgeColor = colors.accentSecondary
        ) {
            CleanMetricRow(
                "App Memory (Total PSS)",
                String.format(Locale.US, "%.1f MB (Peak %.1f MB)", perfSnapshot.appPssMb, perfSnapshot.peakAppPssMb)
            )
            CleanMetricRow(
                "JVM / ART Heap",
                String.format(Locale.US, "%.1f / %.0f MB", perfSnapshot.jvmHeapUsedMb, perfSnapshot.jvmHeapMaxMb)
            )
            CleanMetricRow("Native Canvas / Buffer Heap", String.format(Locale.US, "%.1f MB", perfSnapshot.nativeHeapMb))
            CleanMetricRow(
                "System RAM Used",
                String.format(
                    Locale.US,
                    "%.1f GB free / %.1f GB (%d%%)",
                    perfSnapshot.systemAvailRamGb,
                    perfSnapshot.systemTotalRamGb,
                    perfSnapshot.systemRamUsedPct
                )
            )
            CleanMetricRow("Buffer Allocation Rate", perfSnapshot.memoryAllocationTrend)
        }

        // 5. Power & Thermal Monitor
        DiagnosticSubCard(
            title = "POWER & THERMAL MONITOR",
            badgeText = perfSnapshot.thermalStatusLabel,
            badgeColor = if (perfSnapshot.isThermalThrottling) colors.bad else colors.good
        ) {
            CleanMetricRow("Battery Voltage", String.format(Locale.US, "%.2f V", perfSnapshot.batteryVoltageV))
            CleanMetricRow(
                "Device Power Draw",
                perfSnapshot.devicePowerWattsText,
                valueColor = if (perfSnapshot.devicePowerWattsText.startsWith("-")) colors.accentSecondary else colors.textMain
            )
            CleanMetricRow(
                "Battery Temperature",
                String.format(Locale.US, "%.1f °C", perfSnapshot.batteryTempC),
                valueColor = if (perfSnapshot.batteryTempC >= 40.0) colors.warn else colors.textMain
            )
            CleanMetricRow(
                "Thermal Headroom",
                perfSnapshot.thermalStatusLabel,
                valueColor = if (perfSnapshot.isThermalThrottling) colors.bad else colors.good,
                monospaceValue = false
            )
        }
    }
}

@Composable
private fun DiagnosticSubCard(
    title: String,
    badgeText: String,
    badgeColor: Color,
    content: @Composable () -> Unit
) {
    val colors = LocalStudioColors.current
    Surface(
        color = colors.bgDeep,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.65.dp, colors.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Icon(Icons.Default.Speed, contentDescription = null, tint = badgeColor, modifier = Modifier.size(14.dp))
                    Text(
                        text = title,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp,
                        color = badgeColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    color = badgeColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = badgeText,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = badgeColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            HairlineDivider()
            content()
        }
    }
}
