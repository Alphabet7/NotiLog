package com.prabhjot.infall.engine

import android.opengl.GLES30
import android.util.Log
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max

/**
 * Follows light the quick way. Neighbouring rays take almost the same path, so only one in sixteen is worked out from
 * scratch; a check finds where the rest can't be filled in without it showing, and those are followed one by one.
 * The gas is painted once per spot on the disc instead of again for every ray that meets it.
 */
class Lattice(private val programs: Programs) {
    /** Where the glowing gas comes from: the one disc, two holes' worth worked out as it goes, or there isn't any. */
    enum class Gas { DISC, PAIR, NONE }

    /** False on a graphics chip that can't do this; everything then goes the old way. */
    var works = true; private set
    private var nodes: Target? = null
    private var mask: Target? = null
    private var tw = 0; private var th = 0

    // the gas map: four bands of rows, one drawn afresh each frame (2048 rows with their borders: more is not allowed everywhere)
    private var gasTex = 0; private var gasFbo = 0
    private var knee = 0.0; private var lo = 0.0; private var hi = 0.0; private var spin = -9.0
    private val drawn = DoubleArray(BANDS); private var next = 0; private var stale = true

    fun forget() { nodes = null; mask = null; gasTex = 0; gasFbo = 0; stale = true; works = true; tw = 0 }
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
        GLES30.glTexStorage3D(GLES30.GL_TEXTURE_2D_ARRAY, 1, GLES30.GL_RGBA8, AROUND, BANDS * (ROWS + 2), 2)
        Gl.filter(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_LINEAR, GLES30.GL_LINEAR, GLES30.GL_REPEAT)
        val a = IntArray(1); GLES30.glGenFramebuffers(1, a, 0); gasFbo = a[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, gasFbo)
        for (i in 0..1) GLES30.glFramebufferTextureLayer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0 + i, gasTex, 0, i)
        GLES30.glDrawBuffers(2, intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_COLOR_ATTACHMENT0 + 1), 0)
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) throw GlFailure("no gas map")
        stale = true
    }

    private fun paint(eye: Eye, look: Look, noise: Tex, pix: Double) {
        if (gasTex == 0) makeGas()
        // rows go where the picture needs them; when that has moved too far the map is laid out again
        val k = max(pix * eye.r * 820, 0.5); val a = max(look.discIn * 0.55, 1.0); val b = look.discOut * 1.12
        if (abs(ln(k / max(knee, 1e-6))) > 0.10 || abs(look.spin - spin) > 0.004 || a < lo * 0.999 || b > hi * 1.001 || a > lo * 1.15 || b < hi * 0.87) {
            knee = k; lo = max(a * 0.96, 1.0); hi = b * 1.05; spin = look.spin; stale = true
        }
        for (i in 0 until BANDS) if (abs(look.time - drawn[i]) > 6) stale = true
        val p = programs["gas"].use()
        look.disc(p); p.tex("uNoise", noise); p.f("uPix", pix.toFloat()); p.f("uCamR", eye.r.toFloat()); rows(p)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, gasFbo)
        repeat(if (stale) BANDS else 1) {
            GLES30.glViewport(0, next * (ROWS + 2), AROUND, ROWS + 2)
            p.f("uBand", next.toFloat()); Gl.drawQuad(); drawn[next] = look.time; next = (next + 1) % BANDS
        }
        stale = false
    }

    private fun rows(p: Program) { val l = raw(lo); p.f("uGasRows", knee.toFloat(), l.toFloat(), (1 / (raw(hi) - l)).toFloat(), ROWS.toFloat()) }

    /**
     * Draws [name] into [to]. [set] gives a program the scene. [reach] says between which two places gas can be met.
     * Returns false if this phone can't, so the caller can do it the old way.
     */
    fun draw(name: String, to: Target, eye: Eye, look: Look, noise: Tex, gas: Gas, reach: Pair<Double, Double>, set: (Program) -> Unit): Boolean {
        if (!works) return false
        try {
            size(to.w, to.h)
            if (gas == Gas.DISC || gasTex == 0) paint(eye, look, noise, eye.pixelAngle(to.h))
            fun ready(p: Program): Program { p.use(); set(p); p.f("uGrid", to.w.toFloat(), to.h.toFloat()); p.f("uSeen", reach.first.toFloat(), reach.second.toFloat(), STRICT, STRICT); return p }
            fun marks(p: Program) { for (i in 0..3) p.tex(N[i], nodes!!.color[i]) }
            nodes!!.bind(); ready(programs["$name:n"]); Gl.drawQuad()
            mask!!.bind(); marks(ready(programs["$name:c"])); Gl.drawQuad()
            to.bind(); val p = ready(programs[name]); marks(p); p.tex("uMask", mask!!.color[0])
            if (gas != Gas.PAIR) { p.tex("uGasMap", GLES30.GL_TEXTURE_2D_ARRAY, gasTex); rows(p); p.f("uGasAge", (look.time - drawn[0]).toFloat(), (look.time - drawn[1]).toFloat(), (look.time - drawn[2]).toFloat(), (look.time - drawn[3]).toFloat()) }
            Gl.drawQuad()
            return true
        } catch (e: GlFailure) {
            Log.w(TAG, "the quick way isn't possible here: ${e.message}"); works = false; Gl.drainErrors("lattice"); return false
        }
    }

    private companion object { const val BANDS = 4; const val ROWS = 510; const val AROUND = 2048; const val STRICT = 0.12f; val N = arrayOf("uN0", "uN1", "uN2", "uN3") }
}
