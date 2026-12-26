package com.prabhjot.infall.engine

import kotlin.math.abs

/** Somewhere light can come from: a sky, the colour of its own hole's disc, and one world close enough to visit. */
class Universe(val name: String, val sky: Int, val seed: Double, val temp: Double, val world: Int, val home: Boolean = false) {
    /** Sky colours, painted into the clouds. */
    val c: Array<V3>
    /** Stars: brightness, colour shift, brightness of the sky itself. */
    val stars: V3
    val axis: V3; val at: V3
    /** The world's size in units of the hole's mass, and the colour of the sun that lights it. */
    val size = if (world == 2) 6.5 else 4.6
    val sun: V3
    init {
        val r = java.util.Random((seed * 7919).toLong() + sky)
        val p = PALETTES[sky]; val turn = if (seed < 10) 0.0 else (r.nextDouble() - 0.5) * 0.9
        c = Array(4) { spinHue(p[it], turn) }
        stars = STARS[sky]
        val first = seed < 10
        axis = if (first) AXES[sky] else V3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian() + 1.2).unit()
        at = if (first) SEEDS[sky] else V3(r.nextDouble() * 20, r.nextDouble() * 20, r.nextDouble() * 20)
        sun = if (world == 1) V3(1.0, 0.95, 0.88) else V3(1.0, 0.9, 0.78)
    }
    companion object {
        /** Colours are a choice of mine: nobody knows what is out there. */
        private val PALETTES = arrayOf(
            arrayOf(V3(0.02, 0.30, 0.38), V3(0.62, 0.07, 0.26), V3(1.0, 0.48, 0.12), V3(0.16, 0.05, 0.42)),
            arrayOf(V3(1.0, 0.62, 0.28), V3(0.75, 0.38, 0.24), V3(0.35, 0.6, 1.4), V3(0.8, 0.25, 0.15)),
            arrayOf(V3(0.18, 0.30, 1.0), V3(0.75, 0.35, 1.1), V3(1.1, 0.75, 0.5), V3(0.05, 0.06, 0.22)),
            arrayOf(V3(0.85, 0.10, 0.02), V3(1.0, 0.42, 0.08), V3(1.0, 0.85, 0.5), V3(0.13, 0.035, 0.02)),
            arrayOf(V3(0.05, 0.95, 0.45), V3(0.10, 0.45, 0.95), V3(0.8, 0.15, 0.75), V3(0.02, 0.07, 0.13)),
        )
        private val AXES = arrayOf(V3(0.35, 0.25, 1.0).unit(), V3(0.2, 0.5, 1.0).unit(), V3.Z, V3(0.6, -0.2, 1.0).unit(), V3(0.15, 0.1, 1.0).unit())
        private val SEEDS = arrayOf(V3.ZERO, V3(3.3, 1.2, 7.1), V3(5.1, 2.2, 0.7), V3(9.4, 4.4, 1.7), V3(1.4, 8.8, 2.9))
        private val STARS = arrayOf(V3(0.8, 1.0, 1.0), V3(3.0, 0.72, 0.9), V3(0.5, 1.3, 0.8), V3(0.35, 0.42, 1.6), V3(0.6, 1.1, 1.2))
        val HOME = Universe("Home", 0, 0.0, 5200.0, -1, true)
        private fun spinHue(c: V3, t: Double) = if (abs(t) < 1e-9) c else (M3.rot(V3(1.0, 1.0, 1.0), t) * c).let { V3(maxOf(it.x, 0.01), maxOf(it.y, 0.01), maxOf(it.z, 0.01)) }

        /** The first fall is composed; after that every hole leads somewhere new. */
        fun far(n: Int) = if (n == 0) Universe("The gold one", 1, 3.1, 3400.0, -1) else Universe("", (n * 2 + 1) % 5, 11.0 + n * 3.7, if (n % 2 == 1) 14000.0 else 3600.0, -1)
        fun ring(n: Int) = if (n == 0) Universe("Embers", 3, 2.0, 4200.0, 2) else Universe("", (n * 3 + 3) % 5, 12.0 + n * 5.3, 6000.0, intArrayOf(1, 0, 2)[(n - 1) % 3])
        fun out(n: Int, other: Boolean) = when {
            n == 0 && !other -> Universe("The veils", 4, 1.7, 9500.0, 1)
            n == 0 -> Universe("The river", 0, 5.2, 4300.0, 0)
            else -> Universe("", (n * 2 + (if (other) 3 else 4)) % 5, 14.0 + n * 6.1 + (if (other) 50 else 0), doubleArrayOf(3800.0, 12000.0, 6000.0)[n % 3], if (other) (n + 1) % 3 else n % 3)
        }
    }
}
