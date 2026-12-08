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

data class Shot(
    val id: Long, // MediaStore id
    val taken: Long,
    val ocr: String?,
    val description: String?,
) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
}

data class IndexCounts(val total: Int = 0, val withText: Int = 0, val described: Int = 0)

/**
 * Index of the phone's screenshots: OCR text + Gemini Nano description per image, searched with
 * SQLite full-text search (FTS4). Images themselves stay in the gallery; only text lives here.
 */
class ShotStore private constructor(private val context: Context) :
    SQLiteOpenHelper(context.applicationContext, "shots.db", null, 1) {

    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE shots (id INTEGER PRIMARY KEY, taken INTEGER, ocr TEXT, descr TEXT)")
        db.execSQL("CREATE INDEX idx_taken ON shots(taken)")
        db.execSQL("CREATE VIRTUAL TABLE shots_fts USING fts4(ocr, descr)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private fun bump() {
        _version.value = _version.value + 1
    }

    /** Syncs with MediaStore: adds new screenshots, drops deleted ones. Returns true if anything changed. */
    @Synchronized
    fun syncWithGallery(): Boolean {
        val onDevice = HashMap<Long, Long>()
        val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_TAKEN, MediaStore.Images.Media.DATE_ADDED)
        val selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, selection, arrayOf("%Screenshots%"), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val taken = c.getLong(1).takeIf { it > 0 } ?: (c.getLong(2) * 1000)
                onDevice[c.getLong(0)] = taken
            }
        }
        val db = writableDatabase
        val known = HashSet<Long>()
        db.rawQuery("SELECT id FROM shots", null).use { c -> while (c.moveToNext()) known += c.getLong(0) }

        var changed = false
        db.beginTransaction()
        try {
            for ((id, taken) in onDevice) {
                if (id !in known) {
                    db.insert("shots", null, ContentValues().apply { put("id", id); put("taken", taken) })
                    changed = true
                }
            }
            for (id in known) {
                if (id !in onDevice) {
                    db.delete("shots", "id = ?", arrayOf(id.toString()))
                    db.delete("shots_fts", "docid = ?", arrayOf(id.toString()))
                    changed = true
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        if (changed) bump()
        return changed
    }

    fun needingOcr(limit: Int): List<Shot> = query("WHERE ocr IS NULL ORDER BY taken DESC LIMIT $limit")

    fun needingDescription(limit: Int): List<Shot> =
        query("WHERE descr IS NULL AND ocr IS NOT NULL ORDER BY taken DESC LIMIT $limit")

    @Synchronized
    fun setOcr(id: Long, text: String) {
        writableDatabase.update("shots", ContentValues().apply { put("ocr", text) }, "id = ?", arrayOf(id.toString()))
        reindex(id)
    }

    @Synchronized
    fun setDescription(id: Long, text: String) {
        writableDatabase.update("shots", ContentValues().apply { put("descr", text) }, "id = ?", arrayOf(id.toString()))
        reindex(id)
    }

    private fun reindex(id: Long) {
        val db = writableDatabase
        db.rawQuery("SELECT ocr, descr FROM shots WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (!c.moveToFirst()) return
            db.delete("shots_fts", "docid = ?", arrayOf(id.toString()))
            db.insert("shots_fts", null, ContentValues().apply {
                put("docid", id)
                put("ocr", c.getString(0).orEmpty())
                put("descr", c.getString(1).orEmpty())
            })
        }
        bump()
    }

    fun recent(limit: Int = 300): List<Shot> = query("ORDER BY taken DESC LIMIT $limit")

    fun get(id: Long): Shot? = query("WHERE id = $id").firstOrNull()

    /** Every word must match (prefix match, so "grea" finds "grease"). Newest first. */
    fun search(text: String, limit: Int = 300): List<Shot> {
        val terms = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
        if (terms.isEmpty()) return recent(limit)
        val match = terms.joinToString(" ") { "$it*" }
        return readableDatabase.rawQuery(
            "SELECT s.id, s.taken, s.ocr, s.descr FROM shots_fts f JOIN shots s ON s.id = f.docid " +
                "WHERE shots_fts MATCH ? ORDER BY s.taken DESC LIMIT $limit",
            arrayOf(match),
        ).use { c -> buildList { while (c.moveToNext()) add(Shot(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3))) } }
    }

    fun counts(): IndexCounts = readableDatabase.rawQuery(
        "SELECT COUNT(*), SUM(ocr IS NOT NULL), SUM(descr IS NOT NULL) FROM shots", null,
    ).use { c -> if (c.moveToFirst()) IndexCounts(c.getInt(0), c.getInt(1), c.getInt(2)) else IndexCounts() }

    private fun query(tail: String): List<Shot> =
        readableDatabase.rawQuery("SELECT id, taken, ocr, descr FROM shots $tail", null).use { c ->
            buildList { while (c.moveToNext()) add(Shot(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3))) }
        }

    companion object {
        @Volatile private var instance: ShotStore? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: ShotStore(context).also { instance = it }
        }
    }
}
