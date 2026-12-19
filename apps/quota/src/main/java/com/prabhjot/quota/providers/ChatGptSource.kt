package com.prabhjot.quota.providers

import com.prabhjot.quota.data.Account
import com.prabhjot.quota.data.Meter
import com.prabhjot.quota.data.Provider
import com.prabhjot.quota.data.SignInExpired
import com.prabhjot.quota.data.Snapshot
import org.json.JSONObject
import java.util.UUID

/** Result of one refresh: the snapshot, plus the account again if its tokens were renewed. */
class Fetched(val snapshot: Snapshot, val updatedAccount: Account? = null)

interface UsageSource {
    /**
     * [onAuth] is called the moment tokens are renewed, before anything else can fail: the providers
     * rotate refresh tokens (the old one stops working), so losing the new one means signing in again.
     */
    suspend fun fetch(account: Account, onAuth: (JSONObject) -> Unit): Fetched
}

/**
 * ChatGPT plan limits, as exposed for Codex (chatgpt.com/codex > Settings > Usage). OpenAI does not
 * publish the normal chat message caps anywhere, so those can't be shown. Signs in with the Codex CLI's
 * OAuth client, whose redirect is fixed at http://localhost:1455/auth/callback.
 */
object ChatGptSource : UsageSource {
    private const val CLIENT_ID = "app_EMoamEEZ73f0CkXaXp7hrann"
    private const val ISSUER = "https://auth.openai.com"
    private const val PORT = 1455
    private const val USAGE = "https://chatgpt.com/backend-api/wham/usage"

    suspend fun signIn(openBrowser: (String) -> Unit): Account {
        val receiver = LoopbackReceiver(PORT, "/auth/callback").start()
        val redirect = "http://localhost:$PORT/auth/callback"
        val verifier = Pkce.verifier()
        val state = Pkce.state()
        val url = "$ISSUER/oauth/authorize?" + Http.formEncode(
            linkedMapOf(
                "response_type" to "code",
                "client_id" to CLIENT_ID,
                "redirect_uri" to redirect,
                "scope" to "openid profile email offline_access",
                "code_challenge" to Pkce.challenge(verifier),
                "code_challenge_method" to "S256",
                "id_token_add_organizations" to "true",
                "codex_cli_simplified_flow" to "true",
                "state" to state,
                "originator" to "codex_cli_rs",
            ),
        )
        openBrowser(url)
        val params = receiver.await()
        params["error"]?.let { error(params["error_description"] ?: it) }
        if (params["state"] != state) error("Sign-in response didn't match. Try again.")
        val r = Http.postForm(
            "$ISSUER/oauth/token",
            mapOf(
                "grant_type" to "authorization_code",
                "code" to params.getValue("code"),
                "redirect_uri" to redirect,
                "client_id" to CLIENT_ID,
                "code_verifier" to verifier,
            ),
        )
        if (!r.ok) error(r.describe("ChatGPT sign-in"))
        val auth = tokens(r.json(), JSONObject())
        val claims = Jwt.claims(auth.optString("id"))
        val email = claims?.optString("email").orEmpty()
        return Account(UUID.randomUUID().toString(), Provider.CHATGPT, email, auth = auth)
    }

    private fun tokens(j: JSONObject, old: JSONObject): JSONObject {
        val idToken = j.optString("id_token").ifBlank { old.optString("id") }
        val access = j.getString("access_token")
        val authClaims = Jwt.claims(idToken)?.optJSONObject("https://api.openai.com/auth")
            ?: Jwt.claims(access)?.optJSONObject("https://api.openai.com/auth")
        val expiry = Jwt.claims(access)?.optLong("exp")?.takeIf { it > 0 }?.times(1000)
            ?: (System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000)
        return JSONObject()
            .put("access", access)
            .put("refresh", j.optString("refresh_token").ifBlank { old.optString("refresh") })
            .put("id", idToken)
            .put("account", authClaims?.optString("chatgpt_account_id").orEmpty().ifBlank { old.optString("account") })
            .put("expires", expiry)
    }

    private suspend fun refresh(auth: JSONObject): JSONObject {
        val rt = auth.optString("refresh").ifBlank { throw SignInExpired("ChatGPT needs you to sign in again.") }
        val r = Http.postJson(
            "$ISSUER/oauth/token",
            JSONObject().put("client_id", CLIENT_ID).put("grant_type", "refresh_token")
                .put("refresh_token", rt).put("scope", "openid profile email"),
        )
        if (r.code in 400..401 && listOf("invalid_grant", "refresh_token_expired", "refresh_token_reused", "refresh_token_invalidated").any { r.body.contains(it) }) throw SignInExpired("ChatGPT signed you out. Sign in again.")
        if (!r.ok) error(r.describe("ChatGPT"))
        return tokens(r.json(), auth)
    }

    override suspend fun fetch(account: Account, onAuth: (JSONObject) -> Unit): Fetched {
        var auth = account.auth
        if (System.currentTimeMillis() > auth.optLong("expires") - 60_000) auth = refresh(auth).also(onAuth)
        var r = usage(auth)
        if (r.code == 401) {
            auth = refresh(auth).also(onAuth)
            r = usage(auth)
        }
        if (r.code == 401) throw SignInExpired("ChatGPT signed you out. Sign in again.")
        if (!r.ok) error(r.describe("ChatGPT"))
        val j = r.json()
        val updated = if (auth !== account.auth) account.copy(auth = auth) else null
        return Fetched(
            Snapshot(account.id, System.currentTimeMillis(), parse(j), planName(j.optString("plan_type")), credits(j)),
            updated,
        )
    }

    private suspend fun usage(auth: JSONObject) = Http.get(
        USAGE,
        buildMap {
            put("Authorization", "Bearer ${auth.getString("access")}")
            put("Accept", "application/json")
            put("User-Agent", "codex_cli_rs")
            auth.optString("account").takeIf { it.isNotBlank() }?.let { put("ChatGPT-Account-Id", it) }
        },
    )

    fun parse(j: JSONObject): List<Meter> {
        val meters = mutableListOf<Meter>()
        fun windows(rate: JSONObject?, prefix: String, primary: Boolean) {
            rate ?: return
            for (k in listOf("primary_window", "secondary_window")) {
                val w = rate.optJSONObject(k) ?: continue
                val secs = w.optInt("limit_window_seconds", 0)
                val mins = if (secs > 0) secs / 60 else null
                val span = when {
                    mins == null -> if (k == "primary_window") "Session" else "Weekly"
                    mins <= 6 * 60 -> "${(mins + 30) / 60}-hour session"
                    mins in 6 * 24 * 60..8 * 24 * 60 -> "Weekly"
                    mins >= 24 * 60 -> "${mins / (24 * 60)}-day"
                    else -> "${mins / 60}-hour"
                }
                val reset = w.optLong("reset_at", 0).takeIf { it > 0 }?.let { if (it < 10_000_000_000L) it * 1000 else it }
                meters += Meter(
                    title = if (prefix.isBlank()) span else "$span · $prefix",
                    usedPercent = w.optDouble("used_percent", 0.0),
                    resetsAt = reset,
                    windowMinutes = mins,
                    primary = primary,
                )
            }
        }
        windows(j.optJSONObject("rate_limit"), "", true)
        j.optJSONArray("additional_rate_limits")?.let { arr ->
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val name = e.optString("limit_name").ifBlank { e.optString("metered_feature") }.ifBlank { "Extra" }
                windows(e.optJSONObject("rate_limit"), name, false)
            }
        }
        j.optJSONObject("code_review_rate_limit")?.let { windows(it, "Code review", false) }
        return meters
    }

    private fun credits(j: JSONObject): String? {
        val c = j.optJSONObject("credits") ?: return null
        if (c.optBoolean("unlimited")) return "Credits: unlimited"
        if (!c.optBoolean("has_credits") && c.isNull("balance")) return null
        val bal = c.opt("balance")?.toString()?.toDoubleOrNull() ?: return null
        return "Credits left: %.0f".format(bal)
    }

    private fun planName(raw: String): String? = when (raw) {
        "" -> null
        "plus" -> "Plus"
        "pro" -> "Pro"
        "go" -> "Go"
        "free" -> "Free"
        "team" -> "Team"
        "business" -> "Business"
        "enterprise" -> "Enterprise"
        "edu", "education" -> "Edu"
        else -> raw.replaceFirstChar { it.uppercase() }
    }
}
