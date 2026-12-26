package com.prabhjot.infall.engine

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow

/** Colour of a glowing body by temperature, integrated from Planck's law and the CIE 1931 eye response. */
object Planck {
    private const val SPAN = 3.912023      // ln(40000 / 800)

    private fun lobe(x: Double, m: Double, a: Double, b: Double): Double { val t = (x - m) * if (x < m) a else b; return exp(-0.5 * t * t) }

    fun rgb(kelvin: Double): FloatArray {
        var x = 0.0; var y = 0.0; var z = 0.0
        var nm = 380.0
        while (nm <= 780.0) {
            val l = nm * 1e-9
            val b = 1.0 / (l.pow(5) * (exp(1.4388e-2 / (l * kelvin)) - 1)) * 1e-30
            x += b * (0.362 * lobe(nm, 442.0, .0624, .0374) + 1.056 * lobe(nm, 599.8, .0264, .0323) - .065 * lobe(nm, 501.1, .049, .0382))
            y += b * (.821 * lobe(nm, 568.8, .0213, .0247) + .286 * lobe(nm, 530.9, .0613, .0322))
            z += b * (1.217 * lobe(nm, 437.0, .0845, .0278) + .681 * lobe(nm, 459.0, .0385, .0725))
            nm += 4.0
        }
        val r = max(3.2406 * x - 1.5372 * y - .4986 * z, 0.0); val g = max(-.9689 * x + 1.8758 * y + .0415 * z, 0.0); val b = max(.0557 * x - .2040 * y + 1.0570 * z, 0.0)
        val m = max(r, max(g, b))
        return floatArrayOf((r / m).toFloat(), (g / m).toFloat(), (b / m).toFloat())
    }

    fun table(n: Int = 256): FloatArray {
        val out = FloatArray(n * 4)
        for (i in 0 until n) {
            val c = rgb(800 * exp(i / (n - 1.0) * SPAN))
            out[i * 4] = c[0]; out[i * 4 + 1] = c[1]; out[i * 4 + 2] = c[2]; out[i * 4 + 3] = 1f
        }
        return out
    }
}
