package com.theveloper.pixelplay.presentation.screens.songs

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.AlbumTrack
import com.theveloper.pixelplay.presentation.components.newlook.Choice
import com.theveloper.pixelplay.presentation.components.newlook.ListSongRow
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.SongListTools
import com.theveloper.pixelplay.presentation.components.player.newlook.RollDefaults

/** The songs of one disc, each with what its row shows. */
@Immutable
internal class AlbumDisc(val number: Int, val tracks: List<Pair<Song, AlbumTrack>>)

/**
 * The [songs] of an album by [artist], which are in order already, by their discs.
 *
 * A song has the number it has on the record. Where that is not known for all songs of a disc, or two of
 * them say the same, they are simply counted.
 */
internal fun discsOf(songs: List<Song>, artist: String): List<AlbumDisc> = songs.groupBy { it.discNumber ?: 1 }.map { (disc, tracks) ->
    val known = tracks.map { it.trackNumber }
    val trusted = known.all { it > 0 } && known.distinct().size == known.size
    AlbumDisc(
        number = disc,
        tracks = tracks.mapIndexed { i, song ->
            song to AlbumTrack(
                number = if (trusted) song.trackNumber else i + 1,
                length = RollDefaults.clock((song.duration / 1000L).toInt()),
                artist = song.displayArtist.takeUnless { it.isBlank() || it.startsWith(artist, ignoreCase = true) || song.artist.equals(artist, ignoreCase = true) },
            )
        },
    )
}

internal fun LazyListScope.albumSongs(
    discs: List<AlbumDisc>,
    playback: State<PlaybackRowState>,
    choice: Choice<String>,
    tools: SongListTools,
    colors: PageColors,
) {
    for (disc in discs) {
        if (discs.size > 1) item(key = "disc ${disc.number}", contentType = "disc") {
            BasicText(
                text = stringResource(R.string.album_disc_number_header, disc.number),
                style = PageText.PlayingTitle,
                color = colors.title,
                modifier = Modifier.padding(start = 8.dp, top = if (disc === discs.first()) 0.dp else 20.dp, bottom = 6.dp).semantics { heading() },
            )
        }
        items(disc.tracks, key = { (song, _) -> song.id }, contentType = { "track" }) { (song, track) ->
            ListSongRow(song, playback, choice.of(song.id), choice.numberOf(song.id), colors, tools, track = track)
        }
    }
}
