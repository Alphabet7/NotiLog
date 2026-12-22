package com.prabhjot.quota.data

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * How much of an account's main limit (weekly if it has one, else the session) was used each day,
 * in percentage points of that limit. Built from the difference between readings, so it starts
 * empty and only covers the time Quota has been checking.
 */
data class UsageHistory(
    val days: Map<Long, Double> = emptyMap(),
    val lastPercent: Double? = null,
    val weekly: Boolean = true,
) {
    /** This history with one more reading, or null when the reading has no usable limit. */
    fun plus(s: Snapshot): UsageHistory? {
        val row = Row(Account(s.accountId, Provider.CLAUDE, ""), s)
        val week = row.week
        val m = week ?: row.session ?: return null
        val isWeekly = week != null
        val base = if (isWeekly == weekly) this else UsageHistory(weekly = isWeekly)
        val last = base.lastPercent
        val used = when {
            last == null -> 0.0                      // first reading: no idea when that was used
            m.usedPercent >= last -> m.usedPercent - last
            last - m.usedPercent >= 5 -> m.usedPercent // the limit reset; everything now is new use
            else -> 0.0                              // small dips are rounding
        }
        val day = Instant.ofEpochMilli(s.fetchedAt).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        val merged = base.days + (day to (base.days[day] ?: 0.0) + used)
        return UsageHistory(merged.filterKeys { it > day - KEEP_DAYS }, m.usedPercent, isWeekly)
    }

    /** The last seven days, oldest first; null = Quota has no readings for that day. */
    fun lastWeek(today: LocalDate = LocalDate.now()): List<Pair<LocalDate, Double?>> =
        (6 downTo 0).map { today.minusDays(it.toLong()) }.map { it to days[it.toEpochDay()] }

    fun toJson(): JSONObject = JSONObject()
        .put("last", lastPercent ?: JSONObject.NULL).put("weekly", weekly)
        .put("days", JSONObject().also { o -> days.forEach { (d, v) -> o.put(d.toString(), v) } })

    companion object {
        private const val KEEP_DAYS = 30

        fun fromJson(o: JSONObject): UsageHistory {
            val d = o.optJSONObject("days") ?: JSONObject()
            return UsageHistory(
                days = d.keys().asSequence().associate { it.toLong() to d.optDouble(it, 0.0) },
                lastPercent = if (o.isNull("last")) null else o.optDouble("last"),
                weekly = o.optBoolean("weekly", true),
            )
        }
    }
}
