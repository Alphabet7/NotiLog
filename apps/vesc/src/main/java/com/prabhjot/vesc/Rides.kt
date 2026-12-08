package com.prabhjot.vesc

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Ride(
    val id: Long = 0,
    val start: Long,
    val end: Long,
    val distanceKm: Float,
    val maxSpeedKmh: Float,
    val whUsed: Float,
    val maxPowerW: Float,
    val maxTempMotor: Float,
    val maxTempFet: Float,
    val startVoltage: Float,
    val endVoltage: Float,
) {
    val minutes get() = ((end - start) / 60_000L).toInt()
    val avgSpeedKmh get() = if (end > start) distanceKm / ((end - start) / 3_600_000f) else 0f
    val whPerKm get() = if (distanceKm > 0.05f) whUsed / distanceKm else 0f
}

class RideStore private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "rides.db", null, 1) {

    private val _rides = MutableStateFlow<List<Ride>>(emptyList())
    val rides: StateFlow<List<Ride>> = _rides.asStateFlow()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE rides (
                id INTEGER PRIMARY KEY AUTOINCREMENT, start INTEGER, end_time INTEGER, distance REAL,
                max_speed REAL, wh REAL, max_power REAL, max_temp_motor REAL, max_temp_fet REAL,
                start_v REAL, end_v REAL)"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun refresh() {
        _rides.value = readableDatabase.rawQuery("SELECT * FROM rides ORDER BY start DESC LIMIT 200", null).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Ride(
                        id = c.getLong(0), start = c.getLong(1), end = c.getLong(2), distanceKm = c.getFloat(3),
                        maxSpeedKmh = c.getFloat(4), whUsed = c.getFloat(5), maxPowerW = c.getFloat(6),
                        maxTempMotor = c.getFloat(7), maxTempFet = c.getFloat(8),
                        startVoltage = c.getFloat(9), endVoltage = c.getFloat(10),
                    )
                )
            }
        }
    }

    fun save(r: Ride) {
        writableDatabase.insert("rides", null, ContentValues().apply {
            put("start", r.start); put("end_time", r.end); put("distance", r.distanceKm)
            put("max_speed", r.maxSpeedKmh); put("wh", r.whUsed); put("max_power", r.maxPowerW)
            put("max_temp_motor", r.maxTempMotor); put("max_temp_fet", r.maxTempFet)
            put("start_v", r.startVoltage); put("end_v", r.endVoltage)
        })
        refresh()
    }

    fun delete(id: Long) {
        writableDatabase.delete("rides", "id = ?", arrayOf(id.toString()))
        refresh()
    }

    companion object {
        @Volatile private var instance: RideStore? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: RideStore(context).also { instance = it }
        }
    }
}

object VescPrefs {
    private const val P = "vesc"
    fun address(c: Context) = c.getSharedPreferences(P, Context.MODE_PRIVATE).getString("addr", null)
    fun deviceName(c: Context) = c.getSharedPreferences(P, Context.MODE_PRIVATE).getString("name", null)
    fun setDevice(c: Context, addr: String, name: String) =
        c.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putString("addr", addr).putString("name", name).apply()
    /** Series cell count of the battery; 0 = guess from voltage. */
    fun cells(c: Context) = c.getSharedPreferences(P, Context.MODE_PRIVATE).getInt("cells", 0)
    fun setCells(c: Context, n: Int) = c.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putInt("cells", n).apply()
}
