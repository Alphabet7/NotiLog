package com.prabhjot.shots

import android.app.Application
import android.app.PendingIntent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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

data class Progress(
    val counts: IndexCounts = IndexCounts(),
    val indexing: Boolean = false,
    val nanoReady: Boolean? = null,
    val describing: Boolean = false,
)

data class SearchState(val results: List<MediaItem> = emptyList(), val aiExpanded: List<String> = emptyList(), val searching: Boolean = false)

@OptIn(FlowPreview::class)
class GalleryViewModel(app: Application) : AndroidViewModel(app) {
    private val db = IndexDb.get(app)
    val describer = Describer()

    private val _items = MutableStateFlow<List<MediaItem>>(emptyList())
    val items: StateFlow<List<MediaItem>> = _items.asStateFlow()

    val query = MutableStateFlow("")
    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()

    private val _labels = MutableStateFlow<List<String>>(emptyList())
    val labels: StateFlow<List<String>> = _labels.asStateFlow()

    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress.asStateFlow()

    private var indexing: Job? = null
    private var reloadJob: Job? = null

    // Reload whenever photos/videos are added, deleted, trashed or favorited (by any app).
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = reload()
    }

    init {
        app.contentResolver.registerContentObserver(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), true, observer)
        combine(query.debounce(200), db.version, _items) { q, _, items -> q to items }
            .onEach { (q, items) -> runSearch(q, items) }
            .launchIn(viewModelScope)
    }

    override fun onCleared() {
        getApplication<Application>().contentResolver.unregisterContentObserver(observer)
    }

    fun reload() {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch(Dispatchers.IO) {
            delay(150) // coalesce bursts of change notifications
            _items.value = MediaRepo.load(getApplication())
        }
    }

    private suspend fun runSearch(q: String, items: List<MediaItem>) {
        if (q.isBlank()) {
            _search.value = SearchState()
            return
        }
        _search.value = _search.value.copy(searching = true)
        val byId = items.associateBy { it.id }
        val ids = withContext(Dispatchers.IO) { db.search(q) }
        var results = ids.mapNotNull { byId[it] }.sortedByDescending { it.taken }
        var expanded = emptyList<String>()
        // Nothing literal? Let Gemini Nano widen the search to related words ("pet" -> dog, cat, puppy).
        if (results.isEmpty() && _progress.value.nanoReady == true) {
            expanded = try {
                describer.expand(q)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            if (expanded.isNotEmpty()) {
                val more = withContext(Dispatchers.IO) { db.search(q, anyOf = expanded) }
                results = more.mapNotNull { byId[it] }.sortedByDescending { it.taken }
            }
        }
        if (query.value == q) _search.value = SearchState(results, expanded, false)
    }

    /** On every resume: reload, index new items in the background, then let Gemini Nano describe while open. */
    fun onResume() {
        reload()
        OcrWorker.schedule(getApplication())
        if (indexing?.isActive == true) return
        indexing = viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            fun counts(): IndexCounts {
                val total = _items.value.size
                return IndexCounts(total, db.indexedIds().size.coerceAtMost(total), db.describedIds().size.coerceAtMost(total))
            }
            _progress.value = _progress.value.copy(indexing = true, counts = counts())
            launch {
                while (isActive) {
                    delay(1000)
                    _progress.value = _progress.value.copy(counts = counts())
                    _labels.value = db.topLabels()
                }
            }
            try {
                Indexer.catchUp(ctx)
            } catch (_: Exception) {
            }
            _labels.value = db.topLabels()
            _progress.value = _progress.value.copy(indexing = false, counts = counts())

            val ready = describer.available()
            _progress.value = _progress.value.copy(nanoReady = ready)
            if (!ready) return@launch
            _progress.value = _progress.value.copy(describing = true)
            var failures = 0
            val described = db.describedIds().toMutableSet()
            for (item in _items.value) {
                if (!isActive || failures >= 3) break
                if (item.isVideo || item.id in described) continue
                try {
                    db.setDescription(item.id, describer.describe(ctx, item).ifBlank { " " })
                    described += item.id
                    failures = 0
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failures++ // quota/busy: back off, stop for this session after a few
                    delay(3000)
                }
            }
            _progress.value = _progress.value.copy(describing = false, counts = counts())
        }
    }

    fun onPause() {
        indexing?.cancel() // Gemini Nano is foreground-only anyway; background indexing continues via WorkManager
        _progress.value = _progress.value.copy(describing = false, indexing = false)
    }

    // Android asks the user to confirm these with its own sheet; the UI launches the returned request.
    fun favoriteRequest(items: Collection<MediaItem>, favorite: Boolean): PendingIntent =
        MediaStore.createFavoriteRequest(getApplication<Application>().contentResolver, items.map { it.uri }, favorite)

    fun trashRequest(items: Collection<MediaItem>): PendingIntent =
        MediaStore.createTrashRequest(getApplication<Application>().contentResolver, items.map { it.uri }, true)

    fun index(item: MediaItem): IndexDb.Entry? = db.get(item.id)
}
