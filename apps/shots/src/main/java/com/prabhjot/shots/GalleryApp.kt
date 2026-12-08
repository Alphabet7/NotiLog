@file:OptIn(
    ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)

package com.prabhjot.shots

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.core.ui.AppTheme
import com.prabhjot.core.ui.Motion
import com.prabhjot.core.ui.ScrollToTopOnBack
import com.prabhjot.core.ui.keepVisibleWhenFocused
import com.prabhjot.core.ui.springPress
import com.prabhjot.core.update.UpdateBanner

class MainActivity : ComponentActivity() {
    private val vm: GalleryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { GalleryApp(vm) } }
    }
}

private data class ViewerRequest(val items: List<MediaItem>, val index: Int)

private fun granted(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED
private fun fullAccess(c: Context) = granted(c, Manifest.permission.READ_MEDIA_IMAGES)
private fun anyAccess(c: Context) = fullAccess(c) || granted(c, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)

@Composable
private fun GalleryApp(vm: GalleryViewModel) {
    val context = LocalContext.current
    var access by remember { mutableIntStateOf(if (fullAccess(context)) 2 else if (anyAccess(context)) 1 else 0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = if (fullAccess(context)) 2 else if (anyAccess(context)) 1 else 0
    }
    val ask = { launcher.launch(arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)) }
    LifecycleResumeEffect(access) {
        access = if (fullAccess(context)) 2 else if (anyAccess(context)) 1 else 0
        if (access > 0) vm.onResume()
        onPauseOrDispose { vm.onPause() }
    }
    LaunchedEffect(Unit) { if (access == 0) ask() }

    if (access == 0) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Gallery needs to see your photos and videos", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.size(12.dp))
            Text("Everything, including the AI search, stays on your phone.", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.size(20.dp))
            Button(onClick = ask) { Text("Allow access") }
        }
        return
    }

    val items by vm.items.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val labels by vm.labels.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableIntStateOf(0) } // 0 Photos, 1 Albums, 2 Favorites
    var album by rememberSaveable { mutableStateOf<String?>(null) }
    var selection by remember { mutableStateOf(setOf<Long>()) }
    var columns by rememberSaveable { mutableIntStateOf(4) }
    var viewer by remember { mutableStateOf<ViewerRequest?>(null) }
    val photosGrid = rememberLazyGridState()
    val albumsGrid = rememberLazyGridState()
    val albumGrid = rememberLazyGridState()
    val favGrid = rememberLazyGridState()

    val visible: List<MediaItem> = when {
        tab == 0 && query.isNotBlank() -> search.results
        tab == 0 -> items
        tab == 1 && album != null -> items.filter { it.bucket == album }
        tab == 2 -> items.filter { it.favorite }
        else -> emptyList()
    }
    val entries = remember(visible) { buildEntries(visible) }
    val currentGrid = when {
        tab == 0 -> photosGrid
        tab == 1 && album == null -> albumsGrid
        tab == 1 -> albumGrid
        else -> favGrid
    }

    // Back steps back through what you did (basic Android logic); registered least-specific first.
    ScrollToTopOnBack(currentGrid, enabled = viewer == null)
    BackHandler(enabled = viewer == null && selection.isEmpty() && tab != 0 && album == null) { tab = 0 }
    BackHandler(enabled = viewer == null && selection.isEmpty() && album != null) { album = null }
    BackHandler(enabled = viewer == null && selection.isEmpty() && tab == 0 && query.isNotEmpty()) { vm.query.value = "" }
    BackHandler(enabled = viewer == null && selection.isNotEmpty()) { selection = emptySet() }

    val favLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { selection = emptySet() }
    val trashLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { selection = emptySet() }

    fun open(item: MediaItem) {
        if (selection.isNotEmpty()) {
            selection = if (item.id in selection) selection - item.id else selection + item.id
            return
        }
        viewer = ViewerRequest(visible, visible.indexOfFirst { it.id == item.id }.coerceAtLeast(0))
    }

    SharedTransitionLayout {
        AnimatedContent(
            targetState = viewer,
            transitionSpec = { fadeIn(Motion.smooth()) togetherWith fadeOut(Motion.smooth()) },
            label = "viewer",
        ) { req ->
            if (req != null) {
                Viewer(req.items, req.index, vm, this@SharedTransitionLayout, this@AnimatedContent) { lastId ->
                    // Land the grid on the photo you were looking at, so it flies back into its tile.
                    val idx = entries.indexOfFirst { it is GridEntry.Cell && it.item.id == lastId }
                    if (idx >= 0) currentGrid.requestScrollToItem(idx + 1)
                    viewer = null
                }
                return@AnimatedContent
            }
            Box(Modifier.fillMaxSize()) {
                when {
                    tab == 1 && album == null -> AlbumsScreen(items, albumsGrid) { album = it }
                    else -> MediaGrid(
                        entries = entries,
                        columns = columns,
                        onColumnsChange = { columns = it },
                        state = currentGrid,
                        selection = selection,
                        shared = this@SharedTransitionLayout,
                        visibility = this@AnimatedContent,
                        onOpen = ::open,
                        onLongPress = { selection = selection + it.id },
                        modifier = Modifier.imePadding(),
                        header = {
                            when {
                                tab == 0 -> PhotosHeader(vm, query, search, labels, progress, access == 1, onAskFull = ask)
                                tab == 1 -> SectionTitle(album ?: "", "${visible.size} items")
                                else -> SectionTitle("Favorites", if (visible.isEmpty()) "Tap the heart on a photo to add it here" else "${visible.size} items")
                            }
                        },
                    )
                }

                // Floating toolbar: tabs normally, selection actions while selecting.
                HorizontalFloatingToolbar(
                    expanded = true,
                    colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp),
                ) {
                    if (selection.isEmpty()) {
                        TabToggle("Photos", Icons.Filled.Home, tab == 0) { tab = 0; album = null }
                        Spacer(Modifier.width(4.dp))
                        TabToggle("Albums", Icons.Filled.List, tab == 1) { tab = 1 }
                        Spacer(Modifier.width(4.dp))
                        TabToggle("Favorites", Icons.Filled.Favorite, tab == 2) { tab = 2; album = null }
                    } else {
                        val chosen = items.filter { it.id in selection }
                        IconButton(onClick = { selection = emptySet() }) { Icon(Icons.Filled.Close, "Cancel selection") }
                        Text("${selection.size}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 6.dp))
                        IconButton(onClick = {
                            val uris = ArrayList<Uri>(chosen.map { it.uri })
                            context.startActivity(
                                Intent.createChooser(
                                    Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                    null,
                                )
                            )
                        }) { Icon(Icons.Filled.Share, "Share") }
                        IconButton(onClick = {
                            val fav = chosen.any { !it.favorite }
                            favLauncher.launch(IntentSenderRequest.Builder(vm.favoriteRequest(chosen, fav).intentSender).build())
                        }) { Icon(Icons.Filled.Favorite, "Favorite") }
                        IconButton(onClick = {
                            trashLauncher.launch(IntentSenderRequest.Builder(vm.trashRequest(chosen).intentSender).build())
                        }) { Icon(Icons.Filled.Delete, "Delete") }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabToggle(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    ToggleButton(checked = selected, onCheckedChange = { onClick() }) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
        Text(label)
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Column(Modifier.statusBarsPadding().padding(start = 12.dp, top = 24.dp, bottom = 8.dp)) {
        Text(title, style = MaterialTheme.typography.displaySmall)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PhotosHeader(
    vm: GalleryViewModel,
    query: String,
    search: SearchState,
    labels: List<String>,
    progress: Progress,
    partial: Boolean,
    onAskFull: () -> Unit,
) {
    Column(
        Modifier
            .statusBarsPadding()
            .padding(horizontal = 8.dp)
            .padding(top = 16.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Gallery", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(start = 4.dp))
        UpdateBanner(slug = "shots")
        TextField(
            value = query,
            onValueChange = { vm.query.value = it },
            modifier = Modifier.fillMaxWidth().keepVisibleWhenFocused(),
            placeholder = { Text("Search photos: text, things, places, months…") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Filled.Close, "Clear") }
            },
            singleLine = true,
            shape = CircleShape,
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        )
        if (query.isEmpty() && labels.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                labels.take(10).forEach { l -> SuggestionChip(onClick = { vm.query.value = l }, label = { Text(l) }) }
            }
        }
        if (query.isNotBlank()) {
            Text(
                when {
                    search.searching -> "Searching…"
                    search.aiExpanded.isNotEmpty() -> "${search.results.size} results · AI also looked for: ${search.aiExpanded.joinToString(", ")}"
                    else -> "${search.results.size} result${if (search.results.size == 1) "" else "s"}"
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        if (partial) {
            Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("You've only shared some photos.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = onAskFull) { Text("Allow all") }
                }
            }
        }
        IndexStatus(progress)
    }
}

@Composable
private fun IndexStatus(p: Progress) {
    val c = p.counts
    val busy = p.indexing || p.describing
    if (!busy) return
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (p.indexing) "Preparing AI search… ${c.indexed} of ${c.total}"
                else "Gemini Nano is describing photos… ${c.described} of ${c.total}",
                style = MaterialTheme.typography.labelLarge,
            )
            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
            if (p.describing) Text("Continues each time you open the app.", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun AlbumsScreen(items: List<MediaItem>, state: LazyGridState, onOpen: (String) -> Unit) {
    val albums = remember(items) {
        items.groupBy { it.bucket }.map { (name, list) -> Triple(name, list.first(), list.size) }
            .sortedByDescending { it.third }
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 120.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "title") { SectionTitle("Albums", "${albums.size} albums") }
        items(albums, key = { it.first }) { (name, cover, count) ->
            val thumb = rememberThumb(cover)
            Column(
                Modifier
                    .animateItem()
                    .semantics { contentDescription = "Album $name" }
                    .clickable { onOpen(name) },
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    thumb?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                }
                Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp, start = 4.dp), maxLines = 1)
                Text("$count", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}
