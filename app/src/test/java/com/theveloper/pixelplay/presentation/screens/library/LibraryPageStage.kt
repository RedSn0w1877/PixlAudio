package com.theveloper.pixelplay.presentation.screens.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.compose.collectAsLazyPagingItems
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.data.model.MusicFolder
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.model.SortOption
import com.theveloper.pixelplay.data.model.StorageFilter
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.data.worker.SyncProgress
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.SmartImage
import com.theveloper.pixelplay.presentation.components.newlook.Choice
import com.theveloper.pixelplay.presentation.components.newlook.LocalPageSeen
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PagerSlide
import com.theveloper.pixelplay.presentation.components.newlook.countText
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.newlook.rememberPagerSlide
import com.theveloper.pixelplay.presentation.components.newlook.rememberSongListTools
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.screens.LocalConnectSpotify
import com.theveloper.pixelplay.ui.theme.LocalHighContrastText
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf

/** What LibraryScreen does around the page, with plain values in place of the ViewModels. */
internal class LibraryPageStage(tabs: List<LibraryTabId> = AllTabs, private val startTab: Int = 0) {
    var tabs by mutableStateOf(tabs)
    var songs by mutableStateOf(ApprovedSongs)
    var liked by mutableStateOf(ApprovedSongs.reversed())
    var albums by mutableStateOf(ApprovedAlbums)
    var artists by mutableStateOf(ApprovedArtists)
    var playlists by mutableStateOf(ApprovedPlaylists)
    var folders by mutableStateOf(SomeFolders)
    var openFolder by mutableStateOf<MusicFolder?>(null)
    var foldersAsPlaylists = false
    var albumsAsList by mutableStateOf<Boolean?>(false)
    var artistsAsList by mutableStateOf(false)
    var playlistsAsList by mutableStateOf(false)
    var likedCover: String? = cover("l-g5")
    var newestCover by mutableStateOf<String?>(cover("l-g2"))
    var order by mutableStateOf<SortOption?>(null)
    var playing by mutableStateOf(PlaybackRowState())
    var isReading = false
    var fails = false
    var firstReading = false
    var sync by mutableStateOf<SyncProgress?>(null)
    var highContrastText = false
    var compact = false
    var sending = false
    var reduceMotion = false
    var connects = true
    var bars: Dp = 168.dp
    var insets = PaddingValues(top = 46.dp, bottom = 24.dp)

    /** Not while the open player covers the page. */
    var seen by mutableStateOf(true)
    var songsOf = SongsOf

    /** The picture of the playlist that was opened last. */
    var openedPicture: String? = null

    /** In place of the real length of the lists, to be like the approved picture. Empty: the real one. */
    var counts: Map<LibraryTabId, Int> = ApprovedCounts

    var chosenSongs by mutableStateOf(emptyList<String>())
    var chosenAlbums by mutableStateOf(emptyList<Long>())
    var chosenPlaylists by mutableStateOf(emptyList<String>())
    val wanted = MutableSharedFlow<Int>(extraBufferCapacity = 1)

    lateinit var pager: PagerState
    lateinit var slide: PagerSlide

    /** The tab whose options are open. */
    var sheet by mutableStateOf<LibraryTabId?>(null)
    var tabsSheet by mutableStateOf(false)

    /** What was asked for, in words. */
    val done = mutableListOf<String>()

    /** How many rows were read from the pretended database, by list. */
    val read = mutableMapOf<String, Int>()

    private fun tab() = tabs[pager.currentPage.mod(tabs.size)]

    val actions = LibraryActions(
        onNewPlaylist = { done += "new playlist" },
        onImport = { done += "import" },
        onArrangeTabs = { done += "arrange" },
        onSettings = { done += "settings" },
        onShuffle = { done += "shuffle $it" },
        onPlay = { done += "play $it" },
        onListView = { tab, list ->
            done += "$tab ${if (list) "list" else "tiles"}"
            when (tab) {
                LibraryTabId.ALBUMS -> albumsAsList = list
                LibraryTabId.ARTISTS -> artistsAsList = list
                else -> playlistsAsList = list
            }
        },
        onOptions = {
            done += "options"
            sheet = tab()
        },
        onChooseAll = { done += "all" },
        onMoreForChosen = { done += "more" },
        onStopChoosing = {
            done += "stop"
            chosenSongs = emptyList()
            chosenAlbums = emptyList()
            chosenPlaylists = emptyList()
        },
    )

    private fun <T> List<T>.toggled(it: T) = if (it in this) this - it else this + it
    private fun <T> choice(chosen: List<T>) = Choice(chosen.isNotEmpty(), chosen.toSet()) { chosen.indexOf(it) + 1 }

    @Composable
    fun Page(dark: Boolean, covers: PlayerPageCovers) {
        PixelPlayTheme(darkTheme = dark) {
            CompositionLocalProvider(
                LocalHighContrastText provides highContrastText,
                LocalConnectSpotify provides if (connects) ({ done += "connect" }) else null,
                LocalPageSeen provides remember { object : State<Boolean> { override val value get() = seen } },
            ) {
                Box(Modifier.fillMaxSize().testTag("library")) { Inside(covers) }
            }
        }
    }

    @Composable
    private fun BoxScope.Inside(covers: PlayerPageCovers) {
        val schemes = { uri: String -> covers.schemes(queueSong(uri.substringAfterLast('/'))).vivid }
        val cover = rememberCoverPage(newestCover, peek = schemes, make = { schemes(it) })
        val colors = cover.colors
        pager = if (compact) rememberPagerState(firstCirclePage(tabs.size, startTab)) { Int.MAX_VALUE } else rememberPagerState(startTab) { tabs.size }
        slide = rememberPagerSlide(pager, tabs) { reduceMotion }
        val lists = remember { LibraryLists() }
        val playback = remember { object : State<PlaybackRowState> { override val value get() = playing } }
        val tools = rememberSongListTools(
            onPlay = { done += "play ${it.id}" },
            onChoose = { chosenSongs = chosenSongs.toggled(it.id) },
            onMore = { done += "menu ${it.id}" },
        )
        val at = { page: Int -> page.mod(tabs.size) }
        val chosen = chosenSongs.size + chosenAlbums.size + chosenPlaylists.size
        LibraryPage(
            tabs = tabs,
            pager = pager,
            tabAt = at,
            slide = slide.takeIf { !compact },
            lineOf = { tab -> Line(tab, lists) },
            chosen = chosen.takeIf { it > 0 },
            cover = cover,
            actions = actions,
            reduceMotion = reduceMotion,
            insets = insets,
            bars = bars,
            compactTabs = { CompactTabs(tabs[at(pager.currentPage)], tabs.size, at(pager.currentPage), false, { done += "tabs" }, colors) },
            beside = if (!sending) null else ({ WatchTransferPill(0.42f, true, { done += "watch" }, colors) }),
            news = { SyncNews(sync != null && !firstReading, { remember { mutableStateOf(sync!!) } }, colors) },
            instead = if (!firstReading) null else ({ FirstReading({ remember { mutableStateOf(sync ?: SyncProgress()) } }, colors, bars) }),
        ) { tab, padding ->
            when (tab) {
                LibraryTabId.SONGS, LibraryTabId.LIKED -> {
                    val list = if (tab == LibraryTabId.SONGS) songs else liked
                    val items = remember(list, order) { paged("$tab", list) }.collectAsLazyPagingItems()
                    lists.Watch(tab, items, isReading)
                    LibrarySongs(
                        tab, items, isReading, order ?: SortOption.SongDateAdded, StorageFilter.ALL, playback, choice(chosenSongs), tools, colors, padding,
                        refreshing = false, onRefresh = { done += "refresh" }, wanted = wanted,
                    )
                }

                LibraryTabId.ALBUMS -> {
                    val items = remember(albums, order) { paged("$tab", albums) }.collectAsLazyPagingItems()
                    lists.Watch(tab, items, isReading)
                    LibraryAlbums(
                        items, albumsAsList == true, isReading, order ?: SortOption.AlbumDateAdded, StorageFilter.ALL, choice(chosenAlbums),
                        onOpen = { done += "open ${it.title}" }, onChoose = { chosenAlbums = chosenAlbums.toggled(it.id) }, colors, padding,
                        refreshing = false, onRefresh = { done += "refresh" },
                    )
                }

                LibraryTabId.ARTISTS -> {
                    val items = remember(artists, order) { paged("$tab", artists) }.collectAsLazyPagingItems()
                    lists.Watch(tab, items, isReading)
                    LibraryArtists(
                        items, artistsAsList, isReading, order ?: SortOption.ArtistDateAdded, StorageFilter.ALL,
                        onOpen = { done += "open ${it.name}" }, colors, padding, refreshing = false, onRefresh = { done += "refresh" },
                    )
                }

                LibraryTabId.PLAYLISTS -> LibraryPlaylists(
                    playlists, liked.size.takeIf { it > 0 }?.let { LikedTile(it, likedCover) }, playlistsAsList, isReading, order ?: SortOption.PlaylistDateCreated,
                    AlbumArtPaletteStyle.TONAL_SPOT, songsOf = songsOf, choice(chosenPlaylists),
                    onOpen = { playlist, picture ->
                        done += "open ${playlist.name}"
                        openedPicture = picture
                    },
                    onOpenLiked = { slide.goTo(tabs.indexOf(LibraryTabId.LIKED)) },
                    onChoose = { chosenPlaylists = chosenPlaylists.toggled(it.id) },
                    onOrder = { ids ->
                        done += "order ${ids.joinToString(" ")}"
                        playlists = ids.map { id -> playlists.first { it.id == id } }
                        order = SortOption.PlaylistCustomOrder
                    },
                    colors, padding, refreshing = false, onRefresh = { done += "refresh" },
                )

                LibraryTabId.FOLDERS -> LibraryFolders(
                    folders, openFolder, foldersAsPlaylists, "/storage/emulated/0", "Internal", isReading, order ?: SortOption.FolderNameAZ, playback,
                    choice(chosenSongs), tools,
                    onOpen = { path -> openFolder = find(folders, path) },
                    onOpenAsPlaylist = { done += "open ${it.name}" },
                    onUp = { openFolder = null },
                    colors, padding, refreshing = false, onRefresh = { done += "refresh" }, wantedSong = null, onFoundSong = {},
                )
            }
        }
        if (bars == 168.dp) Bars(colors)
        if (tabsSheet) LibraryTabsSheet(tabs, at(pager.currentPage), {}, {}, {}, colors)
        sheet?.let { tab ->
            LibraryOptionsSheet(
                tab = tab,
                options = LibraryOptions(
                    orders = when (tab) {
                        LibraryTabId.ALBUMS -> SortOption.ALBUMS
                        LibraryTabId.FOLDERS -> SortOption.FOLDERS
                        else -> SortOption.SONGS
                    },
                    order = if (tab == LibraryTabId.ALBUMS) SortOption.AlbumDateAdded else if (tab == LibraryTabId.FOLDERS) SortOption.FolderNameAZ else SortOption.SongDateAdded,
                    onOrder = {},
                    onGoToPlaying = {},
                ),
                onDismiss = { sheet = null },
                colors = colors,
            )
        }
    }

    private fun find(folders: List<MusicFolder>, path: String): MusicFolder? =
        folders.firstNotNullOfOrNull { if (it.path == path) it else find(it.subFolders, path) }

    @Composable
    private fun Line(tab: LibraryTabId, lists: LibraryLists): LibraryLine {
        val count = counts[tab] ?: when (tab) {
            LibraryTabId.PLAYLISTS -> playlists.size
            LibraryTabId.FOLDERS -> openFolder?.totalSongCount ?: folders.size
            else -> lists.counts[tab]
        }
        if (count == 0 || firstReading) return LibraryLine()
        val words = when (tab) {
            LibraryTabId.ALBUMS -> R.plurals.library_count_albums
            LibraryTabId.ARTISTS -> R.plurals.library_count_artists
            LibraryTabId.PLAYLISTS -> R.plurals.library_count_playlists
            LibraryTabId.FOLDERS -> if (openFolder == null) R.plurals.library_count_folders else R.plurals.library_count_songs
            else -> R.plurals.library_count_songs
        }
        return LibraryLine(
            count = if (count == null) "" else countText(words, count),
            order = orderName(
                order ?: when (tab) {
                    LibraryTabId.PLAYLISTS -> SortOption.PlaylistDateCreated
                    LibraryTabId.LIKED -> SortOption.LikedSongDateLiked
                    LibraryTabId.FOLDERS -> SortOption.FolderNameAZ
                    else -> SortOption.SongDateAdded
                }
            ),
            tools = when (tab) {
                LibraryTabId.SONGS, LibraryTabId.LIKED -> LibraryTools.PLAY
                LibraryTabId.FOLDERS -> if (openFolder == null) LibraryTools.NONE else LibraryTools.PLAY
                else -> LibraryTools.VIEW
            },
            list = when (tab) {
                LibraryTabId.ALBUMS -> albumsAsList
                LibraryTabId.ARTISTS -> artistsAsList
                else -> playlistsAsList
            },
            canPlay = count != null,
        )
    }

    private fun <T : Any> paged(name: String, list: List<T>) = Pager(PagingConfig(pageSize = 50, enablePlaceholders = true, maxSize = 1000, jumpThreshold = 150)) {
        object : PagingSource<Int, T>() {
            override val jumpingSupported = true
            override fun getRefreshKey(state: PagingState<Int, T>) = state.anchorPosition?.let { (it - state.config.initialLoadSize / 2).coerceAtLeast(0) }
            override suspend fun load(params: LoadParams<Int>): LoadResult<Int, T> {
                if (fails) return LoadResult.Error(IllegalStateException("The library cannot be opened"))
                val key = params.key ?: 0
                val from = if (params is LoadParams.Prepend) (key - params.loadSize).coerceAtLeast(0) else key.coerceAtMost(list.size)
                val to = (if (params is LoadParams.Prepend) key else from + params.loadSize).coerceAtMost(list.size)
                read.merge(name, to - from, Int::plus)
                return LoadResult.Page(list.subList(from, to), from.takeIf { it > 0 }, to.takeIf { it < list.size }, from, list.size - to)
            }
        }
    }.flow
}

/** Stand-ins for the status bar, the mini player and the menu bar, where the approved picture has them. They get their new look in a later step. */
@Composable
internal fun BoxScope.Bars(colors: PageColors, clock: Color = colors.target.onSurface, title: String = "Borderline", picture: String = "s2") {
    val scheme = colors.target
    Text("9:41", color = clock, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.offset(32.dp, 17.dp))
    Box(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 16.dp, bottom = 100.dp).fillMaxWidth().height(68.dp).clip(RoundedCornerShape(34.dp)).background(scheme.secondaryContainer)) {
        SmartImage(cover(picture), null, Modifier.offset(10.dp, 10.dp).size(48.dp).clip(RoundedCornerShape(16.dp)))
        Column(Modifier.padding(start = 70.dp, top = 12.dp)) {
            Text(title, color = scheme.onSurface, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            Text("Tame Impala", color = scheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 62.dp).size(56.dp, 48.dp).background(colors.accent(), RoundedCornerShape(16.dp)), Alignment.Center) {
            Icon(painterResource(R.drawable.player_pause_24), null, Modifier.size(26.dp), tint = scheme.onPrimary)
        }
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 10.dp).size(48.dp), Alignment.Center) {
            Icon(painterResource(R.drawable.player_skip_next_24), null, Modifier.size(26.dp), tint = scheme.onSurface)
        }
    }
    Row(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 26.dp).size(284.dp, 64.dp).background(scheme.secondaryContainer, RoundedCornerShape(32.dp)), verticalAlignment = Alignment.CenterVertically) {
        MenuItem("Home", R.drawable.rounded_home_24, scheme.onSecondaryContainer, Modifier.width(142.dp))
        MenuItem("Library", R.drawable.rounded_library_music_24, scheme.onPrimary, Modifier.padding(vertical = 6.dp).width(136.dp).fillMaxHeight().background(colors.accent(), RoundedCornerShape(26.dp)))
    }
    Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 26.dp).size(64.dp).background(scheme.secondaryContainer, RoundedCornerShape(32.dp)), Alignment.Center) {
        Icon(painterResource(R.drawable.rounded_search_24), null, Modifier.size(26.dp), tint = scheme.onSecondaryContainer)
    }
    Box(Modifier.align(Alignment.BottomCenter).offset(y = (-8).dp).size(138.dp, 5.dp).background(scheme.onSurface, RoundedCornerShape(3.dp)))
}

@Composable
private fun MenuItem(name: String, icon: Int, ink: Color, modifier: Modifier) {
    Row(modifier, Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = ink)
        Text(name, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

internal val AllTabs = listOf(LibraryTabId.SONGS, LibraryTabId.ALBUMS, LibraryTabId.ARTISTS, LibraryTabId.PLAYLISTS, LibraryTabId.LIKED, LibraryTabId.FOLDERS)
private val ApprovedCounts = mapOf(LibraryTabId.SONGS to 1204, LibraryTabId.ALBUMS to 86, LibraryTabId.ARTISTS to 142, LibraryTabId.PLAYLISTS to 12)

internal fun cover(id: String) = "https://covers.test/$id"

/** The songs, albums, artists and playlists of the approved picture (`pictures/colour-turned-up-2-albums-library.jpg`), and some more. */
internal val ApprovedSongs: List<Song> = listOf(
    queueSong("l-g4", "BIRDS OF A FEATHER", "Billie Eilish"),
    queueSong("l-f1", "Espresso", "Sabrina Carpenter"),
    queueSong("l-n2", "Delilah", "Fred again.. & Delilah Montagu"),
    queueSong("l-f4", "DtMF", "Bad Bunny"),
    queueSong("l-m1", "From The Start", "Laufey"),
    queueSong("l-g6", "luther", "Kendrick Lamar"),
    queueSong("l-n1", "Anxiety", "Doechii"),
    queueSong("l-f3", "Sexy to Someone", "Clairo"),
) + (1..20).map { queueSong("n$it", "Song number $it", "Another artist") }

internal val ApprovedAlbums: List<Album> = listOf(
    album(1, "SOS", "SZA", "l-g1"), album(2, "Currents", "Tame Impala", "l-g2"), album(3, "Blonde", "Frank Ocean", "l-g3"),
    album(4, "Hit Me Hard and Soft", "Billie Eilish", "l-g4"), album(5, "GNX", "Kendrick Lamar", "l-g6"), album(6, "H.E.R.", "H.E.R.", "l-m3"),
) + (7..20).map { album(it, "Album number $it", "Another artist", "q$it") }

private fun album(id: Int, title: String, artist: String, cover: String) = Album(id.toLong(), title, artist, 2024, 1000L - id, cover(cover), 12)

internal val ApprovedArtists: List<Artist> = listOf(
    "Zara Larsson", "Dua Lipa", "Billie Eilish", "Olivia Rodrigo", "Kendrick Lamar", "J. Cole", "Clairo", "Tate McRae", "Doja Cat", "Faye Webster", "Melanie Martinez", "Shelly",
).mapIndexed { i, name -> Artist(i + 1L, name, 12 + i, cover("l-a$i")) } + (13..30).map { Artist(it.toLong(), "Artist number $it", 3, if (it % 3 == 0) null else cover("n${it % 20 + 1}")) }

internal val ApprovedPlaylists: List<Playlist> = listOf(
    Playlist("p1", "Sunday", listOf("l-m1", "l-f1")), Playlist("p2", "Summer 26", listOf("l-f4", "l-g1", "l-g3", "l-m3")),
    Playlist("p3", "Late Night", listOf("l-n2")), Playlist("p4", "Quiet Ones", listOf("l-f3", "l-g4", "l-g6")),
    Playlist("p5", "Songs for a very long drive home", listOf("l-m4", "l-m2"), isAiGenerated = true), Playlist("p6", "Nothing yet", emptyList()),
    Playlist("p7", "Workout", listOf("l-m2"), coverColorArgb = 0xFF1B6E53.toInt(), coverIconName = "Headphones"), Playlist("p8", "Road", listOf("l-f2"), source = "SPOTIFY"),
)

private val SongsOf = { ids: List<String> -> flowOf(ids.map { queueSong(it) }) }

internal val SomeFolders: List<MusicFolder> = listOf(
    MusicFolder(
        "/storage/emulated/0/Music", "Music", ApprovedSongs.take(3).toImmutableList(),
        listOf(MusicFolder("/storage/emulated/0/Music/Jazz", "Jazz", ApprovedSongs.drop(3).take(4).toImmutableList())).toImmutableList(),
    ),
    MusicFolder("/storage/emulated/0/Download", "Download", ApprovedSongs.drop(7).toImmutableList()),
)
