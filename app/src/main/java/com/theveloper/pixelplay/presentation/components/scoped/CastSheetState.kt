package com.theveloper.pixelplay.presentation.components.scoped

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow

internal data class CastSheetState(
    val showCastSheet: Boolean,
    /** Animates for 220 ms on open/close: read `.value` in layout/draw or a derivedStateOf only. */
    val castSheetOpenFractionState: State<Float>,
    val openCastSheet: () -> Unit
)

/** @param window the output button's: the sheet is open while that is. */
@Composable
internal fun rememberCastSheetState(window: ButtonWindow): CastSheetState {
    val castSheetOpenFractionState = animateFloatAsState(
        targetValue = if (window.isOpen) 1f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "castSheetOpenFraction"
    )
    return CastSheetState(
        showCastSheet = window.isOpen,
        castSheetOpenFractionState = castSheetOpenFractionState,
        openCastSheet = remember(window) { { window.open() } }
    )
}
