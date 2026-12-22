package com.prabhjot.quota.data

/** One row as shown in the app header and the widget: an account and the two limits that matter most. */
data class Row(
    val account: Account,
    val snapshot: Snapshot?,
    /** Part of equality so cards redraw when "Hide emails" is switched. */
    val masked: Boolean = Privacy.hideEmails,
) {
    /** Session-length limit (≈5 hours) and the weekly limit, falling back to the tightest ones. */
    val headline: List<Meter>
        get() {
            val meters = snapshot?.meters.orEmpty()
            if (meters.isEmpty()) return emptyList()
            val primaries = meters.filter { it.primary }.ifEmpty { meters }
            val session = primaries.firstOrNull { (it.windowMinutes ?: 0) in 1..720 }
            val weekly = primaries.firstOrNull { (it.windowMinutes ?: 0) >= 1440 }
            val picked = listOfNotNull(session, weekly).ifEmpty { primaries.sortedByDescending { it.usedPercent }.take(2) }
            return picked.distinct()
        }

    /** The ~5-hour limit (fullest one if several). */
    val session: Meter?
        get() = snapshot?.meters.orEmpty().filter { (it.windowMinutes ?: 0) in 1..720 }.maxByOrNull { it.usedPercent }

    /** The weekly limit: the plan-wide one if marked, else the fullest weekly-length one. */
    val week: Meter?
        get() {
            val m = snapshot?.meters.orEmpty().filter { (it.windowMinutes ?: 0) >= 1440 }
            return m.filter { it.primary }.maxByOrNull { it.usedPercent } ?: m.maxByOrNull { it.usedPercent }
        }

    /** A short name that tells two accounts of one service apart: label, or the part before @. */
    val shortName: String
        get() = account.label.ifBlank { account.displayName.substringBefore('@') }

    /** How much room is left right now: limited by whichever limit is fullest. */
    val headroom: Double? get() = snapshot?.tightest?.leftPercent

    val status: Status
        get() = when {
            snapshot == null -> Status.WAITING
            snapshot.needsSignIn -> Status.SIGN_IN
            snapshot.error != null && snapshot.meters.isEmpty() -> Status.ERROR
            else -> Status.OK
        }

    enum class Status { OK, WAITING, SIGN_IN, ERROR }
}

/** Something the person should know about this account's numbers, or null when they're current. */
fun Row.problem(now: Long = System.currentTimeMillis()): String? = when {
    snapshot == null -> null
    snapshot.needsSignIn -> "Sign in again"
    snapshot.error != null && snapshot.meters.isEmpty() -> "Couldn't refresh"
    // One failed check is normal (rate limits); only flag numbers that are really old.
    snapshot.error != null && now - snapshot.fetchedAt > 90 * 60_000 -> "Old · ${Format.duration(now - snapshot.fetchedAt)}"
    else -> null
}

/**
 * Name that tells accounts of one service apart in little space: when they share a beginning
 * ("prabhjot.personal", "prabhjot.work") only the part that differs is used.
 */
fun Row.distinctName(all: List<Row>): String {
    val peers = all.filter { it.account.provider == account.provider }.map { it.shortName }
    if (peers.size < 2) return shortName
    val prefix = peers.reduce { a, b -> a.commonPrefixWith(b) }
    val tails = peers.map { it.removePrefix(prefix).trim('.', '-', '_', ' ', '+') }
    return if (prefix.length >= 3 && tails.all { it.length >= 3 }) shortName.removePrefix(prefix).trim('.', '-', '_', ' ', '+') else shortName
}

fun rows(accounts: List<Account>, snapshots: Map<String, Snapshot>): List<Row> =
    accounts.map { Row(it, snapshots[it.id]) }
