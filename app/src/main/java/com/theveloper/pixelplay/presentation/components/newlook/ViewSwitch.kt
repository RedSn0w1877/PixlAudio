package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R

private val SwitchWidth = 108.dp
private val SwitchHeight = 48.dp

/**
 * Tiles or a list: two icons on one track, the pill stands on what is shown.
 *
 * @param list null while something else is shown (Cover Flow): then the pill is gone, and both can be tapped.
 */
@Composable
internal fun ViewSwitch(list: Boolean?, onChange: (list: Boolean) -> Unit, colors: PageColors, modifier: Modifier = Modifier) {
    val place = animateFloatAsState(if (list == true) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "view")
    val shown = animateFloatAsState(if (list == null) 0f else 1f, spring(stiffness = 700f), label = "viewPill")
    Row(
        modifier
            .size(SwitchWidth, SwitchHeight)
            .drawBehind {
                drawRoundRect(colors.off(), cornerRadius = CornerRadius(size.height / 2f))
                val inset = 4.dp.toPx()
                val pill = Size(size.width / 2f - inset, size.height - 2f * inset)
                val at = if (layoutDirection == LayoutDirection.Rtl) 1f - place.value else place.value
                drawRoundRect(colors.accent(), Offset(inset + pill.width * at, inset), pill, CornerRadius(pill.height / 2f), alpha = shown.value)
            }
            .selectableGroup(),
    ) {
        for (isList in listOf(false, true)) {
            val on = list == isList
            val ink = remember(colors, isList) {
                ColorProducer {
                    val share = (if (isList) place.value else 1f - place.value).coerceIn(0f, 1f) * shown.value
                    lerp(colors.onOff(), colors.onAccent(), share)
                }
            }
            Side(isList, on, ink, colors, onClick = { onChange(isList) })
        }
    }
}

@Composable
private fun Side(list: Boolean, on: Boolean, ink: ColorProducer, colors: PageColors, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val name = stringResource(if (list) R.string.library_view_mode_list else R.string.library_view_mode_grid)
    val icon = when {
        list -> if (on) R.drawable.symbol_view_list_filled_24 else R.drawable.symbol_view_list_24
        else -> if (on) R.drawable.symbol_grid_view_filled_24 else R.drawable.symbol_grid_view_24
    }
    Box(
        modifier = Modifier
            .width(SwitchWidth / 2)
            .fillMaxHeight()
            .clip(CircleShape)
            .selectable(selected = on, interactionSource = null, indication = remember(colors) { ripple(color = colors.onOff) }, role = Role.RadioButton) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onClick()
            }
            .semantics { contentDescription = name }
            // The pill stands 4 inside the track, and the icon in the middle of the pill.
            .padding(start = if (list) 0.dp else 4.dp, end = if (list) 4.dp else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), tint = ink, contentDescription = null, modifier = Modifier.size(22.dp))
    }
}
