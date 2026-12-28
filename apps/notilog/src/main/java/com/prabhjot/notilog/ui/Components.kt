@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package com.prabhjot.notilog.ui

import com.prabhjot.core.ui.*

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
import androidx.compose.runtime.key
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
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.PersistableBundle
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.OutlinedButton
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
 * Revealed when a notification is expanded. "Open" fires the notification's own tap action
 * (straight into that chat/email/etc.); if the app has since withdrawn it, opens the app instead.
 * The rest: save past 48h, share, copy, stop logging this app, delete.
 */
@Composable
private fun RowActionBar(entry: NotificationEntry, actions: RowActions?) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val direct = remember(entry.key) { NotificationActions.canOpenDirectly(entry.key) }
    val interaction = remember { MutableInteractionSource() }
    val text = listOf(entry.title, entry.body).filter { it.isNotBlank() }.joinToString("\n")

    FlowRow(
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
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
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.size(ButtonDefaults.IconSpacing))
            Text(if (direct) "Open" else "Open ${entry.app}", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (actions != null) {
            OutlinedButton(onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                actions.onTogglePin(entry)
            }) {
                Icon(Icons.Filled.Star, null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text(if (entry.pinned) "Saved" else "Save")
            }
        }
        OutlinedButton(onClick = {
            context.startActivity(
                Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${entry.app}: $text"), null)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }) {
            Icon(Icons.Filled.Share, null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.size(ButtonDefaults.IconSpacing))
            Text("Share")
        }
        OutlinedButton(onClick = {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(privateClip("Notification", text))
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        }) { Text("Copy") }
        actions?.onMute?.let { mute ->
            OutlinedButton(onClick = { mute(entry) }) { Text("Stop logging ${entry.app}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        actions?.onDelete?.let { delete ->
            OutlinedButton(onClick = { delete(entry) }) {
                Icon(Icons.Filled.Delete, null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text("Delete")
            }
        }
    }
    if (!direct) {
        Text(
            text = "The original notification is gone, so Open launches the app.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )
    }
}

/** Marked sensitive: Android hides it in the copy preview and keeps it out of keyboard suggestions. */
fun privateClip(label: String, text: String): ClipData = ClipData.newPlainText(label, text).apply {
    description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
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
    val icon by key(pkg) { produceState(initialValue = AppIcons.peek(pkg)) {
        if (value == null) value = withContext(Dispatchers.IO) { AppIcons.load(context, pkg) }
    } }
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

@Composable
fun NotificationRow(
    entry: NotificationEntry,
    shape: Shape,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    actions: RowActions? = null,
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
                    if (entry.pinned) {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = "Saved",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(14.dp).padding(end = 2.dp),
                        )
                    }
                    Text(
                        text = remember(entry.postTime) { NotificationSearch.timeLabel(entry.postTime) },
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
                    RowActionBar(entry, actions)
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
