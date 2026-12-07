@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.notilog.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import android.content.Context
import android.widget.Toast
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import com.prabhjot.notilog.service.NotificationActions
import android.util.LruCache
import com.prabhjot.notilog.ai.NotificationSearch
import com.prabhjot.notilog.data.NotificationEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * iOS-style motion: critically-damped-ish springs with just a hint of overshoot,
 * instead of fixed-duration easing curves. Everything interruptible, nothing linear.
 */
object Motion {
    fun <T> smooth(visibilityThreshold: T? = null): SpringSpec<T> =
        spring(dampingRatio = 0.86f, stiffness = 380f, visibilityThreshold = visibilityThreshold)

    fun <T> snappy(visibilityThreshold: T? = null): SpringSpec<T> =
        spring(dampingRatio = 0.72f, stiffness = 700f, visibilityThreshold = visibilityThreshold)

    fun <T> gentle(visibilityThreshold: T? = null): SpringSpec<T> =
        spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow, visibilityThreshold = visibilityThreshold)
}

/** Shrinks slightly while pressed and springs back on release, like iOS list cells and buttons. */
@Composable
fun Modifier.springPress(interactionSource: MutableInteractionSource, pressedScale: Float = 0.965f): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = Motion.snappy(),
        label = "press",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Rises and fades in once, staggered by [index]. Rows composed with [enabled] = false
 * (e.g. while scrolling later) just appear, so scrolling never replays the intro.
 */
@Composable
fun Modifier.staggeredEntrance(index: Int, enabled: Boolean): Modifier {
    val progress = remember { Animatable(if (enabled) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (progress.value < 1f) {
            delay(index.coerceAtMost(12) * 40L)
            progress.animateTo(1f, Motion.gentle())
        }
    }
    return this.graphicsLayer {
        alpha = progress.value.coerceIn(0f, 1f)
        translationY = (1f - progress.value) * 28.dp.toPx()
        val s = 0.96f + 0.04f * progress.value
        scaleX = s
        scaleY = s
    }
}

/**
 * Revealed when a notification is expanded. "Open" fires the notification's own tap action
 * (straight into that chat/email/etc.); if the app has since withdrawn it, opens the app instead.
 */
@Composable
private fun OpenActions(entry: NotificationEntry) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val direct = remember(entry.key) { NotificationActions.canOpenDirectly(entry.key) }
    val interaction = remember { MutableInteractionSource() }

    Row(
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalButton(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                when (NotificationActions.open(context, entry.key, entry.pkg)) {
                    NotificationActions.Result.OpenedNotification -> Unit
                    NotificationActions.Result.OpenedApp -> if (direct) {
                        Toast.makeText(context, "That notification expired, so ${entry.app} was opened instead", Toast.LENGTH_SHORT).show()
                    }
                    NotificationActions.Result.Failed ->
                        Toast.makeText(context, "Couldn't open ${entry.app}", Toast.LENGTH_SHORT).show()
                }
            },
            interactionSource = interaction,
            modifier = Modifier.springPress(interaction, pressedScale = 0.93f),
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.size(ButtonDefaults.IconSpacing))
            Text(if (direct) "Open" else "Open ${entry.app}", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (!direct) {
        Text(
            text = "The original notification is gone, so this opens the app.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )
    }
}

/** Expressive "segmented list" shapes: big outer corners, tight inner corners. */
fun segmentShape(index: Int, count: Int): Shape {
    val big = 24.dp
    val small = 6.dp
    return when {
        count == 1 -> RoundedCornerShape(big)
        index == 0 -> RoundedCornerShape(big, big, small, small)
        index == count - 1 -> RoundedCornerShape(small, small, big, big)
        else -> RoundedCornerShape(small)
    }
}

private object AppIcons {
    private val cache = LruCache<String, ImageBitmap>(80)

    fun peek(pkg: String): ImageBitmap? = cache.get(pkg)

    fun load(context: Context, pkg: String): ImageBitmap? = cache.get(pkg) ?: try {
        context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap().also { cache.put(pkg, it) }
    } catch (_: Exception) {
        null
    }
}

@Composable
fun AppIcon(pkg: String, label: String, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val icon by produceState(initialValue = AppIcons.peek(pkg), pkg) {
        value = withContext(Dispatchers.IO) { AppIcons.load(context, pkg) }
    }
    val bmp = icon
    if (bmp != null) {
        Image(bitmap = bmp, contentDescription = null, modifier = modifier.size(size))
    } else {
        Box(
            modifier = modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label.take(1).uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

/** A slowly spinning Material shape with an icon inside — the "alive" indicator. */
@Composable
fun ShapeBadge(
    icon: ImageVector = Icons.Filled.Notifications,
    spinning: Boolean,
    container: Color,
    content: Color,
    size: Dp = 64.dp,
    shape: Shape = MaterialShapes.Cookie9Sided.toShape(),
) {
    val transition = rememberInfiniteTransition(label = "badge")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing)),
        label = "rotation",
    )
    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer { rotationZ = if (spinning) rotation else 0f }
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
                .graphicsLayer { rotationZ = if (spinning) -rotation else 0f },
        )
    }
}

@Composable
fun NotificationRow(
    entry: NotificationEntry,
    shape: Shape,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Surface(
        onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onClick()
        },
        shape = shape,
        color = if (expanded) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer,
        interactionSource = interaction,
        modifier = modifier
            .springPress(interaction)
            .fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .animateContentSize(Motion.smooth())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            AppIcon(entry.pkg, entry.app, 36.dp, Modifier.padding(top = 2.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = entry.app,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = NotificationSearch.timeLabel(entry.postTime),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (entry.title.isNotBlank()) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = if (expanded) Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (entry.body.isNotBlank()) {
                    Text(
                        text = entry.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (expanded) {
                    OpenActions(entry)
                    val extra = listOfNotNull(
                        entry.subText,
                        "${NotificationSearch.dayLabel(entry.postTime)} at ${NotificationSearch.timeLabel(entry.postTime)}",
                    ).joinToString(" · ")
                    Text(
                        text = extra,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}
