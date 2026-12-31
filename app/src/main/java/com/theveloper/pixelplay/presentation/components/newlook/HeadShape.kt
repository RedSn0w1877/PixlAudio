package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How the head of a page is laid out, so that enough of the window is left for its list. */
internal enum class HeadShape {
    /** One thing below the other, as approved. */
    TALL,

    /** The same, closer together: half of a phone's screen. It is too narrow for [LINE]. */
    CLOSE,

    /** All in one line: a phone on its side. */
    LINE;

    companion object {
        private val LOW = 480.dp

        /** A slider with six tabs, or a name with its switches, needs this much for one line. */
        private val WIDE = 600.dp

        fun of(width: Dp, height: Dp): HeadShape = if (height >= LOW) TALL else if (width >= WIDE) LINE else CLOSE
    }
}

@Composable
internal fun rememberHeadShape(): HeadShape {
    val window = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { HeadShape.of(window.width.toDp(), window.height.toDp()) }
}
