package com.theveloper.pixelplay.presentation.components.newlook

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.PushRowMath
import com.theveloper.pixelplay.presentation.components.player.newlook.inked
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress
import com.theveloper.pixelplay.ui.theme.QuantizedCornerShapeCache

private val ButtonHeight = 64.dp
private val SideWidth = 60.dp
private const val PLAY_CORNER = 32f
private const val SIDE_CORNER = 30f

/** Something that is switched on is no pill any more. */
private const val ON_CORNER = 18f

/**
 * What is done with a whole list: "Play", large and in the page's main colour, shuffle, and one more
 * [SideButton] that belongs to the page.
 *
 * @param shuffleName what TalkBack says: which list it is.
 * @param enabled false while there is nothing to play.
 */
@Composable
internal fun PlayButtons(
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    shuffleName: String,
    colors: PageColors,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    third: (@Composable () -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth().height(ButtonHeight), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val press = rememberButtonPress()
        val corners = remember { QuantizedCornerShapeCache() }
        PressButton(
            press = press,
            onClick = onPlay,
            container = { colors.accent() },
            contentColor = colors.onAccent,
            shape = { corners.get(PushRowMath.mix(PLAY_CORNER, PushRowMath.PRESSED_CORNER, press.amount).dp) },
            enabled = enabled,
            modifier = Modifier.weight(1f).height(ButtonHeight).graphicsLayer { alpha = if (enabled) 1f else 0.5f },
        ) {
            Row(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Icon(movingIcon(R.drawable.player_play_24), tint = colors.onAccent, contentDescription = null, modifier = Modifier.size(30.dp))
                BasicText(
                    text = stringResource(R.string.common_play),
                    style = PageText.PlayingTitle,
                    color = colors.onAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 18.sp, stepSize = 1.sp),
                )
            }
        }
        SideButton(R.drawable.symbol_shuffle_24, shuffleName, onShuffle, colors, enabled = enabled)
        third?.invoke()
    }
}

/**
 * A button beside "Play".
 *
 * @param on null when it is no switch.
 * @param iconOn the icon while it is on.
 * @param busy what it was pressed for takes a while: a loading shape stands in for the icon.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SideButton(
    @DrawableRes icon: Int,
    name: String,
    onClick: () -> Unit,
    colors: PageColors,
    modifier: Modifier = Modifier,
    on: Boolean? = null,
    @DrawableRes iconOn: Int = icon,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    val press = rememberButtonPress()
    val corners = remember { QuantizedCornerShapeCache() }
    val opened = animateFloatAsState(if (on == true) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "side button")
    val ink = remember(colors) { ColorProducer { lerp(colors.onBox(), colors.onAccent(), opened.value.coerceIn(0f, 1f)) } }
    PressButton(
        press = press,
        onClick = onClick,
        container = { lerp(colors.box(), colors.accent(), opened.value.coerceIn(0f, 1f)) },
        contentColor = ink,
        shape = {
            val rest = PushRowMath.mix(SIDE_CORNER, ON_CORNER, opened.value)
            corners.get(PushRowMath.mix(rest, PushRowMath.PRESSED_CORNER, press.amount).coerceAtLeast(0f).dp)
        },
        name = name,
        state = if (on == null) null else stringResource(if (on) R.string.settings_label_on else R.string.settings_label_off),
        enabled = enabled && !busy,
        modifier = modifier.width(SideWidth).height(ButtonHeight).graphicsLayer { alpha = if (enabled) 1f else 0.5f },
    ) {
        if (busy) LoadingIndicator(color = Color.White, modifier = Modifier.size(32.dp).inked(ink))
        else Icon(movingIcon(if (on == true) iconOn else icon), tint = ink, contentDescription = null, modifier = Modifier.size(26.dp))
    }
}
