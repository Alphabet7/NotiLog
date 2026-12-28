package com.prabhjot.notilog

import android.app.Application
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.prabhjot.notilog.ai.AiStatus
import com.prabhjot.notilog.ai.NotificationAi
import com.prabhjot.notilog.ai.NotificationSearch
import com.prabhjot.notilog.data.NotificationEntry
import com.prabhjot.notilog.data.NotificationStore
import com.prabhjot.notilog.learn.LearnPrefs
import com.prabhjot.notilog.learn.LearnStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AskPhase { Idle, Searching, Answering, Done, Error }

data class AskState(
    val question: String = "",
    val phase: AskPhase = AskPhase.Idle,
    val answer: String = "",
    val sources: List<NotificationEntry> = emptyList(),
    val note: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val store = NotificationStore.get(app)
    private val ai = NotificationAi()

    // Re-query every minute too, so entries roll off the 48h window while the app is open.
    private val ticker = flow {
        while (true) {
            emit(Unit)
            delay(60_000)
        }
    }

    /** Null until the log has been read once, so the screen never flashes "nothing logged". */
    val entries: StateFlow<List<NotificationEntry>?> =
        combine(store.version, ticker) { _, _ -> }
            .conflate() // a burst of notifications is one refresh, not one each
            .transform { emit(withContext(Dispatchers.IO) { store.recent() }); delay(150) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _listenerEnabled = MutableStateFlow(false)
    val listenerEnabled: StateFlow<Boolean> = _listenerEnabled.asStateFlow()

    private val _aiStatus = MutableStateFlow<AiStatus>(AiStatus.Checking)
    val aiStatus: StateFlow<AiStatus> = _aiStatus.asStateFlow()

    private val _ask = MutableStateFlow(AskState())
    val ask: StateFlow<AskState> = _ask.asStateFlow()

    private var askJob: Job? = null

    private val _recentQuestions = MutableStateFlow<List<String>>(emptyList())
    val recentQuestions: StateFlow<List<String>> = _recentQuestions.asStateFlow()

    private val _muted = MutableStateFlow<Set<String>>(emptySet())
    val muted: StateFlow<Set<String>> = _muted.asStateFlow()

    fun togglePin(e: NotificationEntry) {
        viewModelScope.launch(Dispatchers.IO) { store.setPinned(e.id, !e.pinned) }
    }

    fun delete(e: NotificationEntry) {
        viewModelScope.launch(Dispatchers.IO) { store.delete(e.id); LearnStore.get(getApplication()).forget(e) }
    }

    fun restore(e: NotificationEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            store.restore(e)
            if (LearnPrefs(getApplication()).enabled) LearnStore.get(getApplication()).offer(e)
        }
    }

    /** Stop logging an app and drop what's already logged from it (saved ones stay). */
    fun mute(pkg: String) {
        val ctx = getApplication<Application>()
        NotificationStore.setMuted(ctx, pkg, true)
        _muted.value = NotificationStore.mutedApps(ctx)
        viewModelScope.launch(Dispatchers.IO) { store.deleteApp(pkg); LearnStore.get(ctx).forgetApp(pkg) }
    }

    fun unmute(pkg: String) {
        val ctx = getApplication<Application>()
        NotificationStore.setMuted(ctx, pkg, false)
        _muted.value = NotificationStore.mutedApps(ctx)
    }

    init {
        // Read from disk while the first frame is being built, not before it.
        viewModelScope.launch(Dispatchers.IO) {
            _muted.value = NotificationStore.mutedApps(app)
            _recentQuestions.value = NotificationStore.recentQuestions(app)
            store.recent()
        }
    }

    private var aiWanted = false

    /** Gemini Nano is only looked up once the app is on screen; it isn't needed to show the log. */
    fun warmUpAi() {
        if (aiWanted) return
        aiWanted = true
        checkAi()
    }

    fun onResume() {
        val ctx = getApplication<Application>()
        _listenerEnabled.value = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
        viewModelScope.launch(Dispatchers.IO) { store.prune() }
        if (aiWanted && _aiStatus.value !is AiStatus.Checking && _aiStatus.value !is AiStatus.Ready && _aiStatus.value !is AiStatus.Downloading) checkAi()
    }

    fun clearLog() {
        viewModelScope.launch(Dispatchers.IO) { store.clear(); LearnStore.get(getApplication()).clearQueue() }
    }

    fun checkAi() {
        _aiStatus.value = AiStatus.Checking
        viewModelScope.launch {
            _aiStatus.value = try {
                ai.status()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AiStatus.Unavailable(e.message)
            }
        }
    }

    fun downloadAi() {
        viewModelScope.launch {
            _aiStatus.value = AiStatus.Downloading(0)
            try {
                ai.download().collect { _aiStatus.value = it }
                if (_aiStatus.value is AiStatus.Downloading) checkAi()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _aiStatus.value = AiStatus.Unavailable(e.message)
            }
        }
    }

    fun resetAsk() {
        askJob?.cancel()
        _ask.value = AskState()
    }

    fun ask(question: String) {
        val ctx = getApplication<Application>()
        NotificationStore.rememberQuestion(ctx, question)
        _recentQuestions.value = NotificationStore.recentQuestions(ctx)
        askJob?.cancel()
        askJob = viewModelScope.launch {
            _ask.value = AskState(question = question, phase = AskPhase.Searching)
            try {
                val all = withContext(Dispatchers.IO) { store.recent() }
                if (all.isEmpty()) {
                    _ask.value = AskState(question, AskPhase.Done, answer = "Nothing has been logged yet.")
                    return@launch
                }

                val useAi = _aiStatus.value is AiStatus.Ready
                val aiTerms = if (useAi) {
                    try {
                        ai.extractKeywords(question)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                } else emptyList()
                val terms = (NotificationSearch.localKeywords(question) + aiTerms).distinct()

                val ranked = NotificationSearch.rank(all, terms)
                val hits = ranked.filter { it.second > 0 }.map { it.first }

                if (!useAi) {
                    _ask.value = AskState(
                        question = question,
                        phase = AskPhase.Done,
                        answer = if (hits.isEmpty()) "No notifications matched those words."
                        else "Found ${hits.size} matching notification${if (hits.size == 1) "" else "s"}.",
                        sources = hits.take(25),
                        note = "On-device AI isn't ready, so this is a keyword search.",
                    )
                    return@launch
                }

                // Broad questions ("what did I miss?") match nothing specific, so use the newest ones.
                val context = hits.ifEmpty { all }
                val prompt = NotificationSearch.buildAnswerPrompt(question, context, System.currentTimeMillis())
                _ask.value = AskState(question, AskPhase.Answering, sources = hits.take(10))

                val sb = StringBuilder()
                ai.answerStream(prompt).collect { chunk ->
                    sb.append(chunk)
                    _ask.value = _ask.value.copy(answer = sb.toString())
                }
                _ask.value = _ask.value.copy(
                    phase = AskPhase.Done,
                    answer = sb.toString().trim().ifEmpty { "Gemini Nano didn't return an answer. Try rephrasing." },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ask.value = AskState(
                    question = question,
                    phase = AskPhase.Error,
                    note = e.message ?: "Something went wrong talking to Gemini Nano.",
                )
            }
        }
    }
}
