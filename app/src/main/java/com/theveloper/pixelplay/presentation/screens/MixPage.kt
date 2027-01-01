package com.theveloper.pixelplay.presentation.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.brain.MixReason
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.newlook.AskBlocked
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedPlace
import com.theveloper.pixelplay.presentation.components.newlook.Notice
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.PageButtonGroup
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.PlayButtons
import com.theveloper.pixelplay.presentation.components.newlook.SideButton
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.newlook.rememberSongListTools
import com.theveloper.pixelplay.presentation.components.rememberAppListState
import com.theveloper.pixelplay.presentation.screens.songs.BackEnds
import com.theveloper.pixelplay.presentation.screens.songs.SongSheetsHost
import com.theveloper.pixelplay.presentation.screens.songs.SongsHead
import com.theveloper.pixelplay.presentation.screens.songs.SongsPage
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.screens.songs.mixSongs
import com.theveloper.pixelplay.presentation.screens.songs.readingRows
import com.theveloper.pixelplay.presentation.screens.songs.rememberChosenSongs
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongSheets
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongsPageFrame
import com.theveloper.pixelplay.presentation.screens.songs.songsLine
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel

/** A list the app has made: Daily Mix, Your Mix, and the others that are made for the listener. */
@Immutable
internal class Mix(
    val name: String,
    val songs: List<Song>,
    /** Why each song is there, by its id. */
    val reasons: Map<String, MixReason>,
    /** The songs that are new to the listener. */
    val newIds: Set<String>,
    /** The app is still making it. */
    val isReading: Boolean,
    /** What the list has to say about itself, else it is said how many of its songs are new. */
    val note: String? = null,
    /** The cover of the tile it was opened from, until the songs are there. */
    val coverHint: String? = null,
)

/**
 * The page of a [Mix]: [SongsPage] in the look of a playlist, with the cover of its first song. A mix is not
 * the user's to change, but it can be saved as a playlist, and some can be mixed anew.
 *
 * @param onRemix null for a list that is made only once a day or week. [remixing]: it is being done.
 * @param onAsk opens the assistant that mixes by a wish; null when this list has none.
 */
@Composable
internal fun MixPage(
    mix: Mix,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onPlaySong: (Song) -> Unit,
    player: PlayerViewModel,
    playlists: PlaylistViewModel,
    nav: NavController,
    onRemoved: (Song) -> Unit = {},
    onRemix: (() -> Unit)? = null,
    remixing: Boolean = false,
    onAsk: (() -> Unit)? = null,
    frame: SongsPageFrame = rememberSongsPageFrame(player),
) {
    val songs = mix.songs
    val coverUri = remember(songs, mix.coverHint) { songs.coverOfFirst() ?: mix.coverHint.takeIf { songs.isEmpty() } }
    val themes = player.themeStateHolder
    val cover = rememberCoverPage(coverUri, peek = themes::peekPlayerSchemes, make = themes::pageSchemes)
    val colors = cover.colors
    val sheets = rememberSongSheets(player)
    val (choice, bar) = rememberChosenSongs(player, songs, sheets)
    val tools = rememberSongListTools(onPlay = onPlaySong, onChoose = player.multiSelectionStateHolder::toggleSelection, onMore = sheets::openMenu)
    val onKeep = remember(player) { { song: Song -> player.brainSession.saveEngineSongs(listOf(song.id)) } }
    val onSave = { sheets.forPlaylist = songs }
    val saveName = stringResource(R.string.mix_save_cd)
    BackEnds(bar)

    SongsPage(
        head = SongsHead(
            name = mix.name,
            coverUri = coverUri,
            by = stringResource(R.string.mix_made_for_you),
            line = if (songs.isEmpty()) "" else songsLine(songs),
            noteLead = stringResource(R.string.mix_why_these),
            note = mixWhyLine(mix.note, songs.size, remember(songs, mix.newIds) { songs.count { it.id in mix.newIds } }),
            isReading = mix.isReading,
        ),
        cover = cover,
        listState = rememberAppListState(),
        frame = frame,
        onBack = { nav.popBackStack() },
        bar = bar,
        // Saving stands beside "Play", unless mixing anew does.
        topButtons = if (onRemix == null && onAsk == null) null else {
            {
                PageButtonGroup {
                    if (onRemix != null) {
                        PageButton(
                            icon = R.drawable.symbol_playlist_add_24,
                            name = saveName,
                            onClick = onSave,
                            colors = colors,
                            place = if (onAsk == null) ConnectedPlace.ALONE else ConnectedPlace.FIRST,
                            enabled = songs.isNotEmpty(),
                            overCover = true,
                        )
                    }
                    if (onAsk != null) {
                        PageButton(
                            icon = R.drawable.symbol_auto_awesome_24,
                            name = stringResource(R.string.daily_mix_cd_ai_playlist_generator),
                            onClick = onAsk,
                            colors = colors,
                            place = if (onRemix == null) ConnectedPlace.ALONE else ConnectedPlace.LAST,
                            overCover = true,
                        )
                    }
                }
            }
        },
        buttons = {
            PlayButtons(onPlay, onShuffle, stringResource(R.string.common_shuffle), colors, enabled = songs.isNotEmpty()) {
                if (onRemix != null) SideButton(R.drawable.symbol_refresh_24, stringResource(R.string.mix_remix), onRemix, colors, enabled = !mix.isReading, busy = remixing)
                else SideButton(R.drawable.symbol_playlist_add_24, saveName, onSave, colors, enabled = songs.isNotEmpty())
            }
        },
    ) {
        when {
            songs.isNotEmpty() -> mixSongs(songs, mix.reasons, mix.newIds, frame.playback, choice, tools, onKeep, colors)

            mix.isReading -> readingRows(cover)

            else -> item(key = "empty", contentType = "notice") {
                Box(Modifier.fillMaxWidth().padding(top = 12.dp), Alignment.Center) {
                    Notice(null, stringResource(R.string.brain_mix_nothing_yet), "", colors)
                }
            }
        }
    }
    AskBlocked(tools, colors)

    PageTheme(colors) {
        SongSheetsHost(sheets, player, playlists, nav, frame.menuBar, onPlay = onPlaySong, onRemoved = onRemoved)
    }
}

/** A mix wears the cover of its first song that has one. */
internal fun List<Song>.coverOfFirst(): String? = firstNotNullOfOrNull { song -> song.albumArtUriString?.takeIf { it.isNotBlank() } }

/** What is behind "Why these?": the list's own note when it has one, else what is true of its songs (how many are new to the listener). */
@Composable
internal fun mixWhyLine(note: String?, songCount: Int, novelCount: Int): String? = when {
    !note.isNullOrBlank() -> note
    songCount == 0 -> null
    novelCount > 0 -> pluralStringResource(R.plurals.mix_why_new, novelCount, novelCount)
    else -> stringResource(R.string.mix_why_familiar)
}
