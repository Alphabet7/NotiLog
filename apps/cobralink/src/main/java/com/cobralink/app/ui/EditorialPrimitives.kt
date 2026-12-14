package com.cobralink.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cobralink.app.ui.theme.CobraColors

/**
 * Editorial touch interaction: enforces 48dp minimum touch target with restrained
 * opacity press feedback (zero loud circular Material ripples).
 */
fun Modifier.editorialClickable(
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressAlpha by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.72f else 1f,
        animationSpec = tween(durationMillis = 90),
        label = "editorialPressAlpha"
    )
    this
        .heightIn(min = 48.dp)
        .widthIn(min = 48.dp)
        .graphicsLayer { alpha = pressAlpha }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
}

/**
 * Flat Swiss editorial panel: 0dp shadow, razor-sharp 2dp radius, crisp 1px hairline border.
 */
@Composable
fun EditorialPanel(
    modifier: Modifier = Modifier,
    borderColor: Color = CobraColors.Border,
    backgroundColor: Color = CobraColors.Surface,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(2.dp),
        color = backgroundColor,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(content = content)
    }
}

/**
 * Zero-padded Swiss editorial section header (e.g., `01` · `APPEARANCE` · `SYSTEM · 01 / 04`).
 */
@Composable
fun EditorialSectionHeader(
    index: String,
    title: String,
    metadata: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = index,
                fontFamily = if (CobraColors.IsEditorial) FontFamily.Serif else FontFamily.Monospace,
                fontStyle = if (CobraColors.IsEditorial) FontStyle.Italic else FontStyle.Normal,
                fontSize = if (CobraColors.IsEditorial) 14.sp else 11.sp,
                fontWeight = if (CobraColors.IsEditorial) FontWeight.Normal else FontWeight.Bold,
                color = CobraColors.Primary,
                letterSpacing = 0.4.sp
            )
            Text(
                text = if (CobraColors.IsEditorial) title else title.uppercase(),
                fontFamily = if (CobraColors.IsEditorial) FontFamily.Serif else FontFamily.Monospace,
                fontSize = if (CobraColors.IsEditorial) 17.sp else 11.sp,
                fontWeight = if (CobraColors.IsEditorial) FontWeight.Medium else FontWeight.SemiBold,
                color = if (CobraColors.IsEditorial) CobraColors.TextPrimary else CobraColors.TextSecondary,
                letterSpacing = if (CobraColors.IsEditorial) (-0.2).sp else 1.0.sp
            )
        }
        if (metadata != null) {
            Text(
                text = metadata,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                color = CobraColors.Amber,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Flat 3-way segmented control with crisp 1px hairlines and muted purple structural selection.
 */
@Composable
fun <T> EditorialSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(2.dp))
            .background(CobraColors.SurfaceVariant)
            .border(1.dp, CobraColors.Border, RoundedCornerShape(2.dp))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            val bg by animateColorAsState(
                targetValue = if (isSelected) CobraColors.PrimaryContainer else Color.Transparent,
                animationSpec = tween(150),
                label = "segBg_$label"
            )
            val borderCol by animateColorAsState(
                targetValue = if (isSelected) CobraColors.PurpleFocusBorder else Color.Transparent,
                animationSpec = tween(150),
                label = "segBorder_$label"
            )
            val textCol by animateColorAsState(
                targetValue = if (isSelected) CobraColors.TextPrimary else CobraColors.TextSecondary,
                animationSpec = tween(150),
                label = "segTxt_$label"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(bg)
                    .border(1.dp, borderCol, RoundedCornerShape(2.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onSelect(value) }
                    .padding(horizontal = 6.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = textCol,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Framed surrealist editorial "Visual Study" plate for resting moments (Settings, About, empty states).
 */
@Composable
fun VisualStudyPlate(
    studyNo: String,
    caption: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .graphicsLayer { rotationZ = -1.1f }
    ) {
        EditorialPanel {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                ChiaroscuroCobraEngraving(modifier = Modifier.size(124.dp))
            }
            HorizontalDivider(color = CobraColors.Border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Visual study, no. $studyNo",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = CobraColors.TextSecondary
                )
                Text(
                    text = "$caption  ·  $studyNo / 03",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = CobraColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
