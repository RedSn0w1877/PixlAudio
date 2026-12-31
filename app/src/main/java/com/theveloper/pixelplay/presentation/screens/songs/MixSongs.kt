package com.theveloper.pixelplay.presentation.screens.songs

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.brain.MixReason
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.Choice
import com.theveloper.pixelplay.presentation.components.newlook.ListSongRow
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.RowButton
import com.theveloper.pixelplay.presentation.components.newlook.SongListTools
import com.theveloper.pixelplay.presentation.components.whyLineText

/**
 * The songs of a mix (docs/brain-spec.md, 8.2): each with the reason it is there, when there is something
 * true to say, and a button that keeps a song from outside the library.
 */
internal fun LazyListScope.mixSongs(
    songs: List<Song>,
    reasons: Map<String, MixReason>,
    newIds: Set<String>,
    playback: State<PlaybackRowState>,
    choice: Choice<String>,
    tools: SongListTools,
    onKeep: (Song) -> Unit,
    colors: PageColors,
) {
    items(songs, key = { it.id }, contentType = { "song" }) { song ->
        MixSongRow(song, reasons[song.id], song.id in newIds, playback, choice.of(song.id), choice.numberOf(song.id), tools, onKeep, colors)
    }
}

@Composable
private fun MixSongRow(
    song: Song,
    reason: MixReason?,
    isNew: Boolean,
    playback: State<PlaybackRowState>,
    chosen: Boolean?,
    number: Int?,
    tools: SongListTools,
    onKeep: (Song) -> Unit,
    colors: PageColors,
) {
    val why = reason?.let { whyLineText(it.key, it.arg) }
    // The mix itself does not change with it, so the row has to remember.
    var kept by remember(song.id) { mutableStateOf(false) }
    val keep: @Composable (ColorProducer) -> Unit = { ink ->
        if (kept) RowButton(R.drawable.symbol_check_24, stringResource(R.string.brain_mix_saved), ink) { }
        else RowButton(R.drawable.symbol_add_24, stringResource(R.string.brain_mix_save), ink) {
            kept = true
            onKeep(song)
        }
    }
    ListSongRow(
        song = song,
        playback = playback,
        chosen = chosen,
        number = number,
        colors = colors,
        tools = tools,
        under = if (why == null) null else {
            { BasicText(why, Modifier.padding(top = 1.dp, bottom = 2.dp), style = PageText.RowSmall, color = colors.quiet, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        more = if (isNew) keep else null,
    )
}
