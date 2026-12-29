package com.prabhjot.lipo

import android.content.Context
import android.os.Build
import java.time.LocalDate
import kotlin.math.sin

/** Made-up price history for CI screenshots: `--ez demo true`, emulator only. Never runs on a real phone. */
object Demo {
    private val isEmulator get() = Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish")

    fun seed(context: Context): Boolean {
        if (!isEmulator) return false
        val db = Db.get(context)
        val today = LocalDate.now().toEpochDay()
        val base = listOf(15950, 26136, 14373, 17202, 18668)
        db.packs().take(5).forEachIndexed { i, p ->
            for (d in 75 downTo 1) {
                val wobble = 1 + 0.012 * sin((d + i * 7) / 6.0)
                val sale = if (d in 30..36 && i % 2 == 0) 0.8 else 1.0
                db.addPrice(p.id, today - d, (base[i] * wobble * sale).toInt())
            }
            val price = if (i == 1) (base[i] * 0.78).toInt() else base[i]
            val v = Variant(p.variantId, "CA", price, base[i], i != 3)
            db.save(p.id, Product(p.title, p.image, listOf(v)), v, Variant(0, "Global", (base[i] * 0.8).toInt(), null, i % 2 == 0), System.currentTimeMillis(), today)
            if (i == 1) db.packs().first { it.id == p.id }.let { Alerts.deal(context, it, it.verdict(today)) }
        }
        return true
    }
}
