package com.prabhjot.quota.data

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Format {
    private val dayTime = DateTimeFormatter.ofPattern("EEE h:mm a", Locale.getDefault())

    /** "in 2h 14m", "in 3d 4h", or "now". */
    fun resetIn(at: Long, now: Long = System.currentTimeMillis()): String {
        val mins = (at - now) / 60_000
        return when {
            mins <= 0 -> "now"
            mins < 60 -> "in ${mins}m"
            mins < 24 * 60 -> "in ${mins / 60}h ${mins % 60}m"
            else -> "in ${mins / (24 * 60)}d ${(mins % (24 * 60)) / 60}h"
        }
    }

    /** Short form for the widget: "2h", "3d", "14m". */
    fun resetShort(at: Long, now: Long = System.currentTimeMillis()): String {
        val mins = (at - now) / 60_000
        return when {
            mins <= 0 -> "now"
            mins < 60 -> "${mins}m"
            mins < 24 * 60 -> "${mins / 60}h ${mins % 60}m"
            else -> "${mins / (24 * 60)}d ${(mins % (24 * 60)) / 60}h"
        }
    }

    fun clock(at: Long): String = dayTime.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

    private val time = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())

    /** "7:43 AM" today, "Mon 7:43 AM" otherwise. For widgets, where "4 min ago" would freeze and become wrong. */
    fun stamp(at: Long, now: Long = System.currentTimeMillis()): String {
        val zone = ZoneId.systemDefault()
        val t = Instant.ofEpochMilli(at).atZone(zone)
        return if (t.toLocalDate() == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()) time.format(t) else dayTime.format(t)
    }

    private val day = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
    private val date = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())

    /** Clock time of a reset in the phone's time zone: "11:46 AM", "Mon 9:12 AM" ([short]: "Mon"), or "Dec 29" when a weekday would be ambiguous. */
    fun at(at: Long, now: Long = System.currentTimeMillis(), short: Boolean = false): String {
        val t = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
        return when {
            at - now < 12 * 3_600_000L -> time.format(t)
            at - now > 156 * 3_600_000L -> date.format(t)
            short -> day.format(t)
            else -> dayTime.format(t)
        }
    }

    private val clock = DateTimeFormatter.ofPattern("h:mm", Locale.getDefault())

    /** Compact clock time for widgets, most detailed first: ["3:00 pm"], ["Sat 8:20 pm", "Sat"] or ["Dec 29"]. */
    fun tight(at: Long, now: Long = System.currentTimeMillis()): List<String> {
        val t = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
        val hm = clock.format(t) + if (t.hour < 12) " am" else " pm"
        return when {
            at - now < 12 * 3_600_000L -> listOf(hm)
            at - now > 156 * 3_600_000L -> listOf(date.format(t).replace(".", ""))
            else -> day.format(t).replace(".", "").let { listOf("$it $hm", it) }
        }
    }

    fun ago(at: Long, now: Long = System.currentTimeMillis()): String {
        if (at <= 0) return "never"
        val mins = (now - at) / 60_000
        return when {
            mins < 1 -> "just now"
            mins < 60 -> "$mins min ago"
            mins < 24 * 60 -> "${mins / 60} h ago"
            else -> "${mins / (24 * 60)} d ago"
        }
    }

    /** "2h 10m", "3d 4h", "12m". */
    fun duration(ms: Long): String {
        val mins = ms / 60_000
        return when {
            mins < 60 -> "${mins.coerceAtLeast(1)}m"
            mins < 24 * 60 -> "${mins / 60}h ${mins % 60}m"
            else -> "${mins / (24 * 60)}d ${(mins % (24 * 60)) / 60}h"
        }
    }

    fun percent(p: Double): String = "${p.toInt().coerceIn(0, 100)}%"
}
