package com.prabhjot.quota.providers

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant

class HttpResult(val code: Int, val body: String, val headers: Map<String, List<String>>) {
    val ok: Boolean get() = code in 200..299
    fun json(): JSONObject = JSONObject(body.trim().removePrefix(")]}'").trim())
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, true) }?.value?.firstOrNull()
    fun headerAll(name: String): List<String> = headers.entries.filter { it.key.equals(name, true) }.flatMap { it.value }
}

/** Minimal HTTP: no extra libraries, no redirects followed (a redirect to a login page means "signed out"). */
object Http {
    const val CHROME_UA =
        "Mozilla/5.0 (Linux; Android 16; Pixel 10 Pro XL) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/143.0.0.0 Mobile Safari/537.36"

    suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        contentType: String? = null,
    ): HttpResult = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.useCaches = false
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", contentType ?: "application/json")
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            HttpResult(code, text, conn.headerFields.filterKeys { it != null })
        } finally {
            conn.disconnect()
        }
    }

    suspend fun get(url: String, headers: Map<String, String> = emptyMap()) = request("GET", url, headers)

    suspend fun postJson(url: String, json: JSONObject, headers: Map<String, String> = emptyMap()) =
        request("POST", url, headers, json.toString(), "application/json")

    suspend fun postForm(url: String, form: Map<String, String>, headers: Map<String, String> = emptyMap()) =
        request("POST", url, headers + ("Accept" to "application/json"), formEncode(form), "application/x-www-form-urlencoded")

    fun formEncode(form: Map<String, String>): String =
        form.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}

/** Short, readable error text from a failed response. */
fun HttpResult.describe(service: String): String {
    val snippet = body.replace(Regex("\\s+"), " ").take(160)
    return when (code) {
        401, 403 -> "$service rejected the sign-in (HTTP $code)."
        429 -> "$service is rate-limiting usage checks right now. It will retry later."
        in 500..599 -> "$service is having trouble (HTTP $code)."
        else -> "$service returned HTTP $code${if (snippet.isNotBlank()) ": $snippet" else ""}"
    }
}

object Pkce {
    private val random = SecureRandom()

    fun verifier(): String = b64url(ByteArray(48).also { random.nextBytes(it) })

    fun challenge(verifier: String): String =
        b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))

    fun state(): String = b64url(ByteArray(24).also { random.nextBytes(it) })

    private fun b64url(bytes: ByteArray) =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
}

object Jwt {
    /** Claims of a JWT, without verifying it (only used to read our own token's email / account id). */
    fun claims(token: String?): JSONObject? = runCatching {
        val part = token!!.split(".")[1]
        JSONObject(String(Base64.decode(part, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)))
    }.getOrNull()
}

/** Parses an ISO-8601 time ("2026-12-11T21:00:00Z", with or without fractional seconds) to epoch millis. */
fun parseIso(value: String?): Long? {
    if (value.isNullOrBlank()) return null
    return runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()
        ?: runCatching { java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrNull()
}

/** "seven_day_sonnet" -> "Seven day sonnet"; used for limits we don't have a nicer name for. */
fun prettyKey(key: String): String =
    key.replace('_', ' ').replace('-', ' ').trim().replaceFirstChar { it.uppercase() }
