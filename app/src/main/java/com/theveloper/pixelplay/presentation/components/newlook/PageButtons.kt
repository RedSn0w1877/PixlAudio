package com.theveloper.pixelplay.presentation.components.newlook

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.player.newlook.MinButtonSize
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress

/** How far the buttons at the top of a page stand from its sides, and from the status bar. */
internal val PageSide = 16.dp
internal val PageTopGap = 8.dp

/** Buttons at the top of a page that belong together: [PageButton]s with their places, 2 apart. */
@Composable
internal fun PageButtonGroup(modifier: Modifier = Modifier, buttons: @Composable () -> Unit) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp)) { buttons() }
}

/**
 * One button at the top of a page: 48 round when it stands alone, 52 wide in a group.
 *
 * @param state what it is set to, in words.
 * @param opens the window it becomes, which [onClick] opens.
 * @param overCover it lies on a cover and not on the page's ground.
 */
@Composable
internal fun PageButton(
    @DrawableRes icon: Int,
    name: String,
    onClick: () -> Unit,
    colors: PageColors,
    modifier: Modifier = Modifier,
    place: ConnectedPlace = ConnectedPlace.ALONE,
    iconSize: Dp = 24.dp,
    enabled: Boolean = true,
    state: String? = null,
    overCover: Boolean = false,
    opens: ButtonWindow? = null,
) {
    val container = if (overCover) colors.coverButton else colors.topButton
    val ink = if (overCover) colors.onCoverButton else colors.onBox
    val press = rememberButtonPress()
    val shapes = remember(place) { ConnectedShapes(place, MinButtonSize.value / 2f) }
    PressButton(
        press = press,
        onClick = onClick,
        container = { container() },
        contentColor = ink,
        shape = { shapes.at(0f, press.amount) },
        name = name,
        state = state,
        enabled = enabled,
        opens = opens,
        modifier = modifier.graphicsLayer { alpha = if (enabled) 1f else 0.5f }.size(if (place == ConnectedPlace.ALONE) DpSize(MinButtonSize, MinButtonSize) else DpSize(52.dp, MinButtonSize)),
    ) {
        Icon(movingIcon(icon), tint = ink, contentDescription = null, modifier = Modifier.size(iconSize))
    }
}
