package com.prabhjot.lipo

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit

object Checker {
    private val lock = Mutex()

    /** Checks every pack, logs today's price and sends alerts. Returns how many checks worked. */
    suspend fun checkAll(context: Context): Int = withContext(Dispatchers.IO) {
        lock.withLock {
            val db = Db.get(context)
            val today = LocalDate.now().toEpochDay()
            var ok = 0
            db.packs().groupBy { it.handle }.forEach { (handle, packs) ->
                val product = try {
                    CnhlStore.product(handle)
                } catch (e: IOException) {
                    val message = e.message?.takeIf { it.startsWith("CNHL") } ?: "Couldn't reach CNHL's store"
                    Log.w(TAG, "$handle: $e")
                    packs.forEach { db.setError(it.id, message) }
                    return@forEach
                }
                packs.forEach pack@{ old ->
                    val v = product.variants.firstOrNull { it.id == old.variantId }
                    if (v == null) {
                        db.setError(old.id, "CNHL no longer lists this pack from ${warehouse(old.variant)}")
                        return@pack
                    }
                    db.save(old.id, product, v, CnhlStore.globalTwin(product, v), System.currentTimeMillis(), today)
                    ok++
                    Log.i(TAG, "checked ${old.variantId} ${v.title} ${v.price} available=${v.available}")
                    val now = db.packs().firstOrNull { it.id == old.id } ?: return@pack
                    val verdict = now.verdict(today)
                    val alert = v.available && Deal.shouldAlert(verdict, v.price, old.alertedAt)
                    if (alert) Alerts.deal(context, now, verdict)
                    else if (v.available && !old.available && old.checkedAt != null) Alerts.backInStock(context, now)
                    if (v.available) db.setAlertedAt(old.id, Deal.nextAlertedAt(alert, v.price, old.alertedAt))
                }
            }
            ok
        }
    }

    fun schedule(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "prices", ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<PriceWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }

    private const val TAG = "LipoWatch"
}

class PriceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val db = Db.get(applicationContext)
        val ok = Checker.checkAll(applicationContext)
        return if (ok == 0 && db.packs().isNotEmpty() && runAttemptCount < 3) Result.retry() else Result.success()
    }
}
