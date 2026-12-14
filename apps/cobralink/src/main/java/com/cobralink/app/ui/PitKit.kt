package com.cobralink.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cobralink.app.ui.theme.CobraColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/*
 * CobraLink "pit bench" kit.
 *
 * Colour has one job each:
 *   magenta  – the brand and where you are (selection, navigation)
 *   yellow   – something that will be WRITTEN to the ESC (staged values, the write control)
 *   cyan     – live link / telemetry
 *   green/red – result of an operation
 * Borders only appear when they mean something (a staged edit, a warning); plain panels are flat.
 */

object Pit {
    val PanelShape = RoundedCornerShape(20.dp)
    val RowRadius = 20.dp
    val ControlShape = RoundedCornerShape(16.dp)
}

/** Flat raised panel. [edge] draws a 4 dp stripe on the left edge in that colour (state, not decoration). */
@Composable
fun PitPanel(
    modifier: Modifier = Modifier,
    edge: Color? = null,
    shape: Shape = Pit.PanelShape,
    padding: Dp = 16.dp,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CobraColors.Surface)
            .then(
                if (edge != null) Modifier.drawBehind {
                    drawRect(edge, size = Size(4.dp.toPx(), size.height))
                } else Modifier
            )
            .padding(start = if (edge != null) padding + 4.dp else padding, end = padding, top = padding, bottom = padding)
    ) { content() }
}

/** Section title in the condensed face, sentence case. */
@Composable
fun PitSectionTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(
        modifier = modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp, start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = CobraColors.TextSecondary,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke(this)
    }
}

/** Small rounded status chip: a dot plus a word. */
@Composable
fun PitChip(text: String, color: Color, modifier: Modifier = Modifier, dot: Boolean = true) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dot) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

enum class LinkStep { OFF, WORKING, OK, ATTENTION }

/**
 * The three things that must be true before you can program an ESC, drawn as one chain:
 * phone ↔ B-Link (Bluetooth), B-Link unlocked (PIN), ESC in Castle Link mode. This is a real
 * sequence, so it is shown as one; each link lights up as it is made.
 */
@Composable
fun LinkChain(
    steps: List<Pair<String, LinkStep>>,
    captions: List<String>,
    modifier: Modifier = Modifier
) {
    val colors = steps.map { (_, s) ->
        when (s) {
            LinkStep.OK -> CobraColors.InfoBlue
            LinkStep.WORKING -> CobraColors.Primary
            LinkStep.ATTENTION -> CobraColors.Amber
            LinkStep.OFF -> CobraColors.TextMuted
        }
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(28.dp)) {
            val n = steps.size
            val r = 9.dp.toPx()
            val cy = size.height / 2
            val xs = List(n) { i -> r + (size.width - 2 * r) * i / (n - 1).coerceAtLeast(1) }
            for (i in 0 until n - 1) {
                val made = steps[i].second == LinkStep.OK && steps[i + 1].second != LinkStep.OFF
                drawLine(
                    color = if (made) CobraColors.InfoBlue else CobraColors.Border,
                    start = Offset(xs[i] + r + 4.dp.toPx(), cy),
                    end = Offset(xs[i + 1] - r - 4.dp.toPx(), cy),
                    strokeWidth = 3.dp.toPx(),
                    pathEffect = if (made) null else PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx()))
                )
            }
            xs.forEachIndexed { i, x ->
                when (steps[i].second) {
                    LinkStep.OK -> drawCircle(colors[i], r, Offset(x, cy))
                    LinkStep.OFF -> drawCircle(colors[i], r - 1.dp.toPx(), Offset(x, cy), style = Stroke(2.dp.toPx()))
                    else -> {
                        drawCircle(colors[i].copy(alpha = 0.25f), r + 4.dp.toPx(), Offset(x, cy))
                        drawCircle(colors[i], r, Offset(x, cy))
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            steps.forEachIndexed { i, (name, _) ->
                val align = when (i) {
                    0 -> TextAlign.Start
                    steps.lastIndex -> TextAlign.End
                    else -> TextAlign.Center
                }
                Column(Modifier.weight(1f), horizontalAlignment = when (i) {
                    0 -> Alignment.Start
                    steps.lastIndex -> Alignment.End
                    else -> Alignment.CenterHorizontally
                }) {
                    Text(name, style = MaterialTheme.typography.titleSmall, color = CobraColors.TextPrimary, textAlign = align)
                    Text(
                        captions.getOrElse(i) { "" },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors[i].takeIf { steps[i].second != LinkStep.OFF } ?: CobraColors.TextMuted,
                        textAlign = align,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * The one control that changes the ESC. A tap does nothing; you hold it for [holdMillis] while a yellow
 * band fills from left to right, then it fires. Letting go early cancels. Accessibility: a semantic click
 * still triggers it (TalkBack users confirm by double-tap).
 */
@Composable
fun HoldToWriteButton(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    holdMillis: Int = 1100,
    onConfirmed: () -> Unit
) {
    val view = LocalView.current
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var pressed by remember { mutableStateOf(false) }
    val lift by animateFloatAsState(if (pressed) 0.97f else 1f, spring(dampingRatio = 0.6f), label = "holdLift")
    val track = if (enabled) CobraColors.AmberDark else CobraColors.SurfaceVariant
    val ink = if (enabled) CobraColors.Amber else CobraColors.TextMuted

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .graphicsLayer { scaleX = lift; scaleY = lift }
            .clip(Pit.ControlShape)
            .background(track)
            .border(1.5.dp, ink.copy(alpha = if (enabled) 0.8f else 0.3f), Pit.ControlShape)
            .semantics {
                role = Role.Button
                contentDescription = label
                if (enabled) onClick { onConfirmed(); true }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown()
                    pressed = true
                    CobraHaptics.tick(view)
                    job = scope.launch {
                        progress.snapTo(0f)
                        progress.animateTo(1f, tween(holdMillis, easing = LinearEasing))
                        CobraHaptics.confirm(view)
                        onConfirmed()
                        progress.animateTo(0f, tween(250))
                    }
                    waitForUpOrCancellation()
                    pressed = false
                    if (progress.value < 1f) {
                        job?.cancel()
                        scope.launch { progress.animateTo(0f, tween(180)) }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // The fill: solid yellow growing from the left edge.
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress.value.coerceIn(0f, 1f))
                .align(Alignment.CenterStart)
                .background(CobraColors.Amber)
        )
        val filled = progress.value > 0.5f
        Text(
            text = if (pressed && progress.value < 1f) "Keep holding…" else label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (filled) Color(0xFF1A1500) else ink,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }
}

/** Grouped list row shape: only the first and last rows of a group are rounded. */
fun groupRowShape(index: Int, count: Int): Shape {
    val r = Pit.RowRadius
    val small = 6.dp
    return RoundedCornerShape(
        topStart = if (index == 0) r else small,
        topEnd = if (index == 0) r else small,
        bottomStart = if (index == count - 1) r else small,
        bottomEnd = if (index == count - 1) r else small
    )
}
