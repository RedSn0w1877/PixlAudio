package com.theveloper.pixelplay.presentation.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val LocalMaterialTheme = compositionLocalOf<ColorScheme> { error("No ColorScheme provided") }

val MiniPlayerHeight = 68.dp
const val ANIMATION_DURATION_MS = 255

/** Under the mini player: to the menu bar, or to the system's bar where there is no menu bar. */
val MiniPlayerBottomSpacer = 10.dp

@Composable
fun getNavigationBarHeight(): Dp {
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    return sanitizeNavigationBarBottomInset(insets.calculateBottomPadding())
}

/** The swipe-to-skip drag of the mini player (px), for its cover's lean; null = no lean. */
internal val LocalMiniArtDrag = staticCompositionLocalOf<MutableFloatState?> { null }

/** Rubber-banded lean of the mini cover for a drag of [dx] px: 35 % of the drag, easing to [max]. */
internal fun miniArtLean(dx: Float, max: Float): Float {
    if (max <= 0f) return 0f
    val raw = dx * 0.35f
    return max * kotlin.math.tanh(raw / max)
}
