package com.prabhjot.infall.engine

import android.opengl.GLES30
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** What the feeding is doing right now, for sound, haptics and the disc's brightness. */
class FeedState {
    @Volatile var tearing = 0f        // 0..1 how violently something is being pulled apart
    @Volatile var flare = 0f          // 0.. extra light from fresh matter
    @Volatile var closest = 99f       // distance of the nearest intact object
    @Volatile var swallowed = 0       // counts objects that crossed the horizon or fully broke up
}

/**
 * Objects and their debris. Each object's centre is followed here on its relativistic orbit; its 16,384
 * points live on the GPU (sim.frag) and leave it one by one when the tide wins.
 */
class Feeder(private val gl: Programs) {
    private class Body(val kind: Morsel, var x: V3, var v: V3, var turn: M3, val spin: V3, val size: Double) {
        var mode = 1f; var age = 0.0; var grow = 0.05
    }

    private val bodies = arrayOfNulls<Body>(4)
    private val since = DoubleArray(4) { 1e9 }
    private lateinit var state: Array<Target>
    private lateinit var memory: Array<Target>
    private lateinit var shape: Tex
    private lateinit var skin: Tex
    private lateinit var norm: Tex
    private var vao = 0
    private var cur = 0
    private var fcur = 0
    private var quiet = 1e9          // time since anything was alive
    private var shards = false
    val out = FeedState()
    val fieldTex: Tex get() = memory[fcur].color[0]
    val active get() = quiet < 500.0
    var supported = true; private set

    private val c = FloatArray(16); private val v = FloatArray(16); private val r = FloatArray(36); private val s = FloatArray(16)

    fun create() {
        val a = IntArray(1); GLES30.glGenVertexArrays(1, a, 0); vao = a[0]
        memory = Array(2) { Target(Gl.texture(512, 128, "16F", wrapS = GLES30.GL_REPEAT)) }
        supported = try {
            state = Array(2) { Target(Gl.texture(256, 256, "32F", false), Gl.texture(256, 256, "32F", false)) }
            true
        } catch (e: GlFailure) { false }
        shape = Gl.texture(256, 256, "32F", false); skin = Gl.texture(256, 256, "8", false); norm = Gl.texture(256, 256, "8", false)
        for (i in bodies.indices) { bodies[i] = null; since[i] = 1e9 }
        quiet = 1e9; cur = 0; fcur = 0
    }

    fun launch(kind: Morsel, x: V3, vel: V3) {
        if (!supported) return
        // the slot that has been free longest
        val slot = bodies.indices.filter { !(shards && it == 3) }.maxByOrNull { if (bodies[it] != null && bodies[it]!!.mode > 0f) -1.0 else since[it] } ?: return
        val cl = Shapes.cloud(kind)
        val row = slot * 64
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shape.id)
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, row, 256, 64, GLES30.GL_RGBA, GLES30.GL_FLOAT, Gl.floats(*cl.shape))
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, skin.id)
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, row, 256, 64, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, Gl.bytes(cl.skin))
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, norm.id)
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, row, 256, 64, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, Gl.bytes(cl.norm))
        val axis = V3(0.3, 0.5 - slot * 0.25, 0.8).unit()
        // stand things the right way up relative to the direction they fly
        val f = vel.unit(); val side = (V3.Z cross f).unit(); val up = f cross side
        val sp = vel.len.coerceAtMost(0.6)
        bodies[slot] = Body(kind, x, f * sp, M3(f, side, up), axis * kind.spin, kind.size)
        since[slot] = 0.0; quiet = 0.0
    }

    fun clear() { for (i in bodies.indices) bodies[i]?.mode = 0f }

    private fun pull(x: V3, v: V3): V3 { val r = x.len; val l = x cross v; return x * (-(1 + 3 * (l dot l) / (r * r)) / (r * r * r)) }

    /** Advances everything by [dt] (units of the hole's mass). */
    fun step(dt: Double, spin: Double, discOut: Double, devour: Double, envR: Double) {
        var tear = 0.0; var closest = 99.0
        shards = devour > 0.0 && devour < 1.0
        for (i in 0..3) {
            since[i] += dt
            val b = bodies[i]
            if (b != null && b.mode > 0f) {
                val n = max(1, ceil(dt / 0.25).toInt()); val h = dt / n
                for (k in 0 until n) {
                    b.v += pull(b.x, b.v) * h; b.x += b.v * h
                    if (b.x.len < 2.1) { b.mode = 0f; out.swallowed++; break }
                }
                b.age += dt; b.grow = min(1.0, b.grow + dt * 0.12)
                b.turn = (M3.rot(b.spin, b.spin.len * dt) * b.turn).ortho()
                val rr = b.x.len; val tide = (b.kind.tide / rr).pow(3)
                if (tide > 0.5) tear = max(tear, smooth(0.5, 1.3, tide) * (1 - smooth(2.6, 6.0, tide)) * b.kind.mass)
                closest = min(closest, rr)
                if (rr > 130 || tide > 14) b.mode = 0f
                quiet = 0.0
            }
            val m = b?.mode ?: 0f; val x = b?.x ?: V3(99.0, 0.0, 0.0); val vel = b?.v ?: V3.ZERO
            val tide = if (b != null) (b.kind.tide / max(x.len, 1.0)).pow(3) else 0.0
            c[i * 4] = x.x.toFloat(); c[i * 4 + 1] = x.y.toFloat(); c[i * 4 + 2] = x.z.toFloat(); c[i * 4 + 3] = tide.toFloat()
            v[i * 4] = vel.x.toFloat(); v[i * 4 + 1] = vel.y.toFloat(); v[i * 4 + 2] = vel.z.toFloat(); v[i * 4 + 3] = ((b?.size ?: 1.0) * (b?.grow ?: 1.0)).toFloat()
            (b?.turn ?: M3.I).gl().copyInto(r, i * 9)
            val w = b?.let { it.spin } ?: V3.ZERO
            s[i * 4] = w.x.toFloat(); s[i * 4 + 1] = w.y.toFloat(); s[i * 4 + 2] = w.z.toFloat(); s[i * 4 + 3] = m
        }
        if (shards) { s[15] = 3f; quiet = 0.0; tear = max(tear, 0.55) }
        quiet += dt
        // matter reaches the inner disc some time after it is torn off
        val feedNow = bodies.indices.sumOf { i -> val b = bodies[i]; if (b == null) 0.0 else b.kind.mass * smooth(30.0, 90.0, since[i]) * (1 - smooth(150.0, 420.0, since[i])) }
        out.flare += ((feedNow + if (shards) 1.2 else 0.0).toFloat() - out.flare) * ease(0.03, dt).toFloat()
        out.tearing = tear.toFloat(); out.closest = closest.toFloat()

        if (active && supported) {
            val p = gl["sim"].use()
            state[1 - cur].bind()
            p.tex("uPos", state[cur].color[0]); p.tex("uVel", state[cur].color[1]); p.tex("uShape", shape)
            p.v4("uC", c, 4); p.v4("uV", v, 4); p.v4("uSpin4", s, 4); p.m3("uR", r, 4)
            p.f("uDt", dt.toFloat()); p.f("uSpin", spin.toFloat()); p.f("uDiscOut", discOut.toFloat()); p.f("uIsco", Kerr.isco(spin).toFloat())
            p.f("uFront", devour.toFloat()); p.f("uEnvR", envR.toFloat()); p.f("uSeed", (since.sum() % 97.0).toFloat())
            Gl.drawQuad()
            cur = 1 - cur
            for (b in bodies) if (b != null && b.mode == 1f) b.mode = 2f
        }
        if (active || out.flare > 0.01f) {
            val p = gl["field"].use()
            memory[1 - fcur].bind()
            p.tex("uField", memory[fcur].color[0]); p.f("uDt", dt.toFloat()); p.f("uSpin", spin.toFloat())
            Gl.drawQuad()
            fcur = 1 - fcur
            if (active && supported) {
                val q = gl["splat"].use()
                q.tex("uPos", state[cur].color[0]); q.tex("uVel", state[cur].color[1]); q.f("uDiscOut", discOut.toFloat()); q.f("uDt", dt.toFloat())
                GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
                GLES30.glBindVertexArray(vao); GLES30.glDrawArrays(GLES30.GL_POINTS, 0, 65536); GLES30.glBindVertexArray(0)
                GLES30.glDisable(GLES30.GL_BLEND)
            }
        }
    }

    /** Draws objects and debris over the traced picture that is currently bound (needs a depth buffer). */
    fun draw(e: Eye, look: Look, viewH: Int, pano: Int, toWorld: M3, ambient: Float) {
        if (!active || !supported) return
        val p = gl["debris"].use()
        p.tex("uPos", state[cur].color[0]); p.tex("uVel", state[cur].color[1]); p.tex("uSkin", skin); p.tex("uNorm", norm); p.tex("uPlanck", look.planck)
        p.tex("uPano", GLES30.GL_TEXTURE_CUBE_MAP, pano)
        p.v("uCam", e.pos); p.m3("uToWorld", toWorld.gl())
        val side = V3.Z cross e.pos
        p.v("uShiftDir", if (side.len > 1e-3) side.unit() * (1.5 * look.spin) else V3.ZERO)
        p.v("uRight", e.right); p.v("uUp", e.up); p.v("uFwd", e.fwd)
        p.f("uProj", e.projX.toFloat(), e.projY.toFloat(), e.offX.toFloat(), e.offY.toFloat())
        p.v4("uV", v, 4); p.m3("uR", r, 4)
        p.f("uViewH", viewH.toFloat()); p.f("uDiscIn", look.discIn.toFloat()); p.f("uDiscOut", look.discOut.toFloat())
        p.f("uTemp", look.temp.toFloat()); p.f("uLight", 6f); p.f("uSolidGain", ambient); p.f("uShards", if (shards) 1f else 0f)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFuncSeparate(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA, GLES30.GL_ZERO, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST); GLES30.glDepthFunc(GLES30.GL_LESS); GLES30.glDepthMask(true)
        GLES30.glClearDepthf(1f); GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glBindVertexArray(vao)
        p.i("uSolid", 1); GLES30.glDrawArraysInstanced(GLES30.GL_POINTS, 0, 65536, 2)
        GLES30.glDepthMask(false)
        p.i("uSolid", 0); GLES30.glDrawArraysInstanced(GLES30.GL_POINTS, 0, 65536, 2)
        GLES30.glDepthMask(true)
        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST); GLES30.glDisable(GLES30.GL_BLEND)
    }

    /** A throw that will end in a good show: a grazing orbit whose closest point is inside the tide. */
    fun aim(from: V3, away: V3, kind: Morsel): V3 {
        val r = from.len; val inward = -from.unit(); val t = (away - inward * (away dot inward)).unit()
        val peri = kind.tide * 0.42
        // parabolic orbit: angular momentum for that closest approach, relativistic correction by hand
        val l = sqrt(2 * peri) * (1 + 1.6 / peri); val vt = l / r; val v2 = max(2 / r + 0.004, vt * vt * 1.05)
        return inward * sqrt(max(v2 - vt * vt, 0.0004)) + t * vt
    }

    fun nearHole(d: Double) = bodies.any { it != null && it.mode > 0f && abs(it.x.len) < d }
}
