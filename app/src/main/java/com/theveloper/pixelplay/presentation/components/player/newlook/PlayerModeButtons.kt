package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedPlace
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedShapes
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.ui.theme.accentFill

/** "On" and "Off" of a switch, as TalkBack says it. */
@StringRes
internal fun switchState(on: Boolean): Int = if (on) R.string.settings_label_on else R.string.settings_label_off

/** What repeat is set to, for the queue's switch and the song's menu. */
@StringRes
internal fun repeatState(mode: Int): Int = when (mode) {
    Player.REPEAT_MODE_ONE -> R.string.player_repeat_this_song
    Player.REPEAT_MODE_ALL -> R.string.player_repeat_all_songs
    else -> R.string.settings_label_off
}

@DrawableRes
internal fun repeatIcon(mode: Int): Int =
    if (mode == Player.REPEAT_MODE_ONE) R.drawable.symbol_repeat_one_24 else R.drawable.symbol_repeat_24

private val MenuModesHeight = 64.dp

/**
 * Shuffle and repeat in the song's menu, with their names and what they are set to. The queue has them
 * as icons only. Uses the MaterialTheme around it (the song's colours).
 *
 * [off] is the fill of the one that is off. [shuffleLocked] while the queue is being shuffled: a second tap would mix two orders.
 */
@Composable
internal fun PlayerMenuModes(
    isShuffleOn: Boolean,
    shuffleLocked: Boolean,
    repeatMode: Int,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    modifier: Modifier = Modifier,
    off: Color = MaterialTheme.colorScheme.secondaryContainer,
) {
    Row(
        modifier = modifier.fillMaxWidth().height(MenuModesHeight),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ModeButton(
            place = ConnectedPlace.FIRST,
            on = isShuffleOn,
            icon = R.drawable.symbol_shuffle_24,
            name = stringResource(R.string.common_shuffle),
            state = stringResource(switchState(isShuffleOn)),
            onClick = { if (!shuffleLocked) onShuffle() },
            off = off,
        )
        ModeButton(
            place = ConnectedPlace.LAST,
            on = repeatMode != Player.REPEAT_MODE_OFF,
            icon = repeatIcon(repeatMode),
            name = stringResource(R.string.common_repeat),
            state = stringResource(repeatState(repeatMode)),
            onClick = onRepeat,
            off = off,
        )
    }
}

@Composable
private fun RowScope.ModeButton(
    place: ConnectedPlace,
    on: Boolean,
    @DrawableRes icon: Int,
    name: String,
    state: String,
    onClick: () -> Unit,
    off: Color,
) {
    val colors = MaterialTheme.colorScheme
    val press = rememberButtonPress()
    // Both are read while drawing: switching repaints the button and lays nothing out again.
    val opened = animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "modeShape")
    val container = animateColorAsState(if (on) colors.accentFill else off, label = "modeContainer")
    val ink = animateColorAsState(if (on) colors.onPrimary else colors.onSecondaryContainer, label = "modeInk")
    val inkOf = remember(ink) { ColorProducer { ink.value } }
    val shapes = remember(place) { ConnectedShapes(place, MenuModesHeight.value / 2f) }
    PressButton(
        press = press,
        onClick = onClick,
        container = { container.value },
        contentColor = inkOf,
        shape = { shapes.at(opened.value, press.amount) },
        name = name,
        state = state,
        modifier = Modifier.weight(1f).fillMaxHeight(),
    ) {
        Row(
            // The button itself says its name and state.
            modifier = Modifier.padding(horizontal = 16.dp).clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(movingIcon(icon), tint = inkOf, contentDescription = null, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = inkOf,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    text = state,
                    style = MaterialTheme.typography.bodySmall,
                    color = inkOf,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
