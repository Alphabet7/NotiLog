@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.prabhjot.shots

import android.Manifest
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Bundle
import android.util.LruCache
import android.provider.MediaStore
import androidx.activity.result.IntentSenderRequest
import androidx.compose.runtime.rememberCoroutineScope
import android.util.Size
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.prabhjot.core.ui.AppTheme
import com.prabhjot.core.ui.Motion
import com.prabhjot.core.ui.springPress
import com.prabhjot.core.ui.ScrollToTopOnBack
import com.prabhjot.core.ui.keepVisibleWhenFocused
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.prabhjot.core.update.UpdateBanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Progress(val counts: IndexCounts = IndexCounts(), val ocrRunning: Boolean = false, val nanoReady: Boolean? = null, val describing: Boolean = false)

@OptIn(FlowPreview::class)
class ShotsViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ShotStore.get(app)
    private val describer = Describer()

    val query = MutableStateFlow("")
    private val _results = MutableStateFlow<List<Shot>>(emptyList())
    val results: StateFlow<List<Shot>> = _results.asStateFlow()
    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress.asStateFlow()
    private var indexing: Job? = null

    init {
        combine(query.debounce(150), store.version) { q, _ -> q }
            .onEach { q -> _results.value = withContext(Dispatchers.IO) { store.search(q) } }
            .launchIn(viewModelScope)
    }

    /** Called on every resume: catch up OCR, then let Gemini Nano describe new screenshots while open. */
    fun onResume() {
        OcrWorker.schedule(getApplication())
        if (indexing?.isActive == true) return
        indexing = viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            _progress.value = _progress.value.copy(ocrRunning = true, counts = store.counts())
            launch {
                while (isActive) {
                    _progress.value = _progress.value.copy(counts = store.counts())
                    delay(700)
                }
            }
            try {
                Ocr.catchUp(ctx)
            } catch (_: Exception) {
            }
            _progress.value = _progress.value.copy(ocrRunning = false)

            val ready = describer.available()
            _progress.value = _progress.value.copy(nanoReady = ready)
            if (!ready) return@launch
            _progress.value = _progress.value.copy(describing = true)
            var failures = 0
            while (isActive && failures < 3) {
                val batch = store.needingDescription(5)
                if (batch.isEmpty()) break
                for (shot in batch) {
                    try {
                        val d = describer.describe(ctx, shot)
                        store.setDescription(shot.id, d.ifBlank { " " })
                        failures = 0
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failures++ // quota/busy: back off and stop for this session after a few
                        delay(3000)
                    }
                }
            }
            _progress.value = _progress.value.copy(describing = false, counts = store.counts())
        }
    }

    fun refreshGallery() {
        viewModelScope.launch(Dispatchers.IO) { store.syncWithGallery() }
    }

    fun onPause() {
        indexing?.cancel() // Nano is foreground-only anyway
        _progress.value = _progress.value.copy(describing = false, ocrRunning = false)
    }
}

class MainActivity : ComponentActivity() {
    private val vm: ShotsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { ShotsApp(vm) } }
    }
}

private object Thumbs {
    val cache = LruCache<Long, ImageBitmap>(300)
}

@Composable
private fun rememberThumb(shot: Shot): ImageBitmap? {
    val context = LocalContext.current
    val state by produceState(initialValue = Thumbs.cache.get(shot.id), shot.id) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.loadThumbnail(shot.uri, Size(360, 720), null).asImageBitmap()
                        .also { Thumbs.cache.put(shot.id, it) }
                } catch (_: Exception) {
                    null
                }
            }
        }
    }
    return state
}

@Composable
private fun ShotsApp(vm: ShotsViewModel) {
    val context = LocalContext.current
    var hasAccess by remember { mutableStateOf(hasImageAccess(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasAccess = hasImageAccess(context)
    }
    LifecycleResumeEffect(hasAccess) {
        if (hasAccess) vm.onResume()
        onPauseOrDispose { vm.onPause() }
    }
    LaunchedEffect(Unit) {
        if (!hasAccess) launcher.launch(Manifest.permission.READ_MEDIA_IMAGES)
    }

    if (!hasAccess) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Screenshot Brain needs to see your photos", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.size(12.dp))
            Text(
                "It only reads the Screenshots folder, and everything stays on your phone.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.size(20.dp))
            Button(onClick = { launcher.launch(Manifest.permission.READ_MEDIA_IMAGES) }) { Text("Allow access") }
        }
        return
    }

    var selected by remember { mutableStateOf<Shot?>(null) }
    BackHandler(enabled = selected != null) { selected = null }

    SharedTransitionLayout {
        AnimatedContent(
            targetState = selected,
            transitionSpec = { fadeIn(Motion.smooth()) togetherWith fadeOut(Motion.smooth()) },
            label = "nav",
        ) { shot ->
            if (shot == null) {
                GridScreen(vm, this@SharedTransitionLayout, this@AnimatedContent) { selected = it }
            } else {
                DetailScreen(
                    shot, this@SharedTransitionLayout, this@AnimatedContent,
                    onDeleted = { vm.refreshGallery(); selected = null },
                ) { selected = null }
            }
        }
    }
}

private fun hasImageAccess(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED

@Composable
private fun GridScreen(
    vm: ShotsViewModel,
    shared: SharedTransitionScope,
    visibility: AnimatedVisibilityScope,
    onOpen: (Shot) -> Unit,
) {
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()
    // Back: scroll to top first, then clear the search (registered last = handled first).
    ScrollToTopOnBack(gridState)
    BackHandler(enabled = query.isNotEmpty()) { vm.query.value = "" }

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(110.dp),
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Screenshot Brain",
                    style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier.padding(start = 4.dp, top = 12.dp),
                )
                UpdateBanner(slug = "shots")
                TextField(
                    value = query,
                    onValueChange = { vm.query.value = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search anything you screenshotted") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Filled.Close, "Clear") }
                    },
                    singleLine = true,
                    shape = CircleShape,
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                IndexStatus(progress)
                if (query.isNotBlank()) {
                    Text(
                        "${results.size} match${if (results.size == 1) "" else "es"}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
        items(results, key = { it.id }) { shot ->
            val thumb = rememberThumb(shot)
            val interaction = remember { MutableInteractionSource() }
            with(shared) {
                Box(
                    Modifier
                        .animateItem(placementSpec = Motion.smooth(IntOffset.VisibilityThreshold))
                        .aspectRatio(0.5f)
                        .springPress(interaction)
                        .sharedElement(rememberSharedContentState("shot-${shot.id}"), visibility)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .semantics { contentDescription = "Open screenshot" }
                        .clickable(interactionSource = interaction, indication = null) { onOpen(shot) },
                ) {
                    thumb?.let {
                        Image(it, contentDescription = shot.description, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun IndexStatus(p: Progress) {
    val c = p.counts
    if (c.total == 0 && !p.ocrRunning) return
    val busy = p.ocrRunning || p.describing
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                when {
                    p.ocrRunning -> "Reading text… ${c.withText} of ${c.total}"
                    p.describing -> "Gemini Nano is describing screenshots… ${c.described} of ${c.total}"
                    else -> "${c.total} screenshots indexed"
                },
                style = MaterialTheme.typography.titleSmall,
            )
            if (busy) LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
            val note = when (p.nanoReady) {
                false -> "Searching by text in the images. On-device AI descriptions aren't available right now."
                true -> if (!p.describing && c.described < c.withText) "Some descriptions are waiting; they continue next time you open the app." else null
                null -> null
            }
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun DetailScreen(
    shot: Shot,
    shared: SharedTransitionScope,
    visibility: AnimatedVisibilityScope,
    onDeleted: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val thumb = rememberThumb(shot)
    val scope = rememberCoroutineScope()
    val describer = remember { Describer() }
    var question by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }
    // Android shows its own "Allow deletion?" sheet; we only refresh once you confirm.
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) onDeleted()
    }
    val full by produceState<ImageBitmap?>(null, shot.id) {
        value = withContext(Dispatchers.IO) {
            try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, shot.uri)) { d, info, _ ->
                    val scale = 1600f / maxOf(info.size.width, info.size.height)
                    if (scale < 1f) d.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
                }.asImageBitmap()
            } catch (_: Exception) {
                null
            }
        }
    }
    val fmt = remember { SimpleDateFormat("EEE MMM d, yyyy · h:mm a", Locale.getDefault()) }
    val detailScroll = rememberScrollState()
    // Back from a screenshot: clear a Gemini answer first, then return to the grid (handled by ShotsApp).
    BackHandler(enabled = answer != null) { answer = null; question = "" }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
            .imePadding() // the "Ask about this" field stays above the keyboard
            .verticalScroll(detailScroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Spacer(Modifier.width(12.dp))
            Text(fmt.format(Date(shot.taken)), style = MaterialTheme.typography.titleMedium)
        }
        with(shared) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .sharedElement(rememberSharedContentState("shot-${shot.id}"), visibility)
                    .clip(RoundedCornerShape(28.dp)),
            ) {
                (full ?: thumb)?.let {
                    Image(it, contentDescription = null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = {
                context.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM, shot.uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                        null,
                    )
                )
            }) {
                Icon(Icons.Filled.Share, null)
                Spacer(Modifier.width(6.dp))
                Text("Share")
            }
            FilledTonalButton(onClick = {
                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(shot.uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }) { Text("Open in Photos") }
            FilledTonalButton(onClick = {
                val req = MediaStore.createDeleteRequest(context.contentResolver, listOf(shot.uri))
                deleteLauncher.launch(IntentSenderRequest.Builder(req.intentSender).build())
            }) { Text("Delete") }
            if (!shot.ocr.isNullOrBlank()) {
                FilledTonalButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("Screenshot text", shot.ocr))
                    Toast.makeText(context, "Text copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy text") }
            }
        }
        // Ask Gemini Nano about this screenshot.
        Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Ask about this screenshot", style = MaterialTheme.typography.labelLarge)
                TextField(
                    value = question,
                    onValueChange = { question = it },
                    modifier = Modifier.fillMaxWidth().keepVisibleWhenFocused(),
                    placeholder = { Text("e.g. What's the total? When is it due?") },
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                    trailingIcon = {
                        FilledTonalIconButton(
                            enabled = question.isNotBlank() && !asking,
                            onClick = {
                                asking = true
                                answer = null
                                scope.launch {
                                    answer = try {
                                        withContext(Dispatchers.IO) { describer.ask(context, shot, question.trim()) }.ifBlank { "No answer." }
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
        shot.description?.takeIf { it.isNotBlank() }?.let {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Gemini Nano", style = MaterialTheme.typography.labelLarge)
                    Text(it, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        shot.ocr?.takeIf { it.isNotBlank() }?.let {
            Card(shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Text in screenshot", style = MaterialTheme.typography.labelLarge)
                    SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
    }
}
