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
    val pinned: Boolean = false,
    /** Known only at the moment it arrives; not stored in the log. */
    val isMessage: Boolean = false,
    val isGroup: Boolean = false,
) {
    /** Lower-case text for searching, made once per entry and reused for every keystroke. */
    val haystack: String by lazy(LazyThreadSafetyMode.PUBLICATION) { "$app $title $body ${subText.orEmpty()}".lowercase() }
}

/**
 * Plain SQLite store (no annotation processors, nothing to break on upgrades).
 * The listener service and the UI run in the same process and share this singleton,
 * so [version] lets the UI refresh the moment a new notification is written.
 */
class NotificationStore private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "notilog.db", null, 2) {

    init {
        // Readers and the writer no longer wait for each other, and each write costs far less disk work.
        setWriteAheadLoggingEnabled(true)
    }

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
                post_time INTEGER NOT NULL,
                pinned INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_time ON notifications(post_time)")
        db.execSQL("CREATE INDEX idx_key ON notifications(nkey, post_time)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Keep existing logs: just add the new column.
        if (oldVersion < 2) db.execSQL("ALTER TABLE notifications ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
    }

    /** Inserts unless it's an update to the same notification with identical content. */
    @Synchronized
    fun insert(entry: NotificationEntry): Boolean {
        val db = writableDatabase
        // Expired ones are already hidden by [recent]; sweeping them out every 10 minutes is enough.
        val now = System.currentTimeMillis()
        if (now - lastSweep > 10 * 60_000L || now < lastSweep) {
            lastSweep = now
            db.delete("notifications", "post_time < ? AND pinned = 0", arrayOf((now - RETENTION_MS).toString()))
        }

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

    private var lastSweep = 0L

    // Logged notifications never change (except "saved"), so only new ones are read from disk.
    private val known = HashMap<Long, NotificationEntry>()
    private val readLock = Any()

    /** Everything from the last 48 hours, newest first. */
    fun recent(): List<NotificationEntry> = synchronized(readLock) {
        val db = readableDatabase
        val cutoff = (System.currentTimeMillis() - RETENTION_MS).toString()
        val rows = db.rawQuery(
            "SELECT id, pinned FROM notifications WHERE post_time >= ? OR pinned = 1 ORDER BY post_time DESC, id DESC", arrayOf(cutoff),
        ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to (c.getInt(1) == 1)) } }

        val missing = rows.map { it.first }.filter { it !in known }
        val columns = "id, nkey, pkg, app, title, body, sub, category, post_time, pinned"
        missing.chunked(500).forEach { ids ->
            db.rawQuery("SELECT $columns FROM notifications WHERE id IN (${ids.joinToString(",")})", null).use { c ->
                while (c.moveToNext()) c.toEntry().let { known[it.id] = it }
            }
        }
        val list = rows.mapNotNull { (id, pinned) ->
            val e = known[id] ?: return@mapNotNull null
            if (e.pinned == pinned) e else e.copy(pinned = pinned).also { known[id] = it }
        }
        if (known.size > list.size) known.keys.retainAll(list.mapTo(HashSet()) { it.id })
        list
    }

    @Synchronized
    fun prune() {
        val cutoff = System.currentTimeMillis() - RETENTION_MS
        val removed = writableDatabase.delete("notifications", "post_time < ? AND pinned = 0", arrayOf(cutoff.toString()))
        if (removed > 0) _version.value = _version.value + 1
    }

    /** Clears everything except saved notifications. */
    @Synchronized
    fun clear() {
        writableDatabase.delete("notifications", "pinned = 0", null)
        _version.value = _version.value + 1
    }

    /** Saved notifications are kept past 48 hours until unsaved. */
    @Synchronized
    fun setPinned(id: Long, pinned: Boolean) {
        writableDatabase.update("notifications", ContentValues().apply { put("pinned", if (pinned) 1 else 0) }, "id = ?", arrayOf(id.toString()))
        _version.value = _version.value + 1
    }

    @Synchronized
    fun delete(id: Long) {
        writableDatabase.delete("notifications", "id = ?", arrayOf(id.toString()))
        _version.value = _version.value + 1
    }

    /** Re-inserts an entry removed by mistake (undo). */
    @Synchronized
    fun restore(e: NotificationEntry) {
        writableDatabase.insert("notifications", null, ContentValues().apply {
            put("nkey", e.key); put("pkg", e.pkg); put("app", e.app); put("title", e.title); put("body", e.body)
            put("sub", e.subText); put("category", e.category); put("post_time", e.postTime); put("pinned", if (e.pinned) 1 else 0)
        })
        _version.value = _version.value + 1
    }

    @Synchronized
    fun deleteApp(pkg: String) {
        writableDatabase.delete("notifications", "pkg = ? AND pinned = 0", arrayOf(pkg))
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
        pinned = getInt(9) == 1,
    )

    companion object {
        private const val PREFS = "notilog_prefs"

        /** Apps the user chose to stop logging. */
        fun mutedApps(context: Context): Set<String> =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("muted", emptySet()).orEmpty()

        fun setMuted(context: Context, pkg: String, muted: Boolean) {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val now = mutedApps(context).toMutableSet().apply { if (muted) add(pkg) else remove(pkg) }
            p.edit().putStringSet("muted", now).apply()
        }

        fun recentQuestions(context: Context): List<String> =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("questions", "")
                .orEmpty().split('\n').filter { it.isNotBlank() }

        fun rememberQuestion(context: Context, q: String) {
            val list = (listOf(q) + recentQuestions(context).filter { it != q }).take(6)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("questions", list.joinToString("\n")).apply()
        }

        @Volatile private var instance: NotificationStore? = null

        fun get(context: Context): NotificationStore =
            instance ?: synchronized(this) {
                instance ?: NotificationStore(context).also { instance = it }
            }
    }
}
