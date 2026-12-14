package com.veschud.studio.ui.components

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.view.Surface
import android.view.TextureView
import androidx.compose.ui.draw.drawWithCache
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.veschud.studio.engine.HudCanvasRenderer
import com.veschud.studio.model.HudFrameData
import com.veschud.studio.model.HudStudioConfig
import com.veschud.studio.model.ReferenceVideoInfo
import com.veschud.studio.model.TelemetrySummaryStats
import com.veschud.studio.ui.theme.LocalStudioColors
import com.veschud.studio.viewmodel.HudStudioUiState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun StudioViewportStage(
    uiState: HudStudioUiState,
    playbackFrameFlow: StateFlow<Int> = remember(uiState.currentFrameIndex) { MutableStateFlow(uiState.currentFrameIndex) },
    compactMode: Boolean = false,
    allowVideoUnderlay: Boolean = true,
    onSelectLayout: (String) -> Unit,
    onToggleBackdrop: () -> Unit,
    onTogglePlay: () -> Unit,
    onStepFrame: (Int) -> Unit,
    onCyclePlaybackRate: () -> Unit,
    onScrubFraction: (Float) -> Unit,
    onSetInPoint: () -> Unit,
    onSetOutPoint: () -> Unit,
    onResetTrim: () -> Unit,
    onJumpToPeak: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalStudioColors.current
    val haptics = LocalStudioHaptics.current
    val config = uiState.config
    // Keep State<Int> object without reading .value at the top of StudioViewportStage so 60/120Hz
    // playback & scrubbing never recomposes the layout chips, backdrop switch, buttons, or trim row.
    val liveFrameState = playbackFrameFlow.collectAsStateWithLifecycle()
    val stats = uiState.stats
    val stageCtx = LocalContext.current
    val renderer = remember(stageCtx) { HudCanvasRenderer(stageCtx) }

    var showChannelDrawer by remember { mutableStateOf(false) }
    var showTrimTools by remember(config.advancedMode) { mutableStateOf(config.advancedMode) }
    var showReferenceVideoUnderlay by remember { mutableStateOf(true) }
    var muteReferenceVideo by remember { mutableStateOf(true) }
    val isClipTrimmed = uiState.inTime > 0.05 || (stats.logDuration > 0.5 && uiState.outTime < stats.logDuration - 0.05)

    val hasAccessibleVideo = allowVideoUnderlay && uiState.referenceVideo?.isAccessible == true
    val useVideoStage = hasAccessibleVideo && showReferenceVideoUnderlay

    val exportDim = remember(
        config.currentLayout,
        config.panelResMode,
        config.customExportW,
        config.customExportH,
        config.showVoltageSag,
        config.showTempsDuty,
        config.showErpm
    ) {
        HudCanvasRenderer.getEffectiveExportDimensions(config)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. Version 2.1 Style Compact Top Bar: Layout Pills + Background Switch + Active File
        Surface(
            color = colors.bgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(0.65.dp, colors.borderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                val layouts = remember {
                    listOf(
                        "corner_pod" to "Corner Pod",
                        "bottom_bar" to "Bottom Strip",
                        "side_pillar" to "4:3 Pillar",
                        "minimal_float" to "Minimal Float"
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    layouts.forEach { (id, label) ->
                        val active = config.currentLayout == id
                        val chipBg by animateColorAsState(
                            targetValue = if (active) colors.accentPrimary else colors.bgDeep,
                            animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium),
                            label = "layoutBg"
                        )
                        Surface(
                            color = chipBg,
                            shape = RoundedCornerShape(9.dp),
                            border = BorderStroke(
                                0.75.dp,
                                if (active) colors.accentPrimary else colors.borderSubtle
                            ),
                            modifier = Modifier.tactileClickable(pressedScale = 0.95f) {
                                haptics.click()
                                onSelectLayout(id)
                            }
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.5.sp,
                                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                                color = if (active) colors.accentOnPrimary else colors.textMain,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val isGreen = config.previewBackdrop == "green"
                        val noBgColor by animateColorAsState(
                            targetValue = if (!isGreen) colors.accentPrimary else Color.Transparent,
                            animationSpec = tween(180),
                            label = "noBgPill"
                        )
                        val greenBgColor by animateColorAsState(
                            targetValue = if (isGreen) Color(0xFF00C853) else Color.Transparent,
                            animationSpec = tween(180),
                            label = "greenBgPill"
                        )
                        Surface(
                            color = colors.bgDeep,
                            shape = RoundedCornerShape(9.dp),
                            border = BorderStroke(0.75.dp, colors.borderSubtle),
                            modifier = Modifier.tactileClickable(pressedScale = 0.96f) {
                                haptics.toggle(!isGreen)
                                onToggleBackdrop()
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = noBgColor,
                                    shape = RoundedCornerShape(7.dp)
                                ) {
                                    Text(
                                        text = "No BG",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (!isGreen) colors.accentOnPrimary else colors.textMuted,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                Surface(
                                    color = greenBgColor,
                                    shape = RoundedCornerShape(7.dp)
                                ) {
                                    Text(
                                        text = "Green Screen",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isGreen) Color(0xFF041409) else colors.textMuted,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        if (hasAccessibleVideo) {
                            Surface(
                                color = if (showReferenceVideoUnderlay) {
                                    colors.accentPrimary.copy(alpha = 0.16f)
                                } else {
                                    colors.bgDeep
                                },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    0.75.dp,
                                    if (showReferenceVideoUnderlay) colors.accentPrimary else colors.borderSubtle
                                ),
                                modifier = Modifier.tactileClickable(pressedScale = 0.95f) {
                                    val next = !showReferenceVideoUnderlay
                                    haptics.toggle(next)
                                    showReferenceVideoUnderlay = next
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.Videocam,
                                        contentDescription = null,
                                        tint = if (showReferenceVideoUnderlay) colors.accentPrimary else colors.textMuted,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = if (showReferenceVideoUnderlay) "Video" else "HUD",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (showReferenceVideoUnderlay) colors.accentPrimary else colors.textMuted,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }

                    if (config.advancedMode) {
                        Text(
                            text = "${stats.activeFileName.ifBlank { "Sample" }} • ${String.format(Locale.US, "%.1fHz", stats.avgSampleRateHz)}",
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            }
        }

        // 2. Clean, Uncluttered Live HUD Stage Card (Pure Black Stage on No BG)
        Surface(
            color = colors.bgCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(0.75.dp, colors.borderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (compactMode) {
                                Modifier.heightIn(min = 136.dp, max = 188.dp)
                            } else {
                                Modifier.heightIn(min = 160.dp, max = 232.dp)
                            }
                        )
                        .background(
                            if (config.previewBackdrop == "green" && !useVideoStage) {
                                Color(0xFF00FF00)
                            } else {
                                Color(0xFF07070B)
                            }
                        )
                ) {
                    if (useVideoStage && uiState.referenceVideo != null) {
                        LiveReferenceVideoUnderlay(
                            videoInfo = uiState.referenceVideo,
                            frames = uiState.frames,
                            fallbackFrame = uiState.currentFrame,
                            liveFrameState = liveFrameState,
                            isPlaying = uiState.isPlaying,
                            playbackRate = uiState.playbackRate,
                            muted = muteReferenceVideo,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    LiveHudPanelCanvas(
                        renderer = renderer,
                        frames = uiState.frames,
                        fallbackFrame = uiState.currentFrame,
                        frameIndexProvider = { liveFrameState.value },
                        config = config,
                        stats = stats,
                        overVideo = useVideoStage,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(if (useVideoStage) 8.dp else 10.dp)
                    )

                    LiveOutOfRangeBadge(
                        frames = uiState.frames,
                        fallbackFrame = uiState.currentFrame,
                        liveFrameState = liveFrameState,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                    )

                    if (useVideoStage) {
                        Surface(
                            color = Color(0xBB090910),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .tactileClickable(pressedScale = 0.92f) {
                                    val nextMute = !muteReferenceVideo
                                    haptics.toggle(!nextMute)
                                    muteReferenceVideo = nextMute
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (muteReferenceVideo) {
                                        Icons.AutoMirrored.Filled.VolumeOff
                                    } else {
                                        Icons.AutoMirrored.Filled.VolumeUp
                                    },
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = if (muteReferenceVideo) "Muted" else "Audio",
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            useVideoStage -> "Reference Video Synced"
                            config.previewBackdrop == "green" -> if (config.advancedMode) "Green Screen (#00FF00)" else "Green Screen"
                            else -> "No Background"
                        },
                        fontSize = 11.sp,
                        color = colors.textMuted
                    )
                    Text(
                        text = if (config.advancedMode) {
                            "${exportDim.width}×${exportDim.height} • ${config.targetFps} FPS"
                        } else {
                            "${config.panelResMode.uppercase(Locale.US)} Overlay"
                        },
                        fontSize = 11.sp,
                        fontFamily = if (config.advancedMode) FontFamily.Monospace else FontFamily.SansSerif,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.accentSecondary
                    )
                }
            }
        }

        // 3. Compact Expandable Telemetry Readout Pill (isolated from parent stage recomposition)
        LiveTelemetryReadoutPill(
            frames = uiState.frames,
            fallbackFrame = uiState.currentFrame,
            liveFrameState = liveFrameState,
            config = config,
            stats = stats,
            chAvail = uiState.analysisReport.channelAvailability,
            showChannelDrawer = showChannelDrawer,
            onToggleDrawer = {
                haptics.tick()
                showChannelDrawer = !showChannelDrawer
            }
        )

        // 4. Version 2.1 Style Play / Pause Transport + Smooth Dual-Line Curve Graph + Trim + Peak Row
        Surface(
            color = colors.bgCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(0.65.dp, colors.borderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val trimToolsActive = showTrimTools || isClipTrimmed || config.advancedMode
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val playInteraction = remember { MutableInteractionSource() }
                    val playBtnBg by animateColorAsState(
                        targetValue = if (uiState.isPlaying) colors.accentSecondary else colors.accentPrimary,
                        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
                        label = "playBg"
                    )
                    val playBtnFg = if (uiState.isPlaying) colors.accentOnSecondary else colors.accentOnPrimary
                    Button(
                        onClick = onTogglePlay,
                        interactionSource = playInteraction,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = playBtnBg,
                            contentColor = playBtnFg
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(36.dp)
                            .studioPressScale(0.95f, playInteraction)
                    ) {
                        Icon(
                            imageVector = if (uiState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (uiState.isPlaying) "Pause" else "Play",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    Surface(
                        color = colors.accentSecondary.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(0.75.dp, colors.accentSecondary.copy(alpha = 0.50f)),
                        modifier = Modifier
                            .height(36.dp)
                            .tactileClickable(pressedScale = 0.95f, onClick = onJumpToPeak)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = null,
                                tint = colors.accentSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = String.format(Locale.US, "Peak %.1fs", stats.syncPeakTimeSec),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.accentSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    if (!config.advancedMode) {
                        Surface(
                            color = if (trimToolsActive) colors.accentPrimary.copy(alpha = 0.16f) else colors.bgDeep,
                            shape = RoundedCornerShape(9.dp),
                            border = BorderStroke(
                                0.75.dp,
                                if (trimToolsActive) colors.accentPrimary else colors.borderSubtle
                            ),
                            modifier = Modifier
                                .height(36.dp)
                                .tactileClickable(pressedScale = 0.94f) {
                                    val next = !showTrimTools
                                    haptics.toggle(next)
                                    showTrimTools = next
                                }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp)
                            ) {
                                Text(
                                    text = if (isClipTrimmed) "Trimmed" else "Trim",
                                    fontSize = 11.5.sp,
                                    fontWeight = if (trimToolsActive) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    color = if (trimToolsActive) colors.accentPrimary else colors.textMuted,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    LivePlaybackClockReadout(
                        frames = uiState.frames,
                        fallbackFrame = uiState.currentFrame,
                        liveFrameState = liveFrameState,
                        isPlaying = uiState.isPlaying,
                        showFrameCounter = trimToolsActive
                    )
                }

                // Smooth Dual-Line Curve Scrubber (Speed + Power)
                SmoothCurveScrubberCanvas(
                    frames = uiState.frames,
                    stats = stats,
                    currentFrameIndexProvider = { liveFrameState.value.coerceIn(0, max(0, uiState.frames.lastIndex)) },
                    isPlaying = uiState.isPlaying,
                    inTime = uiState.inTime,
                    outTime = uiState.outTime,
                    onScrubFraction = onScrubFraction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                )

                // Contextual Precision Frame & Trim Bar (only pops up when user taps Trim, sets a trim, or enables Pro Mode)
                AnimatedVisibility(
                    visible = trimToolsActive,
                    enter = fadeIn(tween(160)) + expandVertically(),
                    exit = fadeOut(tween(130)) + shrinkVertically()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SmallSquareIconButton(
                                icon = Icons.Default.SkipPrevious,
                                contentDescription = "Previous Frame",
                                onClick = { onStepFrame(-1) }
                            )
                            SmallSquareIconButton(
                                icon = Icons.Default.SkipNext,
                                contentDescription = "Next Frame",
                                onClick = { onStepFrame(1) }
                            )
                            Surface(
                                color = colors.bgDeep,
                                shape = RoundedCornerShape(9.dp),
                                border = BorderStroke(0.75.dp, colors.borderSubtle),
                                modifier = Modifier
                                    .height(36.dp)
                                    .tactileClickable(pressedScale = 0.94f, onClick = onCyclePlaybackRate)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 9.dp)
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "%.2fx", uiState.playbackRate),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = colors.textMain,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            Surface(
                                color = colors.good.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(0.75.dp, colors.good.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .tactileClickable(pressedScale = 0.96f, onClick = onSetInPoint)
                            ) {
                                Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(horizontal = 7.dp)) {
                                    Text(
                                        text = String.format(Locale.US, "In %.1fs", uiState.inTime),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = colors.good,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Surface(
                                color = colors.bad.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(0.75.dp, colors.bad.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .tactileClickable(pressedScale = 0.96f, onClick = onSetOutPoint)
                            ) {
                                Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(horizontal = 7.dp)) {
                                    Text(
                                        text = String.format(Locale.US, "Out %.1fs", uiState.outTime),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = colors.bad,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Surface(
                                color = colors.bgDeep,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(0.75.dp, colors.borderSubtle),
                                modifier = Modifier
                                    .height(36.dp)
                                    .tactileClickable(pressedScale = 0.94f, onClick = onResetTrim)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                    Text(
                                        text = "Full",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textMain,
                                        maxLines = 1,
                                        softWrap = false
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

@Composable
private fun SmallSquareIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    val colors = LocalStudioColors.current
    Surface(
        color = colors.bgDeep,
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(0.75.dp, colors.borderSubtle),
        modifier = Modifier
            .size(36.dp)
            .tactileClickable(pressedScale = 0.92f, onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = colors.textMain,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun LiveReferenceVideoUnderlay(
    videoInfo: ReferenceVideoInfo,
    frames: List<HudFrameData>,
    fallbackFrame: HudFrameData,
    liveFrameState: State<Int>,
    isPlaying: Boolean,
    playbackRate: Double,
    muted: Boolean,
    modifier: Modifier = Modifier
) {
    val activeIdx = liveFrameState.value.coerceIn(0, max(0, frames.lastIndex))
    val fd = frames.getOrElse(activeIdx) { fallbackFrame }
    ReferenceVideoUnderlay(
        videoInfo = videoInfo,
        timelineSeconds = fd.t,
        isPlaying = isPlaying,
        playbackRate = playbackRate,
        muted = muted,
        modifier = modifier
    )
}

@Composable
private fun LiveOutOfRangeBadge(
    frames: List<HudFrameData>,
    fallbackFrame: HudFrameData,
    liveFrameState: State<Int>,
    modifier: Modifier = Modifier
) {
    val colors = LocalStudioColors.current
    val activeIdx = liveFrameState.value.coerceIn(0, max(0, frames.lastIndex))
    val fd = frames.getOrElse(activeIdx) { fallbackFrame }
    if (fd.telemetryOutOfRange) {
        Surface(
            color = colors.warn.copy(alpha = 0.90f),
            shape = RoundedCornerShape(6.dp),
            modifier = modifier
        ) {
            Text(
                text = "OUT OF LOG RANGE",
                fontSize = 9.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color(0xFF14110A),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun LiveTelemetryReadoutPill(
    frames: List<HudFrameData>,
    fallbackFrame: HudFrameData,
    liveFrameState: State<Int>,
    config: HudStudioConfig,
    stats: TelemetrySummaryStats,
    chAvail: com.veschud.studio.model.ChannelAvailability,
    showChannelDrawer: Boolean,
    onToggleDrawer: () -> Unit
) {
    val colors = LocalStudioColors.current
    val activeIdx = liveFrameState.value.coerceIn(0, max(0, frames.lastIndex))
    val fd = frames.getOrElse(activeIdx) { fallbackFrame }
    val drawerChevronRotState = animateFloatAsState(
        targetValue = if (showChannelDrawer) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "drawerChevron"
    )
    Surface(
        color = colors.bgCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(0.65.dp, colors.borderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.985f, onClick = onToggleDrawer)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val quickSpd = if (config.speedUnit == "mph") fd.speedKmh * 0.621371 else fd.speedKmh
                val pwrText = if (config.powerUnit == "W") {
                    String.format(Locale.US, "%.0fW", fd.watts)
                } else {
                    String.format(Locale.US, "%.1fkW", fd.kw)
                }
                Text(
                    text = if (fd.telemetryOutOfRange) {
                        "No data at ${String.format(Locale.US, "%.2fs", fd.t)}"
                    } else if (config.advancedMode) {
                        String.format(
                            Locale.US,
                            "TELEMETRY   %.0f %s  •  %s  •  %.0fA Bat / %.0fA Pha",
                            quickSpd,
                            config.speedUnit,
                            pwrText,
                            fd.currentIn,
                            fd.currentMotor
                        )
                    } else {
                        String.format(
                            Locale.US,
                            "Live  %.0f %s  •  %s",
                            quickSpd,
                            config.speedUnit,
                            pwrText
                        )
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = if (config.advancedMode) FontFamily.Monospace else FontFamily.SansSerif,
                    color = if (fd.telemetryOutOfRange) colors.warn else colors.textMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = drawerChevronRotState.value }
                )
            }

            AnimatedVisibility(
                visible = showChannelDrawer,
                enter = fadeIn(tween(180)) + expandVertically(
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
                ),
                exit = fadeOut(tween(140)) + shrinkVertically(tween(180))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    HairlineDivider()
                    Spacer(Modifier.height(4.dp))
                    val spdDisplay = if (config.speedUnit == "mph") {
                        String.format(Locale.US, "%.1f mph", fd.speedKmh * 0.621371)
                    } else {
                        String.format(Locale.US, "%.1f km/h", fd.speedKmh)
                    }
                    CleanMetricRow(
                        label = if (config.speedOverrideEnabled) "Speed (ERPM Calc)" else "Speed",
                        value = spdDisplay
                    )
                    CleanMetricRow(
                        label = "Electrical Power",
                        value = String.format(Locale.US, "%.0f W (%.2f kW)", fd.watts, fd.kw)
                    )
                    CleanMetricRow(
                        label = "Pack Voltage & Sag",
                        value = String.format(Locale.US, "%.2f V (Sag %.2f V)", fd.inputVoltage, fd.voltageSag)
                    )
                    CleanMetricRow(
                        label = "Battery / Phase Amps",
                        value = String.format(Locale.US, "%.1f A / %.1f A", fd.currentIn, fd.currentMotor)
                    )
                    CleanMetricRow(
                        label = "ERPM & Duty Cycle",
                        value = String.format(Locale.US, "%,d • %.1f%%", fd.erpm, fd.dutyPct)
                    )
                    CleanMetricRow(
                        label = "MOSFET / Motor Temps",
                        value = if (chAvail.hasTempMosfet || chAvail.hasTempMotor) {
                            String.format(Locale.US, "%.1f°C / %.1f°C", fd.tempMosfet, fd.tempMotor)
                        } else {
                            "N/A"
                        }
                    )
                    val peakSpd = if (config.speedUnit == "mph") stats.statMaxSpeed * 0.621371 else stats.statMaxSpeed
                    CleanMetricRow(
                        label = "Log Peaks",
                        value = String.format(
                            Locale.US,
                            "%.1f %s • %.2f kW • %.0fA Bat",
                            peakSpd,
                            config.speedUnit,
                            stats.statMaxWatts / 1000.0,
                            stats.statMaxBatAmps
                        ),
                        valueColor = colors.accentSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun LivePlaybackClockReadout(
    frames: List<HudFrameData>,
    fallbackFrame: HudFrameData,
    liveFrameState: State<Int>,
    isPlaying: Boolean,
    showFrameCounter: Boolean
) {
    val colors = LocalStudioColors.current
    val activeIdx = liveFrameState.value.coerceIn(0, max(0, frames.lastIndex))
    val fd = frames.getOrElse(activeIdx) { fallbackFrame }
    Column(horizontalAlignment = Alignment.End) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (isPlaying) {
                val pulseTransition = rememberInfiniteTransition(label = "livePlay")
                val dotAlphaState = pulseTransition.animateFloat(
                    initialValue = 0.35f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(650),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "liveDot"
                )
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .graphicsLayer { alpha = dotAlphaState.value }
                        .clip(CircleShape)
                        .background(colors.accentSecondary)
                )
            }
            Text(
                text = formatClockSec(fd.t),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.Monospace,
                color = colors.accentPrimary,
                maxLines = 1,
                softWrap = false
            )
        }
        if (showFrameCounter) {
            Text(
                text = "F ${activeIdx}/${max(1, frames.lastIndex)}",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.textMuted,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun LiveHudPanelCanvas(
    renderer: HudCanvasRenderer,
    frames: List<HudFrameData>,
    fallbackFrame: HudFrameData,
    frameIndexProvider: () -> Int,
    config: HudStudioConfig,
    stats: TelemetrySummaryStats,
    overVideo: Boolean = false,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.graphicsLayer()) {
        val activeIdx = frameIndexProvider().coerceIn(0, max(0, frames.lastIndex))
        val frameData = frames.getOrElse(activeIdx) { fallbackFrame }
        val logicalSize = HudCanvasRenderer.getLogicalPanelSize(config)
        val canvasW = size.width
        val canvasH = size.height
        if (canvasW <= 4f || canvasH <= 4f) return@Canvas

        val nativeCanvas = drawContext.canvas.nativeCanvas
        nativeCanvas.save()
        if (overVideo) {
            val rect = HudCanvasRenderer.computePanelPlacementOnCanvas(
                canvasW = canvasW.roundToInt(),
                canvasH = canvasH.roundToInt(),
                panelSize = logicalSize,
                config = config
            )
            val sx = rect.width.toFloat() / logicalSize.width.toFloat()
            val sy = rect.height.toFloat() / logicalSize.height.toFloat()
            nativeCanvas.translate(rect.x.toFloat(), rect.y.toFloat())
            nativeCanvas.scale(sx, sy)
        } else {
            val fitScale = min(
                canvasW / logicalSize.width.toFloat(),
                canvasH / logicalSize.height.toFloat()
            )
            val drawW = logicalSize.width.toFloat() * fitScale
            val drawH = logicalSize.height.toFloat() * fitScale
            val dx = (canvasW - drawW) * 0.5f
            val dy = (canvasH - drawH) * 0.5f
            nativeCanvas.translate(dx, dy)
            nativeCanvas.scale(fitScale, fitScale)
        }

        renderer.renderHudPanelCore(
            canvas = nativeCanvas,
            panelSize = logicalSize,
            fd = frameData,
            config = config,
            stats = stats,
            forceHighQuality = true
        )
        nativeCanvas.restore()
    }
}

@Composable
private fun SmoothCurveScrubberCanvas(
    frames: List<HudFrameData>,
    stats: TelemetrySummaryStats,
    currentFrameIndexProvider: () -> Int,
    isPlaying: Boolean,
    inTime: Double,
    outTime: Double,
    onScrubFraction: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalStudioColors.current
    val haptics = LocalStudioHaptics.current
    var lastScrubNotch by remember { mutableIntStateOf(-1) }
    Box(
        modifier = modifier
            .graphicsLayer()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0A0912))
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(frames.size) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        haptics.click()
                        lastScrubNotch = (frac * 40f).roundToInt()
                        onScrubFraction(frac)
                    }
                }
                .pointerInput(frames.size) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val frac = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val notch = (frac * 40f).roundToInt()
                        if (notch != lastScrubNotch) {
                            lastScrubNotch = notch
                            val fIdx = (frac * frames.lastIndex.coerceAtLeast(0)).roundToInt().coerceIn(0, frames.lastIndex.coerceAtLeast(0))
                            val fdNow = frames.getOrNull(fIdx)
                            val intensity = if (fdNow != null) {
                                val sNorm = (fdNow.speedKmh / max(10.0, stats.statMaxSpeed)).toFloat().coerceIn(0f, 1f)
                                val pNorm = (abs(fdNow.watts) / max(200.0, stats.statMaxWatts)).toFloat().coerceIn(0f, 1f)
                                max(sNorm, pNorm)
                            } else 0.4f
                            haptics.graphFeel(intensity)
                        }
                        onScrubFraction(frac)
                    }
                }
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val valid = frames.isNotEmpty() && w > 4f && h > 4f
                    val totalDur = max(0.01, stats.logDuration)
                    val inX = if (valid) ((inTime / totalDur).toFloat() * w).coerceIn(0f, w) else 0f
                    val outX = if (valid) ((outTime / totalDur).toFloat() * w).coerceIn(0f, w) else 0f
                    val spdPath = Path()
                    val spdFillPath = Path()
                    val pwrPath = Path()

                    if (valid) {
                        val padTop = 6.dp.toPx()
                        val padBottom = 3.dp.toPx()
                        val usableH = (h - padTop - padBottom).coerceAtLeast(4f)
                        val bottomY = h - padBottom
                        val samples = min(130, max(28, (w / 3f).toInt()))
                        val maxSpd = max(10.0, stats.statMaxSpeed)
                        val maxW = max(200.0, max(stats.statMaxWatts, abs(stats.statMaxBatAmps * stats.statMaxVolt)))

                        for (i in 0 until samples) {
                            val frac = i.toFloat() / (samples - 1).coerceAtLeast(1)
                            val fIdx = (frac * frames.lastIndex).roundToInt().coerceIn(0, frames.lastIndex)
                            val fd = frames[fIdx]
                            val x = frac * w

                            val spdNorm = (fd.speedKmh / maxSpd).toFloat().coerceIn(0f, 1f)
                            val pwrNorm = (abs(fd.watts) / maxW).toFloat().coerceIn(0f, 1f)

                            val sy = bottomY - spdNorm * usableH
                            val py = bottomY - pwrNorm * usableH

                            if (i == 0) {
                                spdPath.moveTo(x, sy)
                                spdFillPath.moveTo(x, bottomY)
                                spdFillPath.lineTo(x, sy)
                                pwrPath.moveTo(x, py)
                            } else {
                                spdPath.lineTo(x, sy)
                                spdFillPath.lineTo(x, sy)
                                pwrPath.lineTo(x, py)
                            }
                            if (i == samples - 1) {
                                spdFillPath.lineTo(x, bottomY)
                                spdFillPath.close()
                            }
                        }
                    }

                    val fillBrush = Brush.verticalGradient(
                        colors = listOf(
                            colors.accentPrimary.copy(alpha = 0.24f),
                            colors.accentPrimary.copy(alpha = 0.02f)
                        )
                    )
                    val trimTintColor = colors.accentPrimary.copy(alpha = 0.09f)
                    val pwrColor = colors.accentSecondary.copy(alpha = 0.90f)
                    val spdColor = colors.accentPrimary
                    val pwrStroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val spdStroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val inColor = colors.good.copy(alpha = 0.85f)
                    val outColor = colors.bad.copy(alpha = 0.85f)
                    val markerStroke = 1.5.dp.toPx()
                    val playStroke = 2.dp.toPx()
                    val auraStroke = 7.dp.toPx()
                    val auraColor = colors.accentPrimary.copy(alpha = 0.30f)
                    val rulerTicks = 40
                    val rulerColor = Color.White.copy(alpha = 0.18f)
                    val rulerMajorColor = Color.White.copy(alpha = 0.34f)
                    val rulerStroke = 0.85.dp.toPx()
                    val minorH = 3.dp.toPx()
                    val majorH = 6.dp.toPx()

                    onDrawBehind {
                        if (!valid) return@onDrawBehind

                        // Active trim window tint
                        drawRect(
                            color = trimTintColor,
                            topLeft = Offset(min(inX, outX), 0f),
                            size = Size(abs(outX - inX), h)
                        )

                        drawPath(path = spdFillPath, brush = fillBrush)
                        drawPath(path = pwrPath, color = pwrColor, style = pwrStroke)
                        drawPath(path = spdPath, color = spdColor, style = spdStroke)

                        // Diegetic broadcast jog-wheel ruler ticks along bottom edge
                        for (t in 1 until rulerTicks) {
                            val rx = (t.toFloat() / rulerTicks.toFloat()) * w
                            val isMajor = t % 5 == 0
                            drawLine(
                                color = if (isMajor) rulerMajorColor else rulerColor,
                                start = Offset(rx, h - (if (isMajor) majorH else minorH)),
                                end = Offset(rx, h),
                                strokeWidth = rulerStroke
                            )
                        }

                        // Trim markers
                        drawLine(inColor, Offset(inX, 0f), Offset(inX, h), strokeWidth = markerStroke)
                        drawLine(outColor, Offset(outX, 0f), Offset(outX, h), strokeWidth = markerStroke)

                        // Playhead cursor with subtle active playback aura
                        val lastIdx = max(1, frames.lastIndex)
                        val playX = ((currentFrameIndexProvider().toFloat() / lastIdx.toFloat()) * w).coerceIn(0f, w)
                        if (isPlaying) {
                            drawLine(auraColor, Offset(playX, 0f), Offset(playX, h), strokeWidth = auraStroke)
                        }
                        drawLine(Color.White, Offset(playX, 0f), Offset(playX, h), strokeWidth = playStroke)
                    }
                }
        )

        // Clean v2.1 top-left legend
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(colors.accentPrimary))
                Text("Speed", fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFD5D2E3))
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(colors.accentSecondary))
                Text("Power", fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFD5D2E3))
            }
        }
    }
}

@Composable
private fun ReferenceVideoUnderlay(
    videoInfo: ReferenceVideoInfo,
    timelineSeconds: Double,
    isPlaying: Boolean,
    playbackRate: Double,
    muted: Boolean,
    modifier: Modifier = Modifier
) {
    val latestTimelineSeconds by rememberUpdatedState(timelineSeconds)
    var mediaPlayer by remember(videoInfo.uriString) { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(videoInfo.uriString) { mutableStateOf(false) }
    var lastSeekWallMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(videoInfo.uriString) {
        onDispose {
            runCatching {
                mediaPlayer?.stop()
                mediaPlayer?.release()
            }
            mediaPlayer = null
            isPrepared = false
        }
    }

    LaunchedEffect(muted, isPrepared, mediaPlayer) {
        val mp = mediaPlayer ?: return@LaunchedEffect
        if (!isPrepared) return@LaunchedEffect
        val vol = if (muted) 0f else 1f
        runCatching { mp.setVolume(vol, vol) }
    }

    LaunchedEffect(isPlaying, playbackRate, isPrepared, mediaPlayer) {
        val mp = mediaPlayer ?: return@LaunchedEffect
        if (!isPrepared) return@LaunchedEffect
        runCatching {
            if (isPlaying) {
                val targetMs = (latestTimelineSeconds * 1000.0).roundToInt().coerceIn(0, max(0, mp.duration - 10))
                if (abs(mp.currentPosition - targetMs) > 65) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        mp.seekTo(targetMs.toLong(), MediaPlayer.SEEK_CLOSEST)
                    } else {
                        mp.seekTo(targetMs)
                    }
                }
                runCatching {
                    val pp = mp.playbackParams
                    pp.speed = playbackRate.toFloat().coerceIn(0.25f, 4.0f)
                    mp.playbackParams = pp
                }
                if (!mp.isPlaying) mp.start()
            } else {
                if (mp.isPlaying) mp.pause()
            }
        }
    }

    LaunchedEffect(timelineSeconds, isPlaying, isPrepared, mediaPlayer) {
        val mp = mediaPlayer ?: return@LaunchedEffect
        if (!isPrepared) return@LaunchedEffect
        val targetMs = (timelineSeconds * 1000.0).roundToInt().coerceIn(0, max(0, mp.duration - 10))
        val drift = abs(mp.currentPosition - targetMs)
        val now = System.currentTimeMillis()
        if (!isPlaying) {
            if (drift > 25 && now - lastSeekWallMs >= 35L) {
                lastSeekWallMs = now
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        mp.seekTo(targetMs.toLong(), MediaPlayer.SEEK_CLOSEST)
                    } else {
                        mp.seekTo(targetMs)
                    }
                }
            }
        } else if (drift > 240 && now - lastSeekWallMs >= 350L) {
            lastSeekWallMs = now
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    mp.seekTo(targetMs.toLong(), MediaPlayer.SEEK_CLOSEST)
                } else {
                    mp.seekTo(targetMs)
                }
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    private var boundSurface: Surface? = null

                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                        runCatching {
                            mediaPlayer?.setSurface(null)
                            mediaPlayer?.release()
                        }
                        mediaPlayer = null
                        isPrepared = false
                        boundSurface?.release()
                        val s = Surface(surface)
                        boundSurface = s
                        var mp: MediaPlayer? = null
                        val ok = runCatching {
                            mp = MediaPlayer().also { player ->
                                player.setDataSource(ctx, Uri.parse(videoInfo.uriString))
                                player.setSurface(s)
                                player.setOnPreparedListener { preparedMp ->
                                    isPrepared = true
                                    val vol = if (muted) 0f else 1f
                                    runCatching { preparedMp.setVolume(vol, vol) }
                                    updateTextureAspectTransform(this@apply, width, height, preparedMp.videoWidth, preparedMp.videoHeight)
                                    val seekMs = (latestTimelineSeconds * 1000.0).roundToInt().coerceIn(0, max(0, preparedMp.duration - 10))
                                    runCatching {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                            preparedMp.seekTo(seekMs.toLong(), MediaPlayer.SEEK_CLOSEST)
                                        } else {
                                            preparedMp.seekTo(seekMs)
                                        }
                                    }
                                }
                                player.setOnVideoSizeChangedListener { _, vw, vh ->
                                    updateTextureAspectTransform(this@apply, this@apply.width, this@apply.height, vw, vh)
                                }
                                player.prepareAsync()
                            }
                            mediaPlayer = mp
                        }
                        if (ok.isFailure) {
                            runCatching { mp?.release() }
                            boundSurface?.release()
                            boundSurface = null
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                        val mp = mediaPlayer ?: return
                        updateTextureAspectTransform(this@apply, width, height, mp.videoWidth, mp.videoHeight)
                    }

                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                        runCatching {
                            mediaPlayer?.setSurface(null)
                            mediaPlayer?.release()
                        }
                        mediaPlayer = null
                        isPrepared = false
                        boundSurface?.release()
                        boundSurface = null
                        return true
                    }

                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                }
            }
        }
    )
}

private fun updateTextureAspectTransform(
    view: TextureView,
    viewWidth: Int,
    viewHeight: Int,
    videoWidth: Int,
    videoHeight: Int
) {
    if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) return
    val vw = viewWidth.toFloat()
    val vh = viewHeight.toFloat()
    val aspectVideo = videoWidth.toFloat() / videoHeight.toFloat()
    val aspectView = vw / vh
    val scaleX: Float
    val scaleY: Float
    if (aspectVideo > aspectView) {
        scaleX = 1f
        scaleY = (vw / aspectVideo) / vh
    } else {
        scaleX = (vh * aspectVideo) / vw
        scaleY = 1f
    }
    val matrix = Matrix()
    matrix.setScale(scaleX, scaleY, vw * 0.5f, vh * 0.5f)
    view.setTransform(matrix)
}

private fun formatClockSec(sec: Double): String {
    val safe = max(0.0, sec)
    val mins = (safe / 60.0).toInt()
    val rem = safe - mins * 60.0
    return String.format(Locale.US, "%02d:%05.2f", mins, rem)
}
