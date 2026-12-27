package com.prabhjot.infall.engine

import android.opengl.GLES30
import android.util.Log
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Follows light the quick way. Neighbouring rays take almost the same path, so only one in sixteen is worked out from
 * scratch; a check finds where the rest can't be filled in without it showing, and those are followed one by one.
 * The gas is painted once per spot on the disc instead of again for every ray that meets it.
 */
class Lattice(private val programs: Programs) {
    /** Where the glowing gas comes from: the one disc, two holes' worth worked out as it goes, or there isn't any. */
    enum class Gas { DISC, PAIR, NONE }

    /** False on a graphics chip that can't do this; everything then goes the old way. */
    @Volatile var works = true; private set
    /** Why not, in the graphics chip's words. */
    @Volatile var why = ""; private set
    private var nodes: Target? = null
    private var mask: Target? = null
    private var tw = 0; private var th = 0

    // the gas map: four bands, one drawn afresh each frame, and what gas looks like at every temperature
    private var gasTex = 0; private val gasFbo = IntArray(BANDS)
    private var glow: Target? = null; private var glowFor = FloatArray(3)
    private var knee = 0.0; private var lo = 0.0; private var hi = 0.0; private var spin = -9.0
    private val drawn = DoubleArray(BANDS); private var next = 0; private var stale = true

    fun forget() { nodes = null; mask = null; gasTex = 0; glow = null; stale = true; works = true; tw = 0 }
    fun refresh() { stale = true }

    private fun raw(r: Double): Double { val k = r / knee; return if (k < 1) k else 1 + ln(k) }

    private fun size(w: Int, h: Int) {
        if (w == tw && h == th) return
        nodes?.delete(); mask?.delete()
        val cw = (w + 3) / 4 + 4; val ch = (h + 3) / 4 + 4
        nodes = Target(*Array(4) { Gl.texture(cw, ch, "32F", false) }); mask = Target(Gl.texture(cw, ch, "8", false))
        tw = w; th = h
    }

    private fun makeGas() {
        gasTex = Gl.newTexture(); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, gasTex)
        GLES30.glTexStorage3D(GLES30.GL_TEXTURE_2D_ARRAY, 1, GLES30.GL_RG8, AROUND, ROWS + 2, BANDS)
        Gl.filter(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_LINEAR, GLES30.GL_LINEAR, GLES30.GL_REPEAT)
        GLES30.glGenFramebuffers(BANDS, gasFbo, 0)
        for (i in 0 until BANDS) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, gasFbo[i])
            GLES30.glFramebufferTextureLayer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, gasTex, 0, i)
            if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) throw GlFailure("no gas map")
        }
        glow = Target(Gl.texture(1024, 3, "16F")); glowFor = FloatArray(3)
        stale = true
    }

    private fun paint(eye: Eye, look: Look, noise: Tex, pix: Double) {
        if (gasTex == 0) makeGas()
        // rows go where the picture needs them; when that has moved too far the map is laid out again
        val k = max(pix * min(eye.r, FAR_OUT) * 820, 0.5); val a = max(look.discIn * 0.55, 1.0); val b = look.discOut * 1.12
        if (abs(ln(k / max(knee, 1e-6))) > 0.10 || abs(look.spin - spin) > 0.004 || a < lo * 0.999 || b > hi * 1.001 || a > lo * 1.15 || b < hi * 0.87) {
            knee = k; lo = max(a * 0.96, 1.0); hi = b * 1.05; spin = look.spin; stale = true
        }
        for (i in 0 until BANDS) if (abs(look.time - drawn[i]) > 6) stale = true
        val p = programs["gas"].use()
        look.disc(p); p.tex("uNoise", noise); p.f("uPix", pix.toFloat()); p.f("uCamR", min(eye.r, FAR_OUT).toFloat()); rows(p)
        GLES30.glViewport(0, 0, AROUND, ROWS + 2)
        repeat(if (stale) BANDS else 1) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, gasFbo[next]); GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, ONE, 0)
            p.f("uBand", next.toFloat()); Gl.drawQuad(); drawn[next] = look.time; next = (next + 1) % BANDS
        }
        stale = false
    }

    /** The colours of gas at [temps]: here, on the hole's far side, and where the fall comes out. */
    private fun light(look: Look, temps: FloatArray) {
        if (temps.contentEquals(glowFor)) return
        val p = programs["glow"].use(); p.tex("uPlanck", look.planck); p.f("uTemps", temps[0], temps[1], temps[2])
        glow!!.bind(); Gl.drawQuad(); glowFor = temps.copyOf()
    }

    private fun rows(p: Program) { val l = raw(lo); p.f("uGasRows", knee.toFloat(), l.toFloat(), (1 / (raw(hi) - l)).toFloat(), ROWS.toFloat()) }

    /**
     * Draws [name] into [to]. [set] gives a program the scene. [reach] says between which two places gas can be met.
     * Returns false if this phone can't, so the caller can do it the old way.
     */
    fun draw(name: String, to: Target, eye: Eye, look: Look, noise: Tex, gas: Gas, temps: FloatArray, reach: Pair<Double, Double>, set: (Program) -> Unit): Boolean {
        if (!works) return false
        try {
            size(to.w, to.h)
            if (gas == Gas.DISC || gasTex == 0) paint(eye, look, noise, eye.pixelAngle(to.h))
            if (gas == Gas.DISC) light(look, temps)
            fun ready(p: Program): Program { p.use(); set(p); p.f("uGrid", to.w.toFloat(), to.h.toFloat()); p.f("uSeen", reach.first.toFloat(), reach.second.toFloat(), STRICT, STRICT); return p }
            fun marks(p: Program) { for (i in 0..3) p.tex(N[i], nodes!!.color[i]) }
            nodes!!.bind(); ready(programs["$name:n"]); Gl.drawQuad()
            mask!!.bind(); marks(ready(programs["$name:c"])); Gl.drawQuad()
            to.bind(); val p = ready(programs[name]); marks(p); p.tex("uMask", mask!!.color[0])
            if (gas != Gas.PAIR) { p.tex("uGasMap", GLES30.GL_TEXTURE_2D_ARRAY, gasTex); p.tex("uGlow", glow!!.color[0]); rows(p); p.f("uGasAge", (look.time - drawn[0]).toFloat(), (look.time - drawn[1]).toFloat(), (look.time - drawn[2]).toFloat(), (look.time - drawn[3]).toFloat()) }
            Gl.drawQuad()
            return true
        } catch (e: GlFailure) {
            Log.w(TAG, "the quick way isn't possible here: ${e.message}"); works = false; why = e.message ?: ""; Gl.drainErrors("lattice"); return false
        }
    }

    private companion object { const val BANDS = 4; const val ROWS = 510; const val AROUND = 2048; const val STRICT = 0.12f; val ONE = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0); val N = arrayOf("uN0", "uN1", "uN2", "uN3") }
}
