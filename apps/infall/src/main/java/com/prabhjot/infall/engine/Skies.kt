package com.prabhjot.infall.engine

import android.opengl.GLES30

/**
 * The skies of the other universes, and the surfaces of the worlds in them. Painted by the GPU, a sixth at a time
 * between frames, while you're still falling towards them.
 */
class Skies(private val programs: Programs) {
    private class Sheet(val id: Int, val size: Int) { var faces = 0; var used = 0L; val ready get() = faces >= 6 }
    private val skies = HashMap<Universe, Sheet>(); private val maps = HashMap<Universe, Sheet>()
    private var tick = 0L

    fun forget() { skies.clear(); maps.clear() }
    fun warm() = programs.isReady("cosmos") && programs.isReady("world")

    private fun sheet(store: HashMap<Universe, Sheet>, u: Universe, size: Int, keep: Int): Sheet {
        tick++
        store[u]?.let { it.used = tick; return it }
        // take over the one that hasn't been looked at for longest
        val old = if (store.size >= keep) store.minByOrNull { it.value.used } else null
        val id = if (old != null) { store.remove(old.key); old.value.id } else Gl.newTexture().also { t ->
            GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, t)
            for (i in 0..5) GLES30.glTexImage2D(GLES30.GL_TEXTURE_CUBE_MAP_POSITIVE_X + i, 0, GLES30.GL_RGBA8, size, size, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        }
        return Sheet(id, size).also { it.used = tick; store[u] = it }
    }

    private fun face(s: Sheet, set: (Program) -> Unit, name: String) {
        val f = IntArray(1); GLES30.glGenFramebuffers(1, f, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, f[0]); GLES30.glViewport(0, 0, s.size, s.size)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_CUBE_MAP_POSITIVE_X + s.faces, s.id, 0)
        val p = programs[name].use(); p.f("uFace", s.faces.toFloat()); set(p); Gl.drawQuad(); s.faces++
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glDeleteFramebuffers(1, f, 0)
        if (s.ready) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, s.id); GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_CUBE_MAP)
            Gl.filter(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_LINEAR_MIPMAP_LINEAR, GLES30.GL_LINEAR)
        }
    }
    private fun paintSky(u: Universe, s: Sheet) = face(s, { p -> p.i("uKind", u.sky); p.v("uSeed", u.at); p.v("uAxis", u.axis); p.v("uC0", u.c[0]); p.v("uC1", u.c[1]); p.v("uC2", u.c[2]); p.v("uC3", u.c[3]) }, "cosmos")
    private fun paintMap(u: Universe, s: Sheet) = face(s, { p -> p.i("uKind", maxOf(u.world, 0)); p.v("uSeed", u.at) }, "world")

    /** Paints one more piece of whatever will be needed first. */
    fun prepare(worlds: Array<Universe>) {
        if (!warm()) return
        for (u in worlds) if (!u.home) { val s = sheet(skies, u, SKY, 5); if (!s.ready) { paintSky(u, s); return } }
        for (u in worlds) if (u.world >= 0) { val s = sheet(maps, u, MAP, 3); if (!s.ready) { paintMap(u, s); return } }
    }
    /** The finished texture; paints what's missing right now if it must. */
    fun sky(u: Universe): Int { val s = sheet(skies, u, SKY, 5); while (!s.ready) paintSky(u, s); return s.id }
    fun map(u: Universe): Int { val s = sheet(maps, u, MAP, 3); while (!s.ready) paintMap(u, s); return s.id }

    companion object { private const val SKY = 768; private const val MAP = 1024 }
}
