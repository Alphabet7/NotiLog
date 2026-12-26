package com.prabhjot.infall.sense

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import com.prabhjot.infall.engine.Gl
import com.prabhjot.infall.engine.Program
import com.prabhjot.infall.engine.TAG
import com.prabhjot.infall.engine.Target
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Films the picture alone, without buttons or words, together with the sound the app is making, straight into the
 * phone's own video encoder. The film lands in the gallery, in a folder of its own.
 */
class Recorder(private val context: Context, private val done: (Uri?) -> Unit) {
    @Volatile var on = false; private set
    private val lock = Any(); private val ear = Any()
    private var video: MediaCodec? = null; private var audio: MediaCodec? = null; private var input: Surface? = null
    private var vw = 0; private var vh = 0; private var sw = 0; private var sh = 0
    private var base = 0L; private var lastPts = -1L; private var heard = 0L; private var heardFrom = -1L
    @Volatile private var stopping = false
    val seconds get() = if (on) (System.nanoTime() - base) / 1e9 else 0.0

    // --- started and ended from the main thread --------------------------------------------------

    fun begin(w: Int, h: Int): Boolean {
        if (on || w < 16 || h < 16) return false
        return try {
            val k = min(1.0, 1080.0 / min(w, h)); vw = (w * k / 2).toInt() * 2; vh = (h * k / 2).toInt() * 2; sw = w; sh = h
            val vf = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, vw, vh).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, (vw * vh * 9.0).toInt().coerceIn(6_000_000, 26_000_000)); setInteger(MediaFormat.KEY_FRAME_RATE, 60); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709); setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED); setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
            val v = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC); video = v
            v.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); input = v.createInputSurface(); v.start()
            val af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply { setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, 192_000); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384) }
            audio = try { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).also { it.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); it.start() } } catch (e: Exception) { Log.w(TAG, "film without sound: ${e.message}"); null }
            base = System.nanoTime(); lastPts = -1; heard = 0; heardFrom = -1; stopping = false; on = true
            Thread({ write() }, "infall-film").start()
            true
        } catch (e: Exception) { Log.w(TAG, "film: ${e.message}"); drop(); false }
    }
    fun end() { synchronized(lock) { if (!on) return; on = false; stopping = true; freeGl(); try { video?.signalEndOfInputStream() } catch (_: Exception) { } } }

    // --- picture: called on the drawing thread, right after the screen has been drawn -------------

    private var display: EGLDisplay? = null; private var glass: EGLSurface? = null; private var ctx: EGLContext? = null
    private var copy: Target? = null; private var copyFloat = false; private var paint: Program? = null; private var vao = 0; private var vbo = 0

    fun frame(w: Int, h: Int, linear: Boolean) = synchronized(lock) {
        if (!on) return@synchronized
        if (w != sw || h != sh) { end(); return@synchronized }          // turned round: the film ends here
        val d = EGL14.eglGetCurrentDisplay(); val mine = EGL14.eglGetCurrentContext(); val draw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW); val read = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        try {
            if (glass == null && !open(d, mine)) { Log.w(TAG, "film: no surface"); end(); return@synchronized }
            val t = copy?.takeIf { it.w == vw && it.h == vh && copyFloat == linear } ?: Target(Gl.texture(vw, vh, if (linear) "16F" else "8")).also { copy?.delete(); copy = it; copyFloat = linear }
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, 0); GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, t.fbo)
            GLES30.glBlitFramebuffer(0, 0, w, h, 0, 0, vw, vh, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_LINEAR)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0); GLES30.glFlush()
            if (!EGL14.eglMakeCurrent(d, glass, glass, ctx)) { end(); return@synchronized }
            val p = paint ?: Program("film", VERT, FRAG).also { paint = it }; if (vao == 0) quad()
            GLES30.glViewport(0, 0, vw, vh); p.use(); p.tex("uPic", t.color[0]); p.f("uLinear", if (linear) 1f else 0f)
            GLES30.glBindVertexArray(vao); GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3); GLES30.glBindVertexArray(0)
            val pts = maxOf(System.nanoTime() - base, lastPts + 1_000_000); lastPts = pts
            EGLExt.eglPresentationTimeANDROID(d, glass, pts); EGL14.eglSwapBuffers(d, glass)
        } catch (e: Exception) { Log.w(TAG, "film: ${e.message}"); end() } finally { EGL14.eglMakeCurrent(d, draw, read, mine) }
        Unit
    }

    private fun open(d: EGLDisplay, share: EGLContext): Boolean {
        val c = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        EGL14.eglChooseConfig(d, intArrayOf(EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, RECORDABLE, 1, EGL14.EGL_NONE), 0, c, 0, 1, n, 0)
        if (n[0] == 0) return false
        val x = EGL14.eglCreateContext(d, c[0], share, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        if (x == null || x == EGL14.EGL_NO_CONTEXT) return false
        val s = EGL14.eglCreateWindowSurface(d, c[0], input, intArrayOf(EGL14.EGL_NONE), 0)
        if (s == null || s == EGL14.EGL_NO_SURFACE) { EGL14.eglDestroyContext(d, x); return false }
        display = d; ctx = x; glass = s; vao = 0; return true
    }
    private fun quad() {
        // vertex arrays belong to one context, so this one needs its own
        val a = IntArray(1); GLES30.glGenVertexArrays(1, a, 0); vao = a[0]; GLES30.glGenBuffers(1, a, 0); vbo = a[0]
        GLES30.glBindVertexArray(vao); GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 24, Gl.floats(-1f, -1f, 3f, -1f, -1f, 3f), GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0); GLES30.glBindVertexArray(0); GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }
    private fun freeGl() {
        val d = display ?: return
        glass?.let { EGL14.eglDestroySurface(d, it) }; ctx?.let { EGL14.eglDestroyContext(d, it) }; glass = null; ctx = null; display = null
    }
    /** The graphics context is a new one: nothing made before is left. */
    fun forget() = synchronized(lock) { end(); copy = null; paint = null }

    // --- sound: called on the sound thread with every block it plays ------------------------------

    fun hear(b: FloatArray) = synchronized(ear) {
        val a = audio
        if (!on || a == null) return@synchronized
        try {
            if (heardFrom < 0) heardFrom = (System.nanoTime() - base) / 1000
            val i = a.dequeueInputBuffer(0)
            if (i >= 0) {
                val o = a.getInputBuffer(i)!!; o.clear(); o.order(ByteOrder.nativeOrder()); val s = o.asShortBuffer(); for (x in b) s.put((x.coerceIn(-1f, 1f) * 32767).toInt().toShort())
                a.queueInputBuffer(i, 0, b.size * 2, heardFrom + heard * 1_000_000 / RATE, 0)
            }
            heard += b.size / 2
        } catch (_: Exception) { }
        Unit
    }

    // --- writing the file ------------------------------------------------------------------------

    private class Piece(val track: Int, val data: ByteBuffer, val info: MediaCodec.BufferInfo)

    private fun write() {
        val v = video!!; val a = audio; val r = context.contentResolver
        var uri: Uri? = null; var ok = false; var mux: MediaMuxer? = null
        try {
            val name = "Infall " + java.text.SimpleDateFormat("yyyy-MM-dd HH.mm.ss", java.util.Locale.US).format(java.util.Date()) + ".mp4"
            uri = r.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, name); put(MediaStore.Video.Media.MIME_TYPE, "video/mp4"); put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Infall"); put(MediaStore.Video.Media.IS_PENDING, 1) })
            r.openFileDescriptor(uri!!, "rw")!!.use { fd ->
                val m = MediaMuxer(fd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); mux = m
                val info = MediaCodec.BufferInfo(); val wait = ArrayList<Piece>(); var vf: MediaFormat? = null; var af: MediaFormat? = null
                var vt = -1; var at = -1; var rolling = false; var vEnd = false; var aEnd = a == null; var toldEnd = false; var since = 0L; var count = 0
                fun put(video: Boolean, data: ByteBuffer, i: MediaCodec.BufferInfo) {
                    if (rolling) { val t = if (video) vt else at; if (t >= 0) { m.writeSampleData(t, data, i); if (video) count++ } }
                    else { val c = ByteBuffer.allocate(i.size); data.position(i.offset); data.limit(i.offset + i.size); c.put(data); c.flip(); wait.add(Piece(if (video) 0 else 1, c, MediaCodec.BufferInfo().apply { set(0, i.size, i.presentationTimeUs, i.flags) })) }
                }
                fun drain(c: MediaCodec, video: Boolean, us: Long): Boolean {
                    while (true) {
                        val i = c.dequeueOutputBuffer(info, us)
                        if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { if (video) vf = c.outputFormat else af = c.outputFormat; continue }
                        if (i < 0) return false
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) put(video, c.getOutputBuffer(i)!!, info)
                        c.releaseOutputBuffer(i, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
                    }
                }
                val t0 = System.nanoTime(); var stopAt = 0L
                while (!vEnd || !aEnd) {
                    if (!vEnd) vEnd = drain(v, true, 8000)
                    if (!aEnd) aEnd = drain(a!!, false, 0)
                    if (stopping && !toldEnd && a != null) synchronized(ear) { val i = a.dequeueInputBuffer(5000); if (i >= 0) { a.queueInputBuffer(i, 0, 0, maxOf(heardFrom, 0) + heard * 1_000_000 / RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM); toldEnd = true } }
                    if (stopping) { if (stopAt == 0L) stopAt = System.nanoTime(); if (System.nanoTime() - stopAt > 4_000_000_000L) break }
                    if (!rolling && vf != null && since == 0L) since = System.nanoTime()
                    if (!rolling && vf != null && (af != null || a == null || stopping || System.nanoTime() - since > 1_500_000_000L)) {
                        vt = m.addTrack(vf!!); af?.let { at = m.addTrack(it) }; m.start(); rolling = true
                        for (p in wait) put(p.track == 0, p.data, p.info); wait.clear()
                    }
                    if (vf == null && !stopping && System.nanoTime() - t0 > 20_000_000_000L) break
                }
                if (rolling) { m.stop(); ok = count > 2 }
            }
        } catch (e: Exception) { Log.w(TAG, "film: ${e.message}", e); ok = false }
        try { mux?.release() } catch (_: Exception) { }
        synchronized(lock) { on = false; freeGl(); drop() }
        if (uri != null) try { if (ok) r.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null) else r.delete(uri, null, null) } catch (e: Exception) { Log.w(TAG, "film: ${e.message}"); ok = false }
        Log.i(TAG, "film ${if (ok) "saved" else "failed"} ${vw}x$vh")
        done(if (ok) uri else null)
    }
    private fun drop() = synchronized(ear) {
        for (c in listOf(video, audio)) try { c?.stop() } catch (_: Exception) { } finally { try { c?.release() } catch (_: Exception) { } }
        input?.release(); video = null; audio = null; input = null
    }

    private companion object {
        const val RATE = 48000; const val RECORDABLE = 0x3142
        const val VERT = "#version 300 es\nlayout(location=0) in vec2 aPos; out vec2 vUv; void main(){ vUv = aPos*0.5+0.5; gl_Position = vec4(aPos, 0.0, 1.0); }"
        const val FRAG = "#version 300 es\nprecision highp float; in vec2 vUv; out vec4 o; uniform sampler2D uPic; uniform float uLinear;\nvoid main(){ vec3 c = texture(uPic, vUv).rgb; if (uLinear > 0.5) { c = clamp(c / (1.0 + max(max(c.r, max(c.g, c.b)) - 1.0, 0.0)), 0.0, 1.0); c = mix(12.92*c, 1.055*pow(max(c, 1e-5), vec3(1.0/2.4)) - 0.055, step(0.0031308, c)); } o = vec4(c, 1.0); }"
    }
}
