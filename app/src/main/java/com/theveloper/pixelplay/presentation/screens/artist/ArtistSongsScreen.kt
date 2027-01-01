package com.theveloper.pixelplay.presentation.screens.artist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.AlbumTrack
import com.theveloper.pixelplay.presentation.components.newlook.AskBlocked
import com.theveloper.pixelplay.presentation.components.newlook.ListSongRow
import com.theveloper.pixelplay.presentation.components.newlook.Notice
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageEdgesOverBars
import com.theveloper.pixelplay.presentation.components.newlook.PageField
import com.theveloper.pixelplay.presentation.components.newlook.PageGroundFill
import com.theveloper.pixelplay.presentation.components.newlook.PageHint
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.components.newlook.PageMenu
import com.theveloper.pixelplay.presentation.components.newlook.PageRow
import com.theveloper.pixelplay.presentation.components.newlook.PageScrollBar
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.PageTopFade
import com.theveloper.pixelplay.presentation.components.newlook.PageTopGap
import com.theveloper.pixelplay.presentation.components.newlook.RowButton
import com.theveloper.pixelplay.presentation.components.newlook.RowCoverShape
import com.theveloper.pixelplay.presentation.components.newlook.RowCoverSize
import com.theveloper.pixelplay.presentation.components.newlook.SongCover
import com.theveloper.pixelplay.presentation.components.newlook.SongRowGap
import com.theveloper.pixelplay.presentation.components.newlook.countText
import com.theveloper.pixelplay.presentation.components.newlook.listBottom
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.newlook.rememberSongListTools
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowKind
import com.theveloper.pixelplay.presentation.components.newlook.window.rememberButtonWindow
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerProgressMath
import com.theveloper.pixelplay.presentation.components.rememberAppListState
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.navigation.navigateSafely
import com.theveloper.pixelplay.presentation.screens.isOnline
import com.theveloper.pixelplay.presentation.screens.songs.BackEnds
import com.theveloper.pixelplay.presentation.screens.songs.SongSheetsHost
import com.theveloper.pixelplay.presentation.screens.songs.SongsBarLine
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.screens.songs.StatusBarIcons
import com.theveloper.pixelplay.presentation.screens.songs.readingRows
import com.theveloper.pixelplay.presentation.screens.songs.rememberChosenSongs
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongSheets
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongsPageFrame
import com.theveloper.pixelplay.presentation.viewmodel.ArtistListRow
import com.theveloper.pixelplay.presentation.viewmodel.ArtistSongOrder
import com.theveloper.pixelplay.presentation.viewmodel.ArtistSongsUi
import com.theveloper.pixelplay.presentation.viewmodel.ArtistSongsViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import com.theveloper.pixelplay.presentation.viewmodel.startableOffline

private val TopLine = 48.dp

/** Every song by an artist. The field and the order stay at the top while the songs scroll under them. */
@Composable
internal fun ArtistSongsScreen(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    viewModel: ArtistSongsViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    frame: SongsPageFrame = rememberSongsPageFrame(playerViewModel),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val words by viewModel.words.collectAsStateWithLifecycle()
    val themes = playerViewModel.themeStateHolder
    val hint = remember(viewModel) { PageHints.ofArtistSongs(viewModel.artistId) }
    val cover = rememberCoverPage(ui.cover ?: hint?.coverUri, peek = themes::peekPlayerSchemes, make = themes::pageSchemes)
    val colors = cover.colors
    val sheets = rememberSongSheets(playerViewModel)
    val (choice, bar) = rememberChosenSongs(playerViewModel, ui.songs, sheets)
    val tools = rememberSongListTools(
        onPlay = { playerViewModel.showAndPlaySong(it, ui.songs, ui.name) },
        onChoose = playerViewModel.multiSelectionStateHolder::toggleSelection,
        onMore = sheets::openMenu,
    )
    BackEnds(bar)
    val order = rememberButtonWindow(WindowKind.CARD)
    val listState = rememberAppListState()
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    // Another order or other words begin at the top. Not the first ones: a page that comes back stays where it was.
    var shownFor by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(ui.order, ui.onlyMine, words) {
        val now = "${ui.order} ${ui.onlyMine} $words"
        if (shownFor.isNotEmpty() && shownFor != now) listState.scrollToItem(0)
        shownFor = now
    }

    val direction = LocalLayoutDirection.current
    val top = frame.insets.calculateTopPadding() + PageTopGap
    val sides = PaddingValues(start = PageSide + frame.insets.calculateStartPadding(direction), end = PageSide + frame.insets.calculateEndPadding(direction))
    // The clock lies on the page, not on a photo.
    StatusBarIcons(remember { { 1f } })
    Box(Modifier.fillMaxSize()) {
        PageGroundFill(cover.ground, Modifier.fillMaxSize())
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = sides.calculateStartPadding(direction),
                top = top + TopLine + 14.dp,
                end = sides.calculateEndPadding(direction),
                bottom = listBottom(frame.bars),
            ),
            verticalArrangement = Arrangement.spacedBy(SongRowGap),
        ) {
            item(key = "name", contentType = "name") {
                Name(ui, colors) { playerViewModel.playSongsShuffled(if (isOnline(context)) ui.songs else ui.songs.startableOffline(), ui.name, startAtZero = true) }
            }
            items(
                items = ui.rows,
                key = { row ->
                    when (row) {
                        is ArtistListRow.OfSong -> row.row.song.id
                        is ArtistListRow.OfAlbum -> "album ${row.title} ${row.songs.firstOrNull()?.id}"
                    }
                },
                contentType = { it is ArtistListRow.OfSong },
            ) { row ->
                when (row) {
                    is ArtistListRow.OfSong -> ListSongRow(
                        song = row.row.song,
                        playback = frame.playback,
                        chosen = choice.of(row.row.song.id),
                        number = choice.numberOf(row.row.song.id),
                        colors = colors,
                        tools = tools,
                        // Below its album the album need not be said again.
                        second = if (row.track != null) "" else row.row.line.takeIf { it.isNotEmpty() },
                        title = row.row.title,
                        track = row.track?.let { AlbumTrack(it, PlayerProgressMath.time(row.row.song.duration), artist = null) },
                    )
                    is ArtistListRow.OfAlbum -> AlbumRow(
                        album = row,
                        colors = colors,
                        onPlay = { row.songs.firstOrNull()?.let { playerViewModel.showAndPlaySong(it, row.songs, row.title) } },
                        onOpen = row.libraryId?.let { id ->
                            {
                                PageHints.putAlbum(id.toString(), PageHint(row.title, row.cover))
                                navController.navigateSafely(Screen.AlbumDetail.createRoute(id))
                            }
                        },
                    )
                }
            }
            if (ui.rows.isEmpty()) {
                if (ui.isReading) readingRows(cover)
                // With nothing at all the other notice says it.
                else if (!ui.isStopped || ui.count > 0) item(key = "none", contentType = "notice") {
                    Box(Modifier.fillMaxWidth().padding(top = 24.dp), Alignment.Center) {
                        Notice(null, if (words.isBlank()) stringResource(R.string.artist_songs_none) else stringResource(R.string.artist_songs_no_match, words.trim()), "", colors)
                    }
                }
            }
            // Whoever wants only their own songs misses nothing.
            if (ui.isStopped && !ui.onlyMine) item(key = "stopped", contentType = "notice") {
                Box(Modifier.fillMaxWidth().padding(top = 24.dp), Alignment.Center) {
                    Notice(
                        icon = if (ui.count == 0) R.drawable.symbol_cloud_off_24 else null,
                        title = stringResource(if (ui.count == 0) R.string.artist_songs_unreachable else R.string.artist_songs_rest_unreachable),
                        text = stringResource(R.string.artist_check_connection),
                        colors = colors,
                        action = stringResource(R.string.library_action_retry),
                        onAction = viewModel::again,
                    )
                }
            }
            if (ui.rows.isNotEmpty() && ui.isReading) item(key = "more", contentType = "more") {
                BasicText(
                    text = stringResource(R.string.artist_songs_more_coming),
                    style = PageText.Subtitle,
                    color = colors.quiet,
                    modifier = Modifier.padding(start = 8.dp, top = 12.dp),
                )
            }
        }
        PageTopFade(cover.ground, { 1f }, solid = top + TopLine, end = top + TopLine + 18.dp, modifier = Modifier.fillMaxSize())
        PageEdgesOverBars(cover.ground, { 0 }, 0.dp, frame.bars, Modifier.fillMaxSize())
        PageScrollBar(listState, colors, Modifier.align(Alignment.CenterEnd).padding(top = top + TopLine, bottom = listBottom(frame.bars)))
        if (bar != null) SongsBarLine(bar, colors, Modifier.padding(sides).padding(top = top))
        else Row(Modifier.padding(sides).padding(top = top), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            PageButton(R.drawable.symbol_arrow_back_24, stringResource(R.string.common_back), { navController.popBackStack() }, colors, iconSize = 26.dp)
            PageField(words, viewModel::look, stringResource(R.string.artist_find_song), { focus.clearFocus() }, colors, Modifier.weight(1f))
            PageButton(R.drawable.symbol_sort_24, stringResource(R.string.artist_order), order::open, colors, state = stringResource(ui.order.words), opens = order)
        }
    }
    AskBlocked(tools, colors)
    OrderMenu(order, ui, colors, viewModel::order, viewModel::onlyMine)
    PageTheme(colors) { SongSheetsHost(sheets, playerViewModel, playlistViewModel, navController, frame.menuBar) }
}

@Composable
private fun Name(ui: ArtistSongsUi, colors: PageColors, onShuffle: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            BasicText(stringResource(R.string.artist_every_song), Modifier.semantics { heading() }, style = PageText.name(), color = colors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(
                text = if (ui.count == 0) ui.name else "${ui.name} · ${countText(R.plurals.library_count_songs, ui.count)}",
                style = PageText.Subtitle,
                color = colors.quiet,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { if (!ui.isReading) liveRegion = LiveRegionMode.Polite },
            )
        }
        PageButton(R.drawable.symbol_shuffle_24, stringResource(R.string.artist_cd_shuffle_play), onShuffle, colors, enabled = ui.songs.isNotEmpty())
    }
}

/** An album and its songs below it: it plays as a whole, and opens when the library has it. */
@Composable
private fun AlbumRow(album: ArtistListRow.OfAlbum, colors: PageColors, onPlay: () -> Unit, onOpen: (() -> Unit)?) {
    PageRow(
        title = album.title,
        second = listOfNotNull(album.year.takeIf { it > 0 }?.toString(), countText(R.plurals.library_count_songs, album.songs.size)).joinToString(" · "),
        colors = colors,
        onClick = onOpen ?: onPlay,
        endPadding = 0.dp,
        modifier = Modifier.padding(top = 14.dp).semantics { heading() },
        end = { ink -> RowButton(R.drawable.player_play_24, stringResource(R.string.artist_cd_play_title, album.title), ink, onPlay) },
    ) { SongCover(album.cover, RowCoverSize, RowCoverShape, chosen = null, colors = colors) }
}

private val ArtistSongOrder.words: Int
    get() = when (this) {
        ArtistSongOrder.POPULAR -> R.string.artist_order_popular
        ArtistSongOrder.PLAYED -> R.string.artist_order_played
        ArtistSongOrder.NEWEST -> R.string.artist_order_newest
        ArtistSongOrder.OLDEST -> R.string.artist_order_oldest
        ArtistSongOrder.TITLE -> R.string.artist_order_title
        ArtistSongOrder.ALBUM -> R.string.artist_order_album
    }

private val ArtistSongOrder.icon: Int
    get() = when (this) {
        ArtistSongOrder.POPULAR -> R.drawable.symbol_trophy_24
        ArtistSongOrder.PLAYED -> R.drawable.symbol_bar_chart_24
        ArtistSongOrder.NEWEST -> R.drawable.symbol_auto_awesome_24
        ArtistSongOrder.OLDEST -> R.drawable.symbol_history_24
        ArtistSongOrder.TITLE -> R.drawable.symbol_sort_24
        ArtistSongOrder.ALBUM -> R.drawable.symbol_album_24
    }

@Composable
private fun OrderMenu(window: ButtonWindow, ui: ArtistSongsUi, colors: PageColors, onOrder: (ArtistSongOrder) -> Unit, onOnlyMine: (Boolean) -> Unit) {
    PageMenu(window, stringResource(R.string.artist_order), colors) {
        for (order in ArtistSongOrder.entries) {
            Item(if (order == ui.order) R.drawable.symbol_check_24 else order.icon, stringResource(order.words), { onOrder(order) })
        }
        if (ui.hasOthers || ui.onlyMine) {
            Item(if (ui.onlyMine) R.drawable.symbol_check_24 else R.drawable.symbol_library_music_24, stringResource(R.string.artist_only_mine), { onOnlyMine(!ui.onlyMine) })
        }
    }
}
