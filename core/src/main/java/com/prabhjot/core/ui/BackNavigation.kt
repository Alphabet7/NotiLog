package com.prabhjot.core.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

/*
 * Back-gesture rule for every app in this repo (basic Android logic):
 *   back undoes the most recent thing first: keyboard -> dialog/menu -> expanded item -> search/filter ->
 *   sub-screen/tab/edit mode -> scrolled list (scroll to top) -> only then the system exits the app.
 * Declare these at the screen level; inner handlers registered later win, so the most specific
 * state is undone first. Dialogs and the keyboard already consume back by themselves.
 */

/** On back, scroll a scrolled-down screen to the top before letting the app exit. */
@Composable
fun ScrollToTopOnBack(state: ScrollState, enabled: Boolean = true) {
    val scope = rememberCoroutineScope()
    BackHandler(enabled = enabled && state.value > 0) {
        scope.launch { state.animateScrollTo(0, Motion.smooth()) }
    }
}

@Composable
fun ScrollToTopOnBack(state: LazyListState, enabled: Boolean = true) {
    val scope = rememberCoroutineScope()
    BackHandler(enabled = enabled && (state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0)) {
        scope.launch { state.animateScrollToItem(0) }
    }
}

@Composable
fun ScrollToTopOnBack(state: LazyGridState, enabled: Boolean = true) {
    val scope = rememberCoroutineScope()
    BackHandler(enabled = enabled && (state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0)) {
        scope.launch { state.animateScrollToItem(0) }
    }
}
