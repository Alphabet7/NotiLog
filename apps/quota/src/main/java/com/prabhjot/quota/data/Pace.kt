package com.prabhjot.quota.data

/**
 * Burn-rate check for one limit: at the speed you've used it so far this window,
 * will it run out before it resets?
 */
sealed interface Pace {
    data object Maxed : Pace
    /** Projected use at reset stays under the cap. [projected] is 0..100. */
    data class OnTrack(val projected: Double) : Pace
    /** Projected to hit the cap [earlyMs] before the reset. */
    data class RunsOut(val at: Long, val earlyMs: Long) : Pace

    companion object {
        fun of(m: Meter, now: Long = System.currentTimeMillis()): Pace? {
            if (m.usedPercent >= 99.5) return Maxed
            val window = (m.windowMinutes ?: return null) * 60_000L
            val reset = m.resetsAt ?: return null
            val start = reset - window
            val elapsed = now - start
            // Too early in the window to judge, or the numbers don't line up.
            if (elapsed < window * 0.05 || elapsed > window || reset <= now) return null
            if (m.usedPercent < 1) return OnTrack(0.0)
            val perMs = m.usedPercent / elapsed
            val runsOutAt = now + ((100 - m.usedPercent) / perMs).toLong()
            return if (runsOutAt >= reset) OnTrack((perMs * window).coerceAtMost(100.0))
            else RunsOut(runsOutAt, reset - runsOutAt)
        }
    }
}

fun Pace.describe(): String = when (this) {
    Pace.Maxed -> "Limit reached"
    is Pace.OnTrack -> if (projected < 50) "Plenty of room at this pace" else "On pace · ~${projected.toInt()}% by reset"
    is Pace.RunsOut -> "At this pace, runs out ${Format.duration(earlyMs)} before reset"
}
