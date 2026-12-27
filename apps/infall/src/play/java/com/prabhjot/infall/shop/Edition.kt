package com.prabhjot.infall.shop

import android.content.Context
import androidx.compose.runtime.Composable

/** The edition for Google Play: one thing to buy, a sky of its own, and updates come from the store. */
object Edition {
    fun shop(context: Context): Shop = Till(context.applicationContext)

    @Composable fun News() = Unit

    const val SKY = "Sky: the Milky Way is drawn for Infall from a model of the galaxy, with its great dark clouds and the nearest galaxies in their true places. The small clouds are made up. The stars are real, from the HYG database by David Nash, CC BY-SA 4.0 (creativecommons.org/licenses/by-sa/4.0). Infall's own star file, made from it, is under the same licence."

    const val PRIVACY = "no account, no ads, no tracking. The cameras draw your room and follow your eyes, and what they see never leaves the phone. Films you make are saved in your own gallery. Google Play takes the payment, so Infall never sees your card or your name. Google's payment and AR services send Google technical data of their own, such as a number that stands for the device."
}
