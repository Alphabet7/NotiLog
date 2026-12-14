package com.veschud.studio.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.veschud.studio.engine.HudCanvasRenderer
import com.veschud.studio.ui.theme.LocalStudioColors
import kotlin.math.roundToInt

/**
 * Tactile spring press scale micro-interaction for touch surfaces and buttons.
 */
fun Modifier.studioPressScale(
    pressedScale: Float = 0.965f,
    interactionSource: MutableInteractionSource? = null
): Modifier = composed {
    val src = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.58f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "pressScale"
    )
    this.graphicsLayer {
        val s = scaleState.value
        scaleX = s
        scaleY = s
    }
}

fun Modifier.tactileClickable(
    pressedScale: Float = 0.965f,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.58f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "tactileScale"
    )
    this
        .graphicsLayer {
            val s = scaleState.value
            scaleX = s
            scaleY = s
        }
        .clickable(
            interactionSource = src,
            indication = LocalIndication.current,
            enabled = enabled,
            onClick = onClick
        )
}

@Composable
fun StudioScreenIntro(
    stepBadge: String?,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val colors = LocalStudioColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (!stepBadge.isNullOrBlank()) {
            Text(
                text = stepBadge.uppercase(java.util.Locale.US),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.8.sp,
                color = colors.accentPrimary
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            color = colors.textMain
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
            lineHeight = 16.sp
        )
    }
}

@Composable
fun ProgressiveSectionCard(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    levelTag: String? = null,
    accentColor: Color = LocalStudioColors.current.accentPrimary,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalStudioColors.current
    val haptics = LocalStudioHaptics.current
    val borderColor by animateColorAsState(
        targetValue = if (expanded) colors.borderStrong else colors.borderSubtle,
        animationSpec = tween(220),
        label = "cardBorder"
    )
    val chevronRotationState = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "chevronRot"
    )
    Surface(
        color = colors.bgCard,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(0.65.dp, borderColor),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        haptics.tick()
                        onToggle()
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = colors.textMain,
                            maxLines = 2,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (!levelTag.isNullOrBlank()) {
                            Surface(
                                color = accentColor.copy(alpha = 0.13f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = levelTag,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = accentColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Icon(
                    imageVector = Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                    tint = if (expanded) accentColor else colors.textMuted,
                    modifier = Modifier.graphicsLayer { rotationZ = chevronRotationState.value }
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(180)) + expandVertically(
                    animationSpec = spring(
                        dampingRatio = 0.86f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ),
                exit = fadeOut(tween(140)) + shrinkVertically(tween(180))
            ) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content
                )
            }
        }
    }
}

@Composable
fun StudioGroupedSection(
    title: String,
    accentColor: Color,
    trailingHint: String? = null,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalStudioColors.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = accentColor,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!trailingHint.isNullOrBlank()) {
                    Text(
                        text = trailingHint,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp
                )
            }
        }

        Surface(
            color = colors.bgCard,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(0.6.dp, colors.borderSubtle),
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content
            )
        }
    }
}

@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    val colors = LocalStudioColors.current
    HorizontalDivider(
        modifier = modifier.fillMaxWidth(),
        thickness = 0.6.dp,
        color = colors.dividerHairline
    )
}

@Composable
fun ExpressiveSliderRow(
    title: String,
    valueBadge: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    subtitle: String? = null,
    accentColor: Color = LocalStudioColors.current.accentPrimary
) {
    val colors = LocalStudioColors.current
    val haptics = LocalStudioHaptics.current
    val interactionSource = remember { MutableInteractionSource() }
    val isDragging by interactionSource.collectIsDraggedAsState()
    val badgeScale by animateFloatAsState(
        targetValue = if (isDragging) 1.09f else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
        label = "sliderBadgeScale"
    )
    var lastHapticNotch by remember { mutableIntStateOf(value.roundToInt()) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                color = colors.bgDeep,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(0.6.dp, colors.borderSubtle),
                modifier = Modifier.graphicsLayer {
                    scaleX = badgeScale
                    scaleY = badgeScale
                }
            ) {
                Text(
                    text = valueBadge,
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }

        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = { next ->
                val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.001f)
                val normalizedStep = (((next - valueRange.start) / span) * 28f).roundToInt()
                if (normalizedStep != lastHapticNotch) {
                    lastHapticNotch = normalizedStep
                    haptics.tick()
                }
                onValueChange(next)
            },
            valueRange = valueRange,
            interactionSource = interactionSource,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = colors.bgDeep
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
        )
    }
}

@Composable
fun <T> StudioSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = LocalStudioColors.current.accentPrimary
) {
    val colors = LocalStudioColors.current
    val haptics = LocalStudioHaptics.current
    val selIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val count = options.size.coerceAtLeast(1)
    val pillBgColor by animateColorAsState(
        targetValue = activeColor,
        animationSpec = tween(220),
        label = "segActiveBg"
    )
    Surface(
        color = colors.bgDeep,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(0.75.dp, colors.borderSubtle),
        modifier = modifier.fillMaxWidth()
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp)
        ) {
            val segW = maxWidth / count
            val pillOffset by animateDpAsState(
                targetValue = segW * selIndex,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
                label = "segIndicatorOffset"
            )
            // Sliding active pill indicator
            Box(
                modifier = Modifier
                    .offset(x = pillOffset)
                    .width(segW)
                    .height(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(pillBgColor)
            )
            Row(
                modifier = Modifier.fillMaxWidth()
            ) {
                options.forEach { (item, label) ->
                    val isSelected = item == selected
                    val fg by animateColorAsState(
                        targetValue = if (isSelected) Color(HudCanvasRenderer.getContrastTextOnColor(activeColor.toArgb())) else colors.textMuted,
                        animationSpec = tween(160),
                        label = "segFg"
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .tactileClickable(pressedScale = 0.95f) {
                                if (item != selected) {
                                    haptics.click()
                                } else {
                                    haptics.tick()
                                }
                                onSelect(item)
                            }
                            .padding(horizontal = if (count >= 4) 3.dp else 6.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = label,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                            fontSize = if (count >= 4) 10.5.sp else 12.sp,
                            color = fg,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@JvmName("StudioSegmentedControlIndexed")
@Composable
fun StudioSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = LocalStudioColors.current.accentPrimary
) {
    StudioSegmentedControl(
        options = options.mapIndexed { idx, label -> idx to label },
        selected = selectedIndex,
        onSelect = onSelectIndex,
        modifier = modifier,
        activeColor = activeColor
    )
}

@Composable
fun LabeledStudioSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    val colors = LocalStudioColors.current
    val haptics = LocalStudioHaptics.current
    var lastHapticNotch by remember { mutableIntStateOf(value.roundToInt()) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.textMain
        )
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = { next ->
                val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.001f)
                val notch = (((next - valueRange.start) / span) * 24f).roundToInt()
                if (notch != lastHapticNotch) {
                    lastHapticNotch = notch
                    haptics.tick()
                }
                onValueChange(next)
            },
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = colors.accentPrimary,
                activeTrackColor = colors.accentPrimary,
                inactiveTrackColor = colors.bgDeep
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
        )
    }
}

@Composable
fun StudioDropdownRow(
    label: String,
    selectedText: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    options: List<String>,
    onSelectIndex: (Int) -> Unit
) {
    val colors = LocalStudioColors.current
    val haptics = LocalStudioHaptics.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        Spacer(Modifier.height(5.dp))
        Box {
            Surface(
                color = colors.bgDeep,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(0.75.dp, colors.borderSubtle),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .tactileClickable(pressedScale = 0.985f) {
                        haptics.click()
                        onExpandedChange(true)
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = selectedText,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                        color = colors.textMain,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { onExpandedChange(false) }
            ) {
                options.forEachIndexed { idx, opt ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = opt,
                                fontWeight = if (opt == selectedText) FontWeight.Bold else FontWeight.Normal,
                                color = if (opt == selectedText) colors.accentPrimary else colors.textMain
                            )
                        },
                        onClick = {
                            haptics.click()
                            onExpandedChange(false)
                            onSelectIndex(idx)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun StudioToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = LocalStudioColors.current
    val haptics = LocalStudioHaptics.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .tactileClickable(pressedScale = 0.985f) {
                val next = !checked
                haptics.toggle(next)
                onCheckedChange(next)
            }
            .padding(vertical = 4.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.textMain
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = { next ->
                haptics.toggle(next)
                onCheckedChange(next)
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = colors.accentPrimary,
                uncheckedThumbColor = colors.textMuted,
                uncheckedTrackColor = colors.bgDeep,
                uncheckedBorderColor = colors.borderSubtle
            )
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioColorPickerDialog(
    title: String,
    initialArgb: Int,
    onDismiss: () -> Unit,
    onSelectColor: (Int) -> Unit
) {
    val colors = LocalStudioColors.current
    var r by remember { mutableFloatStateOf(android.graphics.Color.red(initialArgb).toFloat()) }
    var g by remember { mutableFloatStateOf(android.graphics.Color.green(initialArgb).toFloat()) }
    var b by remember { mutableFloatStateOf(android.graphics.Color.blue(initialArgb).toFloat()) }

    val currentColor = Color(r.roundToInt(), g.roundToInt(), b.roundToInt())
    val swatches = listOf(
        Color(0xFFD63EE8),
        Color(0xFFFDB927),
        Color(0xFF38BDF8),
        Color(0xFF22D39A),
        Color(0xFFF43F5E),
        Color(0xFFF97316),
        Color(0xFFA855F7),
        Color(0xFFFACC15),
        Color(0xFF60A5FA),
        Color(0xFFF4F6FA)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.bgCard,
        title = {
            Text(title, fontWeight = FontWeight.Bold, color = colors.textMain)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(currentColor)
                            .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                    )
                    Text(
                        text = String.format("#%02X%02X%02X", r.roundToInt(), g.roundToInt(), b.roundToInt()),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = colors.textMain
                    )
                }

                Text("Quick Motorsport Swatches", style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    swatches.forEach { sw ->
                        val swArgb = sw.toArgb()
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(sw)
                                .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                                .clickable {
                                    r = android.graphics.Color.red(swArgb).toFloat()
                                    g = android.graphics.Color.green(swArgb).toFloat()
                                    b = android.graphics.Color.blue(swArgb).toFloat()
                                }
                        ) {
                            if (kotlin.math.abs(r - android.graphics.Color.red(swArgb)) < 4 &&
                                kotlin.math.abs(g - android.graphics.Color.green(swArgb)) < 4 &&
                                kotlin.math.abs(b - android.graphics.Color.blue(swArgb)) < 4
                            ) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color(HudCanvasRenderer.getContrastTextOnColor(swArgb)),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                ExpressiveSliderRow("Red", r.roundToInt().toString(), r, 0f..255f, { r = it })
                ExpressiveSliderRow("Green", g.roundToInt().toString(), g, 0f..255f, { g = it })
                ExpressiveSliderRow("Blue", b.roundToInt().toString(), b, 0f..255f, { b = it })
            }
        },
        confirmButton = {
            TextButton(onClick = { onSelectColor(currentColor.toArgb()) }) {
                Text("Apply Color", color = colors.accentPrimary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = colors.textMuted)
            }
        }
    )
}

/**
 * Non-truncating, collision-free metric row used across Performance Details, Setup metadata,
 * Storage preflight, and Telemetry analysis summaries. When label + value are too long to fit
 * comfortably on one line, they wrap cleanly with generous gap instead of mid-word ellipsis.
 */
@Composable
fun CleanMetricRow(
    label: String,
    value: String,
    valueColor: Color = LocalStudioColors.current.textMain,
    monospaceValue: Boolean = true,
    modifier: Modifier = Modifier
) {
    val colors = LocalStudioColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = colors.textMuted,
            modifier = Modifier.weight(0.45f)
        )
        Text(
            text = value,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = if (monospaceValue) FontFamily.Monospace else FontFamily.Default,
            color = valueColor,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.55f)
        )
    }
}
