package com.prabhjot.infall.room

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.prabhjot.infall.engine.M3
import com.prabhjot.infall.engine.TAG
import com.prabhjot.infall.engine.V3
import java.util.concurrent.Executor
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The room without ARCore: plain camera picture plus the gyroscope. The hole hangs in one direction;
 * turning works, walking doesn't.
 */
class GyroRoom(private val context: Context) : RoomSource, SensorEventListener {
    override val walkable = false
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val cameras = context.getSystemService(CameraManager::class.java)
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var device: CameraDevice? = null
    private var capture: CameraCaptureSession? = null
    @Volatile private var texture: SurfaceTexture? = null
    @Volatile private var fresh = false
    @Volatile private var got = false
    @Volatile private var wanted = false
    private var attached = -1
    private val matrix = FloatArray(16)
    @Volatile private var turn: FloatArray? = null
    private var tanLong = 0.70
    @Volatile private var rotation = 0
    @Volatile private var w = 1; @Volatile private var h = 1
    private var opening = false
    private val w0 = 1920; private val h0 = 1080

    override fun resume() {
        wanted = true; turn = null; epoch++; blind = 0
        thread = HandlerThread("infall-camera").also { it.start(); handler = Handler(it.looper) }
        (sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR))?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        last = null; heading = 0.0; gyroAt = 0L; movedAt = 0L; heldSaid = 0
        sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        texture?.let { open(it) }
    }
    override fun pause() {
        wanted = false; sensors.unregisterListener(this)
        try { capture?.close() } catch (_: Exception) { }
        device?.close(); device = null; capture = null; opening = false
        thread?.quitSafely(); thread = null; handler = null
    }
    override fun close() { pause(); texture?.release(); texture = null }
    override fun forget() { attached = -1 }
    override fun display(rotation: Int, w: Int, h: Int) { this.rotation = rotation; this.w = w; this.h = h }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_GYROSCOPE) {
            gyroAt = e.timestamp
            if (sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) > 0.015f) movedAt = e.timestamp
            return
        }
        val m = FloatArray(9); SensorManager.getRotationMatrixFromVector(m, e.values)
        val o = last
        if (o != null) {
            // how far this reading turned from the one before, all told and about the vertical
            fun d(r: Int, c: Int) = (0..2).sumOf { (m[3 * r + it] * o[3 * c + it]).toDouble() }
            val turned = atan2(d(1, 0) - d(0, 1), d(0, 0) + d(1, 1))
            // The gyroscope says the phone is at rest: a change of heading is the sensor changing its mind, not a turn. Hold still.
            if (abs(e.timestamp - gyroAt) < 120_000_000 && e.timestamp - movedAt > 250_000_000) {
                heading -= turned
                val deg = Math.toDegrees(heading).toInt(); if (abs(deg - heldSaid) >= 15) { heldSaid = deg; Log.i("Infall", "heading held against the sensor: $deg") }
            }
            // Nobody turns half a radian between two readings: it has picked a new idea of north.
            else if (e.timestamp - turnAt < 150_000_000 && (d(0, 0) + d(1, 1) + d(2, 2) - 1) / 2 < 0.87) epoch++
        }
        last = m; turnAt = e.timestamp
        val c = cos(heading).toFloat(); val q = sin(heading).toFloat()
        turn = FloatArray(9) { k -> when (k / 3) { 0 -> c * m[k] - q * m[k + 3]; 1 -> q * m[k - 3] + c * m[k]; else -> m[k] } }
    }
    /** The sensor's own last answer, and how far we have turned its idea of north to keep the room still. */
    private var last: FloatArray? = null; private var heading = 0.0; private var gyroAt = 0L; private var movedAt = 0L; private var heldSaid = 0
    private var turnAt = 0L; @Volatile private var epoch = 0; private var blind = 0
    override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit

    @SuppressLint("MissingPermission")      // the room is only opened after the permission is granted
    private fun open(st: SurfaceTexture) {
        if (opening || !wanted) return
        opening = true
        try {
            val id = cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK } ?: cameras.cameraIdList.firstOrNull() ?: return
            val c = cameras.getCameraCharacteristics(id)
            val size = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE); val f = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
            if (size != null && f != null && f > 0) tanLong = (size.width / 2.0 / f).coerceIn(0.35, 1.2)
            st.setDefaultBufferSize(w0, h0)
            val surface = Surface(st); val hd = handler ?: return; val ex = Executor { hd.post(it) }
            cameras.openCamera(id, ex, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) {
                    device = d
                    try {
                        d.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(surface)), ex, object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s: CameraCaptureSession) {
                                capture = s
                                try {
                                    s.setSingleRepeatingRequest(d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(surface); set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO) }.build(), ex, object : CameraCaptureSession.CaptureCallback() {})
                                } catch (e: Exception) { Log.w(TAG, "preview: ${e.message}") }
                            }
                            override fun onConfigureFailed(s: CameraCaptureSession) { Log.w(TAG, "camera session failed") }
                        }))
                    } catch (e: Exception) { Log.w(TAG, "camera: ${e.message}") }
                }
                override fun onDisconnected(d: CameraDevice) { d.close(); device = null; opening = false }
                override fun onError(d: CameraDevice, e: Int) { d.close(); device = null; opening = false; Log.w(TAG, "camera error $e") }
            })
        } catch (e: Exception) { opening = false; Log.w(TAG, "camera: ${e.message}") }
    }

    override fun frame(oes: Int, out: RoomFrame) {
        if (attached != oes) {
            attached = oes; got = false
            texture?.release()
            texture = SurfaceTexture(oes).also { t -> t.setDefaultBufferSize(w0, h0); t.setOnFrameAvailableListener { fresh = true }; device?.close(); device = null; opening = false; open(t) }
        }
        val t = texture ?: return
        if (fresh) { fresh = false; try { t.updateTexImage(); t.getTransformMatrix(matrix); got = true } catch (e: Exception) { return } }
        if (!got) return
        out.fresh = true; out.oesMatrix = matrix; out.camW = 1080; out.camH = 1920; out.depth = null
        // Picture is upright when the phone is held upright: long side vertical.
        val quarter = rotation % 2 == 1
        val tanY = if (quarter) tanLong * 9 / 16 else tanLong; val tanX = if (quarter) tanLong else tanLong * 9 / 16
        val aspect = w.toDouble() / h
        var ty = tanY; var tx = ty * aspect
        if (tx > tanX) { tx = tanX; ty = tx / aspect }
        out.p00 = 1 / tx; out.p11 = 1 / ty; out.p02 = 0.0; out.p12 = 0.0
        val kx = tx / tanX * 0.5; val ky = ty / tanY * 0.5
        out.ndcToTex = when (rotation) {
            1 -> M3(V3(0.0, -kx, 0.0), V3(ky, 0.0, 0.0), V3(0.5, 0.5, 1.0))
            2 -> M3(V3(-kx, 0.0, 0.0), V3(0.0, -ky, 0.0), V3(0.5, 0.5, 1.0))
            3 -> M3(V3(0.0, kx, 0.0), V3(-ky, 0.0, 0.0), V3(0.5, 0.5, 1.0))
            else -> M3(V3(kx, 0.0, 0.0), V3(0.0, ky, 0.0), V3(0.5, 0.5, 1.0))
        }
        val m = turn
        // sensor world: z up. Ours: y up. Rows of m are world axes in phone axes, columns are phone axes in the world.
        fun ax(i: Int) = if (m == null) (if (i == 0) V3.X else if (i == 1) V3.Y else V3.Z) else V3(m[i].toDouble(), m[6 + i].toDouble(), -m[3 + i].toDouble())
        val x = ax(0); val y = ax(1); val z = ax(2)
        val (r, u) = when (rotation) { 1 -> -y to x; 2 -> -x to -y; 3 -> y to -x; else -> x to y }
        out.axes = M3(r, u, z); out.pos = V3.ZERO; out.epoch = epoch
        out.tracking = m != null || blind++ > 60      // a phone without the sensor still gets a hole, straight ahead
        if (abs(r.len - 1) > 0.1) out.axes = M3.I
    }
}
