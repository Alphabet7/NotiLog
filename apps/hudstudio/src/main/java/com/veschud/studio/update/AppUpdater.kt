package com.veschud.studio.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import com.veschud.studio.BuildConfig
import com.prabhjot.core.update.GITHUB_REPO
import com.prabhjot.core.update.InstallResultReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Newest build of this app on GitHub. CI publishes releases tagged "hudstudio-v1.<run>"
 * (versionCode = 100 + run), so a higher run number is always a newer build.
 */
data class RemoteVersionInfo(
    val appId: String = BuildConfig.APPLICATION_ID,
    val versionCode: Int = 0,
    val versionName: String = "",
    val apkUrl: String = "",
    val notes: String = "",
    val builtAt: String = "",
    val sizeBytes: Long = 0L,
    /** Lower-case hex SHA-256 that GitHub reports for the asset, when it does. */
    val sha256: String = ""
) {
    val isNewerThanInstalled: Boolean
        get() = versionCode > BuildConfig.VERSION_CODE && AppUpdater.isTrustedUrl(apkUrl)
}

sealed interface InstallLaunchResult {
    data object InstallerOpened : InstallLaunchResult
    data object NeedsUnknownSourcesPermission : InstallLaunchResult
    data class Error(val message: String) : InstallLaunchResult
}

/**
 * Updates come only from this repo's GitHub releases (the same pipeline as every PixelApps app):
 * HTTPS only, GitHub hosts only (checked on every redirect hop), size + SHA-256 checked, the APK's
 * signing certificate must match the installed app, and install goes through PackageInstaller.
 */
object AppUpdater {
    const val SLUG = "hudstudio"
    private const val RELEASES_URL = "https://api.github.com/repos/$GITHUB_REPO/releases?per_page=50"
    private const val MAX_JSON_BYTES = 2 * 1024 * 1024
    private const val MAX_APK_BYTES = 120L * 1024L * 1024L
    private const val MAX_REDIRECTS = 5
    private val TRUSTED_HOSTS = setOf(
        "api.github.com",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    fun isTrustedUrl(urlStr: String): Boolean {
        val url = runCatching { URL(urlStr) }.getOrNull() ?: return false
        if (!url.protocol.equals("https", ignoreCase = true)) return false
        if (!url.userInfo.isNullOrEmpty()) return false
        if (url.port != -1 && url.port != 443) return false
        return url.host.lowercase() in TRUSTED_HOSTS
    }

    /** Opens a GET, following redirects manually so every hop must be a trusted GitHub host. */
    private fun openTrusted(start: String, accept: String?): HttpURLConnection {
        var current = start
        repeat(MAX_REDIRECTS + 1) {
            if (!isTrustedUrl(current)) error("Blocked untrusted update URL")
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 30_000
                if (accept != null) setRequestProperty("Accept", accept)
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location") ?: error("Redirect without location")
                current = URL(URL(current), loc).toString()
                conn.disconnect()
                return@repeat
            }
            if (code !in 200..299) {
                conn.disconnect()
                error("Update server HTTP $code")
            }
            return conn
        }
        error("Too many redirects")
    }

    /** Pure parser (unit-tested): newest "<slug>-v1.<run>" release with an .apk asset. */
    fun parseNewest(json: String, slug: String = SLUG): RemoteVersionInfo? {
        val prefix = "$slug-v1."
        val releases = JSONArray(json)
        var best: RemoteVersionInfo? = null
        for (i in 0 until releases.length()) {
            val r = releases.getJSONObject(i)
            val tag = r.optString("tag_name")
            if (!tag.startsWith(prefix) || r.optBoolean("draft") || r.optBoolean("prerelease")) continue
            val run = tag.removePrefix(prefix).toIntOrNull() ?: continue
            if (best != null && 100 + run <= best.versionCode) continue
            val assets = r.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val a = assets.getJSONObject(j)
                if (!a.optString("name").endsWith(".apk")) continue
                best = RemoteVersionInfo(
                    versionCode = 100 + run,
                    versionName = "1.$run",
                    apkUrl = a.optString("browser_download_url"),
                    notes = r.optString("body"),
                    builtAt = r.optString("published_at"),
                    sizeBytes = a.optLong("size"),
                    sha256 = a.optString("digest").removePrefix("sha256:").lowercase()
                )
                break
            }
        }
        return best
    }

    suspend fun fetchLatestVersion(): RemoteVersionInfo = withContext(Dispatchers.IO) {
        val conn = openTrusted(RELEASES_URL, "application/vnd.github+json")
        val body = try {
            conn.inputStream.use { input ->
                val bytes = input.readNBytes(MAX_JSON_BYTES + 1)
                if (bytes.size > MAX_JSON_BYTES) error("Release list too large")
                String(bytes, Charsets.UTF_8)
            }
        } finally {
            conn.disconnect()
        }
        parseNewest(body) ?: RemoteVersionInfo(versionCode = BuildConfig.VERSION_CODE, versionName = BuildConfig.VERSION_NAME)
    }

    suspend fun downloadApk(
        context: Context,
        info: RemoteVersionInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles { f -> f.isFile && f.name.endsWith(".apk") }?.forEach { it.delete() }
        val out = File(dir, "$SLUG-${info.versionName}.apk")
        val conn = openTrusted(info.apkUrl, null)
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.sizeBytes
            if (total > MAX_APK_BYTES) error("Update is unexpectedly large")
            var done = 0L
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        done += n
                        if (done > MAX_APK_BYTES) error("Update is unexpectedly large")
                        output.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        onProgress(done, total)
                    }
                }
            }
            if (info.sizeBytes > 0 && done != info.sizeBytes) error("Download incomplete ($done of ${info.sizeBytes} bytes)")
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            if (info.sha256.length == 64 && hex != info.sha256) error("Download corrupted (checksum mismatch)")
        } catch (e: Exception) {
            out.delete()
            throw e
        } finally {
            conn.disconnect()
        }
        verifySameSigner(context, out)
        out
    }

    /** Android would refuse a differently-signed APK anyway; checking first gives a clear message. */
    private fun verifySameSigner(context: Context, apk: File) {
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val archive = pm.getPackageArchiveInfo(apk.path, flags) ?: run { apk.delete(); error("Downloaded file is not a valid APK") }
        if (archive.packageName != context.packageName) { apk.delete(); error("Update is for a different app") }
        val mine = pm.getPackageInfo(context.packageName, flags).signingInfo?.apkContentsSigners?.map { it.toByteArray().toList() }?.toSet().orEmpty()
        val theirs = archive.signingInfo?.apkContentsSigners?.map { it.toByteArray().toList() }?.toSet().orEmpty()
        if (mine.isNotEmpty() && theirs.isNotEmpty() && mine != theirs) {
            apk.delete()
            error("Update is signed with a different key; uninstall this copy once, then install the new build")
        }
    }

    suspend fun launchApkInstaller(context: Context, apkFile: File): InstallLaunchResult = withContext(Dispatchers.IO) {
        try {
            if (!context.packageManager.canRequestPackageInstalls()) {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                return@withContext InstallLaunchResult.NeedsUnknownSourcesPermission
            }
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, apkFile.length()).use { out ->
                    apkFile.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val callback = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                session.commit(callback.intentSender)
            }
            InstallLaunchResult.InstallerOpened
        } catch (e: Throwable) {
            InstallLaunchResult.Error(e.message ?: e.javaClass.simpleName)
        }
    }
}
