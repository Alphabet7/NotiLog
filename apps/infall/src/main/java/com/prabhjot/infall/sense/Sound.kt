package com.prabhjot.infall.sense

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.util.Log
import com.prabhjot.infall.engine.Engine
import com.prabhjot.infall.engine.Kerr
import com.prabhjot.infall.engine.Flight
import com.prabhjot.infall.engine.Hover
import com.prabhjot.infall.engine.Descent
import com.prabhjot.infall.engine.TAG
import kotlin.math.PI
import com.prabhjot.infall.engine.smooth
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
 * falling tone during the ride, silence between the horizons, and a new key in every other universe. Two holes
 * circling sing their own waves: the rising chirp is the real one, moved up to where you can hear it.
 */
class Sound(private val engine: Engine) {
    @Volatile private var running = false
    private var thread: Thread? = null
    @Volatile var level = 1f
    /** Hears every block that is played. */
    @Volatile var ear: ((FloatArray) -> Unit)? = null
    private val hits = java.util.concurrent.ConcurrentLinkedQueue<Int>()

    /** 0 = whoosh of a throw, 1 = swallowed, 2 = flash at the inner horizon, 3 = arrival, 4 = a deep blow, 5 = a bell that opens out */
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
        val fall = DoubleArray(7); val pad = DoubleArray(10); val key = CHORDS[0].copyOf(); var shep = 0.0; var fallSign = 1.0
        val jet = Low(420.0); val jetB = Band(1300.0, 0.7); var burn = 0.0; val bowl = DoubleArray(5); var bowlG = 0.0; var wave = 0.0; var waveF = 30.0; var waveG = 0.0; var sweep = 0.0; var tick = 0.0; var tickG = 0.0; var tickF = 1.0; var tickEnv = 0.0; var white = 0.0
        val crk = DoubleArray(6); val crkF = DoubleArray(6)
        var gain = 0.0; var drone = 0.0; var gas = 0.0; var tear = 0.0; var fallG = 0.0; var padG = 0.0; var hush = 1.0; var near = 0.0; var orbit = 0.0
        // the real one: an engine, a breath, a heart, and a note far too low
        val eng = DoubleArray(6); var engG = 0.0; var strain = 0.0; val lungIn = Band(1500.0, 1.1); val lungOut = Band(620.0, 0.8); var lung = 0.0; var lungG = 0.0; var beats = 0; var beatT = 9.0; var beatG = 0.0; val deep = DoubleArray(4); var deepG = 0.0; var words = 0; var wordT = 9.0; var wordF = 880.0; var real = 0.0; var pan = 0.0; var gone = 0.0
        var hitEnv = 0.0; var hitKind = 0; var hitT = 0.0; var t = 0.0
        try {
            track.play()
            while (running) {
                val e = engine; val r = e.ride; val spin = e.look.spin
                val h = e.hover; val c = e.crash; val dr = e.door; val hov = h.on
                val dd = e.descent; val st = e.stalk; val deepOn = dd.on || st.on
                val pulse = if (st.on) st.beats else dd.beats
                if (pulse != beats) { if (pulse > beats) beatT = 0.0; beats = pulse }
                if (dd.words != words) { if (dd.words > words) { wordT = 0.0; wordF = 740.0 * 2.0.pow(dd.words / 12.0) }; words = dd.words }
                val tEng = dd.engine; val tStrain = dd.strain; val tLung = if (st.on) st.breath else dd.breath; val tLungG = if (st.on) st.breathing else dd.breathing; val tDeep = if (st.on) st.hum else dd.weight; val tPan = if (st.on) st.pan else 0.0; val silent = dd.part == Descent.Part.END || dd.part == Descent.Part.AFTER
                val tBeat = when (dd.part) { Descent.Part.FAR -> 0.10; Descent.Part.DOWN -> 0.30; Descent.Part.EDGE -> 0.26; Descent.Part.DARK -> 0.80; Descent.Part.INSIDE -> 0.62; Descent.Part.OUT -> 0.35; else -> if (st.on) 0.15 + 0.55 * st.near else 0.0 }
                val inside = r.leg == Flight.Leg.INSIDE; val ring = r.leg == Flight.Leg.RING; val out_ = r.leg == Flight.Leg.OUT; val other = r.leg == Flight.Leg.BEYOND || r.leg == Flight.Leg.THROUGH
                val chord = CHORDS[(when { r.leg == Flight.Leg.THROUGH -> r.worlds[2].sky; r.on && (other || out_) -> r.worlds[3].sky; dr.on -> dr.place.sky.sky; else -> 0 }).coerceIn(0, 4)]
                for (n in 0 until 10) key[n] += (chord[n] - key[n]) * 0.02
                val dist = if (hov) 5.0 else if (r.on) abs(r.radius) else 22.0 / max(e.holeR.toDouble() * 4.2, 0.12)
                val tNear = (14.0 / (dist + 8)).coerceIn(0.15, 1.3)
                val tDrone = when { deepOn -> 0.0; other -> 0.10; inside || out_ -> 0.16; ring -> 0.22; dr.on -> 0.07; hov -> 0.30 * (1 - smooth(13.0, 16.0, h.age)) + 0.05; c.on -> 0.20; else -> 0.42 * (0.7 + 0.5 * tNear) }
                val tGas = if (deepOn) 0.0 else if (other || inside || ring || out_ || dr.on) 0.02 else if (hov) 0.05 * h.gas else 0.75 * tNear * (1 + 1.4 * e.feeder.out.flare) * e.look.gas.coerceIn(0.2, 1.5)
                val tTear = e.feeder.out.tearing.toDouble()
                val tFall = if (r.leg == Flight.Leg.FALL) 0.05 + 0.24 * r.depth else if (inside) 0.10 else if (out_) 0.20 else if (h.phase == Hover.Phase.DOWN) 0.12 else if (deepOn) 0.16 * dd.falling else 0.0
                fallSign = if (out_) -1.4 else 1.0
                val tPad = if (other) (if (r.arrived) 0.55 else 0.40) else if (out_) 0.10 + 0.25 * (r.along - 3).coerceIn(0.0, 1.0) else if (dr.on) (if (dr.side == 1) 0.50 else 0.07 + 0.33 * dr.near * dr.near) else if (hov) 0.30 * smooth(4.0, 9.0, h.age) * (1 - smooth(12.5, 14.6, h.age)) + 0.6 * h.white else 0.0
                val tBowl = if (ring) 0.10 + 0.22 * (1 - abs(r.radius) / 0.5).coerceIn(0.0, 1.0) else if (r.leg == Flight.Leg.THROUGH) 0.08 * exp(r.radius) else 0.0
                val tBurn = r.heat; val tWaveF = if (c.on) c.tone else 30.0; val tSweep = if (c.on) c.sweep else 0.0; val tWaveG = if (c.on) 0.10 + 0.75 * c.loud.pow(0.55) else 0.0
                val tTick = if (h.phase == Hover.Phase.STILL || h.phase == Hover.Phase.DOWN) 0.35 * (1 - smooth(13.5, 15.0, h.age)) else 0.0; val tTickF = (1.0 + 5.2 * h.rate.coerceIn(0.0, 22.0)).pow(1.15); val tWhite = if (hov) h.white * 0.5 else 0.0
                val tHush = if (inside || out_) 0.30 else 1.0
                val om = Kerr.orbitSpeed(Kerr.isco(spin), spin) * e.controls.pace / (2 * PI)
                val base = 36.0 + 16.0 * spin
                while (true) { val h = hits.poll() ?: break; hitKind = h; hitT = 0.0; hitEnv = 1.0 }
                val want = if (e.controls.sound) level.toDouble() else 0.0
                for (i in 0 until block) {
                    val k = 0.00006
                    gain += (want - gain) * 0.0002; drone += (tDrone - drone) * k; gas += (tGas - gas) * k; tear += (tTear - tear) * 0.0004
                    fallG += (tFall - fallG) * k; padG += (tPad - padG) * k * 0.7; hush += (tHush - hush) * 0.0001; near += (tNear - near) * k
                    t += 1.0 / RATE; orbit += om / RATE; if (orbit > 1) orbit -= 1.0
                    burn += (tBurn - burn) * 0.0004; bowlG += (tBowl - bowlG) * k; waveF += (tWaveF - waveF) * 0.0006; waveG += (tWaveG - waveG) * 0.0005; sweep += (tSweep - sweep) * 0.002; tickG += (tTick - tickG) * k * 2; tickF += (tTickF - tickF) * 0.0002; white += (tWhite - white) * k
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
                        shep += fallSign * (0.055 + 0.05 * r.depth.coerceAtMost(1.0)) / RATE; if (shep > 1) { shep -= 1.0; for (n in 6 downTo 1) fall[n] = fall[n - 1]; fall[0] = 0.0 } else if (shep < 0) { shep += 1.0; for (n in 0 until 6) fall[n] = fall[n + 1]; fall[6] = 0.0 }
                        for (n in 0 until 7) { val p = (n + shep) / 7; val f = 1760.0 * 2.0.pow(-7 * p); fall[n] += f / RATE; if (fall[n] > 1) fall[n] -= 1.0; sh += sin(fall[n] * 2 * PI) * (0.5 - 0.5 * cos(p * 2 * PI)) }
                        sh *= fallG * 0.62
                    }
                    // --- the second universe: a wide, slow chord
                    var pl = 0.0; var pr = 0.0
                    if (padG > 0.0005) for (n in 0 until 10) { pad[n] += key[n] / RATE; if (pad[n] > 1) pad[n] -= 1.0; val v = sin(pad[n] * 2 * PI) * (0.5 + 0.5 * sin(t * (0.05 + n * 0.017) * 2 * PI + n)) * padG * 0.19; if (n % 2 == 0) { pl += v; pr += v * 0.4 } else { pr += v; pl += v * 0.4 } }
                    // --- the rocket: a rough roar with a hiss on top
                    if (burn > 0.002) { val roar = jet.next(a * 3.2 + b * 1.4) * 2.6 + jetB.next(b) * 0.55; pl += roar * burn; pr += (roar * 0.85 + low * 0.2) * burn }
                    // --- the ring: struck glass that never stops sounding
                    if (bowlG > 0.0005) for (n in 0 until 5) { bowl[n] += BOWL[n] / RATE; if (bowl[n] > 1) bowl[n] -= 1.0; val v = sin(bowl[n] * 2 * PI) * (0.45 + 0.55 * sin(t * (0.21 + n * 0.13) * 2 * PI + n)) * bowlG * 0.42 / (1 + n * 0.35); if (n % 2 == 0) pl += v else pr += v; pl += v * 0.3; pr += v * 0.3 }
                    // --- the waves themselves, with overtones a small speaker can play
                    if (waveG > 0.0005) { wave += waveF / RATE; if (wave > 1) wave -= 1.0; val w0 = wave * 2 * PI; val deep = (70 / waveF).coerceIn(0.0, 1.6); val v = (sin(w0) * 0.50 + sin(w0 * 2) * 0.30 + sin(w0 * 4) * 0.24 + sin(w0 * 8) * 0.20 * deep + sin(w0 * 11) * 0.12 * deep) * waveG * (0.62 + 0.38 * sweep); pl += v * (1 + 0.25 * sweep); pr += v * (1 - 0.25 * sweep) }
                    // --- home's clock: ticks that run together into a shimmer as time out there races away
                    if (tickG > 0.0005) {
                        tick += tickF / RATE; if (tick > 1) { tick -= 1.0; tickEnv = 1.0 }
                        tickEnv *= 1 - 0.0011 - 0.00002 * tickF; val run = min(1.0, tickF / 34)
                        val v = sin(t * 2 * PI * (2350 + 500 * run)) * tickEnv * tickG * (0.22 - 0.10 * run); pl += v; pr += v * 0.8
                    }
                    // --- the real one
                    real += ((if (deepOn) 1.0 else 0.0) - real) * 0.0003; gone += ((if (silent) 1.0 else 0.0) - gone) * 0.004
                    if (real > 0.0005) {
                        engG += (tEng - engG) * 0.0012; strain += (tStrain - strain) * 0.00008; lung += (tLung - lung) * 0.0006; lungG += (tLungG - lungG) * (if (tLungG < lungG) 0.0006 else 0.00006); deepG += (tDeep - deepG) * (if (tDeep < deepG) (if (st.on) 0.003 else 0.0003) else if (st.on) 0.0002 else 0.00004); beatG += (tBeat - beatG) * 0.0002; pan += (tPan - pan) * 0.0004
                        var q = 0.0
                        if (engG > 0.0005) {
                            // a big machine somewhere behind you, working harder and harder; it sags as it dies
                            val f0 = 48.0 * (0.72 + 0.28 * engG) * (1 + 0.16 * strain)
                            for (n in 0 until 6) { eng[n] += f0 * ENGINE[n] / RATE; if (eng[n] > 1) eng[n] -= 1.0; q += sin(eng[n] * 2 * PI) * ENGLOUD[n] * (1 + (if (n > 2) 1.3 * strain else 0.0)) }
                            q = tanh(q * (1 + 0.9 * strain)) * engG * (0.20 + 0.10 * strain) * (1 + 0.10 * strain * sin(t * 2 * PI * 7.3)) + jetB.next(b) * engG * (0.03 + 0.05 * strain)
                        }
                        // the note of the black hole in the Perseus galaxies, B flat, fifty-seven octaves up from where it really is... and still too low
                        for (n in 0 until 4) { deep[n] += DEEP[n] / RATE; if (deep[n] > 1) deep[n] -= 1.0; q += sin(deep[n] * 2 * PI) * DEEPLOUD[n] * deepG * (0.75 + 0.25 * sin(t * (0.05 + 0.031 * n) * 2 * PI)) }
                        // your own breath, inside the helmet
                        val air_ = a * 0.6 + b * 0.4; val inn = max(-lung - 0.12, 0.0); val ex = max(lung - 0.08, 0.0)
                        val br = (lungIn.next(air_) * inn.pow(1.4) * 1.9 + lungOut.next(air_) * ex.pow(1.2) * 2.8) * lungG
                        // and your heart
                        beatT += 1.0 / RATE; var hb = 0.0
                        if (beatT < 0.7) { val t2 = beatT - 0.17; hb = sin(2 * PI * (46 * beatT + 1.1 * (1 - exp(-beatT * 38)))) * exp(-beatT * 17) + sin(4 * PI * 46 * beatT) * 0.35 * exp(-beatT * 26); if (t2 > 0) hb += 0.72 * (sin(2 * PI * (56 * t2 + 0.9 * (1 - exp(-t2 * 40)))) * exp(-t2 * 20) + sin(4 * PI * 56 * t2) * 0.35 * exp(-t2 * 30)) }
                        // a word from home: two soft notes, higher each time, because everything from out there comes in blue
                        wordT += 1.0 / RATE; var wd = 0.0
                        if (wordT < 2.5) { wd = sin(wordT * 2 * PI * wordF) * exp(-wordT * 3.2) * min(wordT * 90, 1.0); val u = wordT - 0.16; if (u > 0) wd += sin(u * 2 * PI * wordF * 1.4983) * exp(-u * 3.0) * min(u * 90, 1.0) * 0.8 }
                        val k2 = real * (1 - gone); pl += (q * (1 - 0.75 * pan) + br * 1.05 + hb * beatG * 1.15 + wd * 0.085) * k2; pr += (q * (1 + 0.75 * pan) + br * 0.95 + hb * beatG * 1.15 + wd * 0.07) * k2
                        if (gone > 0.02) { sh *= 1 - gone; for (n in 0 until 4) damp[n] *= 1 - gone * 0.002 }
                    }
                    if (white > 0.001) { pl += a * white * 0.5; pr += b * white * 0.5 }
                    // --- single events
                    var hv = 0.0
                    if (hitEnv > 1e-4) {
                        hitT += 1.0 / RATE
                        hv = when (hitKind) {
                            0 -> { hitEnv = exp(-hitT * 5.0); a * 1.6 * hitEnv * sin(min(hitT * 9, PI / 2)) }
                            1 -> { hitEnv = exp(-hitT * 2.6); ph[7] += (28 + 70 * exp(-hitT * 9)) / RATE; sin(ph[7] * 2 * PI) * hitEnv * 0.9 }
                            2 -> { hitEnv = exp(-hitT * 1.1); ph[7] += (24 + 160 * exp(-hitT * 3)) / RATE; (sin(ph[7] * 2 * PI) * 0.7 + (a + b) * 0.9 * exp(-hitT * 1.6)) * hitEnv }
                            4 -> { hitEnv = exp(-hitT * 1.5); ph[7] += (26 + 120 * exp(-hitT * 6)) / RATE; val w = ph[7] * 2 * PI; (sin(w) * 0.95 + sin(w * 3) * 0.22 * exp(-hitT * 4) + (a + b) * 1.1 * exp(-hitT * 7)) * hitEnv }
                            5 -> { hitEnv = exp(-hitT * 0.55); ph[7] += 220.0 / RATE; val w = ph[7] * 2 * PI; (sin(w) + sin(w * 1.5) * 0.7 + sin(w * 2.52) * 0.5 * exp(-hitT) + sin(w * 4.01) * 0.3 * exp(-hitT * 2)) * hitEnv * 0.17 * min(1.0, hitT * 12) }
                            else -> { hitEnv = exp(-hitT * 0.9); ph[7] += key[2] / RATE; sin(ph[7] * 2 * PI) * hitEnv * 0.25 }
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
                ear?.invoke(out)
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
        private fun chord(root: Double, vararg s: Int) = DoubleArray(10) { root * 2.0.pow(s[it] / 12.0) }
        /** One wide, slow chord for each kind of sky. */
        private val CHORDS = arrayOf(
            chord(73.42, 0, 7, 12, 19, 23, 26, 28, 31, 35, 38),      // D major ninth
            chord(87.31, 0, 7, 11, 16, 18, 23, 26, 28, 30, 35),      // F lydian, golden
            chord(55.00, 0, 12, 15, 19, 22, 26, 27, 31, 34, 38),     // A minor ninth
            chord(65.41, 0, 7, 12, 15, 19, 20, 24, 27, 31, 36),      // C minor, embers
            chord(82.41, 0, 7, 14, 17, 19, 24, 26, 31, 33, 38),      // E suspended, open air
        )
        private val ENGINE = doubleArrayOf(1.0, 1.007, 2.0, 2.995, 4.02, 6.03)
        private val ENGLOUD = doubleArrayOf(0.55, 0.45, 0.50, 0.26, 0.20, 0.10)
        private val DEEP = doubleArrayOf(29.135, 58.41, 87.41, 116.9)
        private val DEEPLOUD = doubleArrayOf(0.34, 0.26, 0.10, 0.07)
        private val BOWL = doubleArrayOf(311.13, 467.2, 836.0, 1177.5, 1571.0)
    }
}
