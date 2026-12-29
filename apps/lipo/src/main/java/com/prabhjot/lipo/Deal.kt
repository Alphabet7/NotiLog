package com.prabhjot.lipo

import kotlin.math.roundToInt

/** Lowest price seen on one day, in cents. [day] is an epoch day. */
data class DayPrice(val day: Long, val low: Int)

enum class Kind { WAITING, SOLD_OUT, TARGET, SALE, FAKE_SALE, HIGH, LEARNING, REGULAR }

/**
 * @param usual median price of the last 60 days (null until there is an earlier day to compare with)
 * @param percentOff how far below the usual price (or the store's own list price) it is now
 */
data class Verdict(val kind: Kind, val usual: Int? = null, val percentOff: Int = 0, val record: Boolean = false) {
    val isDeal get() = kind == Kind.TARGET || kind == Kind.SALE
}

/**
 * Decides whether a price is worth buying at. Pure Kotlin so it can be unit tested.
 *
 * The store sets prices in USD and converts to CAD, so the CAD price wobbles with the exchange rate every
 * day. Anything within [NOISE] of the usual price is that wobble, not a sale, and must never alert.
 */
object Deal {
    const val NOISE = 0.04
    const val LEARN_DAYS = 14
    private const val TRUST_DAYS = 7

    fun judge(price: Int?, compareAt: Int?, available: Boolean, target: Int?, history: List<DayPrice>, today: Long): Verdict {
        if (price == null) return Verdict(Kind.WAITING)
        val past = history.filter { it.day < today && it.day >= today - 60 }.map { it.low }.sorted()
        val usual = if (past.isEmpty()) null else past[past.size / 2]
        if (!available) return Verdict(Kind.SOLD_OUT, usual)

        val listed = compareAt?.takeIf { it > price }
        val offListed = if (listed != null) 1 - price.toDouble() / listed else 0.0
        val offUsual = if (usual != null) 1 - price.toDouble() / usual else 0.0
        val everLowest = history.filter { it.day < today }.minOfOrNull { it.low }
        val record = past.size >= TRUST_DAYS && everLowest != null && price < everLowest

        val trusted = past.size >= TRUST_DAYS
        val off = if (trusted) offUsual else maxOf(offUsual, offListed)
        val percent = (off * 100).roundToInt().coerceAtLeast(0)
        return when {
            target != null && price <= target -> Verdict(Kind.TARGET, usual, percent, record)
            off >= NOISE -> Verdict(Kind.SALE, usual, percent, record)
            // The store says "sale", but our own log says this is what it normally costs.
            offListed >= NOISE && trusted -> Verdict(Kind.FAKE_SALE, usual)
            offUsual <= -NOISE -> Verdict(Kind.HIGH, usual, (-offUsual * 100).roundToInt())
            past.size < LEARN_DAYS -> Verdict(Kind.LEARNING, usual)
            else -> Verdict(Kind.REGULAR, usual)
        }
    }

    /** One alert per sale; another only if it gets clearly cheaper. */
    fun shouldAlert(v: Verdict, price: Int, alertedAt: Int?): Boolean =
        v.isDeal && (alertedAt == null || price <= alertedAt * (1 - NOISE))

    /** The price we last alerted at, forgotten once the price has clearly gone back up. */
    fun nextAlertedAt(alerted: Boolean, price: Int, alertedAt: Int?): Int? = when {
        alerted -> price
        alertedAt != null && price > alertedAt * (1 + NOISE) -> null
        else -> alertedAt
    }
}
