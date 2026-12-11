package com.prabhjot.quota.data

import org.json.JSONArray
import org.json.JSONObject

/** The services Quota can read limits from. [accent] is the colour used for that service's bars. */
enum class Provider(
    val title: String,
    val short: String,
    val blurb: String,
    val accent: Long,
) {
    CLAUDE(
        "Claude", "C",
        "Pro / Max plan: 5-hour session, weekly limit, per-model weekly limits, extra usage.",
        0xFFD97757,
    ),
    CHATGPT(
        "ChatGPT", "G",
        "Plus / Pro plan: Codex 5-hour and weekly limits, model-specific limits, credits.",
        0xFF10A37F,
    ),
    GEMINI(
        "Gemini app", "◆",
        "Google AI plan: the Gemini app's 5-hour and weekly usage limits.",
        0xFF4C8DF6,
    ),
    ANTIGRAVITY(
        "Antigravity", "A",
        "Google AI plan: Antigravity model quotas (Gemini, Claude and GPT pools).",
        0xFF20808D,
    ),
}

/** A connected account. [auth] holds tokens or cookies; it is only ever stored encrypted. */
data class Account(
    val id: String,
    val provider: Provider,
    val email: String,
    val label: String = "",
    val auth: JSONObject = JSONObject(),
) {
    val displayName: String get() = label.ifBlank { (if (Privacy.hideEmails) Privacy.mask(email) else email).ifBlank { provider.title } }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("provider", provider.name).put("email", email)
        .put("label", label).put("auth", auth)

    companion object {
        fun fromJson(o: JSONObject) = Account(
            id = o.getString("id"),
            provider = Provider.valueOf(o.getString("provider")),
            email = o.optString("email"),
            label = o.optString("label"),
            auth = o.optJSONObject("auth") ?: JSONObject(),
        )
    }
}

/**
 * One usage limit. [usedPercent] is 0..100. [windowMinutes] is the window's length when known
 * (300 = 5-hour session, 10080 = weekly). [resetsAt] is epoch millis or null.
 */
data class Meter(
    val title: String,
    val usedPercent: Double,
    val resetsAt: Long? = null,
    val windowMinutes: Int? = null,
    val primary: Boolean = false,
) {
    val leftPercent: Double get() = (100.0 - usedPercent).coerceIn(0.0, 100.0)

    fun toJson(): JSONObject = JSONObject()
        .put("title", title).put("used", usedPercent)
        .put("resetsAt", resetsAt ?: JSONObject.NULL)
        .put("window", windowMinutes ?: JSONObject.NULL)
        .put("primary", primary)

    companion object {
        fun fromJson(o: JSONObject) = Meter(
            title = o.optString("title"),
            usedPercent = o.optDouble("used", 0.0),
            resetsAt = if (o.isNull("resetsAt")) null else o.optLong("resetsAt"),
            windowMinutes = if (o.isNull("window")) null else o.optInt("window"),
            primary = o.optBoolean("primary"),
        )
    }
}

/** The latest reading for one account. A failed refresh keeps the last good [meters] and sets [error]. */
data class Snapshot(
    val accountId: String,
    val fetchedAt: Long,
    val meters: List<Meter> = emptyList(),
    val plan: String? = null,
    val note: String? = null,
    val error: String? = null,
    val needsSignIn: Boolean = false,
) {
    /** The tightest limit right now: what decides whether you can keep going. */
    val tightest: Meter? get() = meters.maxByOrNull { it.usedPercent }

    fun toJson(): JSONObject = JSONObject()
        .put("accountId", accountId).put("fetchedAt", fetchedAt)
        .put("meters", JSONArray(meters.map { it.toJson() }))
        .put("plan", plan ?: JSONObject.NULL).put("note", note ?: JSONObject.NULL)
        .put("error", error ?: JSONObject.NULL).put("needsSignIn", needsSignIn)

    companion object {
        fun fromJson(o: JSONObject): Snapshot {
            val arr = o.optJSONArray("meters") ?: JSONArray()
            return Snapshot(
                accountId = o.getString("accountId"),
                fetchedAt = o.optLong("fetchedAt"),
                meters = (0 until arr.length()).map { Meter.fromJson(arr.getJSONObject(it)) },
                plan = o.optStringOrNull("plan"),
                note = o.optStringOrNull("note"),
                error = o.optStringOrNull("error"),
                needsSignIn = o.optBoolean("needsSignIn"),
            )
        }
    }
}

/** Month-to-date API spend for one developer organisation (optional feature, off by default). */
data class CostReading(
    val source: String,
    val usd: Double?,
    val fetchedAt: Long,
    val error: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("source", source)
        .put("usd", usd ?: JSONObject.NULL).put("fetchedAt", fetchedAt).put("error", error ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject) = CostReading(
            source = o.optString("source"),
            usd = if (o.isNull("usd")) null else o.optDouble("usd"),
            fetchedAt = o.optLong("fetchedAt"),
            error = o.optStringOrNull("error"),
        )
    }
}

/** Thrown by a provider when the stored sign-in no longer works and the user must sign in again. */
class SignInExpired(message: String) : Exception(message)

fun JSONObject.optStringOrNull(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

/** "Hide emails" setting (handy for screenshots and screen recordings): p•••••t@gmail.com. */
object Privacy {
    @Volatile var hideEmails: Boolean = false

    fun mask(email: String): String {
        val user = email.substringBefore('@', "")
        val domain = email.substringAfter('@', "")
        if (user.isEmpty() || domain.isEmpty()) return email
        return user.first() + "•".repeat((user.length - 2).coerceIn(2, 6)) + (if (user.length > 1) user.last().toString() else "") + "@" + domain
    }
}
