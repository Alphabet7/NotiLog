package com.prabhjot.core.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** The GitHub repo CI publishes releases to. GitHub redirects if it's ever renamed. */
const val GITHUB_REPO = "Alphabet7/NotiLog"

sealed interface UpdateState {
    data object Idle : UpdateState
    data object UpToDate : UpdateState
    data class Available(val version: String, val url: String, val bytes: Long, val sha256: String) : UpdateState
    data class Downloading(val version: String, val progress: Float) : UpdateState
    data object Installing : UpdateState
    data object NeedsPermission : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Self-updater shared by every app. CI publishes releases tagged "<slug>-v1.<run>" with versionCode
 * 100 + run, so the newest release for this app is newer exactly when its run number is higher.
 * Install goes through PackageInstaller: Android shows one "Update" confirmation, then it's done.
 */
class Updater(private val context: Context, private val slug: String) {

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var lastCheck = 0L
    private var lastAvailable: UpdateState.Available? = null

    private val currentRun: Long by lazy {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        (info.longVersionCode - 100).coerceAtLeast(0)
    }

    /** Called every time the app opens. Throttled to once a minute; silent on failure. */
    suspend fun check(force: Boolean = false) {
        val busy = _state.value is UpdateState.Downloading || _state.value is UpdateState.Installing ||
            _state.value is UpdateState.NeedsPermission
        if (busy && !(force || _state.value is UpdateState.NeedsPermission)) return
        val now = System.currentTimeMillis()
        if (!force && now - lastCheck < 60_000) return
        lastCheck = now

        val found = try {
            withContext(Dispatchers.IO) { newestRelease() }
        } catch (_: Exception) {
            return // offline or rate-limited: try again next open
        }
        _state.value = if (found != null && found.run > currentRun) {
            UpdateState.Available(found.version, found.url, found.bytes, found.sha256).also { lastAvailable = it }
        } else {
            UpdateState.UpToDate
        }
    }

    private data class Release(val run: Long, val version: String, val url: String, val bytes: Long, val sha256: String)

    private fun newestRelease(): Release? {
        val conn = URL("https://api.github.com/repos/$GITHUB_REPO/releases?per_page=100")
            .openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val releases = JSONArray(body)
        var best: Release? = null
        val prefix = "$slug-v1."
        for (i in 0 until releases.length()) {
            val r = releases.getJSONObject(i)
            val tag = r.optString("tag_name")
            if (!tag.startsWith(prefix) || r.optBoolean("draft")) continue
            val run = tag.removePrefix(prefix).toLongOrNull() ?: continue
            val assets = r.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val a = assets.getJSONObject(j)
                if (a.optString("name").endsWith(".apk") && (best == null || run > best.run)) {
                    best = Release(run, "1.$run", a.getString("browser_download_url"), a.optLong("size"), a.optString("digest").removePrefix("sha256:"))
                }
            }
        }
        return best
    }

    suspend fun downloadAndInstall() {
        val available = (_state.value as? UpdateState.Available) ?: lastAvailable ?: return
        if (!context.packageManager.canRequestPackageInstalls()) {
            // One-time: Android's "Install unknown apps" switch for this app.
            _state.value = UpdateState.NeedsPermission
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }

        _state.value = UpdateState.Downloading(available.version, 0f)
        try {
            val apk = withContext(Dispatchers.IO) { download(available) }
            _state.value = UpdateState.Installing
            withContext(Dispatchers.IO) { try { install(apk) } finally { apk.delete() } }
        } catch (e: Exception) {
            _state.value = UpdateState.Failed(e.message ?: "Update failed")
        }
    }

    /**
     * Android itself refuses an update that isn't signed with the same key as the installed app, so a
     * swapped file can't install. The fingerprint check also catches damaged or half-finished downloads.
     */
    private fun download(available: UpdateState.Available): File {
        require(available.url.startsWith("https://github.com/")) { "Unexpected download address" }
        val sha = MessageDigest.getInstance("SHA-256")
        val out = File(context.cacheDir, "update.apk")
        val conn = URL(available.url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        val total = conn.contentLengthLong.takeIf { it > 0 } ?: available.bytes
        conn.inputStream.use { input ->
            out.outputStream().use { output ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    output.write(buf, 0, n)
                    sha.update(buf, 0, n)
                    done += n
                    if (total > 0) _state.value = UpdateState.Downloading(available.version, done.toFloat() / total)
                }
            }
        }
        val got = sha.digest().joinToString("") { "%02x".format(it) }
        if (available.sha256.length == 64 && got != available.sha256) {
            out.delete()
            error("The download was damaged. Try again.")
        }
        return out
    }

    private fun install(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Skips the prompt when Android allows it (we installed ourselves); otherwise one tap.
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val callback = PendingIntent.getBroadcast(
                context,
                sessionId,
                Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(callback.intentSender)
        }
    }
}

/** Receives the installer's result; shows Android's confirmation screen when it asks for one. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        android.util.Log.i("InstallResult", "${context.packageName}: status=$status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""}")
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { context.startActivity(it) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // App restarts on the new version.
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown error"
                Toast.makeText(context, "Update failed: $msg", Toast.LENGTH_LONG).show()
            }
        }
    }
}
