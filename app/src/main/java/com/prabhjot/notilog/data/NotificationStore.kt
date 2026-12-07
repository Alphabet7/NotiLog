package com.prabhjot.notilog.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How long notifications are kept. Everything older is deleted. */
const val RETENTION_MS: Long = 48L * 60 * 60 * 1000

data class NotificationEntry(
    val id: Long = 0,
    val key: String,
    val pkg: String,
    val app: String,
    val title: String,
    val body: String,
    val subText: String?,
    val category: String?,
    val postTime: Long,
)

/**
 * Plain SQLite store (no annotation processors, nothing to break on upgrades).
 * The listener service and the UI run in the same process and share this singleton,
 * so [version] lets the UI refresh the moment a new notification is written.
 */
class NotificationStore private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "notilog.db", null, 1) {

    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE notifications (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                nkey TEXT NOT NULL,
                pkg TEXT NOT NULL,
                app TEXT NOT NULL,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                sub TEXT,
                category TEXT,
                post_time INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_time ON notifications(post_time)")
        db.execSQL("CREATE INDEX idx_key ON notifications(nkey, post_time)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS notifications")
        onCreate(db)
    }

    /** Inserts unless it's an update to the same notification with identical content. */
    @Synchronized
    fun insert(entry: NotificationEntry): Boolean {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.delete("notifications", "post_time < ?", arrayOf((now - RETENTION_MS).toString()))

        // Apps re-post the same notification all the time (progress, re-alerts, group updates).
        db.rawQuery(
            "SELECT title, body FROM notifications WHERE nkey = ? ORDER BY post_time DESC LIMIT 1",
            arrayOf(entry.key),
        ).use { c ->
            if (c.moveToFirst() && c.getString(0) == entry.title && c.getString(1) == entry.body) return false
        }
        // Same text from the same app within 2 minutes under a different key = duplicate.
        db.rawQuery(
            "SELECT 1 FROM notifications WHERE pkg = ? AND title = ? AND body = ? AND post_time > ? LIMIT 1",
            arrayOf(entry.pkg, entry.title, entry.body, (entry.postTime - 120_000).toString()),
        ).use { c -> if (c.moveToFirst()) return false }

        val values = ContentValues().apply {
            put("nkey", entry.key)
            put("pkg", entry.pkg)
            put("app", entry.app)
            put("title", entry.title)
            put("body", entry.body)
            put("sub", entry.subText)
            put("category", entry.category)
            put("post_time", entry.postTime)
        }
        val ok = db.insert("notifications", null, values) != -1L
        if (ok) _version.value = _version.value + 1
        return ok
    }

    /** Everything from the last 48 hours, newest first. */
    fun recent(): List<NotificationEntry> {
        val cutoff = System.currentTimeMillis() - RETENTION_MS
        return readableDatabase.rawQuery(
            "SELECT id, nkey, pkg, app, title, body, sub, category, post_time FROM notifications " +
                "WHERE post_time >= ? ORDER BY post_time DESC",
            arrayOf(cutoff.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(c.toEntry()) } }
    }

    @Synchronized
    fun prune() {
        val cutoff = System.currentTimeMillis() - RETENTION_MS
        val removed = writableDatabase.delete("notifications", "post_time < ?", arrayOf(cutoff.toString()))
        if (removed > 0) _version.value = _version.value + 1
    }

    @Synchronized
    fun clear() {
        writableDatabase.delete("notifications", null, null)
        _version.value = _version.value + 1
    }

    private fun Cursor.toEntry() = NotificationEntry(
        id = getLong(0),
        key = getString(1),
        pkg = getString(2),
        app = getString(3),
        title = getString(4),
        body = getString(5),
        subText = if (isNull(6)) null else getString(6),
        category = if (isNull(7)) null else getString(7),
        postTime = getLong(8),
    )

    companion object {
        @Volatile private var instance: NotificationStore? = null

        fun get(context: Context): NotificationStore =
            instance ?: synchronized(this) {
                instance ?: NotificationStore(context).also { instance = it }
            }
    }
}
