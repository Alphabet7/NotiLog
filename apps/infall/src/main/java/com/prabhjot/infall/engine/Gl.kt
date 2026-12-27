package com.prabhjot.infall.engine

import android.content.res.AssetManager
import android.opengl.GLES20
import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

const val TAG = "Infall"

class GlFailure(message: String) : RuntimeException(message)

/** Loads the GLSL files in assets/shaders, resolving #include lines. */
class ShaderSource(private val assets: AssetManager) {
    private val cache = HashMap<String, String>()

    @Synchronized
    private fun text(name: String): String = cache.getOrPut(name) {
        val body = assets.open("shaders/$name").bufferedReader().use { it.readText() }
        body.lineSequence().joinToString("\n") { line ->
            if (line.startsWith("#include \"")) text(line.substringAfter('"').substringBefore('"')) else line
        }
    }

    fun build(name: String, defs: String = "", ext: String = ""): String = buildString {
        append("#version 300 es\n")
        append(ext)
        append("precision highp float;\nprecision highp int;\nprecision highp sampler2D;\nprecision highp samplerCube;\nprecision highp sampler2DArray;\n")
        append(defs)
        append(text(name))
    }
}

/** A linked GL program with cached uniform locations and automatic texture units. */
class Program(val label: String, vs: String, fs: String) {
    val id: Int = GLES30.glCreateProgram()
    private val locations = HashMap<String, Int>()
    private var unit = 0

    init {
        val v = compile(GLES30.GL_VERTEX_SHADER, vs)
        val f = compile(GLES30.GL_FRAGMENT_SHADER, fs)
        GLES30.glAttachShader(id, v)
        GLES30.glAttachShader(id, f)
        GLES30.glLinkProgram(id)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) throw GlFailure("$label didn't link: ${GLES30.glGetProgramInfoLog(id)}")
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(s)
            Log.e(TAG, "$label: $log")
            throw GlFailure("$label didn't compile: $log")
        }
        return s
    }

    fun use(): Program { GLES30.glUseProgram(id); unit = 0; return this }

    private fun loc(name: String) = locations.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }

    fun i(name: String, x: Int) { val l = loc(name); if (l >= 0) GLES30.glUniform1i(l, x) }
    fun f(name: String, x: Float) { val l = loc(name); if (l >= 0) GLES30.glUniform1f(l, x) }
    fun f(name: String, x: Float, y: Float) { val l = loc(name); if (l >= 0) GLES30.glUniform2f(l, x, y) }
    fun f(name: String, x: Float, y: Float, z: Float) { val l = loc(name); if (l >= 0) GLES30.glUniform3f(l, x, y, z) }
    fun f(name: String, x: Float, y: Float, z: Float, w: Float) { val l = loc(name); if (l >= 0) GLES30.glUniform4f(l, x, y, z, w) }
    fun v(name: String, a: V3) = f(name, a.x.toFloat(), a.y.toFloat(), a.z.toFloat())
    fun m3(name: String, m: FloatArray, count: Int = 1) { val l = loc(name); if (l >= 0) GLES30.glUniformMatrix3fv(l, count, false, m, 0) }
    fun v4(name: String, a: FloatArray, count: Int) { val l = loc(name); if (l >= 0) GLES30.glUniform4fv(l, count, a, 0) }

    fun tex(name: String, target: Int, texture: Int) {
        val l = loc(name)
        if (l < 0) return
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(target, texture)
        GLES30.glUniform1i(l, unit)
        unit++
    }
    fun tex(name: String, t: Tex) = tex(name, t.target, t.id)
}

class Tex(val target: Int, val id: Int, val w: Int, val h: Int) {
    fun delete() = GLES30.glDeleteTextures(1, intArrayOf(id), 0)
}

/** One or more colour textures to draw into, with an optional depth buffer. */
class Target(vararg val color: Tex, depth: Boolean = false) {
    val fbo: Int
    private var rb = 0
    val w get() = color[0].w
    val h get() = color[0].h

    init {
        val a = IntArray(1)
        GLES30.glGenFramebuffers(1, a, 0)
        fbo = a[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        color.forEachIndexed { i, t ->
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0 + i, t.target, t.id, 0)
        }
        if (depth) {
            GLES30.glGenRenderbuffers(1, a, 0)
            rb = a[0]
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, rb)
            GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, w, h)
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, rb)
        }
        GLES30.glDrawBuffers(color.size, IntArray(color.size) { GLES30.GL_COLOR_ATTACHMENT0 + it }, 0)
        val s = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        if (s != GLES30.GL_FRAMEBUFFER_COMPLETE) throw GlFailure("This GPU can't draw into the picture format Infall needs (0x${s.toString(16)})")
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or if (depth) GLES30.GL_DEPTH_BUFFER_BIT else 0)
    }

    private val all = IntArray(color.size) { GLES30.GL_COLOR_ATTACHMENT0 + it }

    /** Starts drawing into this. Unless [keep] is set the old contents are dropped, which spares phone GPUs from reloading them. */
    fun bind(keep: Boolean = false) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glViewport(0, 0, w, h)
        if (!keep) GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, all.size, all, 0)
    }

    fun delete(textures: Boolean = true) {
        GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        if (rb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(rb), 0)
        if (textures) color.forEach { it.delete() }
    }
}

object Gl {
    private val tri: FloatBuffer = floats(-1f, -1f, 3f, -1f, -1f, 3f)
    const val QUAD_VS = "#version 300 es\nlayout(location=0) in vec2 aPos; out vec2 vUv;\nvoid main() { vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }\n"

    fun floats(vararg v: Float): FloatBuffer =
        ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(v).apply { position(0) }

    fun bytes(b: ByteArray): ByteBuffer = ByteBuffer.allocateDirect(b.size).order(ByteOrder.nativeOrder()).put(b).apply { position(0) }

    fun newTexture(): Int { val a = IntArray(1); GLES30.glGenTextures(1, a, 0); return a[0] }

    fun filter(target: Int, min: Int, mag: Int, wrapS: Int = GLES30.GL_CLAMP_TO_EDGE, wrapT: Int = GLES30.GL_CLAMP_TO_EDGE) {
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MIN_FILTER, min)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MAG_FILTER, mag)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_S, wrapS)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_T, wrapT)
    }

    /** kind: "16F" (HDR colour), "32F" (exact, unfiltered), "8" (plain) */
    fun texture(w: Int, h: Int, kind: String, linear: Boolean = true, data: java.nio.Buffer? = null, wrapS: Int = GLES30.GL_CLAMP_TO_EDGE, wrapT: Int = GLES30.GL_CLAMP_TO_EDGE): Tex {
        val id = newTexture()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        val (internal, type) = when (kind) {
            "16F" -> GLES30.GL_RGBA16F to (if (data is FloatBuffer) GLES30.GL_FLOAT else GLES30.GL_HALF_FLOAT)
            "32F" -> GLES30.GL_RGBA32F to GLES30.GL_FLOAT
            else -> GLES30.GL_RGBA8 to GLES30.GL_UNSIGNED_BYTE
        }
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, internal, w, h, 0, GLES30.GL_RGBA, type, data)
        val f = if (linear) GLES30.GL_LINEAR else GLES30.GL_NEAREST
        filter(GLES30.GL_TEXTURE_2D, f, f, wrapS, wrapT)
        return Tex(GLES30.GL_TEXTURE_2D, id, w, h)
    }

    fun drawQuad() {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, tri)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glDisableVertexAttribArray(0)
    }

    /** Holds this thread until everything asked of the graphics chip so far is done. */
    fun waitForGpu() {
        val f = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        if (f == 0L) { GLES30.glFinish(); return }
        GLES30.glClientWaitSync(f, GLES30.GL_SYNC_FLUSH_COMMANDS_BIT, 2_000_000_000L); GLES30.glDeleteSync(f)
    }

    fun has(extension: String): Boolean {
        val n = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_NUM_EXTENSIONS, n, 0)
        for (i in 0 until n[0]) if (GLES30.glGetStringi(GLES30.GL_EXTENSIONS, i) == extension) return true
        return false
    }

    fun drainErrors(where: String) {
        var e = GLES20.glGetError(); var n = 0
        while (e != 0 && n++ < 8) { Log.w(TAG, "GL error 0x${e.toString(16)} after $where"); e = GLES20.glGetError() }
    }
}
