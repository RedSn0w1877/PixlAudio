package com.theveloper.pixelplay.presentation.components.player.newlook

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.ui.theme.accentFill
import kotlin.math.roundToInt

private val QueueModesHeight = 52.dp
private val MenuModesHeight = 64.dp
private val ModesGap = 2.dp

/**
 * Shuffle, repeat and the sleep timer at the top of the queue: one connected group, and whatever is
 * on becomes a pill in the accent colour. Uses the MaterialTheme around it (the song's colours).
 *
 * [shuffleLocked] while the queue is being shuffled: a second tap would mix two orders.
 */
@Composable
internal fun PlayerQueueModes(
    isShuffleOn: Boolean,
    shuffleLocked: Boolean,
    repeatMode: Int,
    isTimerOn: Boolean,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onTimer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModeRow(QueueModesHeight, modifier) {
        ShuffleMode(ModePlace.FIRST, isShuffleOn, shuffleLocked, onShuffle, QueueModesHeight, labelled = false)
        RepeatMode(ModePlace.MIDDLE, repeatMode, onRepeat, QueueModesHeight, labelled = false)
        ModeButton(
            place = ModePlace.LAST,
            on = isTimerOn,
            icon = Icons.Rounded.Timer,
            name = stringResource(R.string.queue_cd_sleep_timer_action),
            state = stringResource(onOff(isTimerOn)),
            onClick = onTimer,
            height = QueueModesHeight,
            labelled = false,
        )
    }
}

/** Shuffle and repeat in the song's menu, with their names and what they are set to. */
@Composable
internal fun PlayerMenuModes(
    isShuffleOn: Boolean,
    shuffleLocked: Boolean,
    repeatMode: Int,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModeRow(MenuModesHeight, modifier) {
        ShuffleMode(ModePlace.FIRST, isShuffleOn, shuffleLocked, onShuffle, MenuModesHeight, labelled = true)
        RepeatMode(ModePlace.LAST, repeatMode, onRepeat, MenuModesHeight, labelled = true)
    }
}

@Composable
private fun ModeRow(height: Dp, modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth().height(height),
        horizontalArrangement = Arrangement.spacedBy(ModesGap),
        content = content,
    )
}

@Composable
private fun RowScope.ShuffleMode(
    place: ModePlace,
    on: Boolean,
    locked: Boolean,
    onClick: () -> Unit,
    height: Dp,
    labelled: Boolean,
) = ModeButton(
    place = place,
    on = on,
    icon = Icons.Rounded.Shuffle,
    name = stringResource(R.string.common_shuffle),
    state = stringResource(onOff(on)),
    onClick = { if (!locked) onClick() },
    height = height,
    labelled = labelled,
)

@Composable
private fun RowScope.RepeatMode(place: ModePlace, mode: Int, onClick: () -> Unit, height: Dp, labelled: Boolean) =
    ModeButton(
        place = place,
        on = mode != Player.REPEAT_MODE_OFF,
        icon = if (mode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
        name = stringResource(R.string.common_repeat),
        state = stringResource(
            when (mode) {
                Player.REPEAT_MODE_ONE -> R.string.player_repeat_this_song
                Player.REPEAT_MODE_ALL -> R.string.player_repeat_all_songs
                else -> R.string.settings_label_off
            }
        ),
        onClick = onClick,
        height = height,
        labelled = labelled,
    )

@StringRes
private fun onOff(on: Boolean): Int = if (on) R.string.settings_label_on else R.string.settings_label_off

private enum class ModePlace { FIRST, MIDDLE, LAST }

@Composable
private fun RowScope.ModeButton(
    place: ModePlace,
    on: Boolean,
    icon: ImageVector,
    name: String,
    state: String,
    onClick: () -> Unit,
    height: Dp,
    labelled: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val press = rememberButtonPress()
    // Both are read while drawing: switching repaints the button and lays nothing out again.
    val opened = animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "modeShape")
    val container = animateColorAsState(if (on) colors.accentFill else colors.secondaryContainer, label = "modeContainer")
    val ink = animateColorAsState(if (on) colors.onPrimary else colors.onSecondaryContainer, label = "modeInk")
    val inkOf = remember(ink) { ColorProducer { ink.value } }
    val shapes = remember(place, height) { ModeShapes(place, height.value / 2f) }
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
        if (!labelled) {
            Icon(rememberVectorPainter(icon), tint = inkOf, contentDescription = null, modifier = Modifier.size(24.dp))
        } else {
            Row(
                // The button itself says its name and state.
                modifier = Modifier.padding(horizontal = 16.dp).clearAndSetSemantics { },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(rememberVectorPainter(icon), tint = inkOf, contentDescription = null, modifier = Modifier.size(24.dp))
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
}

/** Off: round outside, 8 inside. On: a pill. Pressed: as the player's group of three. */
private class ModeShapes(private val place: ModePlace, private val full: Float) {
    private var step = -1
    private var shape: Shape = RoundedCornerShape(full.dp)

    /** Half a dp per step and the last one kept, so standing still makes nothing new. */
    fun at(opened: Float, pressed: Float): Shape {
        val outer = PushRowMath.mix(full, PRESSED_OUTER, pressed.coerceIn(0f, 1f))
        val inner = PushRowMath.mix(PushRowMath.mix(INNER, full, opened.coerceIn(0f, 1f)), PRESSED_INNER, pressed.coerceIn(0f, 1f))
        val next = (outer * 2f).roundToInt() * 1000 + (inner * 2f).roundToInt()
        if (next != step) {
            step = next
            val o = (outer * 2f).roundToInt() / 2f
            val i = (inner * 2f).roundToInt() / 2f
            val start = (if (place == ModePlace.FIRST) o else i).dp
            val end = (if (place == ModePlace.LAST) o else i).dp
            shape = RoundedCornerShape(topStart = start, topEnd = end, bottomEnd = end, bottomStart = start)
        }
        return shape
    }

    private companion object {
        const val INNER = 8f
        const val PRESSED_INNER = 4f
        const val PRESSED_OUTER = 8f
    }
}
