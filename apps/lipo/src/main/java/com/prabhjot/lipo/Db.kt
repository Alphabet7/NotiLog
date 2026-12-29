package com.prabhjot.lipo

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Pack(
    val id: Long,
    val handle: String,
    val variantId: Long,
    val title: String,
    val variant: String,
    val image: String?,
    val price: Int?,
    val compareAt: Int?,
    val available: Boolean,
    val globalPrice: Int?,
    val globalAvailable: Boolean,
    val checkedAt: Long?,
    val error: String?,
    val target: Int?,
    val alertedAt: Int?,
    val history: List<DayPrice> = emptyList(),
) {
    val name by lazy { packName(title, variant) }
    val storeUrl get() = "https://chinahobbyline.com/products/$handle?country=CA&variant=$variantId"
    fun verdict(today: Long) = Deal.judge(price, compareAt, available, target, history, today)
}

class Db private constructor(context: Context) : SQLiteOpenHelper(context, "packs.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE packs(id INTEGER PRIMARY KEY AUTOINCREMENT, handle TEXT NOT NULL, variant_id INTEGER NOT NULL UNIQUE,
               title TEXT NOT NULL, variant TEXT NOT NULL, image TEXT, price INTEGER, compare_at INTEGER, available INTEGER NOT NULL DEFAULT 1,
               global_price INTEGER, global_available INTEGER NOT NULL DEFAULT 0, checked_at INTEGER, error TEXT, target INTEGER, alerted_at INTEGER)""",
        )
        db.execSQL("CREATE TABLE prices(pack_id INTEGER NOT NULL, day INTEGER NOT NULL, low INTEGER NOT NULL, PRIMARY KEY(pack_id, day))")
        // The owner's five packs, so tracking starts on first launch.
        starters.forEach { (handle, variant, title) ->
            db.insert("packs", null, ContentValues().apply { put("handle", handle); put("variant_id", variant); put("title", title); put("variant", "CA") })
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun packs(): List<Pack> {
        val history = HashMap<Long, MutableList<DayPrice>>()
        readableDatabase.rawQuery("SELECT pack_id, day, low FROM prices ORDER BY day", null).use { c ->
            while (c.moveToNext()) history.getOrPut(c.getLong(0)) { mutableListOf() } += DayPrice(c.getLong(1), c.getInt(2))
        }
        return readableDatabase.rawQuery("SELECT * FROM packs ORDER BY id", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.getLong(c.getColumnIndexOrThrow("id"))
                    add(
                        Pack(
                            id, c.str("handle")!!, c.getLong(c.getColumnIndexOrThrow("variant_id")), c.str("title")!!, c.str("variant")!!, c.str("image"),
                            c.int("price"), c.int("compare_at"), c.int("available") == 1, c.int("global_price"), c.int("global_available") == 1,
                            c.long("checked_at"), c.str("error"), c.int("target"), c.int("alerted_at"), history[id].orEmpty(),
                        ),
                    )
                }
            }
        }
    }

    /** Returns false if this exact pack is already watched. */
    fun add(handle: String, v: Variant, p: Product): Boolean = writableDatabase.insertWithOnConflict(
        "packs", null,
        ContentValues().apply { put("handle", handle); put("variant_id", v.id); put("title", p.title); put("variant", v.title); put("image", p.image) },
        SQLiteDatabase.CONFLICT_IGNORE,
    ) != -1L

    fun remove(id: Long) = writableDatabase.let { db ->
        db.delete("prices", "pack_id=?", arrayOf("$id"))
        db.delete("packs", "id=?", arrayOf("$id"))
    }

    fun setTarget(id: Long, cents: Int?) = update(id) { put("target", cents); putNull("alerted_at") }

    fun setError(id: Long, message: String) = update(id) { put("error", message) }

    fun setAlertedAt(id: Long, cents: Int?) = update(id) { put("alerted_at", cents) }

    fun save(id: Long, p: Product, v: Variant, global: Variant?, now: Long, day: Long) {
        update(id) {
            put("title", p.title); put("variant", v.title); put("image", p.image)
            put("price", v.price); put("compare_at", v.compareAt); put("available", if (v.available) 1 else 0)
            put("global_price", global?.price); put("global_available", if (global?.available == true) 1 else 0)
            put("checked_at", now); putNull("error")
        }
        // A price you can't buy at isn't part of the history.
        if (v.available) addPrice(id, day, v.price)
    }

    fun addPrice(id: Long, day: Long, cents: Int) = writableDatabase.execSQL(
        "INSERT INTO prices(pack_id, day, low) VALUES(?,?,?) ON CONFLICT(pack_id, day) DO UPDATE SET low = min(low, excluded.low)",
        arrayOf<Any>(id, day, cents),
    )

    private fun update(id: Long, block: ContentValues.() -> Unit) =
        writableDatabase.update("packs", ContentValues().apply(block), "id=?", arrayOf("$id"))

    private fun Cursor.str(n: String) = getColumnIndexOrThrow(n).let { if (isNull(it)) null else getString(it) }
    private fun Cursor.int(n: String) = getColumnIndexOrThrow(n).let { if (isNull(it)) null else getInt(it) }
    private fun Cursor.long(n: String) = getColumnIndexOrThrow(n).let { if (isNull(it)) null else getLong(it) }

    companion object {
        @Volatile private var instance: Db? = null
        fun get(context: Context): Db = instance ?: synchronized(this) { instance ?: Db(context.applicationContext).also { instance = it } }

        private val starters = listOf(
            Triple("cnhl-racing-series-8000mah-14-8v-4s-120c-lipo-battery-hardcase-with-ec5-plug", 43437901611222L, "CNHL Racing Series 8000mAh 14.8V 4S Lipo Battery 120C Hard Case with EC5 Plug"),
            Triple("cnhl-racing-series-9500mah-22-2v-6s-90c-lipo-battery-with-ec5-plug", 68219204403414L, "CNHL Racing Series 9500mAh 22.2V 6S 90C Lipo Battery with EC5 Plug"),
            Triple("cnhl-racing-series-5200mah-22-2v-6s-90c-lipo-battery-with-ec5-plug", 45423596667094L, "CNHL Racing Series 5200mAh 22.2V 6S 90C Lipo Battery with EC5 Plug"),
            Triple("cnhl-gplus-series-3000mah-22-2v-6s-70c-lipo-battery-with-xt90-plug", 43937605877974L, "[Combo] 2 Packs CNHL G+Plus 3000mAh 22.2V 6S 70C Lipo Battery with XT90 Plug"),
            Triple("cnhl-racing-series-9500mah-14-8v-4s-90c-lipo-battery-with-ec5-plug", 42646870130902L, "CNHL Racing Series 9500mAh 14.8V 4S 90C Lipo Battery with EC5 Plug"),
        )
    }
}
