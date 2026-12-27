package com.prabhjot.infall.shop

import android.content.Context
import androidx.compose.runtime.Composable
import com.prabhjot.core.update.UpdateBanner

/** The edition built for its own maker: nothing locked, updates from the repository, NASA's map of the sky. */
object Edition {
    fun shop(context: Context): Shop = object : Shop { override val shelf = Shelf() }

    @Composable fun News() = UpdateBanner("infall")

    const val SKY = "Sky: NASA/Goddard Space Flight Center Scientific Visualization Studio, Gaia DR2: ESA/Gaia/DPAC. Stars: HYG database by David Nash, CC BY-SA 4.0."

    const val PRIVACY = "no account, no ads, no tracking. The cameras draw your room and follow your eyes, and what they see never leaves the phone. Films you make are saved in your own gallery. It looks on GitHub for new versions of itself."
}
