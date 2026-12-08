@file:OptIn(ExperimentalSharedTransitionApi::class, ExperimentalFoundationApi::class)

package com.prabhjot.shots

import android.content.Context
import android.util.LruCache
import android.util.Size
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.prabhjot.core.ui.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Thumbs {
    private val cache = LruCache<Long, ImageBitmap>(500)
    fun peek(id: Long): ImageBitmap? = cache.get(id)
    fun load(context: Context, item: MediaItem, px: Int = 320): ImageBitmap? = cache.get(item.id) ?: try {
        context.contentResolver.loadThumbnail(item.uri, Size(px, px), null).asImageBitmap().also { cache.put(item.id, it) }
    } catch (_: Exception) {
        null
    }
}

@Composable
fun rememberThumb(item: MediaItem): ImageBitmap? {
    val context = LocalContext.current
    val state by produceState(initialValue = Thumbs.peek(item.id), item.id) {
        if (value == null) value = withContext(Dispatchers.IO) { Thumbs.load(context, item) }
    }
    return state
}

sealed interface GridEntry {
    val key: Any
    data class Header(val label: String) : GridEntry { override val key get() = "h_$label" }
    data class Cell(val item: MediaItem) : GridEntry { override val key get() = item.id }
}

private val dayFmt = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())
private val dayYearFmt = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())

fun dayLabel(time: Long): String {
    val zone = ZoneId.systemDefault()
    val d = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    return when {
        d == today -> "Today"
        d == today.minusDays(1) -> "Yesterday"
        d.year == today.year -> d.format(dayFmt)
        else -> d.format(dayYearFmt)
    }
}

/** Groups newest-first items under day headers. */
fun buildEntries(items: List<MediaItem>): List<GridEntry> {
    val out = ArrayList<GridEntry>(items.size + 64)
    var last: String? = null
    for (item in items) {
        val label = dayLabel(item.taken)
        if (label != last) {
            out += GridEntry.Header(label)
            last = label
        }
        out += GridEntry.Cell(item)
    }
    return out
}

fun formatDuration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * The photo grid. Pinch with two fingers to change the number of columns (like Google Photos);
 * tap opens, long-press starts selecting.
 */
@Composable
fun MediaGrid(
    entries: List<GridEntry>,
    columns: Int,
    onColumnsChange: (Int) -> Unit,
    state: LazyGridState,
    selection: Set<Long>,
    shared: SharedTransitionScope,
    visibility: AnimatedVisibilityScope,
    onOpen: (MediaItem) -> Unit,
    onLongPress: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(bottom = 120.dp),
    header: (@Composable () -> Unit)? = null,
) {
    val haptics = LocalHapticFeedback.current
    val selecting = selection.isNotEmpty()
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = state,
        modifier = modifier
            .fillMaxSize()
            .pointerInput(columns) {
                // Two-finger pinch only; single-finger scrolling is left to the grid.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var zoom = 1f
                    var changed = false
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break
                        if (event.changes.count { it.pressed } >= 2 && !changed) {
                            zoom *= event.calculateZoom()
                            if (zoom > 1.35f && columns > 2) { onColumnsChange(columns - 1); changed = true; haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                            if (zoom < 0.75f && columns < 6) { onColumnsChange(columns + 1); changed = true; haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    }
                }
            },
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (header != null) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "header", contentType = "header") { header() }
        }
        items(
            entries,
            key = { it.key },
            span = { if (it is GridEntry.Header) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
            contentType = { if (it is GridEntry.Header) "day" else "cell" },
        ) { entry ->
            when (entry) {
                is GridEntry.Header -> Text(
                    entry.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .animateItem()
                        .padding(start = 12.dp, top = 16.dp, bottom = 8.dp),
                )
                is GridEntry.Cell -> Tile(
                    item = entry.item,
                    selected = entry.item.id in selection,
                    selecting = selecting,
                    shared = shared,
                    visibility = visibility,
                    onClick = { onOpen(entry.item) },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongPress(entry.item)
                    },
                    modifier = Modifier.animateItem(placementSpec = Motion.smooth(IntOffset.VisibilityThreshold)),
                )
            }
        }
    }
}

@Composable
private fun Tile(
    item: MediaItem,
    selected: Boolean,
    selecting: Boolean,
    shared: SharedTransitionScope,
    visibility: AnimatedVisibilityScope,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumb = rememberThumb(item)
    val scale by animateFloatAsState(if (selected) 0.86f else 1f, Motion.snappy(), label = "sel")
    val corner by animateFloatAsState(if (selected) 18f else 2f, Motion.snappy(), label = "corner")
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .semantics { contentDescription = if (item.isVideo) "Open video" else "Open photo" }
            .combinedClickable(interactionSource = interaction, indication = null, onClick = onClick, onLongClick = onLongClick),
    ) {
        with(shared) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .sharedElement(rememberSharedContentState("media-${item.id}"), visibility)
                    .clip(RoundedCornerShape(corner.dp)),
            ) {
                thumb?.let { Image(it, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
        }
        if (item.isVideo) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(12.dp))
                    Text(formatDuration(item.durationMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (item.favorite && !selecting) {
            Icon(
                Icons.Filled.Favorite, null, tint = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(5.dp).size(14.dp),
            )
        }
        if (selecting) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp))
            }
        }
    }
}
