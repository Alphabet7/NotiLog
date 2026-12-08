package com.prabhjot.shots

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** One photo or video from the phone's MediaStore. */
data class MediaItem(
    val id: Long,
    val isVideo: Boolean,
    val taken: Long,
    val bucket: String,
    val name: String,
    val mime: String,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val size: Long,
    val favorite: Boolean,
    val relPath: String,
) {
    val uri: Uri
        get() = ContentUris.withAppendedId(
            if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id,
        )
    val isScreenshot get() = relPath.contains("Screenshots", ignoreCase = true)

    /** Words that make dates, albums and file names searchable ("december", "camera", "whatsapp"). */
    val searchMeta: String
        get() {
            val d = Instant.ofEpochMilli(taken).atZone(ZoneId.systemDefault())
            val month = d.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
            val kind = if (isVideo) "video" else if (isScreenshot) "screenshot" else "photo"
            return "$bucket ${name.substringBeforeLast('.')} $month ${d.year} ${d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())} $kind"
        }
}

object MediaRepo {
    /** All photos and videos, newest first (trashed items excluded by MediaStore). */
    fun load(context: Context): List<MediaItem> {
        val out = ArrayList<MediaItem>(4096)
        fun query(uri: Uri, video: Boolean) {
            val cols = buildList {
                add(MediaStore.MediaColumns._ID)
                add(MediaStore.MediaColumns.DATE_TAKEN)
                add(MediaStore.MediaColumns.DATE_ADDED)
                add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                add(MediaStore.MediaColumns.DISPLAY_NAME)
                add(MediaStore.MediaColumns.MIME_TYPE)
                add(MediaStore.MediaColumns.WIDTH)
                add(MediaStore.MediaColumns.HEIGHT)
                add(MediaStore.MediaColumns.SIZE)
                add(MediaStore.MediaColumns.IS_FAVORITE)
                add(MediaStore.MediaColumns.RELATIVE_PATH)
                if (video) add(MediaStore.MediaColumns.DURATION)
            }.toTypedArray()
            try {
                context.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val taken = c.getLong(1).takeIf { it > 0 } ?: (c.getLong(2) * 1000)
                        out += MediaItem(
                            id = c.getLong(0),
                            isVideo = video,
                            taken = taken,
                            bucket = c.getString(3) ?: "Other",
                            name = c.getString(4) ?: "",
                            mime = c.getString(5) ?: "",
                            width = c.getInt(6),
                            height = c.getInt(7),
                            size = c.getLong(8),
                            favorite = c.getInt(9) == 1,
                            relPath = c.getString(10) ?: "",
                            durationMs = if (video) c.getLong(11) else 0,
                        )
                    }
                }
            } catch (_: Exception) {
                // No permission yet / provider hiccup: show what we have.
            }
        }
        query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false)
        query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
        out.sortByDescending { it.taken }
        return out
    }
}

data class IndexCounts(val total: Int = 0, val indexed: Int = 0, val described: Int = 0)

/**
 * The AI search index: per item, the text in it (OCR), what's in it (image labels) and a Gemini Nano
 * description, plus date/album words. Searched with SQLite full-text search. Media stays in MediaStore.
 */
class IndexDb private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "gallery.db", null, 1) {

    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE idx (id INTEGER PRIMARY KEY, ocr TEXT, labels TEXT, descr TEXT, meta TEXT)")
        db.execSQL("CREATE VIRTUAL TABLE idx_fts USING fts4(ocr, labels, descr, meta)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    data class Entry(val ocr: String?, val labels: String?, val descr: String?)

    fun indexedIds(): Set<Long> = readableDatabase.rawQuery("SELECT id FROM idx", null).use { c ->
        buildSet { while (c.moveToNext()) add(c.getLong(0)) }
    }

    fun describedIds(): Set<Long> = readableDatabase.rawQuery("SELECT id FROM idx WHERE descr IS NOT NULL", null).use { c ->
        buildSet { while (c.moveToNext()) add(c.getLong(0)) }
    }

    fun get(id: Long): Entry? = readableDatabase.rawQuery("SELECT ocr, labels, descr FROM idx WHERE id = ?", arrayOf(id.toString())).use { c ->
        if (c.moveToFirst()) Entry(c.getString(0), c.getString(1), c.getString(2)) else null
    }

    @Synchronized
    fun put(id: Long, ocr: String, labels: String, meta: String) {
        writableDatabase.insertWithOnConflict("idx", null, ContentValues().apply {
            put("id", id); put("ocr", ocr); put("labels", labels); put("meta", meta)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        reindex(id)
    }

    @Synchronized
    fun setDescription(id: Long, descr: String) {
        writableDatabase.update("idx", ContentValues().apply { put("descr", descr) }, "id = ?", arrayOf(id.toString()))
        reindex(id)
    }

    private fun reindex(id: Long) {
        val db = writableDatabase
        db.rawQuery("SELECT ocr, labels, descr, meta FROM idx WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (!c.moveToFirst()) return
            db.delete("idx_fts", "docid = ?", arrayOf(id.toString()))
            db.insert("idx_fts", null, ContentValues().apply {
                put("docid", id)
                put("ocr", c.getString(0).orEmpty()); put("labels", c.getString(1).orEmpty())
                put("descr", c.getString(2).orEmpty()); put("meta", c.getString(3).orEmpty())
            })
        }
        _version.value = _version.value + 1
    }

    @Synchronized
    fun forget(ids: Collection<Long>) {
        val db = writableDatabase
        ids.forEach {
            db.delete("idx", "id = ?", arrayOf(it.toString()))
            db.delete("idx_fts", "docid = ?", arrayOf(it.toString()))
        }
    }

    /** Ids matching every word (prefix match). [anyOf] = alternative words (OR), used for AI-expanded queries. */
    fun search(text: String, anyOf: List<String> = emptyList()): Set<Long> {
        val terms = words(text)
        val match = when {
            anyOf.isNotEmpty() -> words(anyOf.joinToString(" ")).joinToString(" OR ") { "$it*" }
            terms.isEmpty() -> return emptySet()
            else -> terms.joinToString(" ") { "$it*" }
        }
        if (match.isBlank()) return emptySet()
        return try {
            readableDatabase.rawQuery("SELECT docid FROM idx_fts WHERE idx_fts MATCH ?", arrayOf(match)).use { c ->
                buildSet { while (c.moveToNext()) add(c.getLong(0)) }
            }
        } catch (_: Exception) {
            emptySet()
        }
    }

    /** Most common things found in your photos, for one-tap search chips. */
    fun topLabels(limit: Int = 12): List<String> {
        val counts = HashMap<String, Int>()
        readableDatabase.rawQuery("SELECT labels FROM idx WHERE labels IS NOT NULL AND labels != ''", null).use { c ->
            while (c.moveToNext()) c.getString(0).split(',').map { it.trim() }.filter { it.isNotEmpty() }
                .forEach { counts[it] = (counts[it] ?: 0) + 1 }
        }
        return counts.entries.sortedByDescending { it.value }.take(limit).map { it.key }
    }

    private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }

    companion object {
        @Volatile private var instance: IndexDb? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: IndexDb(context).also { instance = it }
        }
    }
}
