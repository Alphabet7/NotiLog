package com.prabhjot.infall.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prabhjot.infall.engine.Controls
import com.prabhjot.infall.engine.Place

/** Everything the interface shows. */
class UiState(val controls: Controls) {
    var place by mutableStateOf(Place.SPACE)
    var riding by mutableStateOf(false)
    var hovering by mutableStateOf(false)
    var crashing by mutableStateOf(false)
    var doorway by mutableStateOf(false)
    /** On the far side of it. */
    var away by mutableStateOf(false)
    var gliding by mutableStateOf(false)
    /** Filming: how long already, in words; null when it isn't. */
    var filming by mutableStateOf<String?>(null)
    var saved by mutableStateOf<android.net.Uri?>(null)
    /** Something is going on that has controls of its own. */
    val busy get() = riding || hovering || crashing || doorway || deep
    /** The one meant to frighten: the page that asks first, and the thing itself. */
    var asking by mutableStateOf(false)
    /** The free start of the fall has just ended. */
    var tasted by mutableStateOf(false)
    var deep by mutableStateOf(false)
    /** It is the one in the room. */
    var stalked by mutableStateOf(false)
    /** What it says, what home says and when, the two clocks, the speed it takes to leave. */
    var word by mutableIntStateOf(0)
    var sent by mutableStateOf("")
    var needs by mutableStateOf("")
    var trapped by mutableStateOf(false)
    var canTurn by mutableStateOf(false)
    var clocks by mutableStateOf(false)
    var left by mutableStateOf<String?>(null)
    var lastSeconds by mutableStateOf(false)
    var scale by mutableFloatStateOf(0f)
    var ring by mutableFloatStateOf(0f)
    var fog by mutableFloatStateOf(0f)
    var over by mutableStateOf(false)
    /** What the top line says while it is. */
    var stage by mutableStateOf("")
    var arrived by mutableStateOf(false)
    /** Where you are on the route through the hole: 1 horizon, 2 inner horizon, 2.5 the ring, 4 out, 5 arrived, 6 past the ring. */
    var along by mutableFloatStateOf(0f)
    var heat by mutableFloatStateOf(0f)
    // the two clocks
    var myClock by mutableStateOf("")
    var homeClock by mutableStateOf("")
    var rate by mutableStateOf("")
    var magnified by mutableStateOf(false)
    var deepEnough by mutableStateOf(false)
    /** How far ahead the sky outside is after a hover, in words. */
    var ahead by mutableStateOf<String?>(null)
    var caption by mutableIntStateOf(0)
    var tray by mutableStateOf(false)
    var tune by mutableStateOf(false)
    var labels by mutableStateOf(false)
    var panel by mutableStateOf(false)
    var eating by mutableStateOf(false)
    var cameraAllowed by mutableStateOf(false)
    /** Refused for good: only the phone's settings can change it now. */
    var cameraBlocked by mutableStateOf(false)
    var roomReady by mutableStateOf(false)
    var roomNote by mutableStateOf<String?>(null)
    var hint by mutableStateOf<String?>(null)
    var hdr by mutableStateOf(false)
    var hdrPossible by mutableStateOf(false)
    var detail by mutableStateOf<Float?>(null)
    var problem by mutableStateOf<String?>(null)
    // the performance panel
    var fps by mutableIntStateOf(0)
    var frameMs by mutableStateOf("")
    var rays by mutableStateOf("")
    var numbers by mutableStateOf("")
    var racing by mutableStateOf(false)
    var laps by mutableStateOf<List<com.prabhjot.infall.engine.Lap>>(emptyList())
    var oldWay by mutableStateOf(false)
    var ghost by mutableStateOf<GhostState?>(null)
    /** What it has eaten so far, in words. */
    var ledger by mutableStateOf("")
    var revision by mutableIntStateOf(0)
    var viewW by mutableIntStateOf(1)
    var viewH by mutableIntStateOf(1)
    var holeX by mutableFloatStateOf(0.5f)
    var holeY by mutableFloatStateOf(0.5f)
    var holeR by mutableFloatStateOf(0f)
    var axisX by mutableFloatStateOf(0f)
    var axisY by mutableFloatStateOf(1f)
    var lastTap = 0L
    /** Keeps the controls on screen (automatic tests). */
    var stayAwake = false
    /** Picture only, no controls (recording). */
    var bare = false
    /** But with the words, where there is a story to follow. */
    var words = false
}
