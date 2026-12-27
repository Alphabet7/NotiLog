package com.prabhjot.infall.engine

/** What the person can change. Written by the interface, read by the engine. */
class Controls {
    @Volatile var spin = 0.90
    @Volatile var temp = 5200.0          // peak colour temperature of the disc, kelvin
    @Volatile var disc = 16.0            // outer edge, units of mass
    @Volatile var gas = 1.0              // how much gas
    @Volatile var pace = 14.0            // light-crossing times of the hole per second
    @Volatile var sound = true
    @Volatile var haptics = true
    @Volatile var massScale = 1.0        // room: size of the hole
    @Volatile var dim = 0.5              // room: how dark the room gets
}

/** The same values, eased, plus everything derived from them. */
class Look {
    var spin = 0.90; var temp = 5200.0; var discOut = 16.0; var gas = 1.0; var discIn = Kerr.isco(0.9)
    var time = 300.0; var gain = 6.5; var exposure = 1.0; var thick = 0.028
    lateinit var planck: Tex
    var lamp = floatArrayOf(1f, 0.7f, 0.4f)
    private var lampAt = 0.0

    fun follow(c: Controls, dt: Double, falling: Boolean, flare: Float, fuel: Double = 1.0) {
        val k = ease(3.5, dt)
        val wantSpin = if (falling) FALL_SPIN else c.spin.coerceIn(0.0, 0.995)      // the inside needs some spin to have a ring at all
        spin += (wantSpin - spin) * k; temp += (c.temp - temp) * k; discOut += (c.disc - discOut) * k; gas += (c.gas * fuel - gas) * k
        discIn = Kerr.isco(spin)
        gain = 6.5 * (1 + 0.9 * flare)
        if (kotlin.math.abs(lampAt - temp) > 40) { lamp = Planck.rgb(temp * 0.86); lampAt = temp }
    }

    /** Straight to what the person chose, without easing. */
    fun reset(c: Controls) { spin = c.spin.coerceIn(0.0, 0.995); temp = c.temp; discOut = c.disc; gas = c.gas; discIn = Kerr.isco(spin) }

    companion object { const val FALL_SPIN = 0.92 }

    fun disc(p: Program) {
        val o = Kerr.iscoOrbit(spin)
        p.f("uSpin", spin.toFloat()); p.f("uIsco", Kerr.isco(spin).toFloat()); p.f("uDiscIn", discIn.toFloat()); p.f("uDiscOut", discOut.toFloat())
        p.f("uTemp", temp.toFloat()); p.f("uDensity", gas.toFloat()); p.f("uThick", thick.toFloat()); p.f("uTime", time.toFloat()); p.f("uGain", gain.toFloat())
        p.v("uIscoEL", o)
    }
}
