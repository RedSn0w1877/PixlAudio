package com.theveloper.pixelplay.presentation.components.motion

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/** Press scale of springy buttons (Library header, the tab Edit button). */
const val SPRINGY_PRESS_SCALE = 0.88f

/** Spring of the press: bouncy (damping 0.45) and quick (stiffness 800). */
const val SPRINGY_PRESS_DAMPING = 0.45f
const val SPRINGY_PRESS_STIFFNESS = 800f

/**
 * Shrinks to [pressedScale] while [interactionSource] is pressed and springs back with a little
 * overshoot. The scale is read in the layer only; the press itself recomposes just the caller.
 */
@Composable
fun Modifier.springyPress(interactionSource: InteractionSource, pressedScale: Float = SPRINGY_PRESS_SCALE): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = SPRINGY_PRESS_DAMPING, stiffness = SPRINGY_PRESS_STIFFNESS),
        label = "springyPress",
    )
    return this.graphicsLayer {
        val s = scale.value
        scaleX = s
        scaleY = s
    }
}
