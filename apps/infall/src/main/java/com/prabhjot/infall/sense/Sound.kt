package com.prabhjot.infall.sense

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.util.Log
import com.prabhjot.infall.engine.Engine
import com.prabhjot.infall.engine.Kerr
import com.prabhjot.infall.engine.Ride
import com.prabhjot.infall.engine.TAG
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * The sound of the hole, generated live from what is happening: a deep hum tied to its spin, gas rushing
 * past at the real orbital rhythm of the inner disc, tearing when something breaks up, an endless
 * falling tone during the ride, silence between the horizons, and a new key on the other side.
 */
class Sound(private val engine: Engine) {
    @Volatile private var running = false
    private var thread: Thread? = null
    @Volatile var level = 1f
    private val hits = java.util.concurrent.ConcurrentLinkedQueue<Int>()

    /** 0 = whoosh of a throw, 1 = swallowed, 2 = flash at the inner horizon, 3 = arrival */
    fun hit(kind: Int) { if (running) hits.add(kind) }

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "infall-sound").also { it.start() }
    }
    fun stop() { running = false; thread?.join(400); thread = null }

    private class Low(var f: Double) { var y1 = 0.0; var y2 = 0.0; fun next(x: Double): Double { val k = 1 - exp(-2 * PI * f / RATE); y1 += (x - y1) * k; y2 += (y1 - y2) * k; return y2 } }
    private class Band(var f: Double, var q: Double) {
        private var lo = 0.0; private var bp = 0.0
        fun next(x: Double): Double { val g = 2 * sin(PI * min(f, 9000.0) / RATE); val hi = x - lo - bp / q; bp += g * hi; lo += g * bp; if (!lo.isFinite()) { lo = 0.0; bp = 0.0 }; return bp / q }
    }
    private class Echo(n: Int) { val b = DoubleArray(n); var i = 0; fun read() = b[i]; fun write(v: Double) { b[i] = v; i = (i + 1) % b.size } }

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val block = 480
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(max(AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT), block * 8 * 4))
                .setTransferMode(AudioTrack.MODE_STREAM).build()
        } catch (e: Exception) { Log.w(TAG, "sound: ${e.message}"); running = false; return }
        val out = FloatArray(block * 2)
        val rnd = java.util.Random(4)
        val ph = DoubleArray(16); val air = DoubleArray(5)
        val lowDrone = Low(90.0); val rumble = Low(38.0); val pinkL = DoubleArray(3); val pinkR = DoubleArray(3)
        val gasL = Band(260.0, 1.2); val gasR = Band(310.0, 1.2); val tearB = Band(900.0, 0.9)
        val lines = arrayOf(Echo(3527), Echo(4621), Echo(5879), Echo(7103)); val damp = DoubleArray(4)
        val fall = DoubleArray(7); val pad = DoubleArray(10); var shep = 0.0
        val crk = DoubleArray(6); val crkF = DoubleArray(6)
        var gain = 0.0; var drone = 0.0; var gas = 0.0; var tear = 0.0; var fallG = 0.0; var padG = 0.0; var hush = 1.0; var near = 0.0; var orbit = 0.0
        var hitEnv = 0.0; var hitKind = 0; var hitT = 0.0; var t = 0.0
        try {
            track.play()
            while (running) {
                val e = engine; val r = e.ride; val spin = e.look.spin
                val inside = r.leg == Ride.Leg.INSIDE; val other = r.leg == Ride.Leg.BEYOND || r.leg == Ride.Leg.FLOAT
                val dist = if (r.on) abs(r.radius) else 22.0 / max(e.holeR.toDouble() * 4.2, 0.12)
                val tNear = (14.0 / (dist + 8)).coerceIn(0.15, 1.3)
                val tDrone = when { other -> 0.10; inside -> 0.16; else -> 0.42 * (0.7 + 0.5 * tNear) }
                val tGas = if (other || inside || r.leg == Ride.Leg.RING) 0.02 else 0.75 * tNear * (1 + 1.4 * e.feeder.out.flare) * e.look.gas.coerceIn(0.2, 1.5)
                val tTear = e.feeder.out.tearing.toDouble()
                val tFall = if (r.leg == Ride.Leg.FALL) 0.05 + 0.24 * r.depth else if (inside) 0.10 else 0.0
                val tPad = if (other) 0.45 else if (r.leg == Ride.Leg.RING) 0.12 else 0.0
                val tHush = if (inside) 0.30 else 1.0
                val om = Kerr.orbitSpeed(Kerr.isco(spin), spin) * e.controls.pace / (2 * PI)
                val base = 36.0 + 16.0 * spin
                while (true) { val h = hits.poll() ?: break; hitKind = h; hitT = 0.0; hitEnv = 1.0 }
                val want = if (e.controls.sound) level.toDouble() else 0.0
                for (i in 0 until block) {
                    val k = 0.00006
                    gain += (want - gain) * 0.0002; drone += (tDrone - drone) * k; gas += (tGas - gas) * k; tear += (tTear - tear) * 0.0004
                    fallG += (tFall - fallG) * k; padG += (tPad - padG) * k * 0.7; hush += (tHush - hush) * 0.0001; near += (tNear - near) * k
                    t += 1.0 / RATE; orbit += om / RATE; if (orbit > 1) orbit -= 1.0
                    // --- the hum: slightly detuned partials that beat against each other
                    var s = 0.0
                    for (n in 0 until 6) { val f = base * PARTIAL[n] * (1 + 0.0015 * sin(t * (0.11 + n * 0.07) * 2 * PI)); ph[n] += f / RATE; if (ph[n] > 1) ph[n] -= 1.0; s += sin(ph[n] * 2 * PI) * LOUD[n] }
                    s = lowDrone.next(tanh(s * 1.4)) * drone * 0.85
                    // the same hum an octave or three up, breathing: this is what a phone's own speaker can play
                    for (n in 0 until 5) { air[n] += base * OVER[n] * (1 + 0.002 * sin(t * (0.09 + n * 0.05) * 2 * PI)) / RATE; if (air[n] > 1) air[n] -= 1.0; s += sin(air[n] * 2 * PI) * (0.55 + 0.45 * sin(t * (0.07 + n * 0.043) * 2 * PI + n * 2)) * drone * OVERLOUD[n] }
                    // --- gas: pink noise swept by the orbit, louder and brighter as it comes towards you
                    val a = rnd.nextGaussian() * 0.25; val b = rnd.nextGaussian() * 0.25
                    pinkL[0] = 0.997 * pinkL[0] + a * 0.10; pinkL[1] = 0.963 * pinkL[1] + a * 0.30; pinkL[2] = 0.57 * pinkL[2] + a
                    pinkR[0] = 0.997 * pinkR[0] + b * 0.10; pinkR[1] = 0.963 * pinkR[1] + b * 0.30; pinkR[2] = 0.57 * pinkR[2] + b
                    val sw = sin(orbit * 2 * PI)
                    gasL.f = 430.0 * (1 + 0.45 * sw) * (0.8 + 0.5 * near); gasR.f = 430.0 * (1 - 0.45 * sw) * (0.8 + 0.5 * near)
                    val gl = gasL.next(pinkL[0] + pinkL[1] + pinkL[2] * 0.2) * gas * (1 + 0.5 * sw); val gr = gasR.next(pinkR[0] + pinkR[1] + pinkR[2] * 0.2) * gas * (1 - 0.5 * sw)
                    val low = rumble.next(a * 6) * (gas * 0.35 + tear * 0.6)
                    // --- tearing: a crackle of small resonant pops over a groan
                    var cr = 0.0
                    if (tear > 0.02 && rnd.nextDouble() < tear * 0.0032) { val j = rnd.nextInt(6); crk[j] = 0.4 + 0.6 * rnd.nextDouble(); crkF[j] = 180.0 + 2600.0 * rnd.nextDouble() * rnd.nextDouble() }
                    for (j in 0 until 6) if (crk[j] > 1e-4) { ph[8 + j] += crkF[j] / RATE; cr += sin(ph[8 + j] * 2 * PI) * crk[j]; crk[j] *= 0.9982 }
                    tearB.f = 300.0 + 500 * tear; val groan = tearB.next(b) * tear * 2.2
                    // --- endless falling tone: seven octaves sliding down, each fading in at the top and out at the bottom
                    var sh = 0.0
                    if (fallG > 0.0005) {
                        shep += (0.055 + 0.05 * r.depth.coerceAtMost(1.0)) / RATE; if (shep > 1) { shep -= 1.0; for (n in 6 downTo 1) fall[n] = fall[n - 1]; fall[0] = 0.0 }
                        for (n in 0 until 7) { val p = (n + shep) / 7; val f = 1760.0 * 2.0.pow(-7 * p); fall[n] += f / RATE; if (fall[n] > 1) fall[n] -= 1.0; sh += sin(fall[n] * 2 * PI) * (0.5 - 0.5 * cos(p * 2 * PI)) }
                        sh *= fallG * 0.62
                    }
                    // --- the second universe: a wide, slow chord
                    var pl = 0.0; var pr = 0.0
                    if (padG > 0.0005) for (n in 0 until 10) { pad[n] += CHORD[n] / RATE; if (pad[n] > 1) pad[n] -= 1.0; val v = sin(pad[n] * 2 * PI) * (0.5 + 0.5 * sin(t * (0.05 + n * 0.017) * 2 * PI + n)) * padG * 0.19; if (n % 2 == 0) { pl += v; pr += v * 0.4 } else { pr += v; pl += v * 0.4 } }
                    // --- single events
                    var hv = 0.0
                    if (hitEnv > 1e-4) {
                        hitT += 1.0 / RATE
                        hv = when (hitKind) {
                            0 -> { hitEnv = exp(-hitT * 5.0); a * 1.6 * hitEnv * sin(min(hitT * 9, PI / 2)) }
                            1 -> { hitEnv = exp(-hitT * 2.6); ph[7] += (28 + 70 * exp(-hitT * 9)) / RATE; sin(ph[7] * 2 * PI) * hitEnv * 0.9 }
                            2 -> { hitEnv = exp(-hitT * 1.1); ph[7] += (24 + 160 * exp(-hitT * 3)) / RATE; (sin(ph[7] * 2 * PI) * 0.7 + (a + b) * 0.9 * exp(-hitT * 1.6)) * hitEnv }
                            else -> { hitEnv = exp(-hitT * 0.9); ph[7] += 146.83 / RATE; sin(ph[7] * 2 * PI) * hitEnv * 0.25 }
                        }
                    }
                    var l = (s + low + gl + cr * tear * 0.30 + groan) * hush + sh + pl + hv; var rr = (s + low + gr + cr * tear * 0.26 + groan) * hush + sh + pr + hv
                    // --- space: a small feedback delay network, bigger the emptier it gets
                    val d0 = lines[0].read(); val d1 = lines[1].read(); val d2 = lines[2].read(); val d3 = lines[3].read(); val m = (d0 + d1 + d2 + d3) * 0.5; val fb = 0.80 + 0.12 * min(1.0, padG * 3 + fallG)
                    val ins = (l + rr) * 0.16
                    damp[0] += (d0 - m - damp[0]) * 0.42; damp[1] += (d1 - m - damp[1]) * 0.42; damp[2] += (d2 - m - damp[2]) * 0.42; damp[3] += (d3 - m - damp[3]) * 0.42
                    for (n in 0 until 4) lines[n].write(ins + damp[n] * fb)
                    l += d0 + d2 * 0.7; rr += d1 + d3 * 0.7
                    out[i * 2] = (tanh(l * 0.9) * gain * 0.85).toFloat(); out[i * 2 + 1] = (tanh(rr * 0.9) * gain * 0.85).toFloat()
                }
                track.write(out, 0, out.size, AudioTrack.WRITE_BLOCKING)
            }
        } catch (e: Exception) { Log.w(TAG, "sound stopped: ${e.message}") } finally { try { track.pause(); track.flush(); track.release() } catch (_: Exception) { } }
    }

    companion object {
        private const val RATE = 48000
        private val PARTIAL = doubleArrayOf(1.0, 1.004, 1.5, 2.003, 2.997, 4.01)
        private val OVER = doubleArrayOf(4.0, 6.006, 8.02, 9.0, 12.03)
        private val OVERLOUD = doubleArrayOf(0.16, 0.11, 0.085, 0.05, 0.035)
        private val LOUD = doubleArrayOf(0.8, 0.7, 0.30, 0.42, 0.18, 0.12)
        // D major ninth, spread wide
        private val CHORD = doubleArrayOf(73.42, 110.0, 146.83, 220.0, 277.18, 329.63, 369.99, 440.0, 554.37, 659.26)
    }
}
