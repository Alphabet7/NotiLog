package com.prabhjot.infall.room

import com.prabhjot.infall.engine.M3
import com.prabhjot.infall.engine.V3

/** One look at the real room: where the phone is, what its camera sees and how the two line up. */
class RoomFrame {
    var fresh = false                 // a camera picture has arrived
    var tracking = false
    var pos = V3.ZERO                 // metres, y up
    var axes = M3.I                   // right, up, back of the screen in world axes
    var p00 = 1.0; var p11 = 1.0; var p02 = 0.0; var p12 = 0.0
    var ndcToTex = M3(V3(0.5, 0.0, 0.0), V3(0.0, 0.5, 0.0), V3(0.5, 0.5, 1.0))
    var camW = 1920; var camH = 1080
    var oesMatrix: FloatArray? = null
    var floorY: Double? = null
    var epoch = 0                     // goes up when old directions no longer mean anything
    var depth: FloatArray? = null; var depthW = 0; var depthH = 0; var depthSerial = 0
}

interface RoomSource {
    /** True when you can walk around it; false when only turning is followed. */
    val walkable: Boolean
    fun resume()
    fun pause()
    fun close()
    fun display(rotation: Int, w: Int, h: Int)
    /** GL thread. The graphics context is a new one: any texture handed over before is gone. */
    fun forget()
    /** GL thread. Fills [out]; [oes] is the external texture to receive the camera picture. */
    fun frame(oes: Int, out: RoomFrame)
}
