package com.prabhjot.quota.providers

import com.prabhjot.quota.data.CostReading
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Optional (off by default): month-to-date API spend for developer organisations, from the
 * official Admin APIs. Needs an Admin key (sk-ant-admin... / an OpenAI admin key), not a normal key.
 */
object ApiCosts {
    private fun monthStart() = LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1).atStartOfDay(ZoneOffset.UTC)

    suspend fun anthropic(adminKey: String): CostReading = runCatching {
        val start = monthStart()
        val end = LocalDate.now(ZoneOffset.UTC).plusDays(1).atStartOfDay(ZoneOffset.UTC)
        var total = 0.0
        var page: String? = null
        var guard = 0
        do {
            val url = "https://api.anthropic.com/v1/organizations/cost_report?starting_at=${Http.enc(start.toInstant().toString())}" +
                "&ending_at=${Http.enc(end.toInstant().toString())}&bucket_width=1d&limit=31" +
                (page?.let { "&page=${Http.enc(it)}" } ?: "")
            val r = Http.get(url, mapOf("x-api-key" to adminKey, "anthropic-version" to "2023-06-01"))
            if (!r.ok) error(r.describe("Anthropic"))
            val j = r.json()
            val data = j.optJSONArray("data")
            if (data != null) for (i in 0 until data.length()) {
                val results = data.optJSONObject(i)?.optJSONArray("results") ?: continue
                for (k in 0 until results.length()) {
                    // amount is a decimal string in cents.
                    total += (results.optJSONObject(k)?.optString("amount")?.toDoubleOrNull() ?: 0.0) / 100.0
                }
            }
            page = if (j.optBoolean("has_more")) j.optString("next_page").ifBlank { null } else null
        } while (page != null && ++guard < 10)
        CostReading("Anthropic API", total, System.currentTimeMillis())
    }.getOrElse { CostReading("Anthropic API", null, System.currentTimeMillis(), it.message) }

    suspend fun openAi(adminKey: String): CostReading = runCatching {
        val start = monthStart().toEpochSecond()
        var total = 0.0
        var page: String? = null
        var guard = 0
        do {
            val url = "https://api.openai.com/v1/organization/costs?start_time=$start&bucket_width=1d&limit=31" +
                (page?.let { "&page=${Http.enc(it)}" } ?: "")
            val r = Http.get(url, mapOf("Authorization" to "Bearer $adminKey"))
            if (!r.ok) error(r.describe("OpenAI"))
            val j = r.json()
            val data = j.optJSONArray("data")
            if (data != null) for (i in 0 until data.length()) {
                val results = data.optJSONObject(i)?.optJSONArray("results") ?: continue
                for (k in 0 until results.length()) {
                    total += results.optJSONObject(k)?.optJSONObject("amount")?.optDouble("value", 0.0) ?: 0.0
                }
            }
            page = if (j.optBoolean("has_more")) j.optString("next_page").ifBlank { null } else null
        } while (page != null && ++guard < 10)
        CostReading("OpenAI API", total, System.currentTimeMillis())
    }.getOrElse { CostReading("OpenAI API", null, System.currentTimeMillis(), it.message) }
}
