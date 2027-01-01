package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.ui.theme.QuantizedCornerShapeCache
import kotlin.math.roundToInt

private val SegmentWidth = 62.dp
private val SegmentGap = 2.dp
private val SegmentIconSize = 24.dp
private val BusyRingSize = 20.dp

/** The group at its full width, and the least it can shrink to with 48 wide buttons. */
internal val ConnectedButtonsWidth = SegmentWidth * 3 + SegmentGap * 2
internal val ConnectedButtonsMinWidth = MinButtonSize * 3 + SegmentGap * 2

/** Side padding of the two buttons over the cover. */
private val TopButtonsSide = 16.dp

/**
 * Sound, output and queue as one connected group. The neighbours never move here, only the corners
 * of the pressed one change (inner 8 to 4, outer from full to 8).
 *
 * [outputName] is what TalkBack says for the middle button: the sentence with the device's name
 * (`PlayerOutputUi.spokenDescription`), because the button itself shows an icon only. [outputIcon]
 * can show the kind of device (`PlayerOutputUi.iconPainter`), and is asked for inside of its button, so
 * that the speaker moves with a tap; while [outputBusy] (a device is
 * connecting) a small ring turns in its place. [soundState] is spoken after the name, for example "On".
 */
@Composable
internal fun ConnectedButtons(
    onSound: () -> Unit,
    onOutput: () -> Unit,
    onQueue: () -> Unit,
    scheme: () -> ColorScheme,
    soundName: String,
    outputName: String,
    modifier: Modifier = Modifier,
    soundState: String? = null,
    outputIcon: @Composable () -> Painter = { movingIcon(R.drawable.player_speaker_24) },
    outputBusy: Boolean = false,
    queueName: String = stringResource(R.string.player_cd_open_queue),
    windows: PlayerWindows? = null,
) {
    val currentScheme by rememberUpdatedState(scheme)
    val container = remember { { currentScheme().secondaryContainer } }
    val content = remember { ColorProducer { currentScheme().onSecondaryContainer } }
    Row(
        modifier = modifier
            .widthIn(max = ConnectedButtonsWidth)
            .height(MinButtonSize),
        horizontalArrangement = Arrangement.spacedBy(SegmentGap),
    ) {
        Segment(SegmentPlace.START, { movingIcon(R.drawable.player_tune_24) }, soundName, soundState, container, content, onSound, windows?.sound)
        Segment(SegmentPlace.MIDDLE, outputIcon, outputName, null, container, content, onOutput, windows?.output, outputBusy)
        Segment(SegmentPlace.END, { movingIcon(R.drawable.player_queue_music_24) }, queueName, null, container, content, onQueue, windows?.queue)
    }
}

private enum class SegmentPlace { START, MIDDLE, END }

@Composable
private fun RowScope.Segment(
    place: SegmentPlace,
    icon: @Composable () -> Painter,
    name: String,
    state: String?,
    container: () -> Color,
    content: ColorProducer,
    onClick: () -> Unit,
    opens: ButtonWindow?,
    busy: Boolean = false,
) {
    val press = rememberButtonPress()
    val shapes = remember(place) { SegmentShapes(place) }
    PressButton(
        press = press,
        onClick = onClick,
        container = container,
        contentColor = content,
        shape = { shapes.at(press.amount) },
        name = name,
        state = state,
        opens = opens,
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight(),
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(BusyRingSize).inked(content),
                color = Color.White,
                strokeWidth = 2.5.dp,
            )
        } else {
            Icon(
                painter = icon(),
                tint = content,
                contentDescription = null,
                modifier = Modifier.size(SegmentIconSize),
            )
        }
    }
}

/**
 * The shapes of one segment, each made once: the press only picks one per frame. Start and end
 * (not left and right), so the round ends stay outside when the row is mirrored.
 */
private class SegmentShapes(private val place: SegmentPlace) {
    private val made = arrayOfNulls<Shape>(STEPS + 1)

    fun at(pressed: Float): Shape {
        val step = (pressed.coerceIn(0f, 1f) * STEPS).roundToInt()
        return made[step] ?: make(step / STEPS.toFloat()).also { made[step] = it }
    }

    private fun make(pressed: Float): Shape {
        val outer = PushRowMath.mix(OUTER, OUTER_PRESSED, pressed).dp
        val inner = PushRowMath.mix(INNER, INNER_PRESSED, pressed).dp
        val start = if (place == SegmentPlace.START) outer else inner
        val end = if (place == SegmentPlace.END) outer else inner
        return RoundedCornerShape(topStart = start, topEnd = end, bottomEnd = end, bottomStart = start)
    }

    private companion object {
        /** Half a dp per step on the outer corner. */
        const val STEPS = 32
        const val OUTER = 24f
        const val OUTER_PRESSED = 8f
        const val INNER = 8f
        const val INNER_PRESSED = 4f
    }
}

/**
 * Close (left) and more (right) over the cover. The row sets its side padding only; the caller
 * places it under the status bar.
 */
@Composable
internal fun PlayerTopButtons(
    onClose: () -> Unit,
    onMore: () -> Unit,
    scheme: () -> ColorScheme,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
    menu: ButtonWindow? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = TopButtonsSide),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        OverCoverButton(
            icon = R.drawable.player_arrow_down_24,
            name = stringResource(R.string.player_cd_collapse),
            onClick = onClose,
            scheme = scheme,
            darkTheme = darkTheme,
            iconSize = 28.dp,
        )
        OverCoverButton(
            icon = R.drawable.player_more_vert_24,
            name = stringResource(R.string.player_cd_more_options),
            onClick = onMore,
            scheme = scheme,
            darkTheme = darkTheme,
            opens = menu,
        )
    }
}

/** One round 48 x 48 button that stays readable on any cover: the song's own colour behind the icon. */
@Composable
internal fun OverCoverButton(
    @DrawableRes icon: Int,
    name: String,
    onClick: () -> Unit,
    scheme: () -> ColorScheme,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp,
    opens: ButtonWindow? = null,
) {
    val press = rememberButtonPress()
    val corners = remember { QuantizedCornerShapeCache() }
    val currentScheme by rememberUpdatedState(scheme)
    val content = remember(darkTheme) {
        ColorProducer { if (darkTheme) Color.White else currentScheme().onSecondaryContainer }
    }
    PressButton(
        press = press,
        onClick = onClick,
        container = { currentScheme().secondaryContainer.copy(alpha = if (darkTheme) 0.72f else 0.86f) },
        contentColor = content,
        shape = { corners.get(PushRowMath.mix(24f, 12f, press.amount).dp) },
        name = name,
        opens = opens,
        modifier = modifier.size(MinButtonSize),
    ) {
        Icon(painter = movingIcon(icon), tint = content, contentDescription = null, modifier = Modifier.size(iconSize))
    }
}
