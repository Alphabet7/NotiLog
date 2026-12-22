package com.prabhjot.quota.data

import android.os.Build
import org.json.JSONObject

/**
 * Sample accounts for CI screenshots only: seeded when the app is started with `--ez demo true`
 * on an emulator. Never runs on a real phone. Demo accounts are skipped by the refresher.
 */
object Demo {
    val isEmulator: Boolean
        get() = Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish") || Build.PRODUCT.contains("sdk")

    fun seed(store: Store) {
        if (!isEmulator || store.accounts.value.isNotEmpty()) return
        val now = System.currentTimeMillis()
        val h = 3_600_000L
        val demo = JSONObject().put("demo", true)
        val items = listOf(
            Account("demo-claude", Provider.CLAUDE, "prabhjot@gmail.com", auth = demo) to Snapshot(
                "demo-claude", now - 4 * 60_000,
                listOf(
                    Meter("Current session", 100.0, now + 2 * h + 14 * 60_000, 300, true),
                    Meter("Weekly · all models", 38.0, now + 3 * 24 * h, 10_080, true),
                    Meter("Weekly · Sonnet", 21.0, now + 3 * 24 * h, 10_080),
                    Meter("Weekly · Opus", 47.0, now + 3 * 24 * h, 10_080),
                ),
                plan = "Max 5×",
            ),
            Account("demo-gpt", Provider.CHATGPT, "prabhjot@gmail.com", auth = demo) to Snapshot(
                "demo-gpt", now - 4 * 60_000,
                listOf(
                    Meter("5-hour session", 12.0, now + 4 * h, 300, true),
                    Meter("Weekly", 33.0, now + 5 * 24 * h, 10_080, true),
                ),
                plan = "Plus", note = "Credits left: 0",
            ),
            Account("demo-gem1", Provider.GEMINI, "prabhjot.personal@gmail.com", auth = demo) to Snapshot(
                "demo-gem1", now - 4 * 60_000,
                listOf(Meter("5-hour limit", 91.0, now + 38 * 60_000, 300, true), Meter("Weekly limit", 54.0, now + 2 * 24 * h, 10_080, true)),
                plan = "AI Pro",
            ),
            Account("demo-gem2", Provider.GEMINI, "prabhjot.work@gmail.com", auth = demo) to Snapshot(
                "demo-gem2", now - 4 * 60_000,
                listOf(Meter("5-hour limit", 5.0, now + 5 * h, 300, true), Meter("Weekly limit", 18.0, now + 6 * 24 * h, 10_080, true)),
                plan = "AI Pro",
            ),
            Account("demo-agy", Provider.ANTIGRAVITY, "prabhjot.personal@gmail.com", auth = demo) to Snapshot(
                "demo-agy", now - 4 * 60_000,
                listOf(
                    Meter("Gemini · 5-hour", 26.0, now + 3 * h, 300, true),
                    Meter("Claude + GPT · Weekly", 71.0, now + 4 * 24 * h, 10_080, true),
                ),
                plan = "Google AI Pro",
            ),
        )
        items.forEach { (a, s) -> store.upsertAccount(a); store.putSnapshot(s) }
        val today = java.time.LocalDate.now().toEpochDay()
        val shape = listOf(4.0, 9.0, 0.0, 14.0, 6.0, 11.0, 7.0)
        store.putHistory(items.associate { (a, s) ->
            a.id to UsageHistory(shape.mapIndexed { i, v -> (today - 6 + i) to v }.toMap(), Row(a, s).week?.usedPercent)
        })
    }

    fun isDemo(a: Account) = a.auth.optBoolean("demo")
}
