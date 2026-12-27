package com.prabhjot.infall.sense

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import com.prabhjot.infall.engine.Engine
import com.prabhjot.infall.engine.M3
import com.prabhjot.infall.engine.V3
import com.prabhjot.infall.engine.TAG
import java.util.concurrent.Executor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/** How far the phone is tipped away from how it has been held lately: small, smooth, always settling back. */
class Tilt(context: Context, private val engine: Engine) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private var gx = 0.0; private var gy = 0.0; private var t = 0L
    var rotation = 0

    fun resume() { sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) } }
    fun pause() { sensors.unregisterListener(this); t = 0 }
    override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
    override fun onSensorChanged(e: SensorEvent) {
        if (t != 0L) {
            val dt = ((e.timestamp - t) / 1e9).coerceIn(0.0, 0.05)
            val (ax, ay) = when (rotation) { 1 -> -e.values[1] to e.values[0]; 2 -> -e.values[0] to -e.values[1]; 3 -> e.values[1] to -e.values[0]; else -> e.values[0] to e.values[1] }
            val back = 1 - 0.35 * dt
            gx = ((gx + ay * dt) * back).coerceIn(-0.9, 0.9); gy = ((gy + ax * dt) * back).coerceIn(-0.9, 0.9)
            engine.tiltX = gx; engine.tiltY = gy
        }
        t = e.timestamp
    }
}

/** Which way the phone points, so that turning round with it turns your head. Only while something needs it. */
class Head(context: Context, private val tell: (M3?) -> Unit) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val m = FloatArray(9)
    @Volatile var rotation = 0
    private var on = false
    private var fix = M3.I; private var told: M3? = null
    private var gyroAt = 0L; private var movedAt = 0L
    fun start() {
        if (on) return
        fix = M3.I; told = null; gyroAt = 0L; movedAt = 0L
        sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)?.let { on = sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        if (on) sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }
    fun stop() { if (on) sensors.unregisterListener(this); on = false; tell(null) }
    override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_GYROSCOPE) {
            if (movedAt == 0L) movedAt = e.timestamp
            gyroAt = e.timestamp; val (a, b, c) = e.values; if (a * a + b * b + c * c > 0.015f * 0.015f) movedAt = e.timestamp
            return
        }
        SensorManager.getRotationMatrixFromVector(m, e.values)
        fun ax(i: Int) = V3(m[i].toDouble(), m[3 + i].toDouble(), m[6 + i].toDouble())
        val x = ax(0); val y = ax(1); if (abs(x.len - 1) > 0.1) return
        val (r, u) = when (rotation) { 1 -> -y to x; 2 -> -x to -y; 3 -> y to -x; else -> x to y }
        val raw = M3(r, u, ax(2)); val was = told
        // the gyroscope says the phone is lying still: then any turn is the sensor changing its mind, and the view must not wander
        if (was != null && abs(e.timestamp - gyroAt) < 120_000_000 && e.timestamp - movedAt > 250_000_000) fix = (was * raw.t()).ortho()
        val now = fix * raw; told = now; tell(now)
    }
}

/** Steadies a jittery reading without adding lag when it really moves (One Euro filter). */
private class Steady(private val calm: Double, private val quick: Double) {
    private var x = Double.NaN; private var dx = 0.0
    fun next(v: Double, dt: Double): Double {
        if (x.isNaN()) { x = v; return v }
        fun a(c: Double) = 1 / (1 + 1 / (2 * PI * c * dt))
        dx += ((v - x) / dt - dx) * a(1.0)
        x += (v - x) * a(calm + quick * abs(dx)); return x
    }
    fun reset() { x = Double.NaN; dx = 0.0 }
}

/**
 * Finds the viewer's eyes with the front camera's own built-in face detector. The app only reads the
 * position of a face; it never looks at, keeps or sends a picture.
 */
class FaceSpot(private val context: Context, private val engine: Engine) {
    private val cameras = context.getSystemService(CameraManager::class.java)
    private var thread: HandlerThread? = null
    private var device: CameraDevice? = null
    private var reader: ImageReader? = null
    private var lastSeen = 0L; private var lastT = 0L
    private val fx = Steady(1.2, 9.0); private val fy = Steady(1.2, 9.0); private val fz = Steady(0.6, 3.0)
    @Volatile var rotation = 0
    @Volatile var available = true; private set
    private var on = false

    @SuppressLint("MissingPermission")
    fun start() {
        if (on) return
        on = true
        val th = HandlerThread("infall-face").also { it.start(); thread = it }
        val h = Handler(th.looper); val ex = Executor { h.post(it) }
        try {
            val id = cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT }
            val c = id?.let { cameras.getCameraCharacteristics(it) }
            val modes = c?.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES) ?: IntArray(0)
            val mode = modes.maxOrNull() ?: 0
            if (id == null || c == null || mode == 0) { available = false; Log.i(TAG, "no built-in face detection"); return }
            val array = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)!!
            val phys = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE); val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 3f
            val focalPx = if (phys != null && phys.width > 0) focal / phys.width * array.width() else array.width() * 0.8f
            val turn = c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
            // The camera insists on an output; a tiny one whose pictures are dropped unread.
            val rd = ImageReader.newInstance(640, 480, ImageFormat.PRIVATE, 2).also { r -> reader = r; r.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, h) }
            cameras.openCamera(id, ex, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) {
                    device = d
                    if (!on) { d.close(); return }
                    try {
                        d.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(rd.surface)), ex, object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s: CameraCaptureSession) {
                                try {
                                    val rq = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(rd.surface); set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, mode) }
                                    s.setSingleRepeatingRequest(rq.build(), ex, object : CameraCaptureSession.CaptureCallback() {
                                        override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, res: TotalCaptureResult) = read(res, array.width(), array.height(), focalPx, turn)
                                    })
                                } catch (e: Exception) { Log.w(TAG, "face: ${e.message}") }
                            }
                            override fun onConfigureFailed(s: CameraCaptureSession) { available = false }
                        }))
                    } catch (e: Exception) { Log.w(TAG, "face: ${e.message}") }
                }
                override fun onDisconnected(d: CameraDevice) { d.close() }
                override fun onError(d: CameraDevice, e: Int) { d.close(); available = false }
            })
        } catch (e: Exception) { available = false; Log.w(TAG, "face: ${e.message}") }
    }

    fun stop() {
        on = false
        try { device?.close() } catch (_: Exception) { }
        device = null; reader?.close(); reader = null; thread?.quitSafely(); thread = null
        engine.eyeSpot.seen = false; fx.reset(); fy.reset(); fz.reset()
    }

    private fun read(res: CaptureResult, aw: Int, ah: Int, f: Float, turn: Int) {
        val now = SystemClock.elapsedRealtime(); val spot = engine.eyeSpot
        val face = res.get(CaptureResult.STATISTICS_FACES)?.maxByOrNull { it.bounds.width() * it.bounds.height() }
        if (face == null || face.bounds.width() < 20) { if (now - lastSeen > 900) spot.seen = false; return }
        val b = face.bounds
        // a face is about 15 cm wide; its box gives the distance
        val z = (0.150 * f / sqrt(b.width().toDouble() * b.height()) * 1.05).coerceIn(0.15, 1.3)
        val le = face.leftEyePosition; val re = face.rightEyePosition
        val px = if (le != null && re != null) (le.x + re.x) / 2.0 else b.exactCenterX().toDouble(); val py = if (le != null && re != null) (le.y + re.y) / 2.0 else b.exactCenterY().toDouble()
        val sx = (px - aw / 2.0) / f * z; val sy = (py - ah / 2.0) / f * z
        // sensor picture -> upright phone: turn clockwise by the sensor's mounting angle, then mirror (it faces you)
        val (ux, uy) = when (turn) { 90 -> -sy to sx; 180 -> -sx to -sy; 270 -> sy to -sx; else -> sx to sy }
        val x = -ux; val y = -uy
        val (dx, dy) = when (rotation) { 1 -> -y to x; 2 -> -x to -y; 3 -> y to -x; else -> x to y }
        val dt = if (lastT == 0L) 0.033 else ((now - lastT) / 1000.0).coerceIn(0.005, 0.2); lastT = now
        // the camera sits near the top edge, so the middle of the screen is lower
        val up = if (rotation == 0) engine.halfHeight * 0.95 else 0.0
        spot.x = fx.next(dx, dt); spot.y = fy.next(dy + up, dt); spot.z = fz.next(z, dt); spot.seen = true; lastSeen = now
    }
}

