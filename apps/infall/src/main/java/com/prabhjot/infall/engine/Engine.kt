package com.prabhjot.infall.engine

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.SystemClock
import android.util.Log
import com.prabhjot.infall.R
import com.prabhjot.infall.room.RoomFrame
import com.prabhjot.infall.room.RoomSource
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

enum class Place { SPACE, GLASS, ROOM }

/** Where the viewer's eye is relative to the middle of the screen, in metres (x right, y up, z out). */
class EyeSpot { @Volatile var x = 0.0; @Volatile var y = 0.0; @Volatile var z = 0.36; @Volatile var seen = false }

/** Draws the whole experience. Everything here runs on the GL thread unless it says otherwise. */
class Engine(private val assets: AssetManager, val controls: Controls, val stats: Stats) : GLSurfaceView.Renderer {
    private val programs = Programs(ShaderSource(assets))
    private val quality = Quality(stats)
    val lattice = Lattice(programs)
    /** Old way against new way, timed on this very phone. */
    val race = Race()
    /** Follow every ray from scratch, the way it used to be. */
    @Volatile var oldWay = false
    val feeder = Feeder(programs)
    val look = Look()
    val ride = Flight()
    val hover = Hover()
    val crash = Crash()
    /** The one meant to frighten. */
    val descent = Descent()
    /** The one in your room that only moves when you aren't looking. */
    val stalk = Stalk()
    /** Something is going on that the usual controls would spoil. */
    val busy get() = ride.on || hover.on || crash.on || door.on || descent.on || stalk.on
    val door = Door()
    private val skies = Skies(programs)
    val eyeSpot = EyeSpot()

    // --- set from the main thread ---
    @Volatile var place = Place.SPACE
    @Volatile var room: RoomSource? = null
    @Volatile var tiltX = 0.0; @Volatile var tiltY = 0.0
    @Volatile var halfWidth = 0.036; @Volatile var halfHeight = 0.08
    @Volatile var hdrSurface = false
    @Volatile var headroom = 1f
    /** The most frames a second worth drawing: what the screen can show, or less to save power. */
    @Volatile var mostFps = 60.0
    /** What it is aiming for right now. */
    val targetFps get() = quality.target
    @Volatile var fixedScale: Float? = null
    @Volatile var heat = 0
    /** How close the phone is to slowing itself down, 0 cool .. 1 there. */
    var warmth: Float get() = quality.warmth; set(v) { quality.warmth = v }

    // --- read by the main thread ---
    @Volatile var holeX = 0.5f; @Volatile var holeY = 0.5f; @Volatile var holeR = 0.1f
    @Volatile var firstFrame = false
    /** The spin axis as it appears on screen (x right, y up). */
    @Volatile var axisX = 0f; @Volatile var axisY = 1f
    @Volatile var roomTracking = false; @Volatile var roomSeen = 0f
    @Volatile var devour = 0f
    /** Room: where to turn to find the hole. 0 in view, 1 right, 2 left, 3 up, 4 down, 5 behind. */
    @Volatile var lookFor = 0
    /** For tests: which way the phone points and where the hole is from there, degrees. */
    val bearings: String get() {
        val back = roomFrame.axes.c; val h = (hole ?: V3.ZERO) - roomFrame.pos
        return "phone=${yaw(-back)} hole=${yaw(h)} epoch=$epoch tracking=${roomFrame.tracking}"
    }
    private fun yaw(v: V3): Int = Math.toDegrees(kotlin.math.atan2(v.x, v.z)).toInt()
    /** Every finished picture, still on the drawing thread: size and whether its colours are linear. */
    @Volatile var onPicture: ((Int, Int, Boolean) -> Unit)? = null
    @Volatile var onNewContext: () -> Unit = {}
    var onProblem: (String) -> Unit = {}
    var onWalkedIn: () -> Unit = {}
    /** The room's tracker gave up; the app should fall back to another one. */
    var onRoomTrouble: (RoomSource) -> Unit = {}
    /** Wallpaper only: how far away to hold the hole. 0 = the person decides. */
    @Volatile var backdrop = 0.0
    /** Longest time step, seconds. Slow machines take bigger steps in tests. */
    @Volatile var maxStep = 0.05
    /** When set, every frame advances by exactly this much, so a slow machine can still record smooth video. */
    @Volatile var fixedStep = 0.0
    /** For recordings: writes which moment this is along the bottom edge, as black and white squares. */
    @Volatile var stamp = false
    /** Recording only: hurry through this many seconds of whatever is going on first. */
    @Volatile var skipRide = 0.0

    private var w = 1; private var h = 1
    private var trace: Target? = null
    private lateinit var history: Array<Target>
    private var lit: Target? = null
    private var down: Array<Target> = emptyArray(); private var up: Array<Target> = emptyArray()
    private var hist = 0; private var keep = false
    private var frame = 0
    private var last = 0L
    private var clock = 0.0; private var busyFor = 0.0
    private var broken = false

    private lateinit var noise: Tex
    private var milky = 0; private var stars = 0
    private var dustVao = 0

    // camera: orbit in open space
    private var az = 0.6; private var inc = Math.toRadians(75.0); private var dist = 46.0; private var roll = 0.35
    private var vAz = 0.0; private var vInc = 0.0; private var distTo = 46.0; private var rollTo = 0.35
    private var intro = 0.0
    private val eye = Eye(); private val old = Eye()
    private var shownPlace = Place.SPACE
    private var fade = 0.0

    // behind the glass
    private var glassTurn = M3.rot(V3.X, -0.28) * M3.rot(V3.Y, 0.30)
    private var glassSpin = V3.ZERO
    private val seat = doubleArrayOf(0.0, 0.0, 0.36)

    // the room
    private val roomFrame = RoomFrame()
    private var oes = 0; private var camTex: Target? = null
    private var pano = 0; private var panoFbo = IntArray(6); private var panoFace = 0; private var panoMade = false; private var panoStale = false
    private var depthTex: Tex? = null; private var depthSerial = -1; private var depthMix = 0.0
    private var settled = false
    private var hole: V3? = null; private var axes = M3.I; private var unitM = 0.02
    private var nudge = V3.ZERO; private var twist = 0.0
    private var envR = 150.0
    private var devourRun = 0.0
    private var rideAxes = M3.I; private var epoch = 0
    private var exposureAuto = 1.0; private var pbo = 0; private var pboWait = -1
    private val skyRot = M3.rot(V3.X, 0.5) * M3.rot(V3.Z, 2.2)

    // --- called through queueEvent ---
    fun drag(dx: Double, dy: Double) {
        if (ride.on) { ride.drag(dx, dy); return }
        if (hover.on) { hover.drag(dx, dy); return }
        if (descent.on) { descent.drag(dx, dy); return }
        if (door.on || stalk.on) return
        when (place) {
            Place.SPACE -> {
                val now = SystemClock.elapsedRealtimeNanos(); val dt = ((now - lastDrag) / 1e9).coerceIn(0.004, 0.1); lastDrag = now
                val ax = -dx * 2.2; val iy = -dy * 2.4
                az += ax; inc = (inc + iy).coerceIn(0.06, PI - 0.06)
                vAz = vAz * 0.6 + ax / dt * 0.4; vInc = vInc * 0.6 + iy / dt * 0.4
            }
            Place.GLASS -> glassSpin = V3(-dy * 2.2, dx * 2.2, 0.0)
            Place.ROOM -> hole?.let { hh ->
                val f = roomFrame; val d = (hh - f.pos).len
                nudge = nudge + f.axes.a * (dx * 2 * d / f.p00) + f.axes.b * (-dy * 2 * d / f.p11)
            }
        }
    }
    fun pinch(k: Double) {
        if (ride.on) { ride.zoom(k); return }
        if (hover.on) { hover.zoom(k); return }
        if (door.on) { door.scale(k); return }
        if (descent.on || stalk.on) return
        when (place) { Place.SPACE -> distTo = (distTo / k).coerceIn(4.5, 140.0); Place.GLASS -> glassScale = (glassScale * k).coerceIn(0.5, 2.2); Place.ROOM -> controls.massScale = (controls.massScale * k).coerceIn(0.2, 4.0) }
    }
    fun turn(t: Double) { if (place == Place.SPACE) rollTo += t else twist += t }
    private var glassScale = 1.0
    private var lastDrag = 0L
    fun recenter() { distTo = 46.0; rollTo = 0.35; inc = Math.toRadians(75.0); hole = null; controls.massScale = 1.0; glassScale = 1.0; glassTurn = M3.rot(V3.X, -0.28) * M3.rot(V3.Y, 0.30) }

    fun beginRace() { if (!door.on && !race.on) race.begin() }
    fun beginHover() { if (!busy && place == Place.SPACE) { hover.begin(eye, 1 / eye.projY); feeder.clear() } }
    fun beginCrash() { if (!busy) { crash.begin(place == Place.ROOM); feeder.clear(); fade = 1.0; keep = false; if (place == Place.SPACE) { dist = 96.0; distTo = 74.0; inc = inc.coerceIn(0.95, 2.19) } } }
    /** What's left is one hole, heavier than the first: bigger from where you stand, and spinning. */
    private fun crashed() {
        val k = crash.left; crash.stop(); keep = true
        if (place == Place.SPACE) { dist /= k; distTo = 46.0 } else { unitM *= k; if (place == Place.ROOM) controls.massScale = (controls.massScale * k).coerceIn(0.2, 4.0) }
        look.spin = Crash.SPIN; controls.spin = Crash.SPIN; blink = 1.0; onCrashed()
    }
    fun endCrash() { if (crash.on) { crash.stop(); fade = 1.0; keep = false; if (place == Place.SPACE) distTo = 46.0 } }
    var onCrashed: () -> Unit = {}
    private var blink = 0.0
    private var rideTurned: M3? = null
    fun beginRide() { if (!busy) { rideAxes = axes; ride.begin(eye, 1 / eye.projY, look.spin); feeder.clear() } }
    fun endRide() { if (ride.on) { ride.stop(); axes = rideAxes; fade = 1.0; keep = false; if (place == Place.SPACE) { dist = 90.0; distTo = 46.0 } } }
    fun endHover() { if (hover.on) { hover.stop(); fade = 1.0; keep = false; if (place == Place.SPACE) { dist = 60.0; distTo = 46.0 } } }
    fun beginDescent() { if (!busy && place == Place.SPACE) { descent.begin(); feeder.clear(); keep = false; exposureAuto = 1.15 } }
    fun endDescent() { if (descent.on) { descent.stop(); surface() } }
    fun beginStalk() { if (!busy && place == Place.ROOM && roomFrame.fresh) { stalk.begin(); feeder.clear(); val b = roomFrame.axes.c; hole = roomFrame.pos + V3(-b.x, 0.0, -b.z).unit() * 2.4 + V3(0.0, -0.1, 0.0); nudge = V3.ZERO; twist = 0.0 } }
    fun endStalk() { if (stalk.on) { stalk.stop(); hole = null; settled = roomFrame.tracking; fade = 1.0; keep = false; look.reset(controls) } }
    private fun surface() { look.reset(controls); lattice.refresh(); fade = 1.0; keep = false; dist = 90.0; distTo = 46.0; roll = 0.0; rollTo = 0.35; inc = Math.toRadians(75.0); vAz = 0.0; vInc = 0.0 }
    fun today() { hover.reset(); fade = 1.0; keep = false }
    /** Opens a doorway in the room, two metres ahead. The hole waits where it is. */
    fun openDoor() { race.stop(); if (!busy && place == Place.ROOM && roomFrame.fresh) { door.begin(roomFrame.pos, roomFrame.axes.c, roomFrame.floorY); feeder.clear(); doorEpoch = roomFrame.epoch; fade = 0.6; keep = false;} }
    fun closeDoor() { if (door.on) { door.stop(); fade = 1.0; keep = false; hole = null; settled = roomFrame.tracking } }
    private var doorEpoch = 0
    /** Straight into the next hole, in whatever universe this is. */
    fun fallAgain() { if (ride.on) { ride.again(look.spin); fade = 1.0; keep = false } }
    fun startDevour() { if (devourRun == 0.0) devourRun = 0.0001 }
    fun healRoom() { if (devourRun > 0) devourRun = -minOf(devourRun, 1.0) }

    /** Throws something in from screen position ([sx], [sy] from 0 to 1, y up); [vx], [vy] in screen heights per second, or null for a good orbit. */
    fun throwIn(kind: Morsel, sx: Double, sy: Double, vx: Double?, vy: Double?) {
        if (busy) return
        val d = eye.ray0 + eye.rayX * sx + eye.rayY * sy
        val depth = eye.r * 0.80
        val at = eye.pos + d * (depth / (d dot eye.fwd))
        val p = if (at.len < kind.tide * 1.25) at.unit() * (kind.tide * 1.25) else at
        val vel = if (vx == null || vy == null || vx * vx + vy * vy < 0.09) feeder.aim(p, eye.right * (if (sx < 0.5) 1.0 else -1.0) + eye.up * 0.25 + V3.Z.cross(p.unit()) * 0.6, kind)
        else {
            val perH = depth * eye.rayY.len / (eye.ray0 + eye.rayX * 0.5 + eye.rayY * 0.5).len / controls.pace
            val flung = eye.right * (vx * perH) + eye.up * (vy * perH) + eye.fwd * 0.05
            // the finger sets the direction and speed; a light hand keeps it from missing entirely
            val aimed = feeder.aim(p, flung, kind)
            flung * 0.55 + aimed * 0.45
        }
        feeder.launch(kind, p, vel)
    }

    // ---------------------------------------------------------------------------------------------

    override fun onSurfaceCreated(unused: GL10?, config: EGLConfig?) {
        try {
            programs.forget(); onNewContext()
            broken = false; trace = null; lit = null; down = emptyArray(); up = emptyArray(); camTex = null; depthTex = null; panoMade = false; oes = 0; room?.forget(); skies.forget(); lattice.forget(); galaxy = null; pathTex = 0; doorLow = null; doorPic = null; pbo = 0; pboWait = -1
            stats.renderer = (GLES30.glGetString(GLES30.GL_RENDERER) ?: "?") + " · " + (GLES30.glGetString(GLES30.GL_VERSION) ?: "?")
            Log.i(TAG, "GPU ${stats.renderer}")
            // The emulator's software renderer falls over on this much maths and takes the whole emulator with it.
            if ("SwiftShader" in stats.renderer) throw GlFailure("There is no graphics chip here, only a software stand-in.")
            GLES30.glDisable(GLES30.GL_DITHER)
            quality.create()
            look.planck = Gl.texture(256, 1, "16F", data = Gl.floats(*Planck.table()))
            noise = Target(Gl.texture(512, 512, "8", wrapS = GLES30.GL_REPEAT, wrapT = GLES30.GL_REPEAT)).let { t ->
                programs["noise"].use(); t.bind(); Gl.drawQuad()
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t.color[0].id); GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
                Gl.filter(GLES30.GL_TEXTURE_2D, GLES30.GL_LINEAR_MIPMAP_LINEAR, GLES30.GL_LINEAR, GLES30.GL_REPEAT, GLES30.GL_REPEAT)
                t.delete(textures = false); t.color[0]
            }
            loadSky()
            feeder.create()
            val a = IntArray(1); GLES30.glGenVertexArrays(1, a, 0); dustVao = a[0]
            programs["gas"]; programs["glow"]; programs["cast:n"]; programs["cast:c"]; programs["cast"]; programs["taa"]; programs["down"]; programs["up"]; programs["comp"]
            Gl.drainErrors("set-up")
            programs.warmUp(listOf("sim", "field", "splat", "debris", "camera", "castRoom:n", "castRoom:c", "castRoom", "compRoom", "pano", "castWorlds:n", "castWorlds:c", "castWorlds", "compWorlds", "castin:n", "castin:c", "castin", "cosmos", "world", "castpair:n", "castpair:c", "castpair", "compAge", "galaxy", "castpairRoom:n", "castpairRoom:c", "castpairRoom", "compGlass", "dust", "compRoomWorlds", "doorLow", "door"))
        } catch (e: Throwable) { fail(e) }
    }

    private fun fail(e: Throwable) {
        Log.e(TAG, "engine stopped", e)
        broken = true; stats.problem = e.message; onProblem(e.message ?: e.toString())
    }

    private fun loadSky() {
        milky = Gl.newTexture()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, milky)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        for (i in 0..5) {
            val b = assets.open("sky/mw$i.webp").use { BitmapFactory.decodeStream(it) }
            GLUtils.texImage2D(GLES30.GL_TEXTURE_CUBE_MAP_POSITIVE_X + i, 0, b, 0); b.recycle()
        }
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_CUBE_MAP)
        Gl.filter(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_LINEAR_MIPMAP_LINEAR, GLES30.GL_LINEAR)
        stars = Gl.newTexture()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, stars)
        val raw = assets.open("sky/stars.bin").use { it.readBytes() }
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexImage3D(GLES30.GL_TEXTURE_2D_ARRAY, 0, GLES30.GL_RGBA8, 256, 256, 6, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, Gl.bytes(raw))
        Gl.filter(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_NEAREST, GLES30.GL_NEAREST)
    }

    override fun onSurfaceChanged(unused: GL10?, width: Int, height: Int) {
        w = max(width, 1); h = max(height, 1); stats.width = w; stats.height = h
        try { resize() } catch (e: Throwable) { fail(e) }
    }

    private fun resize() {
        trace?.delete(); if (trace != null) history.forEach { it.delete() }
        lit?.delete(); down.forEach { it.delete() }; up.forEach { it.delete() }
        val s = quality.scale
        val tw = max((w * s).toInt(), 16); val th = max((h * s).toInt(), 16)
        trace = Target(Gl.texture(tw, th, "16F"), Gl.texture(tw, th, "32F", false))
        history = Array(2) { Target(Gl.texture(tw, th, "16F")) }
        lit = Target(Gl.texture(tw, th, "16F"), depth = true)
        // glow is always built at the same size, so it looks the same at every quality level
        var bw = w / 4; var bh = h / 4
        val sizes = ArrayList<Pair<Int, Int>>()
        while (sizes.size < 7 && min(bw, bh) >= 3) { sizes += bw to bh; bw /= 2; bh /= 2 }
        down = Array(sizes.size) { Target(Gl.texture(sizes[it].first, sizes[it].second, "16F")) }
        up = Array(sizes.size - 1) { Target(Gl.texture(sizes[it].first, sizes[it].second, "16F")) }
        keep = false
        pboWait = -1
    }

    override fun onDrawFrame(unused: GL10?) {
        if (broken) { GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0); GLES30.glClearColor(0f, 0f, 0f, 1f); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT); return }
        try { draw(); onPicture?.invoke(w, h, hdrSurface) } catch (e: Throwable) { fail(e) }
    }

    private fun draw() {
        val now = SystemClock.elapsedRealtimeNanos()
        val raw = if (last == 0L) 1 / 60.0 else (now - last) / 1e9
        last = now
        val dt = if (fixedStep > 0) (if (busy && busyFor < skipRide) 0.12 else fixedStep) else raw.coerceIn(0.001, maxStep)
        clock += dt; frame++; busyFor = if (busy) busyFor + dt else 0.0
        quality.fixed = if (race.on) 1f else fixedScale; quality.heat = heat; quality.most = if (place == Place.ROOM) min(mostFps, 60.0) else mostFps; quality.still = race.on
        if (quality.frame(raw.coerceAtMost(0.5)) || !quality.close(trace!!.w / w.toFloat(), (w * quality.scale).toInt() / w.toFloat())) resize()

        if (shownPlace != place) { shownPlace = place; keep = false; fade = 1.0; feeder.clear(); if (place == Place.ROOM) { hole = null; settled = false; panoStale = true } }
        fade = max(0.0, fade - dt / 0.9)
        intro = min(1.0, intro + dt / 4.5)
        if (backdrop > 0) { if (intro < 0.5) { intro = 1.0; dist = backdrop * 1.25 }; distTo = backdrop }
        val source = room.takeIf { place == Place.ROOM }
        if (source != null) takeRoom(source) else { roomFrame.fresh = false; roomTracking = false }
        val inRoom = place == Place.ROOM && roomFrame.fresh

        look.follow(controls, dt, ride.on || hover.on, feeder.out.flare, if (hover.on || hover.aged) hover.gas else 1.0)
        if (stalk.on) look.gas = 0.0
        if (descent.on) { look.spin = 0.0; look.gas = 0.0 }          // a hole that has nothing left to eat
        val mt = dt * controls.pace
        look.time += mt

        // --- where is the eye? ---
        old.copyFrom(eye)
        val aspect = w.toDouble() / h
        var deep = false
        val base = if (ride.on) rideAxes else axes
        val head = if (inRoom && hole != null) M3(base * roomFrame.axes.a, base * roomFrame.axes.b, base * roomFrame.axes.c) else null
        if (ride.on) {
            // a slow frame is flown in several small steps, so the path is the same on every phone
            val n = kotlin.math.ceil(dt / 0.055).toInt().coerceIn(1, 24); var turned: M3? = null
            repeat(n) {
                ride.step(eye, dt / n, look.spin, aspect, if (head != null) roomFrame.axes else null, axes, if (head != null) 1 / roomFrame.p11 else 0.0, tiltX, tiltY)
                if (head != null) axes = ride.roomAxes(eye)
                ride.turned?.let { m -> turned = turned?.let { m * it } ?: m }
            }
            rideTurned = turned
            deep = ride.inner
        } else if (hover.on) {
            if (!hover.step(eye, dt, look.spin, aspect, tiltX, tiltY)) { dist = eye.r.coerceAtLeast(20.0); distTo = 46.0; az = eye.phi; roll = 0.0; rollTo = 0.35; inc = kotlin.math.acos(eye.mu); vAz = 0.0; vInc = 0.0; fade = 1.0; keep = false; placeSpace(dt, aspect) }
        } else if (descent.on) {
            if (!descent.step(eye, dt, aspect, tiltX, tiltY)) { surface(); placeSpace(dt, aspect) }
        } else if (door.on) {
            if (inRoom) { picture(dt); return }
            placeSpace(dt, aspect)
        } else when {
            inRoom -> placeRoom(dt)
            place == Place.GLASS -> placeGlass(dt)
            else -> placeSpace(dt, aspect)
        }
        if (crash.on && !crash.step(dt, eye.pos.len)) crashed()
        findHole()

        // --- the room being eaten ---
        if (devourRun > 0) devourRun = min(devourRun + dt / 26, 1.0) else if (devourRun < 0) devourRun = min(devourRun + dt / 2.2, 0.0)
        val dv = abs(devourRun).let { it * it * (3 - 2 * it) * 0.4 + it * 0.6 }
        devour = if (inRoom) dv.toFloat() else 0f
        if (!inRoom) devourRun = 0.0

        probing = race.on || quality.wantsProbe
        if (probing) { Gl.waitForGpu(); began = System.nanoTime() }
        val feeding = !busy
        if (feeding || feeder.out.flare > 0.01f) feeder.step(mt, look.spin, look.discOut, if (inRoom && feeding) dv.coerceAtLeast(0.0) else 0.0, envR)

        // --- 1. follow the light ---
        val t = trace!!
        val hx = halton(frame % 16 + 1, 2); val hy = halton(frame % 16 + 1, 3)
        val subX = (hx - 0.5) / t.w; val subY = (hy - 0.5) / t.h
        val roomTrace = inRoom && !ride.on
        val merging = crash.on
        val scene = { p: Program ->
            rays(p)
            look.disc(p)
            p.tex("uNoise", noise); p.tex("uField", feeder.fieldTex); p.tex("uPlanck", look.planck)
            p.i("uFrame", eye.frame); p.v("uBeta", eye.beta); p.f("uWay", if (ride.on) ride.me.way.toFloat() else 1f)
            p.f("uTame", if (hover.on) hover.tame.toFloat() else if (descent.on) descent.tame.toFloat() else 1f)
            if (merging) twoHoles(p)
            if (ride.on) rideLight(p)
            p.f("uCamR", min(eye.r, FAR_OUT).toFloat()); p.f("uCamMu", eye.mu.toFloat()); p.f("uCamPhi", eye.phi.toFloat())
            p.v("uEr", eye.er); p.v("uEth", eye.eth); p.v("uEph", eye.eph)
            p.f("uDelta", if (descent.on) (0.24 * descent.stride).toFloat() else 0.24f); p.f("uJitter", halton(frame % 32 + 1, 2).toFloat()); p.f("uSub", subX.toFloat(), subY.toFloat())
            p.f("uPix", eye.pixelAngle(t.h).toFloat()); p.f("uRingGlow", ride.ringGlow.toFloat())
            if (roomTrace) { p.f("uEnvR", envR.toFloat()); p.f("uFloor", floorM().toFloat()); p.v("uUpH", axes * V3.Y); p.v("uCamPos", eye.pos) }
        }
        val fromScratch = {
            t.bind(); scene(programs[if (merging) (if (inRoom) "mergeRoom" else "merge") else if (deep) "inner" else if (ride.on) "traceWorlds" else if (roomTrace) "traceRoom" else "trace"].use()); Gl.drawQuad()
        }
        val quick = {
            val reach = if (merging) { val g = crash.gas(look.discOut); val m = crash.m1 + crash.m2; (if (g.x > 0 || g.y > 0) 0.0 else g.z * 0.9) to 27.0 * m } else if (descent.on) 9.0 to 0.0 else 1 / (1.05 * look.discOut) to 1 / (0.8 * look.discIn)
            lattice.draw(if (merging) (if (inRoom) "castpairRoom" else "castpair") else if (deep) "castin" else if (ride.on) "castWorlds" else if (roomTrace) "castRoom" else "cast", t, eye, look, noise, if (merging) Lattice.Gas.PAIR else if (descent.on || (stalk.on && look.gas < 0.001)) Lattice.Gas.NONE else Lattice.Gas.DISC, if (ride.on) ride.worlds.let { w -> floatArrayOf(tempOf(w[0]), tempOf(w[1]), tempOf(w[3])) } else FloatArray(3) { look.temp.toFloat() }, reach, scene)
        }
        race.size = t.w to t.h
        race.where = if (merging) "Collision" else if (deep) "Inside the hole" else if (ride.on) "Falling" else if (inRoom) "Your room" else if (hover.on) "At the edge" else if (descent.on) "The real one" else "Ordinary view"
        if (race.on) race.light(fromScratch) { quick() }
        else if (oldWay || !quick()) fromScratch()

        // --- 2. refine over time ---
        val n = 1 - hist
        history[n].bind()
        val q = programs["taa"].use()
        rays(q)
        q.tex("uNow", t.color[0]); q.tex("uOld", history[hist].color[0])
        val was = M3(old.er, old.eth, old.eph).let { m -> (if (ride.on) rideTurned else null)?.let { m * it.t() } ?: m }
        val toOld = M3(old.ray0, old.rayX, old.rayY).inv() * was * M3(eye.er, eye.eth, eye.eph).t()
        q.m3("uToOld", toOld.gl()); q.f("uKeep", if (keep) (if (ride.on && !ride.arrived) 0.82f else 0.88f) else 0f)
        Gl.drawQuad()
        hist = n; keep = true
        var source0 = history[hist].color[0]

        // --- 3. things that were thrown in ---
        if (feeding && feeder.active && feeder.supported) {
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, history[hist].fbo); GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, lit!!.fbo)
            GLES30.glBlitFramebuffer(0, 0, t.w, t.h, 0, 0, t.w, t.h, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)
            lit!!.bind(keep = true)
            feeder.draw(eye, look, t.h, pano, axes.t(), if (inRoom) (3 + 9 * controls.dim).toFloat() else 1f)
            source0 = lit!!.color[0]
        }

        // --- 4. glow ---
        val d = programs["down"]
        var src = source0
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, src.id)
        for (i in down.indices) {
            down[i].bind(); d.use(); d.tex("uSrc", src)
            val px = if (i == 0) max(1f / src.w, 0.5f / down[0].w) else 1f / src.w; val py = if (i == 0) max(1f / src.h, 0.5f / down[0].h) else 1f / src.h
            d.f("uPx", px, py); d.f("uFirst", if (i == 0) 1f else 0f); Gl.drawQuad(); src = down[i].color[0]
        }
        meter()
        val u = programs["up"]
        for (i in up.indices.reversed()) {
            up[i].bind(); u.use(); u.tex("uSrc", src); u.tex("uHi", down[i].color[0]); u.f("uPx", 1f / src.w, 1f / src.h); u.f("uMix", 0.62f); Gl.drawQuad(); src = up[i].color[0]
        }

        // --- 5. sky, room, picture ---
        val old_ = hover.on || (descent.on && descent.aged) || (hover.aged && place == Place.SPACE && !ride.on && !crash.on && !descent.on)
        if (old_) paintGalaxy()
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0); GLES30.glViewport(0, 0, w, h)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)      // tells phone GPUs not to reload the last picture
        val c = programs[when { ride.on && inRoom -> "compRoomWorlds"; ride.on -> "compWorlds"; old_ -> "compAge"; inRoom -> "compRoom"; place == Place.GLASS && !ride.on -> "compGlass"; else -> "comp" }].use()
        rays(c)
        c.tex("uTrace", source0); c.tex("uBend", t.color[1]); c.tex("uBloom", src); c.tex("uPlanck", look.planck); c.tex("uNoise", noise)
        c.tex("uMilky", GLES30.GL_TEXTURE_CUBE_MAP, milky); c.tex("uStars", GLES30.GL_TEXTURE_2D_ARRAY, stars)
        c.m3("uSkyRot", (if (hover.on) hover.sky(skyRot.t(), eye) else skyRot.t()).gl())
        if (old_) agedSky(c)
        c.f("uTraceSize", t.w.toFloat(), t.h.toFloat()); c.f("uOutSize", w.toFloat(), h.toFloat()); c.f("uSub", subX.toFloat(), subY.toFloat())
        val few = if (hover.on) hover.turn.toFloat() else if (descent.on) descent.few.toFloat() else 0f
        c.f("uStarGain", 1.25f + 0.5f * few); c.f("uMilkyGain", 2.4f + 2.6f * few); c.f("uStarSize", (h / 2400f).coerceIn(0.85f, 1.35f))
        val open_ = smooth(0.0, 0.7, intro)
        val hdr = if (hdrSurface) headroom.coerceIn(1f, 6f) else 1f
        c.f("uExposure", ((if (descent.on) 1.0 else open_) * exposureAuto * (if (hdr > 1.05f) 0.85 else 1.0)).toFloat()); c.f("uBloomGain", 0.13f); c.f("uGrain", (clock % 10).toFloat()); c.f("uHdrMax", hdr); c.f("uHdrOut", if (hdrSurface) 1f else 0f)
        val fl = ride.flash
        blink = max(0.0, blink - dt / 0.9)
        if (descent.on) c.f("uFlash", 0f, 0f, 0f, (1 - descent.light).toFloat())
        else if (stalk.on) c.f("uFlash", 0f, 0f, 0f, (1 - stalk.light).toFloat())
        else if (hover.white > 0) c.f("uFlash", 3.0f, 3.2f, 3.6f, smooth(0.0, 1.0, hover.white).toFloat())
        else if (blink > 0) c.f("uFlash", 2.6f, 2.2f, 1.7f, (0.62 * blink * blink).toFloat())
        else if (fade > 0 && fl[3] <= 0f) c.f("uFlash", 0f, 0f, 0f, smooth(0.0, 1.0, fade).toFloat()) else c.f("uFlash", fl[0], fl[1], fl[2], if (ride.on) fl[3] else 0f)
        if (ride.on) worlds(c)
        if (inRoom) roomUniforms(c, dv)
        if (place == Place.GLASS && !ride.on) glassUniforms(c)
        Gl.drawQuad()
        if (place == Place.GLASS && !ride.on) drawDust()
        if (stamp) {
            val n = ((if (descent.on) descent.clock else if (stalk.on) stalk.clock else 0.0) * 30).roundToInt()
            GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
            for (i in 0 until 16) { GLES30.glScissor(i * 24, 0, 24, 24); val c1 = if (i == 0 || (i > 1 && n shr (i - 2) and 1 == 1)) 1f else 0f; GLES30.glClearColor(c1, c1, c1, 1f); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT) }
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST); GLES30.glClearColor(0f, 0f, 0f, 0f)
        }
        probed()
        if (inRoom && !ride.on && !crash.on && dv <= 0.0) growPano()
        if (ride.on) skies.prepare(ride.worlds) else if (inRoom && !busy) skies.prepare(arrayOf(door.next.sky))
        if (frame % 240 == 1) Gl.drainErrors("frame $frame")
        if (!firstFrame && frame > 2) firstFrame = true
    }

    // --- how long does a frame take? ---
    private var probing = false; private var began = 0L
    /** Waits for the graphics chip to finish this frame and notes how long that took. */
    private fun probed() {
        if (!probing) return
        probing = false
        Gl.waitForGpu(); val ms = (System.nanoTime() - began) / 1e6
        if (race.on) race.frame(ms) else quality.probed(ms)
    }

    private fun rays(p: Program) { p.v("uRay0", eye.ray0); p.v("uRayX", eye.rayX); p.v("uRayY", eye.rayY) }

    private fun halton(i: Int, b: Int): Double { var f = 1.0; var r = 0.0; var n = i; while (n > 0) { f /= b; r += f * (n % b); n /= b }; return r }

    /** Reads the average brightness a few frames late, without making the GPU wait, and adapts like an eye. */
    private fun meter() {
        val t = down.lastOrNull() ?: return
        val size = t.w * t.h * 16
        if (pbo == 0) { val a = IntArray(1); GLES30.glGenBuffers(1, a, 0); pbo = a[0] }
        if (pboWait < 0) {
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo)
            GLES30.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER, size, null, GLES30.GL_STREAM_READ)
            GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 4)
            GLES30.glReadPixels(0, 0, t.w, t.h, GLES30.GL_RGBA, GLES30.GL_FLOAT, 0)
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
            pboWait = 5
        } else if (pboWait-- == 0) {
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo)
            val b = GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER, 0, size, GLES30.GL_MAP_READ_BIT) as? ByteBuffer
            if (b != null) {
                val f = b.order(ByteOrder.nativeOrder()).asFloatBuffer(); var s = 0.0; val n = t.w * t.h
                for (i in 0 until n) { val v = max(f.get(i * 4), max(f.get(i * 4 + 1), f.get(i * 4 + 2))).toDouble(); if (v.isFinite()) s += min(v, 60.0) }
                s /= n
                val want = (0.42 / (0.20 + s)).pow(0.75).coerceIn(0.10, 1.15)
                exposureAuto += (want - exposureAuto) * 0.16
                GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER)
            }
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
            GLES30.glGetError()
        }
    }

    private fun findHole() {
        val side = V3.Z cross eye.pos
        val c = -eye.pos + (if (side.len > 1e-6) side.unit() * (1.9 * look.spin) else V3.ZERO)
        val s = if (ride.on) null else eye.project(c.unit())
        if (s != null) {
            holeX = s.first.toFloat(); holeY = (1 - s.second).toFloat()
            holeR = (tan(asin(min(5.1 / max(eye.r, 5.2), 0.99))) * eye.projY * 0.5).toFloat()
            val ax = V3(0.0, 0.0, 1.0); val sx = ax dot eye.right; val sy = ax dot eye.up; val l = max(sqrt(sx * sx + sy * sy), 1e-3)
            axisX = (sx / l).toFloat(); axisY = (sy / l).toFloat()
        } else holeR = 0f
        val q = c.unit(); val x = q dot eye.right; val y = q dot eye.up; val z = q dot eye.fwd
        lookFor = when {
            busy || (s != null && s.first in -0.02..1.02 && s.second in -0.02..1.02) -> 0
            z < -0.5 -> 5
            abs(x) >= abs(y) -> if (x > 0) 1 else 2
            else -> if (y > 0) 3 else 4
        }
    }

    // ------------------------------------------------------------------ open space

    private fun placeSpace(dt: Double, aspect: Double) {
        az += vAz * dt; inc = (inc + vInc * dt).coerceIn(0.06, PI - 0.06)
        vAz += (0.035 - vAz) * ease(1.5, dt); vInc -= vInc * ease(2.2, dt)
        dist += (distTo - dist) * ease(if (intro < 1) 1.1 else 5.0, dt); roll += (rollTo - roll) * ease(4.0, dt)
        val open_ = 1 - (1 - intro).pow(3)
        val d = dist * lerp(2.1, 1.0, open_); val i = lerp(1.52, inc, open_)
        val a = az + tiltX * 0.10; val ii = (i + tiltY * 0.08).coerceIn(0.05, PI - 0.05)
        val pos = V3(d * sin(ii) * cos(a), d * sin(ii) * sin(a), d * cos(ii))
        eye.pos = pos; eye.sheet = 1; eye.local(look.spin); eye.frame = 1; eye.beta = V3.ZERO
        val side = (V3.Z cross pos).unit()
        val target = side * (1.75 * look.spin * min(d / 14.0, 1.0))
        val f = (target - pos).unit()
        var u = (V3.Z - f * (V3.Z dot f)).unit()
        u = M3.rot(f, -(roll + (1 - open_) * 0.55)) * u
        eye.look(f, u, if (aspect < 1) 0.466 else 0.30, aspect)
    }

    // ------------------------------------------------------------------ behind the glass

    private val glassSize get() = (min(halfWidth, halfHeight) / 0.036).coerceIn(0.8, 2.4)
    private fun glassUnit() = 0.0031 * glassScale * glassSize
    private val glassDepth get() = 0.125 * glassSize

    private fun placeGlass(dt: Double) {
        val e = eyeSpot; val k = ease(if (e.seen) 16.0 else 5.0, dt)
        // without a face the tilt of the phone stands in for the moving head
        val wx = if (e.seen) e.x else tiltX * 0.16; val wy = if (e.seen) e.y else 0.02 + tiltY * 0.16; val wz = if (e.seen) e.z else 0.36
        seat[0] += (wx - seat[0]) * k; seat[1] += (wy - seat[1]) * k; seat[2] += (wz.coerceIn(0.14, 1.2) - seat[2]) * k
        glassSpin = glassSpin * exp(-2.0 * dt)
        glassTurn = (M3.rot(V3.X, glassSpin.x * dt) * M3.rot(V3.Y, glassSpin.y * dt) * glassTurn).ortho()
        val m = glassUnit(); val q = glassTurn.t()         // hole axes from screen axes; hole's z axis = screen up, tilted
        val toHole = M3(V3(1.0, 0.0, 0.0), V3(0.0, 0.0, 1.0), V3(0.0, -1.0, 0.0))   // screen (x, y up, z out) -> (x, -z, y)
        val b = toHole * q
        val eyeM = V3(seat[0], seat[1], seat[2]); val h0 = V3(0.0, 0.0, -glassDepth)
        eye.pos = b * ((eyeM - h0) / m); eye.sheet = 1; eye.local(look.spin); eye.frame = 1; eye.beta = V3.ZERO
        val hw = halfWidth; val hh = halfHeight
        eye.ray0 = b * (V3(-hw, -hh, 0.0) - eyeM) / eyeM.z; eye.rayX = b * V3(2 * hw, 0.0, 0.0) / eyeM.z; eye.rayY = b * V3(0.0, 2 * hh, 0.0) / eyeM.z
        eye.right = b * V3.X; eye.up = b * V3.Y; eye.fwd = b * V3(0.0, 0.0, -1.0)
        eye.projX = eyeM.z / hw; eye.projY = eyeM.z / hh; eye.offX = eyeM.x / hw; eye.offY = eyeM.y / hh
    }

    private fun lampF(k: Double): FloatArray { val g = (k * (0.7 + 0.5 * feeder.out.flare) * (0.94 + 0.06 * sin(clock * 7.3) * sin(clock * 3.1))).toFloat(); return floatArrayOf(look.lamp[0] * g, look.lamp[1] * g, look.lamp[2] * g) }

    private fun glassUniforms(c: Program) {
        c.f("uEye", seat[0].toFloat(), seat[1].toFloat(), seat[2].toFloat()); c.f("uHalf", halfWidth.toFloat(), halfHeight.toFloat())
        c.f("uLampPos", 0f, 0f, (-glassDepth).toFloat()); val l = lampF(9.0); c.f("uLampCol", l[0], l[1], l[2]); c.f("uWall", (glassDepth * 0.62).toFloat())
    }

    private fun drawDust() {
        val p = programs["dust"].use()
        p.f("uEye", seat[0].toFloat(), seat[1].toFloat(), seat[2].toFloat()); p.f("uHalf", halfWidth.toFloat(), halfHeight.toFloat())
        p.f("uClock", clock.toFloat()); p.f("uViewH", h.toFloat()); p.f("uLampPos", 0f, 0f, (-glassDepth).toFloat()); val l = lampF(1.5); p.f("uLampCol", l[0], l[1], l[2])
        GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
        GLES30.glBindVertexArray(dustVao); GLES30.glDrawArrays(GLES30.GL_POINTS, 0, 150); GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    // ------------------------------------------------------------------ in the room

    private fun takeRoom(s: RoomSource) {
        if (oes == 0) {
            oes = Gl.newTexture()
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oes)
            Gl.filter(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_LINEAR, GLES30.GL_LINEAR)
        }
        try { s.frame(oes, roomFrame) } catch (e: Exception) { Log.w(TAG, "room tracker", e); room = null; onRoomTrouble(s); return }
        val f = roomFrame
        roomTracking = f.tracking
        if (!f.fresh) return
        if (camTex == null || camTex!!.w != f.camW || camTex!!.h != f.camH) { camTex?.delete(); camTex = Target(Gl.texture(f.camW, f.camH, "8")) }
        if (!panoMade) makePano()
        camTex!!.bind()
        val p = programs["camera"].use()
        p.tex("uOes", GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oes)
        val m = f.oesMatrix
        if (m == null) { p.f("uTx", 1f, 0f, 0f); p.f("uTy", 0f, 1f, 0f) } else { p.f("uTx", m[0], m[4], m[12]); p.f("uTy", m[1], m[5], m[13]) }
        Gl.drawQuad()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, camTex!!.color[0].id); GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        Gl.filter(GLES30.GL_TEXTURE_2D, GLES30.GL_LINEAR_MIPMAP_LINEAR, GLES30.GL_LINEAR)
        val dp = f.depth
        if (dp != null && f.depthSerial != depthSerial) {
            depthSerial = f.depthSerial
            if (depthTex == null || depthTex!!.w != f.depthW || depthTex!!.h != f.depthH) {
                depthTex?.delete(); val id = Gl.newTexture(); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
                GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R16F, f.depthW, f.depthH, 0, GLES30.GL_RED, GLES30.GL_FLOAT, null)
                Gl.filter(GLES30.GL_TEXTURE_2D, GLES30.GL_LINEAR, GLES30.GL_LINEAR); depthTex = Tex(GLES30.GL_TEXTURE_2D, id, f.depthW, f.depthH)
            }
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, depthTex!!.id); GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, f.depthW, f.depthH, GLES30.GL_RED, GLES30.GL_FLOAT, Gl.floats(*dp))
        }
    }

    private fun placeRoom(dt: Double) {
        val f = roomFrame
        val back = f.axes.c
        // Until the tracker finds the room the hole just hangs ahead; then it takes its real place, once.
        if (f.tracking && !settled) { settled = true; hole = null }
        // the sensor lost its bearings (after a pause, say): bring the hole back in front, forget the old surroundings
        if (f.epoch != epoch) { epoch = f.epoch; hole = null; settled = f.tracking; panoStale = true }
        if (hole == null) {
            // a metre ahead, a little below the eye line, disc leaning towards the viewer
            val ahead = V3(-back.x, 0.0, -back.z).let { if (it.len < 0.2) V3(0.0, 0.0, -1.0) else it.unit() }
            val dir = V3(-back.x, (-back.y).coerceIn(-0.45, 0.45), -back.z).unit()
            hole = f.pos + dir * 1.15
            val side = ahead cross V3.Y
            val axis = M3.rot(side, -0.30) * M3.rot(ahead, 0.26) * V3.Y
            val x = (axis cross ahead).unit(); val y = axis cross x
            axes = M3(x, y, axis).t(); nudge = V3.ZERO; twist = 0.0
        }
        val k = ease(9.0, dt)
        hole = hole!! + nudge * k; nudge = nudge * (1 - k)
        if (abs(twist) > 1e-4) { val v = (hole!! - f.pos).unit(); val tw = twist * k; twist -= tw; axes = (axes * M3.rot(v, tw)).t().ortho().t() }
        if (stalk.on) {
            val d = hole!! - f.pos; val z = -(d dot f.axes.c); val big = 5.2 * unitM / max(z, 0.05) * 0.6
            val seen = z > 0.05 && abs((d dot f.axes.a) / z * f.p00) < 1 + big * f.p00 && abs((d dot f.axes.b) / z * f.p11) < 1 + big * f.p11
            hole = stalk.step(dt, f.pos, -back, f.axes.a, hole!!, seen)
        }
        unitM += (0.020 * controls.massScale * stalk.grow - unitM) * ease(5.0, dt)
        val c = axes * ((f.pos - hole!!) / unitM)
        eye.sheet = 1
        eye.pos = if (c.len < 2.2) c.unit() * 2.2 else c
        eye.local(look.spin); eye.frame = 1; eye.beta = V3.ZERO
        roomRays(f)
        envR = max(3.0, (f.pos - hole!!).len * 1.5) / unitM
        if (c.len < 3.6 && f.tracking && !crash.on) onWalkedIn()
    }

    /** The screen's view in the hole's axes, from the camera's real projection. */
    private fun roomRays(f: RoomFrame) {
        val r = axes * f.axes.a; val u = axes * f.axes.b; val fw = -(axes * f.axes.c)
        val tx0 = (-1 + f.p02) / f.p00; val tx1 = (1 + f.p02) / f.p00; val ty0 = (-1 + f.p12) / f.p11; val ty1 = (1 + f.p12) / f.p11
        eye.ray0 = fw + r * tx0 + u * ty0; eye.rayX = r * (tx1 - tx0); eye.rayY = u * (ty1 - ty0)
        eye.right = r; eye.up = u; eye.fwd = fw; eye.projX = f.p00; eye.projY = f.p11; eye.offX = -f.p02; eye.offY = -f.p12
    }

    private fun floorM(): Double { val y = roomFrame.floorY ?: return 0.0; val d = y - (hole ?: return 0.0).y; return if (d < -0.12) d / unitM else 0.0 }

    private fun roomUniforms(c: Program, dv: Double) {
        val f = roomFrame
        c.tex("uCamTex", camTex!!.color[0]); c.tex("uPano", GLES30.GL_TEXTURE_CUBE_MAP, pano)
        val ax = axes * f.axes
        c.m3("uToView", ax.t().gl()); c.f("uViewProj", f.p00.toFloat(), f.p11.toFloat(), f.p02.toFloat(), f.p12.toFloat()); c.m3("uNdcToTex", f.ndcToTex.gl())
        c.v("uCamPos", if (ride.on) V3.ZERO else eye.pos); c.v("uUpH", axes * V3.Y); c.m3("uToWorld", axes.t().gl()); c.f("uEnvR", envR.toFloat()); c.f("uFloor", floorM().toFloat())
        val flick = 0.93 + 0.07 * sin(clock * 6.1) * sin(clock * 2.3 + 1)
        c.f("uRoomDim", (controls.dim * (1 - 0.88 * stalk.dark)).toFloat()); c.f("uRoomLight", (min(1.0, look.gas * 2.5) * 0.95 * flick * (1 + 0.9 * feeder.out.flare) * controls.massScale.pow(0.5)).toFloat()); c.f("uRoomTemp", (look.temp * 0.72).toFloat())
        c.f("uDevour", dv.toFloat()); c.f("uHdrRoom", if (hdrSurface) headroom.coerceIn(1f, 6f) else 1f)
        val dt = depthTex
        depthMix = if (dt != null && f.depth != null && f.tracking) min(depthMix + 0.03, 1.0) else max(depthMix - 0.05, 0.0)
        c.tex("uDepth", dt ?: noise); c.f("uHasDepth", if (dt != null) depthMix.toFloat() else 0f)
        c.f("uHoleDist", ((hole ?: V3.ZERO) - f.pos).len.toFloat())
    }

    private fun makePano() {
        pano = Gl.newTexture()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, pano)
        for (i in 0..5) GLES30.glTexImage2D(GLES30.GL_TEXTURE_CUBE_MAP_POSITIVE_X + i, 0, GLES30.GL_RGBA8, 512, 512, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glGenFramebuffers(6, panoFbo, 0)
        for (i in 0..5) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, panoFbo[i])
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_CUBE_MAP_POSITIVE_X + i, pano, 0)
            GLES30.glClearColor(0f, 0f, 0f, 0f); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, pano); GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_CUBE_MAP)
        Gl.filter(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_LINEAR_MIPMAP_LINEAR, GLES30.GL_LINEAR)
        panoMade = true; roomSeen = 0f
    }

    /** Adds what the camera sees to the picture of the surroundings, two faces a frame. */
    private fun growPano() {
        if (!roomFrame.tracking || hole == null || !programs.isReady("pano")) return
        if (panoStale) {
            panoStale = false; panoFace = 0; roomSeen = 0f
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            for (b in panoFbo) { GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, b); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT) }
        }
        val first = roomSeen < 0.02f
        GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glViewport(0, 0, 512, 512)
        val p = programs["pano"]
        repeat(if (first) 6 else 2) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, panoFbo[panoFace])
            p.use(); p.tex("uNoise", noise); p.tex("uPlanck", look.planck)
            roomUniformsLight(p); p.f("uFace", panoFace.toFloat()); p.f("uBlend", if (first) 1f else 0.35f)
            Gl.drawQuad(); panoFace = (panoFace + 1) % 6
        }
        GLES30.glDisable(GLES30.GL_BLEND)
        if (panoFace == 0) { GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, pano); GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_CUBE_MAP) }
        roomSeen = min(1f, roomSeen + 0.02f)
    }
    private fun roomUniformsLight(p: Program) {
        val f = roomFrame
        p.tex("uCamTex", camTex!!.color[0])
        p.m3("uToView", (axes * f.axes).t().gl()); p.f("uViewProj", f.p00.toFloat(), f.p11.toFloat(), f.p02.toFloat(), f.p12.toFloat()); p.m3("uNdcToTex", f.ndcToTex.gl()); p.m3("uToWorld", axes.t().gl())
    }

    // ------------------------------------------------------------------ the doorway

    private var pathTex = 0; private val pathBuf = java.nio.ByteBuffer.allocateDirect(Door.N * 2 * 16).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var doorLow: Target? = null; private var doorPic: Target? = null

    /** The room with a doorway in it, or the far side with your room in it: one pass at full size, a small copy for the glow. */
    private fun picture(dt: Double) {
        val f = roomFrame; val door = door
        if (f.epoch != doorEpoch) { doorEpoch = f.epoch; door.follow(f.pos); panoStale = true }
        door.step(dt, f.pos, f.floorY)
        // the room code speaks the hole's language: here its axes are the room's own and its unit is a metre
        val oldAxes = axes; val oldUnit = unitM; val oldHole = hole
        axes = M3.I; unitM = 1.0; hole = door.centre
        val here = door.here; eye.pos = here; roomRays(f)
        envR = max(3.0, (door.rel.len) * 1.5); door.trace(envR)
        lookFor = 0; holeR = 0f
        probing = quality.wantsProbe
        if (probing) { Gl.waitForGpu(); began = System.nanoTime() }
        if (pathTex == 0) {
            pathTex = Gl.newTexture(); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, pathTex)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA32F, Door.N, 2, 0, GLES30.GL_RGBA, GLES30.GL_FLOAT, null)
            Gl.filter(GLES30.GL_TEXTURE_2D, GLES30.GL_NEAREST, GLES30.GL_NEAREST)
        }
        pathBuf.clear(); pathBuf.put(door.paths); pathBuf.position(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, pathTex); GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, Door.N, 2, GLES30.GL_RGBA, GLES30.GL_FLOAT, pathBuf)

        val lw = down[0].w; val lh = down[0].h
        val low = doorLow?.takeIf { it.w == lw && it.h == lh } ?: Target(Gl.texture(lw, lh, "16F")).also { doorLow?.delete(); doorLow = it }
        low.bind(); val p = programs["doorLow"].use(); doorUniforms(p, lw, lh); Gl.drawQuad()
        val d = programs["down"]; var src = low.color[0]
        for (i in down.indices) { down[i].bind(); d.use(); d.tex("uSrc", src); d.f("uPx", 1f / src.w, 1f / src.h); d.f("uFirst", if (i == 0) 1f else 0f); Gl.drawQuad(); src = down[i].color[0] }
        val u = programs["up"]
        for (i in up.indices.reversed()) { up[i].bind(); u.use(); u.tex("uSrc", src); u.tex("uHi", down[i].color[0]); u.f("uPx", 1f / src.w, 1f / src.h); u.f("uMix", 0.62f); Gl.drawQuad(); src = up[i].color[0] }

        // a phone that can't keep up draws it smaller and stretches it
        val k = (quality.scale * 1.7f).coerceIn(0.45f, 1f)
        val small = if (k > 0.97f) null else { val dw = (w * k).toInt(); val dh = (h * k).toInt(); doorPic?.takeIf { it.w == dw && it.h == dh } ?: Target(Gl.texture(dw, dh, if (hdrSurface) "16F" else "8")).also { doorPic?.delete(); doorPic = it } }
        if (small != null) small.bind() else { GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0); GLES30.glViewport(0, 0, w, h); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT) }
        val c = programs["door"].use(); doorUniforms(c, small?.w ?: w, small?.h ?: h)
        val hdr = if (hdrSurface) headroom.coerceIn(1f, 6f) else 1f
        c.tex("uBloom", src); c.f("uBloomGain", 0.13f); c.f("uGrain", (clock % 10).toFloat()); c.f("uHdrMax", hdr); c.f("uHdrOut", if (hdrSurface) 1f else 0f)
        c.f("uExposure", (smooth(0.0, 0.7, intro) * (if (hdr > 1.05f) 0.85 else 1.0)).toFloat()); c.f("uFlash", 0f, 0f, 0f, smooth(0.0, 1.0, fade).toFloat())
        Gl.drawQuad()
        if (small != null) {
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, small.fbo); GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0)
            GLES30.glBlitFramebuffer(0, 0, small.w, small.h, 0, 0, w, h, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_LINEAR); GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        }
        probed()
        growPano()
        axes = oldAxes; unitM = oldUnit; hole = oldHole; keep = false
        if (frame % 240 == 1) Gl.drainErrors("door $frame")
    }

    private fun doorUniforms(c: Program, ow: Int, oh: Int) {
        val s = door.place; val u = s.sky; val yaw = door.yaw
        rays(c); c.tex("uNoise", noise); c.tex("uPlanck", look.planck)
        c.tex("uMilky", GLES30.GL_TEXTURE_CUBE_MAP, milky); c.tex("uStars", GLES30.GL_TEXTURE_2D_ARRAY, stars); c.m3("uSkyRot", skyRot.t().gl())
        c.f("uStarGain", 1.25f); c.f("uMilkyGain", 2.4f); c.f("uStarSize", (oh / 2400f).coerceIn(0.85f, 1.35f)); c.f("uOutSize", ow.toFloat(), oh.toFloat())
        roomUniforms(c, 0.0)
        c.v("uCamPos", if (door.side == 0) eye.pos else V3.ZERO)
        c.f("uLive", if (door.side == 0) 1f else 0f); c.f("uRoomDim", max(controls.dim, 0.80).toFloat()); c.f("uRoomLight", 0.34f); c.f("uRoomTemp", s.lamp.toFloat()); c.f("uHoleDist", (door.rel.len - door.radius).coerceAtLeast(0.05).toFloat())
        // every sky slot has to hold something, or some drivers draw nothing at all
        for (i in 0..3) { c.tex(SKY[i], GLES30.GL_TEXTURE_CUBE_MAP, if (i == 3) skies.sky(u) else milky); c.m3(ROT[i], (s.tilt.t() * yaw.t()).gl()); c.f(STAR[i], u.stars.x.toFloat(), u.stars.y.toFloat(), u.stars.z.toFloat(), if (i == 0) 1f else 0f) }
        c.tex("uMap", GLES30.GL_TEXTURE_CUBE_MAP, if (u.world >= 0) skies.map(u) else milky)
        val at = (yaw * s.at).unit(); val pole = (yaw * s.pole).unit(); val x = (pole cross V3(0.3, 0.9, 0.1)).unit(); val y = pole cross x
        c.i("uObjIn", 3); c.i("uObjKind", max(u.world, 0)); c.f("uObj", at.x.toFloat(), at.y.toFloat(), at.z.toFloat(), s.size.toFloat()); c.v("uObjPole", pole)
        c.m3("uObjRot", (M3.rot(V3.Z, clock * 0.004) * M3(x, y, pole).t()).gl()); c.v("uSunDir", (yaw * s.sun).unit()); c.v("uSunCol", s.sunCol); c.f("uSunSize", s.sunSize.toFloat()); c.f("uClock", (clock % 3600).toFloat()); c.f("uObjFade", 1f)
        c.tex("uPaths", GLES30.GL_TEXTURE_2D, pathTex); c.f("uTurnAt", door.turnAt.toFloat()); c.v("uDoorPos", eye.pos); c.f("uDoorR", door.radius.toFloat()); c.f("uDoorFar", Door.FAR.toFloat()); c.f("uWallR", envR.toFloat()); c.f("uSideNow", door.side.toFloat())
        c.f("uLakeH", door.above.toFloat()); c.f("uRipple", door.ripple.toFloat()); c.f("uSkyGain", (1.45 * s.gain).toFloat()); c.v("uWaterCol", s.water); c.v("uHazeCol", s.haze)
        c.m3("uToHole", M3.I.gl()); c.f("uPerM", 1f)
    }

    // ------------------------------------------------------------------ two holes

    private fun twoHoles(p: Program) {
        val c = crash; val g = c.gas(look.discOut)
        p.v("uCamPos", eye.pos); p.v("uP1", c.p1); p.v("uP2", c.p2); p.v("uV1", c.v1); p.v("uV2", c.v2); p.f("uM1", c.m1.toFloat()); p.f("uM2", c.m2.toFloat())
        p.f("uSep", c.sep.toFloat()); p.f("uTau", c.tau.toFloat()); p.f("uWave", c.wave.toFloat()); p.f("uShear", c.shear.toFloat()); p.f("uRing", c.ring.toFloat()); p.f("uShock", c.shock.toFloat())
        p.v("uGasR", g); p.f("uGas", look.gas.toFloat()); p.f("uTemp2", if (look.temp < 8000) 11500f else 4600f); p.f("uSpin", 0f)
        p.f("uGain", (look.gain * (0.85 + 1.9 * c.strength.pow(5))).toFloat())
    }

    // ------------------------------------------------------------------ the far future

    private var galaxy: Tex? = null
    private fun paintGalaxy() {
        if (galaxy != null) return
        val t = Target(Gl.texture(1024, 1024, "8"))
        programs["galaxy"].use(); t.bind(); Gl.drawQuad()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t.color[0].id); GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        Gl.filter(GLES30.GL_TEXTURE_2D, GLES30.GL_LINEAR_MIPMAP_LINEAR, GLES30.GL_LINEAR)
        t.delete(textures = false); galaxy = t.color[0]
    }
    private fun agedSky(c: Program) {
        c.tex("uGalaxy", galaxy ?: noise)
        if (descent.on) {
            c.f("uAge", descent.home.toFloat()); c.f("uFlow", descent.flow.toFloat()); c.f("uPop", (descent.pop % 4000).toFloat()); c.f("uFew", descent.few.toFloat()); c.f("uBlue", descent.blue.toFloat()); c.f("uLast", descent.last.toFloat()); c.v("uRadial", eye.er)
            c.v("uM31", Hover.M31); c.v("uM31Pole", Hover.M31_POLE); c.f("uM31Size", 0f); return
        }
        c.f("uAge", hover.age.toFloat()); c.f("uFlow", hover.flow.toFloat()); c.f("uPop", (hover.pop % 4000).toFloat()); c.f("uFew", if (hover.on) hover.turn.toFloat() else 0f); c.f("uBlue", 2.8f); c.f("uLast", 0f)
        c.v("uM31", Hover.M31); c.v("uM31Pole", Hover.M31_POLE); c.f("uM31Size", hover.m31.toFloat())
    }

    // ------------------------------------------------------------------ other universes

    private fun tempOf(u: Universe) = (if (u.home) look.temp else u.temp).toFloat()

    private fun rideLight(p: Program) {
        val w = ride.worlds
        p.i("uExit", ride.exit); p.f("uPast", ride.pastLight.toFloat()); p.f("uSoft", ride.soft.toFloat())
        p.f("uTemp", tempOf(w[0])); p.f("uTempB", tempOf(w[1])); p.f("uTempX", tempOf(w[3]))
    }

    private fun worlds(c: Program) {
        val w = ride.worlds
        for (i in 0..3) {
            val u = w[i]
            // skies that can't be in view yet don't have to be ready
            c.tex(SKY[i], GLES30.GL_TEXTURE_CUBE_MAP, if (u.home || !ride.canSee(i)) milky else skies.sky(u))
            c.m3(ROT[i], ride.turns[i].gl()); c.f(STAR[i], u.stars.x.toFloat(), u.stars.y.toFloat(), u.stars.z.toFloat(), if (u.home) 1f else 0f)
        }
        val at = ride.objectIn; val u = w[max(at, 0)]
        c.i("uObjIn", at); c.i("uObjKind", max(u.world, 0)); c.f("uObjFade", ride.objectFade.toFloat())
        c.tex("uMap", GLES30.GL_TEXTURE_CUBE_MAP, if (at >= 0 && u.world >= 0) skies.map(u) else milky)
        val d = ride.objectAt - ride.here(); val far = max(d.len, 1e-3); val n = d / far
        c.f("uObj", n.x.toFloat(), n.y.toFloat(), n.z.toFloat(), (u.size / far).coerceAtMost(0.9).toFloat())
        val pole = ride.objectPole; val x = (pole cross V3(0.3, 0.9, 0.1)).unit(); val y = pole cross x; val s = clock * 0.004
        c.v("uObjPole", pole); c.m3("uObjRot", (M3.rot(V3.Z, s) * M3(x, y, pole).t()).gl()); c.v("uSunDir", ride.sunDir); c.v("uSunCol", u.sun)
        c.f("uSunSize", 0.02f); c.f("uClock", (clock % 3600).toFloat())
    }

    private companion object { val SKY = arrayOf("uSky0", "uSky1", "uSky2", "uSky3"); val ROT = arrayOf("uRot0", "uRot1", "uRot2", "uRot3"); val STAR = arrayOf("uStars0", "uStars1", "uStars2", "uStars3") }
}
