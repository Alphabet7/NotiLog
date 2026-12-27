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
import com.prabhjot.infall.engine.Descent
import com.prabhjot.infall.engine.Engine
import com.prabhjot.infall.engine.Morsel
import com.prabhjot.infall.engine.Place
import com.prabhjot.infall.engine.Flight
import com.prabhjot.infall.engine.Hover
import com.prabhjot.infall.engine.Stats
import com.prabhjot.infall.engine.TAG
import com.prabhjot.infall.room.ArRoom
import com.prabhjot.infall.room.GyroRoom
import com.prabhjot.infall.room.RoomSource
import com.prabhjot.infall.sense.FaceSpot
import com.prabhjot.infall.sense.Head
import com.prabhjot.infall.sense.Recorder
import com.prabhjot.infall.sense.Sound
import com.prabhjot.infall.sense.Tilt
import com.prabhjot.infall.sense.Touch
import com.prabhjot.infall.shop.Edition
import com.prabhjot.infall.shop.Shop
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
import kotlin.math.roundToInt

class MainActivity : ComponentActivity(), Host, Choreographer.FrameCallback {
    private val controls = Controls()
    private val stats = Stats()
    override val ui = UiState(controls)
    private lateinit var engine: Engine
    private lateinit var tilt: Tilt
    private lateinit var face: FaceSpot
    private lateinit var sound: Sound
    private lateinit var touch: Touch
    private lateinit var head: Head
    private lateinit var recorder: Recorder
    override val shop: Shop by lazy { Edition.shop(this) }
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
        engine.onWalkedIn = { runOnUiThread { if (!ui.busy) fall() } }
        engine.onRoomTrouble = { r -> runOnUiThread { runCatching { r.pause(); r.close() }; if (room === r) { room = null; if (ui.place == Place.ROOM) { if (r is ArRoom) use(GyroRoom(this)) else ui.roomNote = "The camera stopped. Tap Space, then Room." } } } }
        engine.onCrashed = { runOnUiThread { if (ui.crashing) { ui.crashing = false; ui.revision++; sayStill(R.string.cr_end, 9000); awake() } } }
        recorder = Recorder(this) { uri -> runOnUiThread { ui.filming = null; if (uri != null) { ui.saved = uri; touch.release(); lifecycleScope.launch { delay(12000); if (ui.saved == uri) ui.saved = null } } else { ui.hint = "The film couldn't be saved"; lifecycleScope.launch { delay(4000); ui.hint = null } } } }
        engine.onPicture = { w, h, l -> if (recorder.on) recorder.frame(w, h, l) }
        engine.onNewContext = { recorder.forget() }
        head = Head(this) { engine.descent.phone = it }
        tilt = Tilt(this, engine); face = FaceSpot(this, engine); sound = Sound(engine).also { it.ear = { b -> if (recorder.on) recorder.hear(b) } }; touch = Touch(this, engine)
        ui.cameraAllowed = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        ui.hdrPossible = Build.VERSION.SDK_INT >= 34 && display?.isHdr == true && display?.isHdrSdrRatioAvailable == true
        ui.hdr = ui.hdrPossible && prefs.getBoolean("hdr", false)
        applyHdr(); ledger()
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
            "ring", "other" -> lifecycleScope.launch { while (!engine.firstFrame) delay(50); fall(); pilot(intent.getStringExtra("act") == "ring") }
            "hover" -> lifecycleScope.launch { while (!engine.firstFrame) delay(50); hover(); while (ui.hovering && !ui.deepEnough) delay(50); sink(true) }
            "door", "far" -> lifecycleScope.launch { while (!engine.roomTracking) delay(50); delay(2500); openDoor(); if (intent.getStringExtra("act") == "far") { delay(300); while (!ui.away) { delay(1500); stepThrough() } } }
            "crash" -> lifecycleScope.launch { while (!(engine.firstFrame && (ui.place != Place.ROOM || engine.roomTracking))) delay(50); collide() }
            "deep" -> { ui.words = true; lifecycleScope.launch { while (!engine.firstFrame) delay(50); deep(); val at = intent.getFloatExtra("at", 0f).toDouble(); if (at > 0) view?.queueEvent { engine.descent.hurry(at) } } }
            "fall" -> lifecycleScope.launch { while (!engine.firstFrame) delay(50); fall() }
            "star" -> lifecycleScope.launch { while (!engine.firstFrame) delay(50); throwIn(Morsel.STAR, 0.72f, 0.80f, null, null) }
            "stalk" -> { ui.words = true; lifecycleScope.launch { while (!engine.roomTracking) delay(50); delay(2500); deep() } }
            "eat" -> lifecycleScope.launch { while (!engine.roomTracking) delay(50); delay(1500); eatRoom(true) }
        }
        if (intent.getBooleanExtra("race", false)) lifecycleScope.launch { while (!engine.firstFrame) delay(50); while (true) { race(); do delay(200) while (engine.race.on); delay(4000) } }
        engine.fixedStep = intent.getFloatExtra("frame", 0f).toDouble(); engine.stamp = intent.getBooleanExtra("stamp", false)
        engine.skipRide = intent.getFloatExtra("skip", 0f).toDouble()
        engine.maxStep = intent.getFloatExtra("step", 0.05f).toDouble().coerceIn(0.05, 1.0)
    }

    private suspend fun watch() {
        var n = 0
        while (lifecycleScope.isActive) {
            delay(if (resumed) 60 else 400)
            now()
            if (recorder.on) { val s = recorder.seconds.toInt(); ui.filming = "%d:%02d".format(s / 60, s % 60) }
            engine.fixedScale = ui.detail
            touch.follow(SystemClock.elapsedRealtime())
            val s = engine.feeder.out.swallowed
            if (s != swallowed) { swallowed = s; sound.hit(1); touch.gone() }
            if (ui.labels || n % 4 == 0) { ui.holeX = engine.holeX; ui.holeY = engine.holeY; ui.holeR = engine.holeR; ui.axisX = engine.axisX; ui.axisY = engine.axisY; ui.viewW = maxOf(stats.width, 1); ui.viewH = maxOf(stats.height, 1) }
            if (n++ % 8 == 0) {
                if (ui.panel) {
                    ui.fps = stats.fps.roundToInt(); ui.frameMs = if (stats.ms > 0) "${"%.1f".format(stats.ms)} ms a frame" else ""
                    ui.rays = (if (stats.scale > 0.995f) "Full detail" else "${(stats.scale * 100).roundToInt()}% detail") + " at ${stats.width} × ${stats.height}. The phone is ${when (stats.heat) { 0 -> "cool"; 1 -> "warm"; 2 -> "hot"; else -> "very hot" }}." + if (engine.lattice.works) "" else " The faster way doesn't run on this graphics chip, so this is the old one."
                    ui.numbers = "Screen ${"%.1f".format(engine.headroom)}× white${if (engine.hdrSurface) " (HDR)" else ""}${if (ui.place == Place.GLASS) if (engine.eyeSpot.seen) " · eyes followed" else " · tilt" else ""}${if (ui.place == Place.ROOM) if (room?.walkable == true) " · walking" else " · turning" else ""}\n${stats.renderer}${if (engine.lattice.works) "" else "\n${engine.lattice.why}"}"
                    ui.racing = engine.race.on; ui.laps = engine.race.laps
                }
                roomNote()
            }
            if (n % 160 == 0) engine.warmth = getSystemService(PowerManager::class.java).getThermalHeadroom(10).takeIf { it.isFinite() } ?: 0f
            if (chatty && n % 25 == 0) Log.i(TAG, "stats fps=${stats.fps} ms=${stats.ms} target=${stats.target} scale=${stats.scale} size=${stats.width}x${stats.height} place=${ui.place} leg=${engine.ride.leg} r=${engine.ride.radius} way=${engine.ride.me.way} hov=${engine.hover.phase} age=${engine.hover.age} door=${if (engine.door.on) "${engine.door.side} ${engine.door.rel.len}" else "-"} tau=${if (engine.crash.on) engine.crash.tau else 0.0} deep=${engine.descent.part} r=${engine.descent.radius} left=${engine.descent.left} stalk=${if (engine.stalk.on) engine.stalk.near else -1.0} swallowed=${engine.feeder.out.swallowed} flare=${engine.feeder.out.flare} devour=${engine.devour} ${engine.bearings}")
        }
    }

    private var still = 0; private var stillTill = 0L
    private fun sayStill(id: Int, ms: Long) { still = id; stillTill = SystemClock.elapsedRealtime() + ms }

    /** What the ride, the hover or the crash is up to: words, clocks, sound and touch. */
    private fun now() {
        val r = engine.ride; val h = engine.hover; val c = engine.crash
        ui.caption = when {
            ui.stalked -> engine.stalk.caption; ui.deep -> engine.descent.caption; ui.riding -> r.caption; ui.hovering && h.on -> h.caption; ui.crashing && c.on -> c.caption; ui.doorway -> engine.door.caption
            still != 0 && SystemClock.elapsedRealtime() < stillTill -> still
            else -> 0
        }
        while (true) when (r.events.poll() ?: break) {
            1 -> { touch.gone(); sound.hit(4); eaten("you") }
            2 -> { sound.hit(2); touch.swell(1400, 1f) }
            3 -> touch.swell(900, 0.7f)
            4 -> { touch.gone(); sound.hit(5) }
            5 -> { touch.swell(1100, 0.8f); sound.hit(2) }
            6 -> { touch.swell(700, 0.35f); sound.hit(3) }
        }
        while (true) when (h.events.poll() ?: break) { 2 -> touch.swell(1200, 0.5f); 3 -> sound.hit(3); 4 -> { sound.hit(5); touch.swell(1800, 0.8f) } }
        var beat = false
        while (true) when (c.events.poll() ?: break) { 1 -> beat = true; 2 -> { touch.crash(); sound.hit(4) }; 3 -> sound.hit(5) }
        if (beat) touch.beat(c.strength.toFloat())
        if (ui.riding && r.on) {
            ui.along = r.along.toFloat(); ui.arrived = r.arrived; ui.heat = r.heat.toFloat()
            ui.stage = when (r.leg) {
                Flight.Leg.FALL -> if (r.depthCount == 0) "Falling" else "Falling again"
                Flight.Leg.INSIDE -> "Past the horizon"
                Flight.Leg.RING -> if (r.me.way == 1) "Near the ring" else "Thrown back"
                Flight.Leg.THROUGH -> if (r.arrived) r.worlds[2].name.ifEmpty { "Somewhere new" } else "Through the ring"
                Flight.Leg.OUT -> "Inside a white hole"
                Flight.Leg.BEYOND -> if (r.arrived) r.worlds[3].name.ifEmpty { "Somewhere new" } else "Another universe"
                else -> ui.stage
            }
        }
        if (ui.hovering) {
            if (h.phase == Hover.Phase.OFF) { if (hoverBegan) { ui.hovering = false; ui.heat = 0f; ui.ahead = if (h.aged) Hover.years(h.age) else null; if (!h.aged) sayStill(R.string.hov_gone, 6000); awake() } }
            else {
                hoverBegan = true
                val s = h.mine.toInt(); ui.myClock = "%d:%02d".format(s / 60, s % 60); ui.homeClock = Hover.years(h.age).replaceFirstChar { it.uppercase() }
                ui.rate = when { h.phase == Hover.Phase.UP || h.phase == Hover.Phase.GONE -> ""; else -> Hover.pace(h.rate) + if (h.magnified) "\nThe sky is magnified so you can see it." else "" }
                ui.magnified = h.magnified; ui.deepEnough = h.phase == Hover.Phase.STILL; ui.heat += ((if (h.sinking) 1f else 0f) - ui.heat) * 0.3f
                ui.stage = when (h.phase) { Hover.Phase.DOWN -> "Going down"; Hover.Phase.UP -> "Coming up"; Hover.Phase.GONE -> "The end"; else -> "At the edge" }
            }
        }
        if (ui.doorway) {
            val d = engine.door
            if (!d.on) { if (doorSince++ > 20) { ui.doorway = false; ui.away = false; awake() } }
            else {
                doorSince = 0; ui.away = d.side == 1; ui.gliding = d.gliding; ui.stage = if (ui.away) d.place.sky.name else "A doorway"
                while (true) when (d.events.poll() ?: break) { 1 -> { touch.swell(1300, 0.9f); sound.hit(5) }; 2 -> { touch.swell(900, 0.7f); sound.hit(1) } }
            }
        }
        if (ui.stalked) stalkNow() else if (ui.deep) deepNow()
        if (ui.crashing) ui.stage = if (c.tau > 0) "Two black holes" else "One black hole"
    }
    private var deepBegan = false
    /** Seconds of the fall that are free: up to where you learn that an engine is all that holds you. */
    private val TASTE = 47.0
    private fun deepNow() {
        val d = engine.descent
        if (!d.on) { if (deepBegan) { ui.deep = false; head.stop(); touch.stop(); awake() }; return }
        deepBegan = true
        if (!shop.shelf.open && d.clock > TASTE) { leave(); ui.tasted = true; ask(); return }
        ui.word = d.word; ui.sent = d.sent; ui.clocks = d.clocks; ui.myClock = d.mine.toInt().let { "%d:%02d".format(it / 60, it % 60) }; ui.homeClock = Hover.years(d.home).replaceFirstChar { it.uppercase() }
        ui.trapped = d.need >= 1; ui.needs = if (d.need > 0) "${Descent.speed(d.need)} of light speed to get away" else ""
        ui.canTurn = d.canTurn; ui.left = d.left.takeIf { it >= 0 && d.part == Descent.Part.INSIDE && d.counting }?.let { Descent.until(it) }; ui.lastSeconds = d.left in 0.0..10.0
        ui.scale = d.scale.toFloat(); ui.ring = d.ring.toFloat(); ui.fog = (d.fog * (0.35 + 0.65 * d.light)).toFloat(); ui.over = d.over
        if (d.scale > 0) { ui.holeX = engine.holeX; ui.holeY = engine.holeY; ui.holeR = engine.holeR }
        while (true) when (d.events.poll() ?: break) {
            1 -> touch.heart(when (d.part) { Descent.Part.FAR -> 0.12f; Descent.Part.DOWN -> 0.38f; Descent.Part.EDGE -> 0.32f; Descent.Part.DARK -> 1f; Descent.Part.INSIDE -> 0.75f; else -> 0.3f })
            2 -> touch.tick(0.5f)
            3 -> touch.swell(300, 0.8f)
            4 -> touch.swell(1500, 1f)
            5 -> touch.last()
            6 -> { touch.stop(); eaten("you") }
        }
    }
    private fun stalkNow() {
        val s = engine.stalk
        if (!s.on) { if (deepBegan) { ui.deep = false; ui.stalked = false; touch.stop(); awake() }; return }
        deepBegan = true; ui.over = s.over; ui.fog = 0f
        while (true) when (s.events.poll() ?: break) { 1 -> touch.heart((0.12 + 0.7 * s.near).toFloat()); 2 -> touch.swell(420, 0.6f); 3 -> touch.gone(); 4 -> touch.stop() }
    }
    private var hoverBegan = false; private var doorSince = 0

    private var roomSince = 0L; private var told = 0
    private fun roomNote() {
        if (ui.place != Place.ROOM || !ui.cameraAllowed || ui.doorway) { ui.roomNote = null; ui.roomReady = false; return }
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
    override fun throwIn(m: Morsel, x: Float, y: Float, vx: Float?, vy: Float?) { touch.release(); eaten(m.name); sound.hit(0); view?.queueEvent { engine.throwIn(m, x.toDouble(), y.toDouble(), vx?.toDouble(), vy?.toDouble()) } }

    override fun fall() {
        if (ui.busy) return
        if (ui.place == Place.GLASS) go(Place.SPACE)
        ui.riding = true; calm(); ui.stage = "Falling"; ui.along = 0f; ui.arrived = false
        view?.queueEvent { engine.healRoom(); engine.beginRide() }
        touch.swell(700, 0.6f); awake()
    }
    private fun calm() { ui.tray = false; ui.labels = false; ui.tune = false; ui.hint = null; ui.eating = false; ui.heat = 0f; still = 0 }
    override fun comeHome() { ui.riding = false; ui.heat = 0f; sound.hit(1); touch.gone(); view?.queueEvent { engine.endRide() }; awake() }
    override fun burn(on: Boolean) { engine.ride.burning = on && ui.riding; if (on) touch.swell(260, 0.5f) }
    override fun turnRound() { view?.queueEvent { engine.ride.turnRound() } }
    override fun fallAgain() { if (!ui.riding) return; ui.arrived = false; ui.along = 0f; touch.swell(700, 0.6f); view?.queueEvent { engine.fallAgain() } }

    override fun hover() {
        if (ui.busy) return
        if (ui.place != Place.SPACE) go(Place.SPACE)
        ui.hovering = true; hoverBegan = false; calm(); ui.stage = "Going down"; ui.myClock = "0:00"; ui.homeClock = "0:00"; ui.rate = ""; ui.deepEnough = false; ui.ahead = null
        view?.queueEvent { engine.beginHover() }; touch.swell(1200, 0.6f); awake()
    }
    override fun sink(on: Boolean) { engine.hover.sinking = on && ui.hovering; if (on) touch.tick(0.8f) }
    override fun rise(on: Boolean) { engine.hover.rising = on && ui.hovering; if (on) touch.tick(0.5f) }
    override fun today() { ui.ahead = null; view?.queueEvent { engine.today() } }

    override fun collide() {
        if (ui.busy) return
        if (ui.place == Place.GLASS) go(Place.SPACE)
        ui.crashing = true; calm(); ui.stage = "Two black holes"
        view?.queueEvent { engine.healRoom(); engine.beginCrash() }; touch.swell(900, 0.5f); awake()
    }

    override fun ask() { calm(); ui.asking = true }
    override fun buy() { touch.tick(); shop.buy(this) }
    override fun deep() {
        if (ui.busy) return
        // the one in the room has nothing to show for free; the fall lets you see how it starts
        if (ui.place == Place.ROOM && !shop.shelf.open) { ask(); return }
        ui.tasted = false; shop.shelf.note = null
        if (ui.place == Place.ROOM) {
            ui.asking = false; calm(); deepBegan = false; ui.caption = 0; ui.word = 0; ui.over = false; ui.canTurn = false; ui.clocks = false; ui.left = null; ui.scale = 0f; ui.fog = 0f; ui.stalked = true; ui.deep = true
            view?.queueEvent { engine.healRoom(); engine.beginStalk() }; touch.tick(0.4f); awake(); return
        }
        if (ui.place != Place.SPACE) go(Place.SPACE)
        ui.asking = false; calm(); deepBegan = false; ui.caption = 0; ui.word = 0; ui.over = false; ui.canTurn = false; ui.clocks = false; ui.left = null; ui.scale = 0f; ui.fog = 0f; ui.deep = true
        head.start(); view?.queueEvent { engine.beginDescent() }; touch.tick(0.4f); awake()
    }
    override fun turnBack(on: Boolean) { engine.descent.held = on && ui.deep; if (on) { if (engine.descent.need < 1) touch.swell(500, 0.4f) else touch.tick(0.25f) } }

    override fun trueSize(what: Int) {
        touch.tick(0.8f); ui.tune = false
        // the hole's own unit of length is 4.435 mm for one Earth; the room's usual hole has 20 mm
        controls.massScale = when (what) { 1 -> 4.435 / 20; 2 -> 17.15 * 4.435 / 20; else -> 1.0 }
        ui.hint = when (what) { 1 -> "The whole Earth, squeezed until light can't leave it. The dark part is 5 centimetres across. Everyone who ever lived would be in there."; 2 -> "Neptune, seventeen times as heavy as Earth, and you could put your arms round it."; else -> null }; save()
        val h = ui.hint; if (h != null) lifecycleScope.launch { delay(12000); if (ui.hint == h) ui.hint = null }
    }
    override fun wallpaper() {
        val me = android.content.ComponentName(this, Wallpaper::class.java)
        try { startActivity(Intent(android.app.WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(android.app.WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, me)) }
        catch (e: Exception) { try { startActivity(Intent(android.app.WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) } catch (e: Exception) { ui.tune = false; ui.hint = "This phone doesn't take moving wallpapers"; lifecycleScope.launch { delay(4000); ui.hint = null } } }
    }

    // --- what it has eaten
    private fun eaten(what: String) { prefs.edit().putInt("ate_$what", prefs.getInt("ate_$what", 0) + 1).apply(); ledger() }
    private fun ledger() {
        val things = Morsel.entries.mapNotNull { m -> val n = prefs.getInt("ate_${m.name}", 0); if (n == 0) null else "$n ${if (n == 1) m.title.lowercase().replace("rc ", "RC ") else m.many}" }.toMutableList()
        val me = prefs.getInt("ate_you", 0); if (me > 0) things += "you" + when (me) { 1 -> ""; 2 -> ", twice"; else -> ", $me times" }
        ui.ledger = if (things.isEmpty()) "" else "Eaten so far: " + (if (things.size == 1) things[0] else things.dropLast(1).joinToString(", ") + " and " + things.last())
    }

    override fun film(on: Boolean) {
        ui.saved = null
        if (on) { if (recorder.begin(stats.width, stats.height)) { ui.filming = "0:00"; touch.gone() } else ui.hint = "This phone's video encoder said no" }
        else { recorder.end(); touch.tick() }
        awake()
    }
    override fun watch(share: Boolean) {
        val u = ui.saved ?: return
        val i = if (share) Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)
            else Intent(Intent.ACTION_VIEW).setDataAndType(u, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivity(i) } catch (e: Exception) { ui.hint = "No app here can open it" }
    }

    override fun openDoor() {
        if (ui.busy || ui.place != Place.ROOM) return
        ui.doorway = true; ui.away = false; doorSince = -40; calm(); ui.stage = "A doorway"
        view?.queueEvent { engine.healRoom(); engine.openDoor() }; touch.swell(1500, 0.6f); sound.hit(3); awake()
    }
    override fun stepThrough() { if (ui.doorway) view?.queueEvent { engine.door.glide() } }

    override fun leave() {
        when {
            ui.stalked -> { ui.deep = false; ui.stalked = false; touch.stop(); view?.queueEvent { engine.endStalk() }; awake() }
            ui.deep -> { ui.deep = false; engine.descent.held = false; head.stop(); touch.stop(); view?.queueEvent { engine.endDescent() }; awake() }
            // from the far side back takes you home first
            ui.doorway && ui.away && !ui.gliding -> stepThrough()
            ui.doorway -> { ui.doorway = false; ui.away = false; sound.hit(1); view?.queueEvent { engine.closeDoor() }; awake() }
            ui.riding -> comeHome()
            ui.hovering -> { val h = engine.hover; h.sinking = false; if (h.phase == Hover.Phase.UP || h.phase == Hover.Phase.GONE) view?.queueEvent { engine.endHover() } else view?.queueEvent { h.up() } }
            ui.crashing -> { ui.crashing = false; touch.tick(); view?.queueEvent { engine.endCrash() }; awake() }
        }
    }

    /** Flies one of the other routes by itself, for the automatic test run. */
    private suspend fun pilot(ring: Boolean) {
        while (ui.riding) {
            delay(30); val r = engine.ride
            if (ring) r.burning = r.leg == Flight.Leg.RING && r.me.way == 1 && r.radius < 0.42
            else { val push = r.leg == Flight.Leg.OUT; if (push && !r.burning) r.aimAcross(); r.burning = push }
        }
    }

    override fun eatRoom(on: Boolean) { ui.eating = on; if (on) touch.swell(1200, 0.8f); view?.queueEvent { if (on) engine.startDevour() else engine.healRoom() } }
    override fun race() { touch.tick(); ui.racing = true; view?.queueEvent { engine.beginRace() } }
    override fun oldWay(on: Boolean) { touch.tick(); ui.oldWay = on; engine.oldWay = on }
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

    private fun awake() { val on = ui.place != Place.SPACE || ui.busy || ui.filming != null; if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }

    private fun turned() = display?.rotation ?: 0

    private fun measure() {
        val m = resources.displayMetrics; val b = windowManager.currentWindowMetrics.bounds
        engine.halfWidth = b.width() / m.xdpi.coerceIn(80f, 900f) * 0.0254 / 2; engine.halfHeight = b.height() / m.ydpi.coerceIn(80f, 900f) * 0.0254 / 2
        tilt.rotation = turned(); face.rotation = turned(); head.rotation = turned()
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

    private var asked = 0.0
    override fun doFrame(t: Long) {
        if (!resumed) return
        val want = engine.targetFps; val gap = 1e9 / want
        if (want != asked) {
            asked = want
            // tells the screen how often there'll be a new picture; it refreshes faster only while that's worth it
            runCatching { view?.holder?.surface?.takeIf { it.isValid }?.setFrameRate(want.toFloat(), android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT) }
        }
        if (t - lastFrame >= gap - 2_500_000) { lastFrame = t; view?.requestRender() }
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onResume() {
        super.onResume()
        resumed = true; shop.look()
        ui.cameraAllowed = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val pm = getSystemService(PowerManager::class.java)
        engine.heat = pm.currentThermalStatus; pm.addThermalStatusListener(mainExecutor, thermal)
        engine.mostFps = if (pm.isPowerSaveMode) 30.0 else (display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: 60f).toDouble().coerceIn(60.0, 120.0); asked = 0.0
        measure()
        view?.onResume(); tilt.resume(); if (ui.deep) head.start(); sound.start()
        room?.let { r -> try { r.resume() } catch (e: Exception) { Log.w(TAG, "camera: ${e.message}"); closeRoom(); openRoom() } }
        if (ui.place == Place.ROOM && room == null && ui.cameraAllowed && arWait?.isActive != true) openRoom()
        if (ui.place == Place.GLASS && ui.cameraAllowed) face.start()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onPause() {
        resumed = false
        recorder.end()
        view?.onPause(); room?.pause(); face.stop(); tilt.pause(); head.stop(); sound.stop(); touch.stop()
        getSystemService(PowerManager::class.java).removeThermalStatusListener(thermal)
        super.onPause()
    }

    override fun onDestroy() { closeRoom(); shop.close(); super.onDestroy() }
}
