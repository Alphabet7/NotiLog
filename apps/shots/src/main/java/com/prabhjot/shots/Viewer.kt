@file:OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.shots

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.ImageDecoder
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem as ExoItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.prabhjot.core.ui.Motion
import com.prabhjot.core.ui.keepVisibleWhenFocused
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Full-screen viewer. Swipe sideways between items, pinch / double-tap to zoom, tap to show/hide the
 * controls, swipe down to fly back into the grid (like Google Photos / iOS Photos).
 */
@Composable
fun Viewer(
    items: List<MediaItem>,
    startIndex: Int,
    vm: GalleryViewModel,
    shared: SharedTransitionScope,
    visibility: AnimatedVisibilityScope,
    onClose: (lastShownId: Long) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))) { items.size }
    var chrome by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    // Vertical drag offset in px, updated synchronously so the release check sees the real distance.
    var dragY by remember { mutableFloatStateOf(0f) }
    var dragStart by remember { mutableStateOf(0L) }
    var height by remember { mutableFloatStateOf(1f) }
    val current = items.getOrNull(pager.currentPage)

    // Immersive: hide the status/navigation bars along with our controls.
    val view = LocalView.current
    DisposableEffect(chrome) {
        val window = (context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (chrome) controller?.show(WindowInsetsCompat.Type.systemBars()) else controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    fun close() = current?.let { onClose(it.id) } ?: onClose(-1)
    BackHandler(enabled = true) { close() } // back from the viewer returns to the grid

    val favLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { }
    val trashLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK && items.size <= 1) close()
    }

    val progress = (abs(dragY) / (height * 0.5f)).coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { height = it.height.toFloat().coerceAtLeast(1f) }
            .background(Color.Black.copy(alpha = 1f - progress))
            // Swipe down (or up) to dismiss, only when not zoomed in.
            .pointerInput(zoomed) {
                if (zoomed) return@pointerInput
                detectVerticalDragGestures(
                    onDragStart = { dragStart = System.currentTimeMillis() },
                    onVerticalDrag = { change, dy ->
                        change.consume()
                        dragY += dy
                    },
                    onDragEnd = {
                        val ms = (System.currentTimeMillis() - dragStart).coerceAtLeast(1)
                        val fastFlick = abs(dragY) / ms > 1.2f && abs(dragY) > height * 0.06f // px per ms
                        if (abs(dragY) > height * 0.15f || fastFlick) close()
                        else scope.launch { animate(dragY, 0f, animationSpec = Motion.smooth()) { v, _ -> dragY = v } }
                    },
                    onDragCancel = { scope.launch { animate(dragY, 0f, animationSpec = Motion.smooth()) { v, _ -> dragY = v } } },
                )
            },
    ) {
        HorizontalPager(
            state = pager,
            userScrollEnabled = !zoomed && dragY == 0f,
            beyondViewportPageCount = 1,
            key = { items[it].id },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = dragY
                    val s = 1f - 0.25f * progress
                    scaleX = s
                    scaleY = s
                },
        ) { page ->
            val item = items[page]
            val isCurrent = page == pager.currentPage
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                with(shared) {
                    val sharedMod = if (isCurrent) Modifier.sharedElement(rememberSharedContentState("media-${item.id}"), visibility) else Modifier
                    if (item.isVideo) {
                        VideoPage(item, playing = isCurrent && pager.settledPage == page, modifier = sharedMod)
                    } else {
                        ZoomableImage(
                            item = item,
                            modifier = sharedMod,
                            onTap = { chrome = !chrome },
                            onZoomChanged = { if (isCurrent) zoomed = it },
                        )
                    }
                }
            }
        }

        // Top bar
        AnimatedVisibility(
            visible = chrome && progress == 0f,
            enter = fadeIn(Motion.smooth()),
            exit = fadeOut(Motion.snappy()),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { close() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                current?.let {
                    Column {
                        Text(dayLabel(it.taken), color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text(
                            SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(it.taken)) + " · " + it.bucket,
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }

        // Bottom bar
        AnimatedVisibility(
            visible = chrome && progress == 0f && current != null,
            enter = fadeIn(Motion.smooth()),
            exit = fadeOut(Motion.snappy()),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val item = current ?: return@AnimatedVisibility
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                    .navigationBarsPadding()
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                BarButton(Icons.Filled.Share, "Share") {
                    context.startActivity(
                        Intent.createChooser(
                            Intent(Intent.ACTION_SEND).setType(item.mime.ifBlank { "*/*" }).putExtra(Intent.EXTRA_STREAM, item.uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                            null,
                        )
                    )
                }
                BarButton(if (item.favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (item.favorite) "Unfavorite" else "Favorite") {
                    favLauncher.launch(IntentSenderRequest.Builder(vm.favoriteRequest(listOf(item), !item.favorite).intentSender).build())
                }
                BarButton(Icons.Filled.Info, "Info") { showInfo = true }
                BarButton(Icons.Filled.Delete, "Delete") {
                    trashLauncher.launch(IntentSenderRequest.Builder(vm.trashRequest(listOf(item)).intentSender).build())
                }
            }
        }
    }

    if (showInfo && current != null) {
        ModalBottomSheet(onDismissRequest = { showInfo = false }) {
            InfoSheet(current, vm)
        }
    }
}

@Composable
private fun BarButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick) { Icon(icon, label, tint = Color.White) }
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

/** Pinch to zoom, double-tap to zoom in/out, pan while zoomed. Single-finger swipes pass through when not zoomed. */
@Composable
private fun ZoomableImage(
    item: MediaItem,
    modifier: Modifier,
    onTap: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val thumb = rememberThumb(item)
    val full by produceState<ImageBitmap?>(null, item.id) {
        value = withContext(Dispatchers.IO) {
            try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, item.uri)) { d, info, _ ->
                    val scale = 2560f / maxOf(info.size.width, info.size.height)
                    if (scale < 1f) d.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
                }.asImageBitmap()
            } catch (_: Exception) {
                null
            }
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()
    val anim = remember { Animatable(1f) }

    fun clamp(o: Offset, s: Float): Offset {
        val maxX = size.width * (s - 1f) / 2f
        val maxY = size.height * (s - 1f) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    Box(
        modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(item.id) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { tap ->
                        val target = if (scale > 1.05f) 1f else 2.5f
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val targetOffset = if (target == 1f) Offset.Zero else clamp((center - tap) * (target - 1f), target)
                        val startScale = scale
                        val startOffset = offset
                        scope.launch {
                            anim.snapTo(0f)
                            anim.animateTo(1f, Motion.smooth()) {
                                scale = startScale + (target - startScale) * value
                                offset = startOffset + (targetOffset - startOffset) * value
                            }
                            onZoomChanged(scale > 1.01f)
                        }
                    },
                )
            }
            .pointerInput(item.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed == 0) break
                        if (pressed >= 2 || scale > 1.01f) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            val newScale = (scale * zoom).coerceIn(1f, 6f)
                            val center = Offset(size.width / 2f, size.height / 2f)
                            // Zoom around the fingers, then follow the pan.
                            val newOffset = (offset + (centroid - center - offset) * (1 - newScale / scale)) + pan
                            scale = newScale
                            offset = clamp(newOffset, newScale)
                            onZoomChanged(scale > 1.01f)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    }
                    if (scale < 1.02f) {
                        scale = 1f
                        offset = Offset.Zero
                        onZoomChanged(false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        (full ?: thumb)?.let {
            Image(
                it,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )
        }
    }
}

/** Media3 player; plays only while it's the page you're on, pauses and releases otherwise. */
@Composable
private fun VideoPage(item: MediaItem, playing: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val thumb = rememberThumb(item)
    if (!playing) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            thumb?.let { Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
        }
        return
    }
    val player = remember(item.id) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(ExoItem.fromUri(item.uri))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
            }
        },
        modifier = modifier.fillMaxSize(),
    )
}

/** Details + everything the on-device AI knows about this item, and "Ask about this". */
@Composable
private fun InfoSheet(item: MediaItem, vm: GalleryViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val entry = remember(item.id) { vm.index(item) }
    var question by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("EEE MMM d, yyyy · h:mm a", Locale.getDefault()) }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(fmt.format(Date(item.taken)), style = MaterialTheme.typography.titleMedium)
        Text(
            listOfNotNull(
                item.name,
                if (item.width > 0) "${item.width} × ${item.height}" else null,
                Formatter.formatShortFileSize(context, item.size),
                if (item.isVideo) formatDuration(item.durationMs) else null,
                item.bucket,
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        entry?.labels?.takeIf { it.isNotBlank() }?.let {
            Text("Spotted: " + it.replace(",", ", "), style = MaterialTheme.typography.bodyMedium)
        }
        entry?.descr?.takeIf { it.isNotBlank() }?.let {
            Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Gemini Nano", style = MaterialTheme.typography.labelLarge)
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ask about this", style = MaterialTheme.typography.labelLarge)
                TextField(
                    value = question,
                    onValueChange = { question = it },
                    modifier = Modifier.fillMaxWidth().keepVisibleWhenFocused(),
                    placeholder = { Text("e.g. What's the total? Where is this?") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                    trailingIcon = {
                        FilledTonalIconButton(
                            enabled = question.isNotBlank() && !asking,
                            onClick = {
                                asking = true
                                answer = null
                                scope.launch {
                                    answer = try {
                                        withContext(Dispatchers.IO) { vm.describer.ask(context, item, question.trim()) }.ifBlank { "No answer." }
                                    } catch (e: Exception) {
                                        "Gemini Nano couldn't answer: ${e.message ?: e.javaClass.simpleName}"
                                    }
                                    asking = false
                                }
                            },
                        ) { Icon(Icons.Filled.Search, "Ask") }
                    },
                )
                if (asking) LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                answer?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            }
        }
        entry?.ocr?.takeIf { it.isNotBlank() }?.let { text ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Text in image", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Text", text))
                }) { Text("Copy") }
            }
            SelectionContainer { Text(text, style = MaterialTheme.typography.bodyMedium) }
        }
        Spacer(Modifier.size(8.dp))
    }
}
