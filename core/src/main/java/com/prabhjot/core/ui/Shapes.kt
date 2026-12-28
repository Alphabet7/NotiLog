@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.core.ui

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Expressive "segmented list" shapes: big outer corners, tight inner corners. */
fun segmentShape(index: Int, count: Int): Shape = when {
    count == 1 -> OnlySegment
    index == 0 -> FirstSegment
    index == count - 1 -> LastSegment
    else -> MiddleSegment
}

private val OnlySegment = RoundedCornerShape(24.dp)
private val FirstSegment = RoundedCornerShape(24.dp, 24.dp, 6.dp, 6.dp)
private val LastSegment = RoundedCornerShape(6.dp, 6.dp, 24.dp, 24.dp)
private val MiddleSegment = RoundedCornerShape(6.dp)

/** A slowly spinning Material 3 Expressive shape with an icon inside: the "alive" indicator. */
@Composable
fun ShapeBadge(
    icon: ImageVector,
    spinning: Boolean,
    container: Color,
    content: Color,
    size: Dp = 64.dp,
    shape: Shape = MaterialShapes.Cookie9Sided.toShape(),
) {
    // One turn takes 14 s, so 30 steps a second look the same as 120 and cost a quarter of the drawing.
    // Not spinning = no animation running at all.
    val rotation = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(spinning) {
        val from = rotation.floatValue
        if (!spinning) {
            // Glide to a stop instead of freezing; after that nothing is drawn any more.
            if (from != 0f) animate(from, from + 14f, animationSpec = tween(1_100, easing = LinearOutSlowInEasing)) { v, _ -> rotation.floatValue = v }
            return@LaunchedEffect
        }
        val start = withFrameMillis { it }
        while (true) {
            delay(28)
            // Waits for a real screen frame, so it stands still while the app is in the background.
            val now = withFrameMillis { it }
            rotation.floatValue = (from + (now - start) % 14_000 * 360f / 14_000f) % 360f
        }
    }
    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer { rotationZ = rotation.floatValue }
            .clip(shape)
            .background(container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = content,
            modifier = Modifier
                .size(size * 0.45f)
                .graphicsLayer { rotationZ = -rotation.floatValue },
        )
    }
}
