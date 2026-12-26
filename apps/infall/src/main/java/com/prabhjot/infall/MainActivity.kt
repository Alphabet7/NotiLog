package com.prabhjot.infall

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Choreographer
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.prabhjot.infall.engine.Controls
import com.prabhjot.infall.engine.Engine
import com.prabhjot.infall.engine.Morsel
import com.prabhjot.infall.engine.Place
import com.prabhjot.infall.engine.Ride
import com.prabhjot.infall.engine.Stats
import com.prabhjot.infall.engine.TAG
import com.prabhjot.infall.room.ArRoom
import com.prabhjot.infall.room.GyroRoom
import com.prabhjot.infall.room.RoomSource
import com.prabhjot.infall.sense.FaceSpot
import com.prabhjot.infall.sense.Sound
import com.prabhjot.infall.sense.Tilt
import com.prabhjot.infall.sense.Touch
import com.prabhjot.infall.ui.Host
import com.prabhjot.infall.ui.InfallScreen
import com.prabhjot.infall.ui.InfallTheme
import com.prabhjot.infall.ui.InfallView
import com.prabhjot.infall.ui.UiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.function.Consumer

class MainActivity : ComponentActivity(), Host, Choreographer.FrameCallback {
    private val controls = Controls()
    private val stats = Stats()
    override val ui = UiState(controls)
    private lateinit var engine: Engine
    private lateinit var tilt: Tilt
    private lateinit var face: FaceSpot
    private lateinit var sound: Sound
    private lateinit var touch: Touch
    private var view: InfallView? = null
    private var room: RoomSource? = null
    private var resumed = false
    private var lastFrame = 0L
    private var arWait: Job? = null
    private var askedForAr = false
    private var swallowed = 0
    private var chatty = false
    private val tiltHint = "Tilt the phone to look around inside. With the camera, it follows your eyes."
    private val prefs by lazy { getSharedPreferences("infall", MODE_PRIVATE) }
    private val thermal = PowerManager.OnThermalStatusChangedListener { engine.heat = it }
    private var headroom: Consumer<android.view.Display>? = null

    private val camera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        ui.cameraAllowed = ok
        ui.cameraBlocked = !ok && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
        when (ui.place) {
            Place.ROOM -> if (ok) openRoom()
            Place.GLASS -> if (ok) face.start() else ui.hint = tiltHint
            else -> Unit
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(0), androidx.activity.SystemBarStyle.dark(0))
        window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
        load()
        engine = Engine(assets, controls, stats)
        engine.onProblem = { runOnUiThread { ui.problem = it } }
        engine.onWalkedIn = { runOnUiThread { if (!ui.riding) fall() } }
        engine.onRoomTrouble = { r -> runOnUiThread { runCatching { r.pause(); r.close() }; if (room === r) { room = null; if (ui.place == Place.ROOM) { if (r is ArRoom) use(GyroRoom(this)) else ui.roomNote = "The camera stopped. Tap Space, then Room." } } } }
        engine.onWalkedHome = { runOnUiThread { if (ui.riding) comeHome() } }
        tilt = Tilt(this, engine); face = FaceSpot(this, engine); sound = Sound(engine); touch = Touch(this, engine)
        ui.cameraAllowed = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        ui.hdrPossible = Build.VERSION.SDK_INT >= 34 && display?.isHdr == true && display?.isHdrSdrRatioAvailable == true
        ui.hdr = ui.hdrPossible && prefs.getBoolean("hdr", false)
        applyHdr()
        testHooks()
        setContent {
            InfallTheme {
                InfallScreen(this) {
                    key(ui.hdr) {
                        AndroidView({ c -> InfallView(c, engine, ui.hdr).also { v -> view = v; if (resumed) v.onResume() else v.onPause() } }, Modifier.fillMaxSize(), onRelease = { it.onPause() })
                    }
                }
            }
        }
        lifecycleScope.launch { watch() }
        if (!prefs.getBoolean("met", false)) lifecycleScope.launch { delay(5200); ui.hint = "Drag to fly around it. Pinch to get closer."; delay(5000); ui.hint = null; prefs.edit().putBoolean("met", true).apply() }
    }

    /** Lets the automatic test run start in a given state. Harmless otherwise. */
    private fun testHooks() {
        if (intent.getBooleanExtra("awake", false)) ui.stayAwake = true
        intent.getStringExtra("place")?.let { p -> runCatching { Place.valueOf(p) }.getOrNull()?.let { lifecycleScope.launch { delay(300); go(it) } } }
        if (intent.hasExtra("detail")) ui.detail = intent.getFloatExtra("detail", 0.4f)
        if (intent.getBooleanExtra("panel", false)) ui.panel = true
        chatty = intent.getBooleanExtra("chatty", false)
        if (intent.getBooleanExtra("bare", false)) ui.bare = true
        when (intent.getStringExtra("act")) {
            "fall" -> lifecycleScope.launch { while (!engine.firstFrame) delay(50); fall() }
            "star" -> lifecycleScope.launch { while (!engine.firstFrame) delay(50); throwIn(Morsel.STAR, 0.72f, 0.80f, null, null) }
            "eat" -> lifecycleScope.launch { while (!engine.roomTracking) delay(50); delay(1500); eatRoom(true) }
        }
        engine.fixedStep = intent.getFloatExtra("frame", 0f).toDouble()
        engine.skipRide = intent.getFloatExtra("skip", 0f).toDouble()
        engine.maxStep = intent.getFloatExtra("step", 0.05f).toDouble().coerceIn(0.05, 1.0)
    }

    private suspend fun watch() {
        var n = 0
        while (lifecycleScope.isActive) {
            delay(if (resumed) 60 else 400)
            val r = engine.ride
            ui.caption = if (ui.riding) r.caption else 0
            if (ui.riding && r.beyond != ui.beyond) { ui.beyond = r.beyond; if (r.beyond) sound.hit(3) }
            engine.fixedScale = ui.detail
            touch.follow(SystemClock.elapsedRealtime())
            legs()
            val s = engine.feeder.out.swallowed
            if (s != swallowed) { swallowed = s; sound.hit(1); touch.gone() }
            if (ui.labels || n % 4 == 0) { ui.holeX = engine.holeX; ui.holeY = engine.holeY; ui.holeR = engine.holeR; ui.axisX = engine.axisX; ui.axisY = engine.axisY; ui.viewW = maxOf(stats.width, 1); ui.viewH = maxOf(stats.height, 1) }
            if (n++ % 8 == 0) {
                if (ui.panel) ui.numbers = "${"%.0f".format(stats.fps)} fps · GPU ${"%.1f".format(stats.gpuMs)} ms · rays ${(stats.scale * 100).toInt()}% of ${stats.width}×${stats.height}\n" +
                    "heat ${stats.heat} · screen ${"%.1f".format(engine.headroom)}× white${if (engine.hdrSurface) " (HDR)" else ""}${if (ui.place == Place.GLASS) if (engine.eyeSpot.seen) " · eyes followed" else " · tilt" else ""}${if (ui.place == Place.ROOM) if (room?.walkable == true) " · walking" else " · turning" else ""}\n${stats.renderer}"
                roomNote()
            }
            if (chatty && n % 25 == 0) Log.i(TAG, "stats fps=${stats.fps} gpu=${stats.gpuMs} scale=${stats.scale} size=${stats.width}x${stats.height} place=${ui.place} leg=${engine.ride.leg} r=${engine.ride.radius} swallowed=${engine.feeder.out.swallowed} flare=${engine.feeder.out.flare} devour=${engine.devour} ${engine.bearings}")
        }
    }

    private var leg = Ride.Leg.NONE
    private fun legs() {
        val l = engine.ride.leg
        if (l == leg) return
        leg = l
        when (l) {
            Ride.Leg.INSIDE -> touch.gone()
            Ride.Leg.RING -> { sound.hit(2); touch.swell(1400, 1f) }
            Ride.Leg.BEYOND -> touch.swell(900, 0.5f)
            else -> Unit
        }
    }

    private var roomSince = 0L; private var told = 0
    private fun roomNote() {
        if (ui.place != Place.ROOM || !ui.cameraAllowed) { ui.roomNote = null; ui.roomReady = false; return }
        val track = engine.roomTracking; ui.roomReady = track
        val now = SystemClock.elapsedRealtime()
        if (track && told == 0) { told = 1; roomSince = now }
        ui.roomNote = when {
            room == null -> "Getting the camera ready"
            !track -> "Move the phone slowly so it can find your room"
            now - roomSince < 6000 -> if (room?.walkable == true) "Walk around it. It's really there." else "Turn to look around it"
            now - roomSince < 13000 && room?.walkable == true -> "Put your hand in front of it. Or walk right in."
            engine.lookFor == 1 -> "It's to your right"
            engine.lookFor == 2 -> "It's to your left"
            engine.lookFor == 3 -> "Look up"
            engine.lookFor == 4 -> "Look down"
            engine.lookFor == 5 -> "It's behind you"
            else -> null
        }
    }

    // ------------------------------------------------------------------------------------- Host

    override fun go(place: Place) {
        if (place == ui.place) return
        touch.tick(0.7f); ui.hint = null; ui.labels = false; ui.eating = false
        if (ui.place == Place.ROOM) closeRoom()
        if (ui.place == Place.GLASS) face.stop()
        ui.place = place; engine.place = place; told = 0
        measure()
        when (place) {
            Place.ROOM -> if (ui.cameraAllowed) openRoom() else if (!ui.cameraBlocked) askCamera()
            Place.GLASS -> if (ui.cameraAllowed) face.start() else if (ui.cameraBlocked) ui.hint = tiltHint else askCamera()
            else -> Unit
        }
        awake()
    }

    private fun openRoom() {
        if (room != null) return
        arWait?.cancel()
        arWait = lifecycleScope.launch {
            for (i in 0 until 40) {
                when (ArRoom.prepare(this@MainActivity, !askedForAr)) {
                    ArRoom.Companion.Need.READY -> { ArRoom.open(this@MainActivity)?.let { use(it); return@launch }; break }
                    ArRoom.Companion.Need.CHECKING -> delay(250)
                    // the system's own install page is up now; onResume carries on from here
                    ArRoom.Companion.Need.INSTALLING -> { askedForAr = true; return@launch }
                    ArRoom.Companion.Need.NO -> break
                }
            }
            Log.i(TAG, "no motion tracking, using the gyroscope")
            if (ui.place == Place.ROOM) use(GyroRoom(this@MainActivity))
        }
    }

    private fun use(r: RoomSource) {
        try { room = r; measure(); if (resumed) r.resume(); engine.room = r }
        catch (e: Exception) {
            Log.w(TAG, "room: ${e.message}")
            room = null; runCatching { r.close() }
            if (r is ArRoom) use(GyroRoom(this)) else ui.roomNote = "The camera is busy in another app"
        }
    }

    private fun closeRoom() {
        arWait?.cancel()
        val r = room ?: return
        room = null; engine.room = null
        // let the drawing thread finish with it first
        view?.queueEvent { runOnUiThread { r.pause(); r.close() } } ?: run { r.pause(); r.close() }
    }

    override fun askCamera() {
        if (ui.cameraBlocked) startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) else camera.launch(Manifest.permission.CAMERA)
    }
    override fun drag(dx: Float, dy: Float) { view?.queueEvent { engine.drag(dx.toDouble(), dy.toDouble()) } }
    override fun pinch(k: Float) { view?.queueEvent { engine.pinch(k.toDouble()) } }
    override fun turn(t: Float) { view?.queueEvent { engine.turn(t.toDouble()) } }
    override fun recenter() { touch.tick(); view?.queueEvent { engine.recenter() } }
    override fun throwIn(m: Morsel, x: Float, y: Float, vx: Float?, vy: Float?) { touch.release(); sound.hit(0); view?.queueEvent { engine.throwIn(m, x.toDouble(), y.toDouble(), vx?.toDouble(), vy?.toDouble()) } }

    override fun fall() {
        if (ui.riding) return
        if (ui.place == Place.GLASS) go(Place.SPACE)
        ui.riding = true; ui.beyond = false; ui.tray = false; ui.labels = false; ui.tune = false; ui.hint = null; ui.eating = false
        view?.queueEvent { engine.healRoom(); engine.beginRide() }
        touch.swell(700, 0.6f); awake()
    }
    override fun comeHome() { ui.riding = false; ui.beyond = false; sound.hit(1); touch.gone(); view?.queueEvent { engine.endRide() }; awake() }

    override fun eatRoom(on: Boolean) { ui.eating = on; if (on) touch.swell(1200, 0.8f); view?.queueEvent { if (on) engine.startDevour() else engine.healRoom() } }
    override fun tick(s: Float) = touch.tick(s)
    override fun setHdr(on: Boolean) { ui.hdr = on; prefs.edit().putBoolean("hdr", on).apply(); applyHdr() }

    override fun save() {
        prefs.edit().putFloat("spin", controls.spin.toFloat()).putFloat("temp", controls.temp.toFloat()).putFloat("disc", controls.disc.toFloat()).putFloat("gas", controls.gas.toFloat()).putFloat("pace", controls.pace.toFloat())
            .putFloat("dim", controls.dim.toFloat()).putBoolean("sound", controls.sound).putBoolean("haptics", controls.haptics).putBoolean("panel", ui.panel).putFloat("detail", ui.detail ?: 0f).apply()
    }
    private fun load() {
        controls.spin = prefs.getFloat("spin", 0.90f).toDouble(); controls.temp = prefs.getFloat("temp", 5200f).toDouble(); controls.disc = prefs.getFloat("disc", 16f).toDouble(); controls.gas = prefs.getFloat("gas", 1f).toDouble(); controls.pace = prefs.getFloat("pace", 14f).toDouble()
        controls.dim = prefs.getFloat("dim", 0.5f).toDouble(); controls.sound = prefs.getBoolean("sound", true); controls.haptics = prefs.getBoolean("haptics", true); ui.panel = prefs.getBoolean("panel", false); ui.detail = prefs.getFloat("detail", 0f).takeIf { it > 0.1f }
    }

    // ------------------------------------------------------------------------------------- phone

    private fun awake() { val on = ui.place != Place.SPACE || ui.riding; if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }

    private fun turned() = display?.rotation ?: 0

    private fun measure() {
        val m = resources.displayMetrics; val b = windowManager.currentWindowMetrics.bounds
        engine.halfWidth = b.width() / m.xdpi.coerceIn(80f, 900f) * 0.0254 / 2; engine.halfHeight = b.height() / m.ydpi.coerceIn(80f, 900f) * 0.0254 / 2
        tilt.rotation = turned(); face.rotation = turned()
        room?.display(turned(), b.width(), b.height())
    }

    @SuppressLint("NewApi")
    private fun applyHdr() {
        if (Build.VERSION.SDK_INT < 34) return
        window.colorMode = if (ui.hdr) ActivityInfo.COLOR_MODE_HDR else ActivityInfo.COLOR_MODE_DEFAULT
        val d = display ?: return
        headroom?.let { d.unregisterHdrSdrRatioChangedListener(it) }; headroom = null
        engine.headroom = 1f
        if (ui.hdr) { val l = Consumer<android.view.Display> { x -> engine.headroom = x.hdrSdrRatio }; headroom = l; d.registerHdrSdrRatioChangedListener(mainExecutor, l); engine.headroom = d.hdrSdrRatio }
    }

    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); window.decorView.post { measure() } }

    override fun doFrame(t: Long) {
        if (!resumed) return
        val gap = 1e9 / engine.targetFps
        if (t - lastFrame >= gap - 2_500_000) { lastFrame = t; view?.requestRender() }
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        ui.cameraAllowed = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val pm = getSystemService(PowerManager::class.java)
        engine.heat = pm.currentThermalStatus; pm.addThermalStatusListener(mainExecutor, thermal)
        engine.targetFps = if (pm.isPowerSaveMode) 30.0 else 60.0
        measure()
        view?.onResume(); tilt.resume(); sound.start()
        room?.let { r -> try { r.resume() } catch (e: Exception) { Log.w(TAG, "camera: ${e.message}"); closeRoom(); openRoom() } }
        if (ui.place == Place.ROOM && room == null && ui.cameraAllowed && arWait?.isActive != true) openRoom()
        if (ui.place == Place.GLASS && ui.cameraAllowed) face.start()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onPause() {
        resumed = false
        view?.onPause(); room?.pause(); face.stop(); tilt.pause(); sound.stop(); touch.stop()
        getSystemService(PowerManager::class.java).removeThermalStatusListener(thermal)
        super.onPause()
    }

    override fun onDestroy() { closeRoom(); super.onDestroy() }
}
