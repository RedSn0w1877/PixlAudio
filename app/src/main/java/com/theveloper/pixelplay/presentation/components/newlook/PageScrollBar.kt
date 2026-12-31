package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.ExpressiveScrollBar
import com.theveloper.pixelplay.ui.theme.LocalShowScrollbar
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

private const val STAYS_MS = 1_200L

/**
 * The fast scroller of a long list, for whoever has it switched on in the settings. It is thin, stays in
 * the margin beside the rows ([PageSide]), and is only there while the list moves and a moment longer:
 * a page at rest shows its rows and nothing else.
 */
@Composable
internal fun PageScrollBar(listState: LazyListState, colors: PageColors, modifier: Modifier = Modifier) {
    if (!LocalShowScrollbar.current) return
    var held by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(listState) {
        snapshotFlow { held || listState.isScrollInProgress }.collectLatest { moves ->
            if (!moves) delay(STAYS_MS)
            shown = moves
        }
    }
    AnimatedVisibility(visible = shown, modifier = modifier, enter = fadeIn(tween(120)), exit = fadeOut(tween(300))) {
        PageTheme(colors) {
            // 14 wide under the finger and 2 from the edge of the screen: never over a row's own handle.
            ExpressiveScrollBar(
                listState = listState,
                thickness = 4.dp,
                indicatorExpandedWidth = 14.dp,
                indicatorExpandedWidthBoost = 0.dp,
                paddingEnd = 2.dp,
                onHeldChange = { held = it },
            )
        }
    }
}
