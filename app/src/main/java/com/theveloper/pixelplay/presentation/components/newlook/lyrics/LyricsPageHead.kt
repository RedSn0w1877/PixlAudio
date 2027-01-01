package com.theveloper.pixelplay.presentation.components.newlook.lyrics

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PassingText
import com.theveloper.pixelplay.presentation.components.newlook.SongCover
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow

internal val LyricsHeadHeight = 48.dp
private val HeadCover = RoundedCornerShape(14.dp)
private val White = ColorProducer { Color.White }

/**
 * The top of the lyrics page: close, the song, and the three dots that become its [menu]. It stays while the
 * buttons below are gone.
 *
 * @param runs a name that is too long passes by.
 */
@Composable
internal fun LyricsPageHead(song: Song?, colors: PageColors, runs: Boolean, onClose: () -> Unit, menu: ButtonWindow, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(LyricsHeadHeight).padding(horizontal = PageSide), verticalAlignment = Alignment.CenterVertically) {
        PageButton(R.drawable.player_arrow_down_24, stringResource(R.string.common_back), onClose, colors, iconSize = 28.dp)
        Spacer(Modifier.width(12.dp))
        AnimatedContent(
            targetState = song,
            contentKey = { it?.id },
            transitionSpec = { fadeIn(tween(240, delayMillis = 60)) togetherWith fadeOut(tween(160)) },
            modifier = Modifier.weight(1f),
            label = "song",
        ) { shown ->
            if (shown != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SongCover(shown.albumArtUriString, LyricsHeadHeight, HeadCover, chosen = null, colors = colors)
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                    PassingText(shown.title, PageText.RowTitle, White, runs)
                    PassingText(shown.displayArtist, PageText.RowSecond, colors.quiet, runs)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        PageButton(R.drawable.symbol_more_horiz_24, stringResource(R.string.lyrics_options), menu::open, colors, iconSize = 26.dp, opens = menu)
    }
}
