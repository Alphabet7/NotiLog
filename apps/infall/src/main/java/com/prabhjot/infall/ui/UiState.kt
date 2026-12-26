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
    var beyond by mutableStateOf(false)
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
    var numbers by mutableStateOf("")
    var ghost by mutableStateOf<GhostState?>(null)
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
}
