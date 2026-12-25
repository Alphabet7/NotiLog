package com.prabhjot.notilog.learn

import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.prabhjot.notilog.data.NotificationStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AboutState(
    val loaded: Boolean = false,
    val enabled: Boolean = false,
    val modelReady: Boolean = false,
    val downloading: Boolean = false,
    val downloaded: Float = 0f,
    val running: Boolean = false,
    val charging: Boolean = false,
    val waiting: Int = 0,
    val fileChosen: Boolean = false,
    val inDrive: Boolean = false,
    val savedAt: Long = 0,
    val pendingSave: Boolean = false,
    val lastRun: LearnPrefs.Run? = null,
    val problem: String? = null,
    val known: List<Fact> = emptyList(),
    val watching: List<Fact> = emptyList(),
)

class AboutViewModel(app: Application) : AndroidViewModel(app) {
    private val c get() = getApplication<Application>()
    private val prefs = LearnPrefs(app)
    private val store = LearnStore.get(app)

    private val ticker = flow { while (true) { emit(Unit); delay(1_500) } }

    val state: StateFlow<AboutState> = combine(ticker, store.version, LearnStatus.running, LearnStatus.downloading) { _, _, run, down -> run to down }
        .map { (run, down) -> withContext(Dispatchers.IO) { read(run, down) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(2_000), AboutState())

    private fun read(running: Boolean, downloading: Boolean): AboutState {
        val (known, watching) = store.facts()
        val uri = prefs.fileUri
        return AboutState(
            loaded = true, enabled = prefs.enabled, modelReady = prefs.modelReady, downloading = downloading,
            downloaded = (prefs.partFile.length().toFloat() / ModelLimits.BYTES).coerceIn(0f, 1f),
            running = running, charging = Phone.charging(c), waiting = store.queued(),
            fileChosen = uri != null, inDrive = DriveFile.isDrive(uri), savedAt = prefs.savedAt, pendingSave = prefs.pendingSave,
            lastRun = prefs.lastRun, problem = prefs.problem, known = known, watching = watching,
        )
    }

    private fun io(block: () -> Unit) { viewModelScope.launch(Dispatchers.IO) { block() } }

    fun onResume() = io {
        if (prefs.enabled) Learner.schedule(c)
        if (prefs.pendingSave) saveFile()
    }

    fun turnOn() = io {
        Learner.turnOn(c)
        // Start from what's already in the 48-hour log.
        NotificationStore.get(c).recent().forEach(store::offer)
    }

    fun turnOff() = io { Learner.stopAll(c); store.clearQueue() }
    fun learnNow() = io { Learner.learnNow(c) }

    fun fileChosen(uri: Uri) = io {
        runCatching { DriveFile.choose(c, uri) }.onFailure { prefs.problem = "That place doesn't let NotiLog update the file. Choose Google Drive." }
        saveFile()
    }

    fun lock(f: Fact) = io { store.setLocked(f.key, !f.locked); saveFile() }
    fun reject(f: Fact) = io { store.setRejected(f.key, true); saveFile() }
    fun undoReject(f: Fact) = io { store.setRejected(f.key, false); if (f.locked) store.setLocked(f.key, true); saveFile() }

    /** Forget everything, empty the file, and free the space the model takes. */
    fun eraseAll() = io {
        Learner.stopAll(c)
        store.eraseAll()
        saveFile()
        prefs.modelFile.delete(); prefs.partFile.delete()
        prefs.lastRun = null; prefs.caughtUpAt = 0; prefs.problem = null
    }

    private fun saveFile() {
        if (prefs.fileUri == null) return
        prefs.problem = DriveFile.save(c)
    }

    /** Sample facts for CI screenshots; only ever works on an emulator. */
    fun seedDemo() = io {
        if (!Build.FINGERPRINT.contains("generic") && !Build.HARDWARE.contains("ranchu")) return@io
        store.seedDemo()
    }
}
