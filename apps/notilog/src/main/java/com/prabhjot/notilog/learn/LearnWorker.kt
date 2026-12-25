package com.prabhjot.notilog.learn

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Battery, heat and "is the phone in use" checks. */
object Phone {
    private fun battery(c: Context): Intent? = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    fun charging(c: Context) = (battery(c)?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    fun temp(c: Context) = (battery(c)?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
    private fun level(c: Context): Int = battery(c)?.let { 100 * it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: 0

    /** Why the model must not run right now, or null. [asked] = the owner tapped "Learn now", so the screen may be on. */
    fun reasonToStop(c: Context, asked: Boolean, starting: Boolean): String? {
        val power = c.getSystemService(PowerManager::class.java)
        return when {
            !charging(c) -> "the phone was unplugged"
            !asked && power.isInteractive -> "you started using the phone"
            temp(c) > (if (starting) 38f else 41f) || power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE -> "the phone was warm"
            starting && !asked && level(c) < 75 -> "the battery was still filling up"
            else -> null
        }
    }
}

/** Live status for the screen; the workers run in the app's own process. */
object LearnStatus {
    val running = MutableStateFlow(false)
    val downloading = MutableStateFlow(false)
}

private const val TAG = "NotiLogLearn"
private const val BUDGET_MS = 8 * 60_000L // Android gives a background job about 10 minutes at a time

object Learner {
    private const val NIGHTLY = "learn-nightly"
    private const val NOW = "learn-now"
    private const val DOWNLOAD = "learn-download"

    fun turnOn(c: Context) {
        LearnPrefs(c).enabled = true
        schedule(c)
    }

    /** Idempotent; called whenever the app opens. */
    fun schedule(c: Context) {
        val prefs = LearnPrefs(c)
        if (!prefs.enabled) return
        val wm = WorkManager.getInstance(c)
        // Charging AND untouched for a while. Checked twice a day, but it only reads once a night (see worker).
        wm.enqueueUniquePeriodicWork(
            NIGHTLY, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<LearnWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiresCharging(true).setRequiresDeviceIdle(true).build()).build(),
        )
        if (!prefs.modelReady) download(c)
    }

    fun download(c: Context, again: Boolean = false) {
        WorkManager.getInstance(c).enqueueUniqueWork(
            DOWNLOAD, if (again) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .setConstraints(Constraints.Builder().setRequiresCharging(true).setRequiredNetworkType(NetworkType.UNMETERED).build()).build(),
        )
    }

    fun learnNow(c: Context) {
        WorkManager.getInstance(c).enqueueUniqueWork(
            NOW, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<LearnWorker>().setInputData(workDataOf("asked" to true))
                .setConstraints(Constraints.Builder().setRequiresCharging(true).build()).build(),
        )
    }

    fun stopAll(c: Context) {
        LearnPrefs(c).enabled = false
        WorkManager.getInstance(c).apply { cancelUniqueWork(NIGHTLY); cancelUniqueWork(NOW); cancelUniqueWork(DOWNLOAD) }
    }
}

/** Reads the waiting notifications with the on-device model, a few at a time, then saves the file. */
class LearnWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private class Stop(val why: String) : Exception(why)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val c = applicationContext
        val prefs = LearnPrefs(c)
        val asked = inputData.getBoolean("asked", false)
        if (!prefs.enabled) return@withContext Result.success()
        if (!prefs.modelReady) { Learner.download(c); return@withContext Result.success() }
        // Once a night at most.
        if (!asked && System.currentTimeMillis() - prefs.caughtUpAt < 18 * 3_600_000L) return@withContext Result.success()
        Phone.reasonToStop(c, asked, starting = true)?.let {
            Log.i(TAG, "not now: $it")
            if (asked) prefs.lastRun = LearnPrefs.Run(System.currentTimeMillis(), 0, 0, Phone.temp(c), Phone.temp(c), it)
            return@withContext if (asked) Result.success() else Result.retry()
        }
        if (!LearnStatus.running.compareAndSet(expect = false, update = true)) return@withContext Result.success()

        val store = LearnStore.get(c)
        store.prune()
        val started = System.currentTimeMillis()
        val startTemp = Phone.temp(c)
        var peak = startTemp
        var read = 0
        var stopped: String? = null
        val model = ModelClient(c)
        try {
            if (store.queued() > 0) {
                guarded(c, asked, { peak = maxOf(peak, it) }) { model.load(prefs.modelFile.path) }
                while (true) {
                    if (System.currentTimeMillis() - started > BUDGET_MS) throw Stop("it had read enough for one go")
                    val batch = store.nextBatch()
                    if (batch.isEmpty()) break
                    store.mark(batch, +1)
                    val answer = try {
                        guarded(c, asked, { peak = maxOf(peak, it) }) { model.ask(Rules.buildPrompt(batch)) }
                    } catch (e: Exception) {
                        // Interrupted, not the batch's fault: don't count it as a failed try.
                        if (e is Stop || e is CancellationException) store.mark(batch, -1)
                        throw e
                    }
                    store.finish(batch, Rules.parse(answer, batch))
                    read += batch.size
                }
            }
            prefs.caughtUpAt = System.currentTimeMillis()
            prefs.problem = null
        } catch (e: Stop) {
            stopped = e.why
        } catch (e: CancellationException) {
            stopped = "Android paused it"
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "learning failed", e)
            stopped = "the model had a problem"
            prefs.problem = e.message
        } finally {
            model.close()
            LearnStatus.running.value = false
            prefs.lastRun = LearnPrefs.Run(System.currentTimeMillis(), System.currentTimeMillis() - started, read, startTemp, peak, stopped)
        }
        val saveProblem = DriveFile.save(c)
        if ((stopped != null || saveProblem != null) && !asked) Result.retry() else Result.success()
    }

    /** Runs [block], but gives up within about a second if the phone is unplugged, picked up or gets warm. */
    private suspend fun <T> guarded(c: Context, asked: Boolean, onTemp: (Float) -> Unit, block: suspend () -> T): T = coroutineScope {
        val job = async { block() }
        while (job.isActive) {
            onTemp(Phone.temp(c))
            Phone.reasonToStop(c, asked, starting = false)?.let { job.cancel(); throw Stop(it) }
            delay(1_000)
        }
        job.await()
    }
}

/** One-time model download: Wi-Fi and charging only, continues where it left off, checked by hash. */
class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val prefs = LearnPrefs(applicationContext)
        if (!prefs.enabled || prefs.modelReady) return@withContext Result.success()
        val part = prefs.partFile
        LearnStatus.downloading.value = true
        try {
            if (part.length() > ModelLimits.BYTES) part.delete()
            val left = ModelLimits.BYTES - part.length()
            if (part.parentFile!!.usableSpace < left + 1_000_000_000L) {
                prefs.problem = "Not enough free space on the phone for the 2.5 GB model."
                return@withContext Result.failure()
            }
            val started = System.currentTimeMillis()
            if (left > 0) {
                val http = URL(ModelLimits.URL).openConnection() as HttpURLConnection
                http.connectTimeout = 20_000
                http.readTimeout = 30_000
                if (part.length() > 0) http.setRequestProperty("Range", "bytes=${part.length()}-")
                try {
                    val status = http.responseCode
                    if (status != 200 && status != 206) error("Download answered $status")
                    RandomAccessFile(part, "rw").use { out ->
                        if (status == 206) out.seek(out.length()) else out.setLength(0)
                        http.inputStream.use { input ->
                            val buf = ByteArray(256 * 1024)
                            while (true) {
                                if (isStopped) return@withContext Result.retry()
                                if (System.currentTimeMillis() - started > BUDGET_MS) { Learner.download(applicationContext, again = true); return@withContext Result.success() }
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                            }
                        }
                    }
                } finally {
                    http.disconnect()
                }
            }
            if (part.length() < ModelLimits.BYTES) return@withContext Result.retry()
            val sha = MessageDigest.getInstance("SHA-256")
            part.inputStream().use { input ->
                val buf = ByteArray(1024 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; if (isStopped) return@withContext Result.retry(); sha.update(buf, 0, n) }
            }
            if (sha.digest().joinToString("") { "%02x".format(it) } != ModelLimits.SHA256) {
                part.delete()
                prefs.problem = "The model download was damaged. It will start over."
                return@withContext Result.retry()
            }
            check(part.renameTo(prefs.modelFile)) { "Couldn't move the model into place" }
            prefs.problem = null
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "download interrupted", e)
            Result.retry()
        } finally {
            LearnStatus.downloading.value = false
        }
    }
}
