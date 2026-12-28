package com.prabhjot.notilog.learn

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.prabhjot.notilog.data.NotificationEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * What "About me" knows, and the notifications still waiting to be read. Waiting ones live here (not in the
 * 48-hour log), so nothing is missed if the phone isn't charged for a few days. They're deleted once read.
 */
class LearnStore private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "learn.db", null, 1) {

    init { setWriteAheadLoggingEnabled(true) }

    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()
    private fun changed() { _version.value = _version.value + 1 }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE queue (id INTEGER PRIMARY KEY AUTOINCREMENT, pkg TEXT, app TEXT, title TEXT, body TEXT, source TEXT, day INTEGER, time INTEGER, tries INTEGER NOT NULL DEFAULT 0, UNIQUE(pkg, title, body, day))")
        db.execSQL("CREATE TABLE facts (fkey TEXT PRIMARY KEY, kind TEXT NOT NULL, label TEXT NOT NULL, locked INTEGER NOT NULL DEFAULT 0, rejected INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE seen (fkey TEXT NOT NULL, day INTEGER NOT NULL, app TEXT NOT NULL, PRIMARY KEY (fkey, day, app))")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** Called for every logged notification while learning is on. Cheap: a few text checks and one insert. */
    @Synchronized
    fun offer(e: NotificationEntry) {
        // The log doesn't keep the group flag, so "Name: text" bodies are treated as group chats too.
        val group = e.isGroup || (e.category == "msg" && !e.isMessage && Regex("^[^:\\n]{1,30}: ").containsMatchIn(e.body))
        val source = Rules.classify(e.pkg, e.app, e.category, e.title, e.body, e.isMessage, group)
        val day = dayOf(e.postTime)
        if (source == Source.PERSON) {
            Rules.personName(e.title)?.let { sighting(Kind.PERSON, it, day, e.app) }
            return
        }
        if (source.allowed.isEmpty()) return
        val db = writableDatabase
        db.insertWithOnConflict("queue", null, ContentValues().apply {
            put("pkg", e.pkg); put("app", e.app); put("title", e.title.take(200)); put("body", e.body.take(500))
            put("source", source.name); put("day", day); put("time", e.postTime)
        }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    @Synchronized
    fun nextBatch(): List<LearnItem> = readableDatabase.rawQuery(
        "SELECT id, app, title, body, source, day FROM queue ORDER BY time DESC LIMIT ${Rules.BATCH}", null,
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(
                LearnItem(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), runCatching { Source.valueOf(c.getString(4)) }.getOrDefault(Source.DROP), c.getLong(5))
            )
        }
    }

    /** Marked before the model reads them: anything that breaks the model three times is thrown away. */
    @Synchronized
    fun mark(items: List<LearnItem>, delta: Int) {
        val db = writableDatabase
        items.forEach { db.execSQL("UPDATE queue SET tries = MAX(0, tries + ?) WHERE id = ?", arrayOf<Any>(delta, it.id)) }
        if (delta > 0) db.delete("queue", "tries > 3", null)
    }

    @Synchronized
    fun finish(batch: List<LearnItem>, found: List<Suggestion>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            found.forEach { sighting(it.kind, it.label, it.item.day, it.item.app) }
            batch.forEach { db.delete("queue", "id = ?", arrayOf(it.id.toString())) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
    }

    private fun sighting(kind: Kind, label: String, day: Long, app: String) {
        val db = writableDatabase
        val key = Rules.key(kind, label)
        db.insertWithOnConflict("facts", null, ContentValues().apply { put("fkey", key); put("kind", kind.id); put("label", label) }, SQLiteDatabase.CONFLICT_IGNORE)
        db.insertWithOnConflict("seen", null, ContentValues().apply { put("fkey", key); put("day", day); put("app", app) }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun queued(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM queue", null).use { it.moveToFirst(); it.getInt(0) }

    /** Everything not rejected: first = known (enough days, or locked), second = still being watched. */
    fun facts(today: Long = today()): Pair<List<Fact>, List<Fact>> {
        val days = HashMap<String, MutableSet<Long>>()
        val apps = HashMap<String, MutableSet<String>>()
        readableDatabase.rawQuery("SELECT fkey, day, app FROM seen WHERE day > ?", arrayOf((today - Rules.WINDOW_DAYS).toString())).use { c ->
            while (c.moveToNext()) {
                days.getOrPut(c.getString(0)) { mutableSetOf() } += c.getLong(1)
                apps.getOrPut(c.getString(0)) { mutableSetOf() } += c.getString(2)
            }
        }
        val all = readableDatabase.rawQuery("SELECT fkey, kind, label, locked FROM facts WHERE rejected = 0", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val kind = Kind.of(c.getString(1)) ?: continue
                    val key = c.getString(0)
                    add(Fact(key, kind, c.getString(2), c.getInt(3) == 1, days[key].orEmpty(), apps[key].orEmpty()))
                }
            }
        }
        // The same thing filed under two headings: keep the one with the most evidence.
        val single = all.groupBy { it.key.substringAfter(':') }.values.map { same -> same.maxWith(compareBy<Fact> { it.locked }.thenBy { it.days.size }) }
        val (known, rest) = single.partition { it.locked || Rules.isKnown(it.kind, it.days, today) }
        val order = compareByDescending<Fact> { it.locked }.thenByDescending { it.days.size }.thenByDescending { it.last }
        return known.sortedWith(order) to rest.filter { it.days.isNotEmpty() }.sortedWith(order)
    }

    @Synchronized
    fun setLocked(key: String, locked: Boolean) {
        writableDatabase.update("facts", ContentValues().apply { put("locked", if (locked) 1 else 0) }, "fkey = ?", arrayOf(key)); changed()
    }

    /** Deleted by the owner: remembered as rejected, so it's never learned again. */
    @Synchronized
    fun setRejected(key: String, rejected: Boolean) {
        writableDatabase.update("facts", ContentValues().apply { put("rejected", if (rejected) 1 else 0); if (rejected) put("locked", 0) }, "fkey = ?", arrayOf(key)); changed()
    }

    // The log's own delete / mute / clear also apply to what's waiting to be read.
    @Synchronized fun forget(e: NotificationEntry) { writableDatabase.delete("queue", "pkg = ? AND title = ? AND body = ?", arrayOf(e.pkg, e.title.take(200), e.body.take(500))) }
    @Synchronized fun forgetApp(pkg: String) { writableDatabase.delete("queue", "pkg = ?", arrayOf(pkg)) }
    @Synchronized fun clearQueue() { writableDatabase.delete("queue", null, null); changed() }

    @Synchronized
    fun eraseAll() {
        val db = writableDatabase
        listOf("queue", "facts", "seen").forEach { db.delete(it, null, null) }
        changed()
    }

    @Synchronized
    fun seedDemo() {
        val t = today()
        fun add(kind: Kind, label: String, days: Int, app: String) = repeat(days) { sighting(kind, label, t - it * 3, app) }
        add(Kind.PERSON, "Sam Rivers", 9, "WhatsApp"); add(Kind.PROJECT, "Kayak build", 5, "Calendar")
        add(Kind.INTEREST, "Electric bikes", 7, "Reddit"); add(Kind.INTEREST, "3D printing", 6, "YouTube")
        add(Kind.CREATOR, "Workshop Weekly", 4, "YouTube"); add(Kind.STORE, "Corner Hardware", 3, "Gmail")
        add(Kind.INTEREST, "Trail maps", 2, "Reddit"); add(Kind.ROUTINE, "Swimming class", 1, "Calendar")
        // Notifications for the CI end-to-end test, which runs the real model on them.
        fun post(pkg: String, app: String, cat: String?, title: String, body: String, daysAgo: Int) =
            offer(NotificationEntry(key = "demo", pkg = pkg, app = app, title = title, body = body, subText = null, category = cat, postTime = System.currentTimeMillis() - daysAgo * 86_400_000L))
        for (d in 0..3) {
            post("com.google.android.gm", "Gmail", "email", "Canadian Tire", "Your order has shipped, day $d", d)
            post("com.spotify.music", "Spotify", null, "New music from Diljit Dosanjh", "Out now, day $d", d)
            post("com.google.android.calendar", "Calendar", "event", "Pottery class", "6 PM, day $d", d)
            post("com.google.android.youtube", "YouTube", null, "Marques Brownlee uploaded: Best phones", "Part $d", d)
            post("com.reddit.frontpage", "Reddit", null, "r/ebikes", "Battery question number $d", d)
            post("com.whatsapp", "WhatsApp", "msg", "Sam Rivers", "you love golf", d)
        }
        changed()
    }

    @Synchronized
    fun prune() {
        val db = writableDatabase
        val today = today()
        db.delete("queue", "day < ?", arrayOf((today - 14).toString()))
        db.execSQL("DELETE FROM queue WHERE id NOT IN (SELECT id FROM queue ORDER BY time DESC LIMIT 2000)")
        db.delete("seen", "day < ?", arrayOf((today - Rules.WINDOW_DAYS).toString()))
        db.execSQL("DELETE FROM facts WHERE locked = 0 AND rejected = 0 AND fkey NOT IN (SELECT fkey FROM seen)")
    }

    companion object {
        fun today(): Long = LocalDate.now().toEpochDay()
        fun dayOf(ms: Long): Long = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

        @Volatile private var instance: LearnStore? = null
        fun get(context: Context): LearnStore = instance ?: synchronized(this) { instance ?: LearnStore(context).also { instance = it } }
    }
}
