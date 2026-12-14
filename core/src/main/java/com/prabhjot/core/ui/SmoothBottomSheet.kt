package com.prabhjot.core.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo

/**
 * ModalBottomSheet whose dimmed backdrop follows the sheet.
 *
 * Material 3's own scrim stays fully dark while a swiped-away sheet slides off, then vanishes in one
 * frame when the sheet's window is removed: a visible "pop" that reads as lag. Here the scrim's alpha is
 * the fraction of the sheet still on screen, so it fades in step with the drag, the fling and the Done
 * button, and is already clear when the window goes. Use it instead of ModalBottomSheet in every app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmoothBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    scrimColor: Color = BottomSheetDefaults.ScrimColor,
    content: @Composable ColumnScope.() -> Unit,
) {
    val windowHeight = LocalWindowInfo.current.containerSize.height.toFloat()
    // Tallest the sheet has been on screen; a plain holder, not state, so the derived value never writes state.
    val maxVisible = remember { FloatArray(1) }
    val shown by remember(sheetState, windowHeight) {
        derivedStateOf {
            val offset = runCatching { sheetState.requireOffset() }.getOrNull() ?: return@derivedStateOf 0f
            val visible = (windowHeight - offset).coerceAtLeast(0f)
            if (visible > maxVisible[0]) maxVisible[0] = visible
            val max = maxVisible[0]
            if (max <= 0f) 0f else (visible / max).coerceIn(0f, 1f)
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        containerColor = containerColor,
        scrimColor = scrimColor.copy(alpha = scrimColor.alpha * shown),
        content = content,
    )
}
