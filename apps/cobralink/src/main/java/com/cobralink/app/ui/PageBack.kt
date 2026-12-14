package com.cobralink.app.ui

import androidx.compose.runtime.compositionLocalOf

/**
 * True only for the pager page the user is looking at (and only while no full-screen overlay such as
 * App Settings or the HobbyWing lab covers it). The pager keeps neighbouring pages composed, so every
 * per-page BackHandler must check this or an off-screen page would swallow the back gesture.
 */
val LocalPageBackEnabled = compositionLocalOf { true }
