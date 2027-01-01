package com.theveloper.pixelplay.presentation.components.newlook.window

import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.ui.theme.QuantizedCornerShapeCache

/**
 * What lies behind the pages its own buttons open: it gets a little smaller and fainter while one of them
 * opens, and is not drawn at all under one that fills the screen.
 */
@Stable
internal class WindowsOver(private vararg val windows: ButtonWindow) {
    private val corners = QuantizedCornerShapeCache()

    /** 0 = nothing is open, 1 = a page is there. Changes with every frame: read it while drawing. */
    val part: Float
        get() {
            var most = 0f
            for (window in windows) if (window.isSeen && !window.isPulledAside()) most = maxOf(most, window.motion.part)
            return most
        }

    val covered: Boolean get() = windows.any { it.fills && !it.isPulledAside() }

    /** Put it on the page the buttons are on. [hidden]: something else covers it. */
    fun behind(hidden: () -> Boolean): Modifier = Modifier
        .graphicsLayer {
            if (hidden() || covered) {
                alpha = 0f
                return@graphicsLayer
            }
            val part = part
            if (part <= 0f) return@graphicsLayer
            alpha = 1f - WindowMath.BEHIND_FADE * part
            scaleX = 1f - WindowMath.BEHIND_SHRINK * part
            scaleY = scaleX
            shape = corners.get((WindowMath.PAGE_CORNER * minOf(1f, part * 8f)).dp)
            clip = true
        }
        .onPlaced { place -> for (window in windows) window.behind = place }
}
