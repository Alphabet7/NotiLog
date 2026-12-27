package com.prabhjot.infall.shop

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper

/** A pretend till for the test phones, which have no Google Play. Never in anything handed out: only -Pfakeshop builds it. */
class Till(context: Context) : Shop {
    private val prefs = context.getSharedPreferences("shop", Context.MODE_PRIVATE)
    override val shelf = Shelf().apply { open = prefs.getBoolean("paid", false); price = "$4.99" }
    private val main = Handler(Looper.getMainLooper())
    override fun buy(from: Activity) { shelf.busy = true; main.postDelayed({ shelf.busy = false; shelf.open = true; prefs.edit().putBoolean("paid", true).apply() }, 1500) }
    override fun restore() { shelf.busy = true; main.postDelayed({ shelf.busy = false; shelf.note = "This Google account hasn't bought it yet." }, 800) }
}
