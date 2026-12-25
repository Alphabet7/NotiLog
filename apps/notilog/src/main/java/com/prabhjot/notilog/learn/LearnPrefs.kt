package com.prabhjot.notilog.learn

import android.content.Context
import android.net.Uri
import java.io.File

/** Settings and the last run's numbers. */
class LearnPrefs(context: Context) {
    private val c = context.applicationContext
    private val p = c.getSharedPreferences("learn", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = p.getBoolean("enabled", false)
        set(v) = p.edit().putBoolean("enabled", v).apply()

    var fileUri: Uri?
        get() = p.getString("file", null)?.let(Uri::parse)
        set(v) = p.edit().putString("file", v?.toString()).apply()

    /** When the file was last saved, 0 = never. */
    var savedAt: Long
        get() = p.getLong("savedAt", 0)
        set(v) = p.edit().putLong("savedAt", v).apply()

    /** A change that still has to reach the file (offline, for example). */
    var pendingSave: Boolean
        get() = p.getBoolean("pending", false)
        set(v) = p.edit().putBoolean("pending", v).apply()

    /** Last time every waiting notification had been read. */
    var caughtUpAt: Long
        get() = p.getLong("caughtUp", 0)
        set(v) = p.edit().putLong("caughtUp", v).apply()

    var problem: String?
        get() = p.getString("problem", null)
        set(v) = p.edit().putString("problem", v).apply()

    data class Run(val at: Long, val ms: Long, val read: Int, val startTemp: Float, val peakTemp: Float, val stopped: String?)

    var lastRun: Run?
        get() = if (!p.contains("runAt")) null else Run(
            p.getLong("runAt", 0), p.getLong("runMs", 0), p.getInt("runRead", 0), p.getFloat("runStart", 0f), p.getFloat("runPeak", 0f), p.getString("runStop", null),
        )
        set(v) {
            if (v == null) p.edit().remove("runAt").apply()
            else p.edit().putLong("runAt", v.at).putLong("runMs", v.ms).putInt("runRead", v.read)
                .putFloat("runStart", v.startTemp).putFloat("runPeak", v.peakTemp).putString("runStop", v.stopped).apply()
        }

    // The model is big and re-downloadable: keep it out of backups.
    val modelFile get() = File(c.noBackupFilesDir, ModelLimits.FILE)
    val partFile get() = File(c.noBackupFilesDir, ModelLimits.FILE + ".part")
    val modelReady get() = modelFile.length() == ModelLimits.BYTES
}
