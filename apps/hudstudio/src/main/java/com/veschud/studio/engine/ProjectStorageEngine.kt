package com.veschud.studio.engine

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import com.veschud.studio.model.ExportFormat
import com.veschud.studio.model.ExportHistoryStatus
import com.veschud.studio.model.ExportedFileItem
import com.veschud.studio.model.HudStudioConfig
import com.veschud.studio.model.ReferenceVideoInfo
import com.veschud.studio.model.SavedProjectState
import com.veschud.studio.model.StorageCheckResult
import org.json.JSONArray
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import kotlin.math.max

object ProjectStorageEngine {

    private const val AUTOSAVE_FILE = "vesc_project_autosave.json"
    private const val AUTOSAVE_BAK_FILE = "vesc_project_autosave.bak.json"
    private const val CACHED_CSV_FILE = "vesc_project_telemetry_cache.csv"
    private const val HISTORY_FILE = "vesc_export_history.json"

    fun saveProjectState(context: Context, state: SavedProjectState): Boolean {
        return try {
            val dir = context.filesDir
            val primary = File(dir, AUTOSAVE_FILE)
            val backup = File(dir, AUTOSAVE_BAK_FILE)
            val tmp = File(dir, "$AUTOSAVE_FILE.tmp")

            val json = state.copy(lastSavedMs = System.currentTimeMillis()).toJson()
            tmp.writeText(json, Charsets.UTF_8)

            if (primary.exists() && primary.length() > 0L) {
                primary.copyTo(backup, overwrite = true)
            }
            if (primary.exists()) primary.delete()
            tmp.renameTo(primary)
        } catch (_: Exception) {
            false
        }
    }

    fun loadRecoverableProjectState(context: Context): SavedProjectState? {
        val dir = context.filesDir
        val primary = File(dir, AUTOSAVE_FILE)
        val backup = File(dir, AUTOSAVE_BAK_FILE)

        val candidates = listOf(primary, backup)
        for (file in candidates) {
            if (file.exists() && file.length() > 0L) {
                val parsed = try {
                    SavedProjectState.fromJson(file.readText(Charsets.UTF_8))
                } catch (_: Exception) {
                    null
                }
                if (parsed != null) return parsed
            }
        }
        return null
    }

    fun cacheUploadedCsvLines(context: Context, lines: List<String>): Boolean {
        return try {
            val tmp = File(context.filesDir, "$CACHED_CSV_FILE.tmp")
            val dst = File(context.filesDir, CACHED_CSV_FILE)
            tmp.bufferedWriter(Charsets.UTF_8).use { writer ->
                for (i in lines.indices) {
                    writer.write(lines[i])
                    if (i < lines.lastIndex) writer.newLine()
                }
            }
            if (dst.exists()) dst.delete()
            tmp.renameTo(dst)
        } catch (_: Exception) {
            false
        }
    }

    fun hasCachedCsvCopy(context: Context): Boolean {
        val f = File(context.filesDir, CACHED_CSV_FILE)
        return f.exists() && f.length() > 0L
    }

    fun readCachedCsvLines(context: Context): List<String>? {
        val f = File(context.filesDir, CACHED_CSV_FILE)
        if (!f.exists() || f.length() == 0L) return null
        return try {
            f.readLines(Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private const val MAX_CSV_BYTES = 32L * 1024L * 1024L
    private const val MAX_CSV_LINES = 250_000

    fun readCsvLinesFromUri(context: Context, uri: Uri): List<String> {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("Could not open selected telemetry file.")
        return stream.use { s ->
            val reader = BufferedReader(InputStreamReader(s, Charsets.UTF_8))
            val result = ArrayList<String>(2048)
            var approxBytes = 0L
            while (true) {
                val line = reader.readLine() ?: break
                approxBytes += line.length + 2
                if (approxBytes > MAX_CSV_BYTES || result.size >= MAX_CSV_LINES) {
                    throw IllegalArgumentException("Telemetry file exceeds safe limit (32 MB / 250,000 lines).")
                }
                result.add(line)
            }
            result
        }
    }

    fun tryTakePersistableReadPermission(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            true
        } catch (_: Exception) {
            false
        }
    }

    fun isUriAccessible(context: Context, uriString: String?): Boolean {
        if (uriString.isNullOrBlank()) return false
        return try {
            val uri = Uri.parse(uriString)
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                pfd.statSize >= 0L
            } ?: context.contentResolver.openInputStream(uri)?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }

    fun inspectReferenceVideo(context: Context, uri: Uri): ReferenceVideoInfo {
        tryTakePersistableReadPermission(context, uri)
        val displayName = queryDisplayName(context, uri) ?: "Linked Ride Video"
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val fpsRaw = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toDoubleOrNull()?.toInt() ?: 0
            } else {
                0
            }
            ReferenceVideoInfo(
                uriString = uri.toString(),
                displayName = displayName,
                durationSec = max(0.0, durMs / 1000.0),
                width = w,
                height = h,
                fps = fpsRaw,
                isAccessible = true,
                statusNote = "Persistent media link active (original file kept in place)"
            )
        } catch (e: Exception) {
            ReferenceVideoInfo(
                uriString = uri.toString(),
                displayName = displayName,
                isAccessible = isUriAccessible(context, uri.toString()),
                statusNote = "Metadata partially readable (${e.message ?: "URI reference linked"})"
            )
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    fun validateSavedVideoReference(context: Context, info: ReferenceVideoInfo?): ReferenceVideoInfo? {
        if (info == null || info.uriString.isBlank()) return null
        val accessible = isUriAccessible(context, info.uriString)
        return if (accessible) {
            info.copy(
                isAccessible = true,
                statusNote = "Media reference verified"
            )
        } else {
            info.copy(
                isAccessible = false,
                statusNote = "Source video was moved, deleted, or permission expired. Tap 'Relink Video' to reconnect."
            )
        }
    }

    // Export History Management (JSON metadata synced with disk without duplicating video files)

    fun loadExportHistory(context: Context): List<ExportedFileItem> {
        val histFile = File(context.filesDir, HISTORY_FILE)
        val storedList = mutableListOf<ExportedFileItem>()

        if (histFile.exists() && histFile.length() > 0L) {
            try {
                val arr = JSONArray(histFile.readText(Charsets.UTF_8))
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { storedList.add(ExportedFileItem.fromJson(it)) }
                }
            } catch (_: Exception) {
            }
        }

        val diskItems = HudExportEngine.listExportedFiles(context)
        val byPath = LinkedHashMap<String, ExportedFileItem>()

        // First reconcile existing stored records with disk state
        for (item in storedList) {
            val f = File(item.path)
            val missing = item.status != ExportHistoryStatus.FAILED && (!f.exists() || f.length() == 0L)
            val resolvedStatus = when {
                item.status == ExportHistoryStatus.FAILED -> ExportHistoryStatus.FAILED
                missing -> ExportHistoryStatus.MISSING
                else -> ExportHistoryStatus.VERIFIED
            }
            byPath[item.path] = item.copy(
                status = resolvedStatus,
                isFileMissing = missing,
                sizeBytes = if (f.exists()) f.length() else item.sizeBytes
            )
        }

        // Merge any untracked valid exports on disk
        for (disk in diskItems) {
            if (!byPath.containsKey(disk.path)) {
                byPath[disk.path] = disk
            }
        }

        return byPath.values
            .sortedByDescending { it.timestampMs }
            .take(50)
    }

    fun saveExportHistory(context: Context, items: List<ExportedFileItem>) {
        try {
            val histFile = File(context.filesDir, HISTORY_FILE)
            val tmp = File(context.filesDir, "$HISTORY_FILE.tmp")
            val arr = JSONArray()
            items.take(50).forEach { arr.put(it.toJson()) }
            tmp.writeText(arr.toString(), Charsets.UTF_8)
            if (histFile.exists()) histFile.delete()
            tmp.renameTo(histFile)
        } catch (_: Exception) {
        }
    }

    fun recordExportHistoryItem(context: Context, newItem: ExportedFileItem): List<ExportedFileItem> {
        val current = loadExportHistory(context).filterNot { it.path == newItem.path && newItem.path.isNotBlank() }
        val updated = (listOf(newItem) + current).take(50)
        saveExportHistory(context, updated)
        return updated
    }

    fun removeExportHistoryEntry(context: Context, item: ExportedFileItem, deleteFileFromDisk: Boolean): List<ExportedFileItem> {
        if (deleteFileFromDisk && item.path.isNotBlank()) {
            try {
                val exportsRoot = HudExportEngine.getExportsDir(context).canonicalPath
                val f = File(item.path)
                val targetCanon = f.canonicalPath
                if (targetCanon.startsWith(exportsRoot + File.separator) && f.exists() && f.isFile) {
                    f.delete()
                }
            } catch (_: Exception) {
            }
        }
        val remaining = loadExportHistory(context).filterNot { it.id == item.id && it.path == item.path }
        saveExportHistory(context, remaining)
        return remaining
    }

    // Intelligent Storage Preflight & Overwrite Protection

    fun estimateOutputBytes(
        config: HudStudioConfig,
        width: Int,
        height: Int,
        clipDurSec: Double
    ): Long {
        val fmt = ExportFormat.fromId(config.exportFormatId)
        val dur = max(0.1, clipDurSec)
        return if (fmt.isVideo) {
            ((config.videoBitrateMbps.coerceIn(4, 60) * 1_000_000L / 8L) * dur).toLong()
        } else {
            val rawPixels = width.toLong() * height.toLong()
            when (fmt) {
                ExportFormat.PNG_ALPHA -> (rawPixels * 1.4).toLong()
                ExportFormat.WEBP_ALPHA -> (rawPixels * (if (config.exportLossless) 0.9 else 0.35)).toLong()
                ExportFormat.JPEG_FAST -> (rawPixels * (config.exportQualityPct / 100.0) * 0.45).toLong()
                ExportFormat.SVG_VECTOR -> 12_400L
                else -> rawPixels
            }
        }
    }

    fun checkExportStoragePreflight(
        context: Context,
        config: HudStudioConfig,
        width: Int,
        height: Int,
        clipDurSec: Double
    ): StorageCheckResult {
        val estBytes = estimateOutputBytes(config, width, height, clipDurSec)
        val outDir = HudExportEngine.getExportsDir(context)
        val availBytes = try {
            val stat = StatFs(outDir.absolutePath)
            stat.availableBytes
        } catch (_: Exception) {
            10L * 1024L * 1024L * 1024L // conservative fallback if StatFs blocked
        }

        val headroomBytes = max(50L * 1024L * 1024L, (estBytes * 1.40).toLong() + 32L * 1024L * 1024L)
        val critical = availBytes < (estBytes + 8L * 1024L * 1024L)
        val low = !critical && availBytes < headroomBytes

        val estStr = HudExportEngine.formatBytes(estBytes)
        val availStr = formatReadableGbOrMb(availBytes)

        val msg = when {
            critical -> "Insufficient storage: needs ~$estStr (+ buffer), only $availStr free."
            low -> "Low storage warning: ~$estStr estimated, only $availStr remaining."
            else -> "Storage OK • ~$estStr needed • $availStr free"
        }

        return StorageCheckResult(
            estimatedBytes = estBytes,
            availableBytes = availBytes,
            requiredWithHeadroomBytes = headroomBytes,
            isLowStorageWarning = low,
            isCriticallyInsufficient = critical,
            summaryText = msg
        )
    }

    fun resolveUniqueExportFile(dir: File, desiredFileName: String): File {
        val safeName = File(desiredFileName).name
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim('.')
            .ifBlank { "VESC_HUD_export" }
        val baseCanon = dir.canonicalPath
        val candidate = File(dir, safeName)
        require(candidate.canonicalPath.startsWith(baseCanon + File.separator)) { "Invalid export target path" }
        if (!candidate.exists()) return candidate

        val dotIdx = safeName.lastIndexOf('.')
        val stem = if (dotIdx > 0) safeName.substring(0, dotIdx) else safeName
        val ext = if (dotIdx > 0) safeName.substring(dotIdx) else ""
        var counter = 1
        while (counter <= 999) {
            val next = File(dir, "${stem}_${String.format(java.util.Locale.US, "%02d", counter)}$ext")
            if (!next.exists()) return next
            counter++
        }
        return File(dir, "${stem}_${System.currentTimeMillis()}$ext")
    }

    private fun formatReadableGbOrMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(java.util.Locale.US, "%.1f GB", mb / 1024.0)
        } else {
            String.format(java.util.Locale.US, "%.0f MB", mb)
        }
    }
}
