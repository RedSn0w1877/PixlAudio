package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.player.newlook.inked
import com.theveloper.pixelplay.presentation.components.subcomps.PlayingEqIcon

private val CardShape = RoundedCornerShape(28.dp)
private val CardCoverShape = RoundedCornerShape(18.dp)

/**
 * The song that plays, in a list: the one filled card on the page, with bars that move while there is
 * sound. The bars stop when [moving] is false; pass false as soon as the page is out of sight.
 *
 * @param state what TalkBack adds to title and artist ("Now playing").
 * @param chosen see [PageSongRow].
 */
@Composable
internal fun PlayingSongCard(
    title: String,
    artist: String,
    coverUri: String?,
    moving: Boolean,
    colors: PageColors,
    state: String,
    onClick: () -> Unit,
    onClickLabel: String,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    chosen: Boolean? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                shape = CardShape
                clip = true
            }
            .drawBehind { drawRect(colors.accent()) }
            .combinedClickable(
                interactionSource = null,
                indication = remember(colors) { ripple(color = colors.onAccent) },
                role = Role.Button,
                onClickLabel = onClickLabel,
                onLongClickLabel = onLongClickLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .semantics {
                stateDescription = state
                if (chosen != null) selected = chosen
            }
            .heightIn(min = 76.dp)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SongCover(coverUri, 56.dp, CardCoverShape, chosen, colors)
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp)) {
            BasicText(title, style = PageText.PlayingTitle, color = colors.onAccent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(artist, style = PageText.PlayingSecond, color = colors.onAccentQuiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Three bars of 4, 4 apart: 20 wide. The icon draws them from its left edge and keeps 8 free.
        PlayingEqIcon(
            modifier = Modifier.padding(end = 8.dp).size(width = 28.dp, height = 24.dp).inked(colors.onAccent),
            color = Color.White,
            isPlaying = moving,
            minHeightFraction = 0.4f,
            maxHeightFraction = 0.95f,
            gapFraction = 1f,
        )
    }
}
