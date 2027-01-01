package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.ui.theme.QuantizedCornerShapeCache

/** Height of the bottom row; a placeholder for it must be exactly as high. */
internal val PlayerBottomRowHeight = 48.dp

private val PillIconSize = 22.dp
private val PillIconGap = 8.dp
private val PillSide = 24.dp
private val PillTightSide = 12.dp

/** The least space between the pill and the group of three. */
private val BottomRowGap = 8.dp

/** Icon and word. As wide as its word; in a tight place see [PushRowMath.fitPill]. */
@Composable
internal fun LyricsPill(
    onClick: () -> Unit,
    scheme: () -> ColorScheme,
    modifier: Modifier = Modifier,
    opens: ButtonWindow? = null,
) {
    val press = rememberButtonPress()
    val corners = remember { QuantizedCornerShapeCache() }
    val currentScheme by rememberUpdatedState(scheme)
    val content = remember { ColorProducer { currentScheme().onSecondaryContainer } }
    val base = MaterialTheme.typography.labelLarge
    val wordStyle = remember(base) {
        base.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
    }
    PressButton(
        press = press,
        onClick = onClick,
        container = { currentScheme().secondaryContainer },
        contentColor = content,
        shape = { corners.get(PushRowMath.mix(24f, 12f, press.amount).dp) },
        opens = opens,
        // No name: TalkBack reads the word itself.
        modifier = modifier.height(PlayerBottomRowHeight),
    ) {
        Layout(
            content = {
                Icon(
                    painter = movingIcon(R.drawable.player_lyrics_24),
                    tint = content,
                    contentDescription = null,
                )
                BasicText(
                    text = stringResource(R.string.common_lyrics),
                    style = wordStyle,
                    color = content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            measurePolicy = PillMeasurePolicy,
        )
    }
}

private val PillMeasurePolicy = MeasurePolicy { measurables, constraints ->
    val iconSize = PillIconSize.roundToPx()
    val iconGap = PillIconGap.roundToPx()
    val height = constraints.constrainHeight(PlayerBottomRowHeight.roundToPx())
    val fit = PushRowMath.fitPill(
        max = constraints.maxWidth,
        word = measurables[1].maxIntrinsicWidth(Constraints.Infinity),
        icon = iconSize + iconGap,
        side = PillSide.roundToPx(),
        tightSide = PillTightSide.roundToPx(),
    )
    val word = measurables[1].measure(Constraints(maxWidth = fit.word))
    val icon = if (fit.showIcon) measurables[0].measure(Constraints.fixed(iconSize, iconSize)) else null
    val used = word.width + if (icon != null) iconSize + iconGap else 0
    val width = constraints.constrainWidth(maxOf(fit.width, MinButtonSize.roundToPx()))
    layout(width, height) {
        var x = (width - used) / 2
        if (icon != null) {
            icon.placeRelative(x, (height - iconSize) / 2)
            x += iconSize + iconGap
        }
        word.placeRelative(x, (height - word.height) / 2)
    }
}

/**
 * The bottom row: [lyrics] at the start, [tools] (the group of three) at the end. With a long word
 * or large text the group gives way first, down to 48 wide buttons, then the pill gets tighter.
 */
@Composable
internal fun PlayerBottomRow(
    lyrics: @Composable () -> Unit,
    tools: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        content = {
            Box { lyrics() }
            Box { tools() }
        },
        modifier = modifier
            .fillMaxWidth()
            .height(PlayerBottomRowHeight),
        measurePolicy = BottomRowMeasurePolicy,
    )
}

private val BottomRowMeasurePolicy = MeasurePolicy { measurables, constraints ->
    val gap = BottomRowGap.roundToPx()
    val wanted = ConnectedButtonsWidth.roundToPx()
    val pillWanted = measurables[0].maxIntrinsicWidth(Constraints.Infinity)
    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else pillWanted + gap + wanted
    val height = constraints.constrainHeight(PlayerBottomRowHeight.roundToPx())
    val toolsWidth = PushRowMath.groupWidth(
        room = width,
        pill = pillWanted,
        gap = gap,
        wanted = wanted,
        least = ConnectedButtonsMinWidth.roundToPx(),
    )
    val pill = measurables[0].measure(
        Constraints(maxWidth = (width - gap - toolsWidth).coerceAtLeast(0), maxHeight = height)
    )
    val tools = measurables[1].measure(Constraints(maxWidth = toolsWidth, maxHeight = height))
    layout(width, height) {
        pill.placeRelative(0, (height - pill.height) / 2)
        tools.placeRelative(width - tools.width, (height - tools.height) / 2)
    }
}
