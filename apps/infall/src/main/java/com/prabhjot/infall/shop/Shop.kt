package com.prabhjot.infall.shop

import android.app.Activity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What the screens need to know: whether the two that frighten are open, what opening them costs, and what the shop last said. */
class Shelf {
    var open by mutableStateOf(true)
    /** The price as Google Play writes it, in the buyer's own money; null until it answers. */
    var price by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var note by mutableStateOf<String?>(null)
}

/** Sells one thing once. The edition that isn't in a store has nothing to sell and everything open. */
interface Shop {
    val shelf: Shelf
    /** Asks the store what is on sale and what has been bought. Called whenever the app comes to the front. */
    fun look() {}
    fun buy(from: Activity) {}
    /** For someone who paid on another phone. */
    fun restore() {}
    fun close() {}
}
