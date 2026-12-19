package com.prabhjot.quota.providers

import com.prabhjot.quota.data.Account
import com.prabhjot.quota.data.Meter
import com.prabhjot.quota.data.Provider
import com.prabhjot.quota.data.SignInExpired
import com.prabhjot.quota.data.Snapshot
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Gemini app limits (gemini.google.com/usage): the 5-hour and weekly windows of a Google AI plan.
 * Google offers no token for this, so it uses the gemini.google.com session cookies captured when
 * you sign in inside Quota. Each Gemini account keeps its own cookies.
 */
object GeminiAppSource : UsageSource {
    // UsagePageQuery from gemini.google.com's own usage page.
    private const val SIGNATURE = "2/5lDNmBrHIZkSoin7wYb4bP/STTnKMgWgTsrorauoKeg="
    private val VARIABLES = JSONObject()
        .put("g1Request", JSONObject().put("entrypoints", JSONArray().put("GEMINI_USAGE_SETTINGS_UPGRADE_BANNER")))
        .put("workspaceRequest", JSONObject().put("recommendationsForSurfaceRequests", JSONArray()))
        .put("includeUsageLimits", true)
        .toString()

    fun newAccount(cookie: String, email: String): Account =
        Account(UUID.randomUUID().toString(), Provider.GEMINI, email, auth = JSONObject().put("cookie", cookie))

    override suspend fun fetch(account: Account, onAuth: (JSONObject) -> Unit): Fetched {
        var cookie = account.auth.optString("cookie")
        if (cookie.isBlank()) throw SignInExpired("Sign in to Gemini again.")
        val known = account.auth.optString("prefix", "")
        val prefixes = (listOf(known) + listOf("", "/u/1", "/u/2", "/u/3")).distinct()
        var lastError: String? = null
        for (prefix in prefixes) {
            val url = "https://gemini.google.com$prefix/_/BardChatUi/graphql/schemas/GEMINI_WEB_GRAPHQL/executeQuery" +
                "?query_signature=${Http.enc(SIGNATURE)}&variables=${Http.enc(VARIABLES)}"
            val r = Http.get(
                url,
                mapOf(
                    "Cookie" to cookie,
                    "Referer" to "https://gemini.google.com$prefix/usage",
                    "User-Agent" to Http.CHROME_UA,
                    "Accept" to "*/*",
                ),
            )
            cookie = mergeCookies(cookie, r.headerAll("Set-Cookie"))
            val location = r.header("Location").orEmpty()
            if (location.contains("google.com/sorry")) {
                error("Google wants a browser check. Open gemini.google.com/usage in Chrome once, then refresh.")
            }
            if (location.contains("accounts.google.com") || r.code == 401 || r.code == 403 || r.body.trimStart().startsWith("<")) {
                lastError = "signed-out"
                break
            }
            if (r.code == 429) error("Gemini is rate-limiting usage checks right now.")
            if (!r.ok) error(r.describe("Gemini"))
            val usage = findUsage(r.body) ?: run { lastError = "no-usage"; null } ?: continue
            val meters = parsePools(usage)
            if (meters.isEmpty()) error("This Google account reports no Gemini app limits (no AI plan?).")
            val plan = when (usage.optString("subscriptionTier")) {
                "TIER1" -> "AI Pro"
                "TIER2" -> "AI Ultra"
                "" -> null
                else -> usage.optString("subscriptionTier")
            }
            val auth = JSONObject(account.auth.toString()).put("cookie", cookie).put("prefix", prefix)
            return Fetched(Snapshot(account.id, System.currentTimeMillis(), meters, plan), account.copy(auth = auth))
        }
        if (lastError == "signed-out") throw SignInExpired("Gemini signed you out. Sign in again.")
        error("Gemini's usage page changed or this account can't see usage limits.")
    }

    /** The reply is a list of GraphQL chunks; getUsageInfo can sit in any of them. */
    private fun findUsage(body: String): JSONObject? {
        val text = body.trim().removePrefix(")]}'").trim()
        val chunks = runCatching { JSONArray(text) }.getOrElse { runCatching { JSONArray().put(JSONObject(text)) }.getOrNull() } ?: return null
        for (i in 0 until chunks.length()) {
            val viewer = chunks.optJSONObject(i)?.optJSONObject("data")?.optJSONObject("viewer") ?: continue
            viewer.optJSONObject("if_can_see_usage_limits")?.optJSONObject("rpcs")?.optJSONObject("getUsageInfo")?.let { return it }
            viewer.optJSONObject("rpcs")?.optJSONObject("getUsageInfo")?.let { return it }
        }
        return null
    }

    private fun parsePools(usage: JSONObject): List<Meter> {
        val pools = usage.optJSONArray("pools") ?: return emptyList()
        val out = mutableListOf<Meter>()
        for (i in 0 until pools.length()) {
            val p = pools.optJSONObject(i) ?: continue
            if (!p.has("percentageUsed")) continue
            val type = p.optString("poolType")
            val (title, window) = when (type) {
                "GXU_FIVE_HOURLY" -> "5-hour limit" to 300
                "GXU_WEEKLY" -> "Weekly limit" to 10_080
                "GXU_DAILY" -> "Daily limit" to 1_440
                else -> prettyKey(type.removePrefix("GXU_").lowercase()) to null
            }
            val reset = parseIso(p.optJSONObject("gxu")?.optString("windowRefreshesAt"))
            out += Meter(title, (p.optDouble("percentageUsed") * 100).coerceIn(0.0, 100.0), reset, window, primary = window != null)
        }
        return out.sortedBy { it.windowMinutes ?: Int.MAX_VALUE }
    }

    /** Keeps the stored cookie header current when Google rotates a cookie. */
    fun mergeCookies(header: String, setCookies: List<String>): String {
        if (setCookies.isEmpty()) return header
        val map = linkedMapOf<String, String>()
        header.split(";").map { it.trim() }.filter { it.contains('=') }.forEach { map[it.substringBefore('=')] = it.substringAfter('=') }
        for (sc in setCookies) {
            val pair = sc.substringBefore(';').trim()
            if (!pair.contains('=')) continue
            val name = pair.substringBefore('=')
            val value = pair.substringAfter('=')
            if (sc.contains("Max-Age=0", true) || value.isEmpty()) map.remove(name) else map[name] = value
        }
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }
}
