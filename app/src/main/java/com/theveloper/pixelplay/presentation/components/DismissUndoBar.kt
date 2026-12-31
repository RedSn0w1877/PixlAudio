package com.theveloper.pixelplay.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.ProgressLine
import com.theveloper.pixelplay.presentation.components.player.newlook.MinButtonSize
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress

/**
 * The mini player was swiped away: for a while this stands in its place, in its shape and colours, and
 * brings it back. The line along the lower edge runs out with the time that is left. Only the layer of
 * the line reads that, so nothing is composed for it.
 */
@Composable
internal fun DismissUndoBar(
    colors: PageColors,
    onUndo: () -> Unit,
    onClose: () -> Unit,
    durationMillis: Long,
    modifier: Modifier = Modifier,
) {
    val left = remember { Animatable(1f) }
    LaunchedEffect(onUndo, durationMillis) {
        left.snapTo(1f)
        left.animateTo(0f, tween(durationMillis.toInt(), easing = LinearEasing))
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(MiniPlayerHeight)
            .clip(CircleShape)
            .drawBehind { drawRect(colors.box()) }
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Row(Modifier.fillMaxWidth().fillMaxHeight().padding(start = 24.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                text = stringResource(R.string.playlist_dismissed_message),
                style = PageText.RowTitle,
                color = colors.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            PressButton(
                press = rememberButtonPress(),
                onClick = onUndo,
                container = { colors.accent() },
                contentColor = colors.onAccent,
                shape = { CircleShape },
                modifier = Modifier.padding(start = 8.dp).height(MinButtonSize),
            ) {
                BasicText(stringResource(R.string.common_undo), Modifier.padding(horizontal = 20.dp), PageText.tab(), color = colors.onAccent, maxLines = 1)
            }
            PressButton(
                press = rememberButtonPress(),
                onClick = onClose,
                container = { Color.Transparent },
                contentColor = colors.title,
                shape = { CircleShape },
                name = stringResource(R.string.common_close),
                modifier = Modifier.padding(start = 4.dp).size(MinButtonSize),
            ) {
                Icon(painterResource(R.drawable.symbol_close_24), tint = colors.title, contentDescription = null)
            }
        }
        ProgressLine({ left.value }, colors, Modifier.align(Alignment.BottomStart))
    }
}
