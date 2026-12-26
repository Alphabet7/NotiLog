package com.prabhjot.infall.room

import android.app.Activity
import android.util.Log
import com.google.ar.core.ArCoreApk
import com.google.ar.core.CameraConfig
import com.google.ar.core.CameraConfigFilter
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.NotYetAvailableException
import com.prabhjot.infall.engine.M3
import com.prabhjot.infall.engine.TAG
import com.prabhjot.infall.engine.V3
import java.nio.ByteOrder

/** Full motion tracking with ARCore: walk around the hole, floor detection, and real depth where the phone has it. */
class ArRoom private constructor(private val session: Session) : RoomSource {
    override val walkable = true
    private var running = false
    private var named = -1
    private var hasDepth = false
    private var tick = 0; private var stumbles = 0
    private val view = FloatArray(16); private val proj = FloatArray(16)
    private val ndc = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f); private val uv = FloatArray(6)
    private var shape = Triple(0, 1, 1); private var shapeNew = true

    private fun configure() {
        // the sharpest picture the tracker can give the GPU
        try {
            val best = session.getSupportedCameraConfigs(CameraConfigFilter(session).setFacingDirection(CameraConfig.FacingDirection.BACK)).maxByOrNull { it.textureSize.width * it.textureSize.height }
            if (best != null) session.cameraConfig = best
        } catch (e: Exception) { Log.w(TAG, "camera config: ${e.message}") }
        hasDepth = session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
        session.configure(Config(session).apply {
            updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
            focusMode = Config.FocusMode.AUTO
            planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
            lightEstimationMode = Config.LightEstimationMode.DISABLED
            depthMode = if (hasDepth) Config.DepthMode.AUTOMATIC else Config.DepthMode.DISABLED
        })
    }

    override fun resume() { if (!running) { session.resume(); running = true; shapeNew = true } }
    override fun pause() { if (running) { running = false; session.pause() } }
    override fun close() { running = false; session.close() }
    override fun forget() { named = -1 }
    override fun display(rotation: Int, w: Int, h: Int) { shape = Triple(rotation, w, h); shapeNew = true }

    override fun frame(oes: Int, out: RoomFrame) {
        if (!running) return
        if (named != oes) { session.setCameraTextureName(oes); named = oes }
        if (shapeNew) { shapeNew = false; session.setDisplayGeometry(shape.first, shape.second, shape.third) }
        val f = try { session.update().also { stumbles = 0 } } catch (e: Exception) {
            // a hiccup is fine; a tracker that never answers is not: the gyroscope takes over
            if (++stumbles > 40) throw e
            Log.w(TAG, "tracking: ${e.message}"); return
        }
        if (f.timestamp == 0L) return
        val cam = f.camera
        out.fresh = true; out.oesMatrix = null
        out.tracking = cam.trackingState == TrackingState.TRACKING
        val size = session.cameraConfig.textureSize
        out.camW = size.width; out.camH = size.height
        f.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, ndc, Coordinates2d.TEXTURE_NORMALIZED, uv)
        val ox = uv[0].toDouble(); val oy = uv[1].toDouble()
        val ax = (uv[2] - uv[0]) / 2.0; val ay = (uv[3] - uv[1]) / 2.0; val bx = (uv[4] - uv[0]) / 2.0; val by = (uv[5] - uv[1]) / 2.0
        out.ndcToTex = M3(V3(ax, ay, 0.0), V3(bx, by, 0.0), V3(ox + ax + bx, oy + ay + by, 1.0))
        cam.getProjectionMatrix(proj, 0, 0.05f, 50f)
        out.p00 = proj[0].toDouble(); out.p11 = proj[5].toDouble(); out.p02 = proj[8].toDouble(); out.p12 = proj[9].toDouble()
        if (!out.tracking) return
        cam.displayOrientedPose.toMatrix(view, 0)
        out.axes = M3(V3(view[0].toDouble(), view[1].toDouble(), view[2].toDouble()), V3(view[4].toDouble(), view[5].toDouble(), view[6].toDouble()), V3(view[8].toDouble(), view[9].toDouble(), view[10].toDouble()))
        out.pos = V3(view[12].toDouble(), view[13].toDouble(), view[14].toDouble())
        if (tick++ % 15 == 0) {
            // the floor is the lowest big level surface found so far
            out.floorY = session.getAllTrackables(Plane::class.java)
                .filter { it.trackingState == TrackingState.TRACKING && it.type == Plane.Type.HORIZONTAL_UPWARD_FACING && it.subsumedBy == null && it.extentX * it.extentZ > 0.25f }
                .minOfOrNull { it.centerPose.ty().toDouble() } ?: out.floorY
        }
        if (hasDepth && tick % 3 == 0) try {
            f.acquireDepthImage16Bits().use { im ->
                val w = im.width; val h = im.height; val pl = im.planes[0]; val b = pl.buffer.order(ByteOrder.nativeOrder())
                val d = out.depth?.takeIf { it.size == w * h } ?: FloatArray(w * h)
                for (y in 0 until h) for (x in 0 until w) d[y * w + x] = (b.getShort(y * pl.rowStride + x * pl.pixelStride).toInt() and 0xffff) / 1000f
                out.depth = d; out.depthW = w; out.depthH = h; out.depthSerial++
            }
        } catch (_: NotYetAvailableException) { } catch (e: Exception) { Log.w(TAG, "depth: ${e.message}"); hasDepth = false }
    }

    companion object {
        enum class Need { READY, CHECKING, INSTALLING, NO }

        /** Asks for Google Play Services for AR when it's missing. Main thread. */
        fun prepare(a: Activity, ask: Boolean): Need = try {
            when (val s = ArCoreApk.getInstance().checkAvailability(a)) {
                ArCoreApk.Availability.SUPPORTED_INSTALLED -> Need.READY
                ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED, ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD ->
                    if (!ask) Need.NO else if (ArCoreApk.getInstance().requestInstall(a, true) == ArCoreApk.InstallStatus.INSTALLED) Need.READY else Need.INSTALLING
                else -> if (s.isTransient) Need.CHECKING else Need.NO
            }
        } catch (e: Exception) { Log.w(TAG, "AR: ${e.message}"); Need.NO }

        fun open(a: Activity): ArRoom? = try { ArRoom(Session(a)).also { it.configure() } } catch (e: Throwable) { Log.w(TAG, "AR session: ${e.message}"); null }
    }
}
