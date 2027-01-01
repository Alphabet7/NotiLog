package com.prabhjot.voltwatch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import org.json.JSONObject
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

/** One CNHL battery from the Canadian warehouse. [id] is the store's variant id for that warehouse. */
data class Pack(val id: String, val slug: String, val cells: String, val capacity: String, val spec: String) {
    fun url(variant: String = id) = "https://chinahobbyline.com/collections/ca-warehouse/products/$slug?variant=$variant&country=CA"
}

/** Must match the packs the server checks (see README.md): adding one here alone does nothing. */
val packs = listOf(
    Pack("68219204403414", "cnhl-racing-series-9500mah-22-2v-6s-90c-lipo-battery-with-ec5-plug", "6S", "9,500", "90C  ·  EC5"),
    Pack("43437901611222", "cnhl-racing-series-8000mah-14-8v-4s-120c-lipo-battery-hardcase-with-ec5-plug", "4S", "8,000", "120C  ·  EC5  ·  Hard case"),
    Pack("42646870130902", "cnhl-racing-series-9500mah-14-8v-4s-90c-lipo-battery-with-ec5-plug", "4S", "9,500", "90C  ·  EC5"),
    Pack("68216101830870", "cnhl-g-plus-5000mah-22-2v-6s-70c-lipo-battery-soft-pack-without-connector", "6S", "5,000", "70C  ·  No connector"),
)

private const val FEED = "https://voltwatch-ca-4b72.prabhjotlidhar.workers.dev/v1"
private const val DAY = 86_400_000L
private const val JOB = 77

fun money(cents: Double): String = String.format(Locale.CANADA, "$%.2f", cents / 100)

fun percent(value: Double): String =
    if (value < 0.1) "<0.1%" else String.format(Locale.CANADA, "%.1f", value).removeSuffix(".0") + "%"

/** Discount steps. Each has its own notification channel and a stronger buzz. */
val tiers = listOf(0, 10, 20, 30, 40, 50)

/** Index of the highest step [pct] reaches. The tiny allowance keeps 9.99999999% from missing 10%. */
fun tierOf(pct: Double): Int = tiers.indexOfLast { pct + 1e-7 >= it }

/** More buzzes, and longer ones, for bigger discounts. */
fun buzz(tier: Int): LongArray = LongArray((tier / 2 + 1) * 2) { i -> if (i == 0) 0L else if (i % 2 == 0) 90L else 60L + tier * 18 }

fun JSONObject.row(p: Pack): JSONObject? {
    val rows = optJSONArray("rows") ?: return null
    return (0 until rows.length()).map { rows.getJSONObject(it) }.firstOrNull { it.optString("id") == p.id }
}

/** A price counts only if the server verified it in the last 36 hours. */
fun JSONObject.fresh(): Boolean = !has("error") && System.currentTimeMillis() - optLong("at") in 0..36 * 3_600_000L

val Context.prefs get() = getSharedPreferences("watch", Context.MODE_PRIVATE)
val io = Executors.newSingleThreadExecutor()!!

fun Context.schedule(force: Boolean = false) {
    val jobs = getSystemService(JobScheduler::class.java)
    if (!force && jobs.getPendingJob(JOB) != null) return
    jobs.schedule(
        JobInfo.Builder(JOB, ComponentName(this, Check::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .setPeriodic((if (prefs.getBoolean("weekly", false)) 7 else 1) * DAY)
            .build(),
    )
}

/**
 * Notifies about sales and nothing else. Silent for: no sale, sold out, stale or unverified prices, sync failures,
 * and a sale that was already announced (until its size or quantity changes, or it ends and a new one starts).
 */
fun Context.alerts(feed: JSONObject) {
    val nm = getSystemService(NotificationManager::class.java)
    packs.forEachIndexed { i, p ->
        val r = feed.row(p)?.takeIf { it.fresh() } ?: return@forEachIndexed
        val best = r.optJSONObject("best")
        if (best == null || !r.optBoolean("stock")) {
            nm.cancel(i)
            // Forget the last sale only when the server confirmed all 4 cart quantities are back to normal.
            if (r.optBoolean("stock") && r.optInt("checks") == 4) prefs.edit().remove(p.id).apply()
            return@forEachIndexed
        }
        if (!nm.areNotificationsEnabled()) return@forEachIndexed
        val pct = best.getDouble("pct")
        val tier = tierOf(pct).coerceAtLeast(0)
        val n = best.getInt("n")
        val key = "$n/$tier/${percent(pct)}"
        if (key == prefs.getString(p.id, null)) return@forEachIndexed
        val channel = "sale$tier"
        nm.createNotificationChannel(
            NotificationChannel(
                channel, if (tier == 0) "Under 10%" else "${tiers[tier]}% off or more",
                if (tier >= 3) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { enableVibration(true); vibrationPattern = buzz(tier) },
        )
        val open = Intent(Intent.ACTION_VIEW, Uri.parse(p.url(best.optString("variant", p.id))))
        nm.notify(
            i,
            Notification.Builder(this, channel)
                .setSmallIcon(R.drawable.volt)
                .setContentTitle("${percent(pct)} off  ·  ${p.capacity} mAh ${p.cells}")
                .setContentText("${if (n > 1) "Buy $n for " else "Now "}${money(best.getDouble("total"))} CAD  ·  CNHL Canada")
                .setContentIntent(PendingIntent.getActivity(this, i, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .setTimeoutAfter(DAY)
                .build(),
        )
        prefs.edit().putString(p.id, key).apply()
    }
}

/** Downloads the server's latest check. Keeps the saved prices if anything about it looks wrong. */
fun Context.sync(): Boolean = runCatching {
    val c = URL(FEED).openConnection().apply { connectTimeout = 12_000; readTimeout = 16_000 }
    val text = c.getInputStream().bufferedReader().use { it.readText() }
    val feed = JSONObject(text)
    require(feed.getString("currency") == "CAD" && packs.any { feed.row(it)?.fresh() == true })
    prefs.edit().putString("data", text).putLong("last", System.currentTimeMillis()).apply()
    alerts(feed)
    Log.i("Voltwatch", "synced ${packs.count { feed.row(it)?.fresh() == true }} packs, ${packs.count { feed.row(it)?.optJSONObject("best") != null }} deals")
    true
}.onFailure { Log.w("Voltwatch", "sync failed: $it") }.getOrDefault(false)

fun Context.saved() = JSONObject(prefs.getString("data", "{}")!!)

class Check : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        io.execute {
            val ok = sync()
            mainExecutor.execute { jobFinished(params, !ok) }
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}
