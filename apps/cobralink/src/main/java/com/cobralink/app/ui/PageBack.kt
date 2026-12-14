package com.cobralink.app.ui

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf

/**
 * True only for the pager page the user is looking at (and only while no full-screen overlay such as
 * App Settings or the HobbyWing lab covers it). The pager keeps neighbouring pages composed, so every
 * per-page BackHandler must check this or an off-screen page would swallow the back gesture.
 */
val LocalPageBackEnabled = compositionLocalOf { true }

/** Set to true while a finger is editing something horizontal (the curve graph) so the pager doesn't swipe. */
val LocalPagerSwipeLock = compositionLocalOf<MutableState<Boolean>> { mutableStateOf(false) }
