package com.prabhjot.quota.providers

import com.prabhjot.quota.data.Account
import com.prabhjot.quota.data.Meter
import com.prabhjot.quota.data.Provider
import com.prabhjot.quota.data.SignInExpired
import com.prabhjot.quota.data.Snapshot
import org.json.JSONObject
import java.util.UUID

/**
 * Claude Pro / Max plan limits. Signs in with the same OAuth client Claude Code uses, then reads
 * api.anthropic.com/api/oauth/usage: the numbers shown on claude.ai > Settings > Usage.
 */
object ClaudeSource : UsageSource {
    private const val CLIENT_ID = "9d1c250a-e61b-44d9-88ed-5944d1962f5e"
    private const val AUTHORIZE = "https://claude.ai/oauth/authorize"
    private val TOKEN_URLS = listOf(
        "https://platform.claude.com/v1/oauth/token",
        "https://console.anthropic.com/v1/oauth/token",
    )
    private const val MANUAL_REDIRECT = "https://platform.claude.com/oauth/code/callback"
    private const val SCOPES = "user:profile user:inference"
    private const val USAGE = "https://api.anthropic.com/api/oauth/usage"
    private const val PROFILE = "https://api.anthropic.com/api/oauth/profile"
    private const val UA = "claude-code/2.1.0"
    private const val UA_CLI = "claude-cli/2.1.0 (external, cli)"

    // ---- sign-in: automatic (browser redirects back to the phone) -------------------------------

    suspend fun signIn(openBrowser: (String) -> Unit): Account {
        val port = (49_152..60_999).random()
        val receiver = LoopbackReceiver(port, "/callback").start()
        val redirect = "http://localhost:$port/callback"
        val verifier = Pkce.verifier()
        val state = Pkce.state()
        openBrowser(authorizeUrl(redirect, verifier, state, manual = false))
        val params = receiver.await()
        params["error"]?.let { error(params["error_description"] ?: it) }
        if (params["state"] != state) error("Sign-in response didn't match. Try again.")
        return exchange(params.getValue("code"), state, redirect, verifier)
    }

    // ---- sign-in: manual fallback (copy the code Anthropic shows) --------------------------------

    class Manual internal constructor(val url: String, val verifier: String, val state: String)

    fun startManual(): Manual {
        val verifier = Pkce.verifier()
        val state = Pkce.state()
        return Manual(authorizeUrl(MANUAL_REDIRECT, verifier, state, manual = true), verifier, state)
    }

    suspend fun finishManual(manual: Manual, pasted: String): Account {
        val code = pasted.trim().substringBefore('#')
        val state = pasted.trim().substringAfter('#', manual.state)
        if (code.isBlank()) error("Paste the whole code from the Anthropic page.")
        return exchange(code, state, MANUAL_REDIRECT, manual.verifier)
    }

    private fun authorizeUrl(redirect: String, verifier: String, state: String, manual: Boolean): String {
        val q = buildMap {
            if (manual) put("code", "true")
            put("client_id", CLIENT_ID)
            put("response_type", "code")
            put("redirect_uri", redirect)
            put("scope", SCOPES)
            put("code_challenge", Pkce.challenge(verifier))
            put("code_challenge_method", "S256")
            put("state", state)
        }
        return "$AUTHORIZE?" + Http.formEncode(q)
    }

    private suspend fun exchange(code: String, state: String, redirect: String, verifier: String): Account {
        val body = JSONObject()
            .put("grant_type", "authorization_code").put("code", code).put("state", state)
            .put("client_id", CLIENT_ID).put("redirect_uri", redirect).put("code_verifier", verifier)
        var last: HttpResult? = null
        for (url in TOKEN_URLS) {
            val r = Http.postJson(url, body, mapOf("Accept" to "application/json"))
            if (r.ok) {
                val j = r.json()
                val auth = tokens(j, JSONObject())
                val email = j.optJSONObject("account")?.optString("email_address").orEmpty()
                    .ifBlank { runCatching { profile(auth.getString("access")).optJSONObject("account")?.optString("email") }.getOrNull().orEmpty() }
                return Account(UUID.randomUUID().toString(), Provider.CLAUDE, email, auth = auth)
            }
            last = r
        }
        error(last?.describe("Claude sign-in") ?: "Claude sign-in failed.")
    }

    private fun tokens(j: JSONObject, old: JSONObject): JSONObject = JSONObject()
        .put("access", j.getString("access_token"))
        .put("refresh", j.optString("refresh_token").ifBlank { old.optString("refresh") })
        .put("expires", System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000)

    // ---- usage ----------------------------------------------------------------------------------

    override suspend fun fetch(account: Account, onAuth: (JSONObject) -> Unit): Fetched {
        var auth = account.auth
        if (System.currentTimeMillis() > auth.optLong("expires") - 60_000) auth = refresh(auth).also(onAuth)
        var r = usage(auth.getString("access"))
        if (r.code == 401) {
            auth = refresh(auth).also(onAuth)
            r = usage(auth.getString("access"))
        }
        if (r.code == 401) throw SignInExpired("Claude signed you out. Sign in again.")
        if (!r.ok) error(r.describe("Claude"))
        val plan = runCatching { planName(profile(auth.getString("access"))) }.getOrNull()
        val (meters, note) = parse(r.json())
        val updated = if (auth !== account.auth) account.copy(auth = auth) else null
        return Fetched(Snapshot(account.id, System.currentTimeMillis(), meters, plan, note), updated)
    }

    private suspend fun usage(token: String): HttpResult {
        fun headers(ua: String) = mapOf(
            "Authorization" to "Bearer $token",
            "anthropic-beta" to "oauth-2025-04-20",
            "Accept" to "application/json",
            "Content-Type" to "application/json",
            "User-Agent" to ua,
        )
        // Same request Claude Code makes today; older plain form as a fallback.
        val r = Http.get(USAGE, headers(UA_CLI))
        if (r.code == 400 || (r.code == 403 && !r.body.contains("user:profile"))) return Http.get(USAGE, headers(UA))
        return r
    }

    private suspend fun profile(token: String): JSONObject {
        val r = Http.get(PROFILE, mapOf("Authorization" to "Bearer $token", "anthropic-beta" to "oauth-2025-04-20", "User-Agent" to UA))
        return if (r.ok) r.json() else JSONObject()
    }

    private suspend fun refresh(auth: JSONObject): JSONObject {
        val rt = auth.optString("refresh").ifBlank { throw SignInExpired("Claude needs you to sign in again.") }
        var last: HttpResult? = null
        for (url in TOKEN_URLS) {
            val r = Http.postForm(url, mapOf("grant_type" to "refresh_token", "refresh_token" to rt, "client_id" to CLIENT_ID))
            if (r.ok) return tokens(r.json(), auth)
            last = r
            if (r.body.contains("invalid_grant")) break
        }
        // Only a rejected refresh token means signed out. Anything else (rate limit, outage, a bad
        // request) is temporary: keep the sign-in and try again next refresh.
        if (last != null && last.body.contains("invalid_grant")) throw SignInExpired("Claude signed you out. Sign in again.")
        error(last?.describe("Claude sign-in refresh") ?: "Couldn't refresh the Claude sign-in.")
    }

    private val names = mapOf(
        "five_hour" to ("Current session" to 300),
        "seven_day" to ("Weekly · all models" to 10_080),
        "seven_day_opus" to ("Weekly · Opus" to 10_080),
        "seven_day_sonnet" to ("Weekly · Sonnet" to 10_080),
        "seven_day_oauth_apps" to ("Weekly · connected apps" to 10_080),
        "seven_day_routines" to ("Daily routines" to 10_080),
        "seven_day_cowork" to ("Daily routines" to 10_080),
        "seven_day_design" to ("Weekly · Claude Design" to 10_080),
    )

    /** Reads every limit the endpoint returns, so new ones show up without an app update. */
    fun parse(j: JSONObject): Pair<List<Meter>, String?> {
        val meters = mutableListOf<Meter>()
        for (key in j.keys()) {
            val w = j.optJSONObject(key) ?: continue
            if (!w.has("utilization") || w.isNull("utilization")) continue
            val (title, window) = names[key] ?: (prettyKey(key) to (if (key.startsWith("seven_day")) 10_080 else null))
            if (meters.any { it.title == title }) continue
            meters += Meter(
                title = title,
                usedPercent = w.optDouble("utilization", 0.0),
                resetsAt = parseIso(w.optString("resets_at")),
                windowMinutes = window,
                primary = key == "five_hour" || key == "seven_day",
            )
        }
        // Newer shape: model-scoped weekly limits in a "limits" list.
        j.optJSONArray("limits")?.let { arr ->
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val model = e.optJSONObject("scope")?.optJSONObject("model")?.optString("display_name").orEmpty()
                val pct = if (e.has("percent") && !e.isNull("percent")) e.optDouble("percent") else continue
                val reset = parseIso(e.optString("resets_at"))
                // The list repeats the session and weekly limits already read above (as "session", "weekly"...).
                // Only keep entries that are genuinely new: a named model, or a limit with a different reset time.
                if (model.isBlank() && meters.any { m -> sameMoment(m.resetsAt, reset) }) continue
                val kind = e.optString("kind", "limit").lowercase()
                val window = if (kind.contains("session") || kind.contains("five") || kind.contains("hour")) 300 else 10_080
                val title = when {
                    model.isNotBlank() -> "Weekly · $model"
                    window == 300 -> "Current session"
                    else -> prettyKey(kind)
                }
                if (meters.any { it.title == title }) continue
                meters += Meter(title, pct, reset, window)
            }
        }
        var note: String? = null
        j.optJSONObject("extra_usage")?.let { x ->
            if (x.optBoolean("is_enabled")) {
                val used = x.optDouble("used_credits", 0.0) / 100.0
                val limit = if (x.isNull("monthly_limit")) null else x.optDouble("monthly_limit") / 100.0
                if (limit != null && limit > 0) {
                    meters += Meter("Extra usage this month", (used / limit * 100).coerceIn(0.0, 100.0))
                    note = "Extra usage: $%.2f of $%.2f".format(used, limit)
                } else {
                    note = "Extra usage: $%.2f this month".format(used)
                }
            }
        }
        val order = listOf("Current session", "Weekly · all models")
        return meters.sortedWith(compareBy<Meter>({ order.indexOf(it.title).let { i -> if (i < 0) 99 else i } }, { it.title })) to note
    }

    private fun sameMoment(a: Long?, b: Long?) = a != null && b != null && kotlin.math.abs(a - b) < 5 * 60_000

    private fun planName(p: JSONObject): String? {
        val acct = p.optJSONObject("account") ?: JSONObject()
        val org = p.optJSONObject("organization") ?: JSONObject()
        val tier = org.optString("rate_limit_tier")
        return when {
            tier.contains("20x") -> "Max 20×"
            tier.contains("5x") -> "Max 5×"
            acct.optBoolean("has_claude_max") || tier.contains("max") -> "Max"
            acct.optBoolean("has_claude_pro") || tier.contains("pro") -> "Pro"
            org.optString("organization_type").contains("team", true) -> "Team"
            else -> null
        }
    }
}
