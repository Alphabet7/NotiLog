package com.prabhjot.quota.providers

import com.prabhjot.quota.data.Account
import com.prabhjot.quota.data.Meter
import com.prabhjot.quota.data.Provider
import com.prabhjot.quota.data.SignInExpired
import com.prabhjot.quota.data.Snapshot
import org.json.JSONObject
import java.util.UUID

/**
 * Google Antigravity quotas for a Google AI Pro / Ultra (or free) account, read from the same
 * Cloud Code endpoints the Antigravity app uses. Signs in with Antigravity's desktop OAuth client.
 * The client id/secret can be overridden in Settings > Advanced if Google rotates them.
 */
class AntigravitySource(private val clientId: String, private val clientSecret: String) : UsageSource {

    companion object {
        // Antigravity's desktop ("installed app") client. The secret is not kept in the repo: CI injects it
        // from the ANTIGRAVITY_CLIENT_SECRET repo secret, or it can be entered in Settings > Advanced.
        const val DEFAULT_CLIENT_ID = "1071006060591-tmhssin2h21lcre235vtolojh4g403ep.apps.googleusercontent.com"
        val DEFAULT_CLIENT_SECRET: String = com.prabhjot.quota.BuildConfig.ANTIGRAVITY_CLIENT_SECRET
        private const val PORT = 51121
        private const val BASE = "https://cloudcode-pa.googleapis.com/v1internal"
        private const val DAILY = "https://daily-cloudcode-pa.googleapis.com/v1internal"
        private const val UA = "antigravity/hub/2.38.0 darwin/arm64"
        private val SCOPES = listOf(
            "https://www.googleapis.com/auth/cloud-platform",
            "https://www.googleapis.com/auth/userinfo.email",
            "https://www.googleapis.com/auth/userinfo.profile",
            "https://www.googleapis.com/auth/cclog",
            "https://www.googleapis.com/auth/experimentsandconfigs",
        )
        private val METADATA = JSONObject().put("ideType", "ANTIGRAVITY").put("platform", "PLATFORM_UNSPECIFIED").put("pluginType", "GEMINI")
    }

    suspend fun signIn(openBrowser: (String) -> Unit): Account {
        if (clientSecret.isBlank()) {
            error("Antigravity's Google sign-in client secret isn't set. Add it in Settings > Advanced (or as the ANTIGRAVITY_CLIENT_SECRET repo secret).")
        }
        val receiver = LoopbackReceiver(PORT, "/oauth-callback").start()
        val redirect = "http://localhost:$PORT/oauth-callback"
        val verifier = Pkce.verifier()
        val state = Pkce.state()
        openBrowser(
            "https://accounts.google.com/o/oauth2/v2/auth?" + Http.formEncode(
                linkedMapOf(
                    "client_id" to clientId,
                    "redirect_uri" to redirect,
                    "response_type" to "code",
                    "scope" to SCOPES.joinToString(" "),
                    "access_type" to "offline",
                    "prompt" to "consent select_account",
                    "code_challenge" to Pkce.challenge(verifier),
                    "code_challenge_method" to "S256",
                    "state" to state,
                ),
            ),
        )
        val params = receiver.await()
        params["error"]?.let { error(params["error_description"] ?: it) }
        if (params["state"] != state) error("Sign-in response didn't match. Try again.")
        val r = Http.postForm(
            "https://oauth2.googleapis.com/token",
            mapOf(
                "code" to params.getValue("code"),
                "client_id" to clientId,
                "client_secret" to clientSecret,
                "redirect_uri" to redirect,
                "grant_type" to "authorization_code",
                "code_verifier" to verifier,
            ),
        )
        if (!r.ok) error(r.describe("Google sign-in"))
        val auth = tokens(r.json(), JSONObject())
        val email = Jwt.claims(r.json().optString("id_token"))?.optString("email").orEmpty().ifBlank {
            runCatching {
                Http.get("https://www.googleapis.com/oauth2/v2/userinfo", mapOf("Authorization" to "Bearer ${auth.getString("access")}"))
                    .json().optString("email")
            }.getOrDefault("")
        }
        return Account(UUID.randomUUID().toString(), Provider.ANTIGRAVITY, email, auth = auth)
    }

    private fun tokens(j: JSONObject, old: JSONObject) = JSONObject()
        .put("access", j.getString("access_token"))
        .put("refresh", j.optString("refresh_token").ifBlank { old.optString("refresh") })
        .put("expires", System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000)
        .put("project", old.optString("project"))

    private suspend fun refresh(auth: JSONObject): JSONObject {
        val rt = auth.optString("refresh").ifBlank { throw SignInExpired("Sign in to Google again.") }
        val r = Http.postForm(
            "https://oauth2.googleapis.com/token",
            mapOf("client_id" to clientId, "client_secret" to clientSecret, "refresh_token" to rt, "grant_type" to "refresh_token"),
        )
        if (r.code == 400 || r.code == 401) throw SignInExpired("Google signed you out. Sign in again.")
        if (!r.ok) error(r.describe("Google"))
        return tokens(r.json(), auth)
    }

    private suspend fun call(auth: JSONObject, url: String, body: JSONObject): HttpResult = Http.postJson(
        url, body,
        mapOf("Authorization" to "Bearer ${auth.getString("access")}", "User-Agent" to UA, "Accept" to "application/json"),
    )

    override suspend fun fetch(account: Account, onAuth: (JSONObject) -> Unit): Fetched {
        var auth = account.auth
        if (System.currentTimeMillis() > auth.optLong("expires") - 60_000) auth = refresh(auth).also(onAuth)

        var load = call(auth, "$BASE:loadCodeAssist", JSONObject().put("metadata", METADATA))
        if (load.code == 401) {
            auth = refresh(auth).also(onAuth)
            load = call(auth, "$BASE:loadCodeAssist", JSONObject().put("metadata", METADATA))
        }
        if (load.code == 401) throw SignInExpired("Google signed you out. Sign in again.")
        if (!load.ok) error(load.describe("Antigravity"))
        val ca = load.json()
        var project = auth.optString("project").ifBlank { projectOf(ca) }
        if (project.isBlank()) project = onboard(auth, ca)
        if (project.isNotBlank() && project != auth.optString("project")) auth = JSONObject(auth.toString()).put("project", project)

        val body = if (project.isNotBlank()) JSONObject().put("project", project) else JSONObject()
        var meters = runCatching {
            val r = call(auth, "$DAILY:retrieveUserQuotaSummary", body)
            if (r.ok) summary(r.json()) else emptyList()
        }.getOrDefault(emptyList())
        if (meters.isEmpty()) {
            val r = call(auth, "$BASE:fetchAvailableModels", body)
            if (r.ok) meters = models(r.json())
        }
        if (meters.isEmpty()) {
            val r = call(auth, "$BASE:retrieveUserQuota", body)
            if (r.ok) meters = buckets(r.json())
            else if (r.code == 403) error("This Google account has no Antigravity quota yet. Open Antigravity once, then refresh.")
            else error(r.describe("Antigravity"))
        }
        val updated = if (auth !== account.auth) account.copy(auth = auth) else null
        return Fetched(Snapshot(account.id, System.currentTimeMillis(), meters, plan(ca)), updated)
    }

    private fun projectOf(j: JSONObject): String = when (val p = j.opt("cloudaicompanionProject")) {
        is String -> p
        is JSONObject -> p.optString("id").ifBlank { p.optString("projectId") }
        else -> ""
    }

    private suspend fun onboard(auth: JSONObject, ca: JSONObject): String {
        val tiers = ca.optJSONArray("allowedTiers") ?: return ""
        var tier = ""
        for (i in 0 until tiers.length()) {
            val t = tiers.optJSONObject(i) ?: continue
            if (tier.isBlank() || t.optBoolean("isDefault")) tier = t.optString("id")
        }
        if (tier.isBlank()) return ""
        val r = call(auth, "$BASE:onboardUser", JSONObject().put("tierId", tier).put("metadata", METADATA))
        return if (r.ok) projectOf(r.json().optJSONObject("response") ?: JSONObject()) else ""
    }

    private fun plan(ca: JSONObject): String? {
        ca.optJSONObject("paidTier")?.let { t -> t.optString("name").ifBlank { t.optString("id") }.takeIf { it.isNotBlank() }?.let { return it } }
        ca.optJSONObject("planInfo")?.optString("planType")?.takeIf { it.isNotBlank() }?.let { return it }
        return when (ca.optJSONObject("currentTier")?.optString("id")) {
            "standard-tier" -> "Paid"
            "free-tier" -> "Free"
            else -> ca.optJSONObject("currentTier")?.optString("name")?.takeIf { it.isNotBlank() }
        }
    }

    private fun windowMinutes(w: String?): Int? {
        val s = w?.lowercase() ?: return null
        return when {
            s.contains("5h") || s.contains("five") || s.contains("hour") -> 300
            s.contains("week") || s.contains("7d") -> 10_080
            s.contains("day") || s.contains("24h") -> 1_440
            else -> null
        }
    }

    /** Newer grouped summary: groups (e.g. "Gemini", "Claude + GPT") of buckets (5-hour, weekly). */
    private fun summary(root: JSONObject): List<Meter> {
        val payload = root.optJSONObject("response") ?: root.optJSONObject("summary") ?: root
        val groups = payload.optJSONArray("groups") ?: return emptyList()
        val out = mutableListOf<Meter>()
        for (i in 0 until groups.length()) {
            val g = groups.optJSONObject(i) ?: continue
            val group = g.optString("displayName").ifBlank { g.optString("name") }.ifBlank { "Quota" }
            val buckets = g.optJSONArray("buckets") ?: continue
            for (b in 0 until buckets.length()) {
                val k = buckets.optJSONObject(b) ?: continue
                if (k.optBoolean("disabled")) continue
                val frac = when {
                    k.has("remainingFraction") -> k.optDouble("remainingFraction")
                    k.optJSONObject("remaining")?.has("remainingFraction") == true -> k.getJSONObject("remaining").optDouble("remainingFraction")
                    k.optJSONObject("remaining")?.has("value") == true -> k.getJSONObject("remaining").optDouble("value")
                    else -> continue
                }
                if (frac.isNaN()) continue
                val win = windowMinutes(k.optString("window")) ?: windowMinutes(k.optString("displayName"))
                val span = k.optString("displayName").ifBlank { k.optString("name") }.ifBlank {
                    when (win) { 300 -> "5-hour"; 10_080 -> "Weekly"; else -> k.optString("bucketId") }
                }
                out += Meter("$group · $span", (1 - frac).coerceIn(0.0, 1.0) * 100, parseIso(k.optString("resetTime")), win, primary = out.size < 2)
            }
        }
        return out
    }

    /** Older per-model list: models -> quotaInfo { remainingFraction, resetTime }. Merges models with equal quotas. */
    private fun models(root: JSONObject): List<Meter> {
        val models = root.optJSONObject("models") ?: return emptyList()
        val seen = linkedMapOf<String, Meter>()
        for (id in models.keys()) {
            val m = models.optJSONObject(id) ?: continue
            val q = m.optJSONObject("quotaInfo") ?: continue
            if (!q.has("remainingFraction")) continue
            val name = m.optString("displayName").ifBlank { m.optString("label") }.ifBlank { id }
            val meter = Meter(name, (1 - q.optDouble("remainingFraction")).coerceIn(0.0, 1.0) * 100, parseIso(q.optString("resetTime")))
            seen.putIfAbsent(name, meter)
        }
        return seen.values.sortedByDescending { it.usedPercent }
    }

    private fun buckets(root: JSONObject): List<Meter> {
        val arr = root.optJSONArray("buckets") ?: return emptyList()
        val byModel = linkedMapOf<String, Meter>()
        for (i in 0 until arr.length()) {
            val b = arr.optJSONObject(i) ?: continue
            val id = b.optString("modelId")
            if (id.isBlank() || !b.has("remainingFraction")) continue
            val m = Meter(id, (1 - b.optDouble("remainingFraction")).coerceIn(0.0, 1.0) * 100, parseIso(b.optString("resetTime")))
            val prev = byModel[id]
            if (prev == null || m.usedPercent > prev.usedPercent) byModel[id] = m
        }
        return byModel.values.toList()
    }
}
