package com.theveloper.pixelplay.presentation.components.newlook

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress

/** Three of them take 174, as in the approved queue. */
private val ToggleWidth = 56.7.dp
private val ToggleHeight = 52.dp
private val ToggleGap = 2.dp

/**
 * Switches that are icons only, side by side as one connected group. Whatever is on becomes a pill in
 * the page's main colour. No words, so every switch has a name and a state for TalkBack.
 *
 * Fill it with [IconToggleScope.Toggle]s, each with its [ConnectedPlace]; the queue's head shows how.
 */
@Composable
internal fun IconToggleGroup(
    colors: PageColors,
    modifier: Modifier = Modifier,
    toggles: @Composable IconToggleScope.() -> Unit,
) {
    Row(modifier.height(ToggleHeight), horizontalArrangement = Arrangement.spacedBy(ToggleGap)) {
        IconToggleScope(this, colors).toggles()
    }
}

internal class IconToggleScope(private val row: RowScope, private val colors: PageColors) {

    /**
     * @param iconOn the icon while it is on, where the filled one looks different.
     * @param state what it is set to, in words.
     */
    @Composable
    fun Toggle(
        place: ConnectedPlace,
        on: Boolean,
        @DrawableRes icon: Int,
        name: String,
        state: String,
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
        width: Dp = ToggleWidth,
        @DrawableRes iconOn: Int = icon,
    ) = with(row) {
        val press = rememberButtonPress()
        // Read while drawing: switching repaints the button and lays nothing out again.
        val opened = animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "toggle")
        val container = remember(colors) { { lerp(colors.off(), colors.accent(), opened.value.coerceIn(0f, 1f)) } }
        val ink = remember(colors) { ColorProducer { lerp(colors.onOff(), colors.onAccent(), opened.value.coerceIn(0f, 1f)) } }
        val shapes = remember(place) { ConnectedShapes(place, ToggleHeight.value / 2f) }
        PressButton(
            press = press,
            onClick = onClick,
            container = container,
            contentColor = ink,
            shape = { shapes.at(opened.value, press.amount) },
            name = name,
            state = state,
            modifier = modifier.width(width).fillMaxHeight(),
        ) {
            Icon(movingIcon(if (on) iconOn else icon), tint = ink, contentDescription = null, modifier = Modifier.size(24.dp))
        }
    }
}
