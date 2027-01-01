package com.theveloper.pixelplay.presentation.screens.songs

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.theveloper.pixelplay.brain.WhyLine
import com.theveloper.pixelplay.data.brain.MixReason
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.BarsStage
import com.theveloper.pixelplay.presentation.components.newlook.SystemBars
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowLayerHost
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.screens.AlbumDetailScreen
import com.theveloper.pixelplay.presentation.screens.Mix
import com.theveloper.pixelplay.presentation.screens.MixPage
import com.theveloper.pixelplay.presentation.screens.PlaylistDetailScreen
import com.theveloper.pixelplay.presentation.screens.library.cover
import com.theveloper.pixelplay.presentation.utils.BrainUi
import com.theveloper.pixelplay.presentation.utils.LocalBrainUi
import com.theveloper.pixelplay.presentation.viewmodel.AlbumDetailUiState
import com.theveloper.pixelplay.presentation.viewmodel.AlbumDetailViewModel
import com.theveloper.pixelplay.presentation.viewmodel.CloudStudioViewModel
import com.theveloper.pixelplay.presentation.viewmodel.MultiSelectionStateHolder
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistUiState
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import com.theveloper.pixelplay.presentation.viewmodel.StablePlayerState
import com.theveloper.pixelplay.ui.theme.CoverColorsCache
import com.theveloper.pixelplay.ui.theme.LocalHighContrastText
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking

/** The pages of an album, a playlist and a mix as the app shows them, over pretended ViewModels. */
internal class SongsStage(private val covers: PlayerPageCovers, context: Context) {
    val player = mockk<PlayerViewModel>(relaxed = true)
    val albums = mockk<AlbumDetailViewModel>(relaxed = true)
    val playlists = mockk<PlaylistViewModel>(relaxed = true)
    val cloud = mockk<CloudStudioViewModel>(relaxed = true)
    val nav = mockk<NavController>(relaxed = true)
    val brain = mockk<BrainUi>(relaxed = true)

    val album = MutableStateFlow(AlbumDetailUiState(isLoading = true))
    val playlist = MutableStateFlow(PlaylistUiState())
    val favorites = MutableStateFlow(emptySet<String>())
    val selection = MultiSelectionStateHolder(mockk(relaxed = true), mockk(relaxed = true))
    val sorting = MutableStateFlow(false)

    var playing by mutableStateOf(PlaybackRowState())
    var highContrastText = false
    var bars: Dp = 168.dp
    var insets = PaddingValues(top = 46.dp, bottom = 24.dp)

    /** White while the cover is under it. Only for the pictures: the app sets the colour of the real clock. */
    var clockOverCover by mutableStateOf(true)

    /** The real bars, drawn over the page while [bars] is what they take on the phone of the approved picture. */
    val barsStage = BarsStage()

    init {
        // Covers have their colours as soon as they are asked for; a plain colour is made by the app itself.
        val schemes = { uri: String ->
            if (uri.startsWith("http")) covers.schemes(queueSong(uri.substringAfterLast('/'))).vivid
            else runBlocking { CoverColorsCache.get(context, uri) }?.schemes(covers.schemes(queueSong("s1")), AlbumArtPaletteStyle.TONAL_SPOT)
        }
        every { player.themeStateHolder.peekPlayerSchemes(any()) } answers { firstArg<String?>()?.let(schemes) }
        coEvery { player.themeStateHolder.pageSchemes(any()) } answers { schemes(firstArg()) }
        every { player.favoriteSongIds } returns favorites
        every { player.multiSelectionStateHolder } returns selection
        every { player.selectedSongForInfo } returns MutableStateFlow(null)
        every { player.isSortingSheetVisible } returns sorting
        every { player.showSortingSheet() } answers { sorting.value = true }
        every { player.hideSortingSheet() } answers { sorting.value = false }
        every { player.stablePlayerState } returns MutableStateFlow(StablePlayerState())
        every { player.likeSelectedSongs(any()) } answers { favorites.value += firstArg<List<Song>>().map { it.id } }
        every { player.unlikeSelectedSongs(any()) } answers { favorites.value -= firstArg<List<Song>>().map { it.id }.toSet() }
        every { albums.uiState } returns album
        every { playlists.uiState } returns playlist
        every { playlists.playlistCreationEvent } returns MutableSharedFlow()
        every { cloud.messages } returns MutableSharedFlow()
    }

    private val frame
        get() = SongsPageFrame(insets, menuBar = 90.dp, bars = bars, playback = object : State<PlaybackRowState> { override val value get() = playing })

    fun show(album: Album, songs: List<Song>) {
        this.album.value = AlbumDetailUiState(album = album, songs = songs)
    }

    fun show(playlist: Playlist, songs: List<Song>) {
        this.playlist.value = PlaylistUiState(currentPlaylistDetails = playlist, currentPlaylistSongs = songs)
    }

    @Composable
    fun AlbumPage(dark: Boolean, id: String = "1") = Page(dark, album.value.album?.albumArtUriString) {
        AlbumDetailScreen(id, nav, player, albums, playlists, frame)
    }

    @Composable
    fun PlaylistPage(dark: Boolean, id: String = "p1", picture: String? = null) = Page(dark, picture) {
        PlaylistDetailScreen(id, { nav.popBackStack() }, { nav.popBackStack() }, player, playlists, nav, cloud, frame)
    }

    @Composable
    fun MixPage(dark: Boolean, mix: Mix, onRemix: (() -> Unit)? = null, remixing: Boolean = false, onAsk: (() -> Unit)? = null, done: (String) -> Unit = {}) =
        Page(dark, mix.songs.firstOrNull()?.albumArtUriString) {
            MixPage(mix, { done("play") }, { done("shuffle") }, { done("play ${it.id}") }, player, playlists, nav, { done("removed ${it.id}") }, onRemix, remixing, onAsk, frame)
        }

    @Composable
    private fun Page(dark: Boolean, picture: String?, page: @Composable () -> Unit) {
        PixelPlayTheme(darkTheme = dark) {
            CompositionLocalProvider(LocalHighContrastText provides highContrastText, LocalBrainUi provides brain) {
                WindowLayerHost(Modifier.testTag("page")) { Box(Modifier.fillMaxSize()) {
                    page()
                    if (bars == 168.dp) {
                        val themes = player.themeStateHolder
                        val colors = rememberCoverPage(picture, themes::peekPlayerSchemes, themes::pageSchemes).colors
                        with(barsStage) { Bars(colors) }
                        SystemBars(colors.target.onSurface, clock = if (clockOverCover) Color.White else colors.target.onSurface)
                    }
                } }
            }
        }
    }
}

private fun track(album: String, artist: String, number: Int, title: String, seconds: Int) =
    queueSong("$album-$number", title, artist).copy(albumArtUriString = cover(album), duration = seconds * 1000L, trackNumber = number)

private fun tracks(album: String, artist: String, vararg songs: Pair<String, Int>) = songs.mapIndexed { i, (title, seconds) -> track(album, artist, i + 1, title, seconds) }

/** The albums and the playlist of the approved picture (`pictures/colour-turned-up-2-albums-library.jpg`). */
internal val Currents = Album(1L, "Currents", "Tame Impala", 2015, 0L, cover("al-currents"), 13)
internal val CurrentsSongs = tracks(
    "al-currents", "Tame Impala",
    "Let It Happen" to 466, "Nangs" to 107, "The Moment" to 255, "Yes I'm Changing" to 270, "Eventually" to 319, "Gossip" to 55, "The Less I Know the Better" to 218,
    "Past Life" to 227, "Disciples" to 108, "'Cause I'm a Man" to 241, "Reality In Motion" to 252, "Love/Paranoia" to 186, "New Person, Same Old Mistakes" to 362,
)
internal val Igor = Album(2L, "IGOR", "Tyler, The Creator", 2019, 0L, cover("al-igor"), 12)
internal val IgorSongs = tracks(
    "al-igor", "Tyler, The Creator",
    "IGOR'S THEME" to 200, "EARFQUAKE" to 190, "I THINK" to 212, "EXACTLY WHAT YOU RUN FROM YOU END UP CHASING" to 14, "RUNNING OUT OF TIME" to 177, "NEW MAGIC WAND" to 195,
    "A BOY IS A GUN" to 210, "PUPPET" to 179, "WHAT'S GOOD" to 205, "GONE, GONE / THANK YOU" to 375, "I DON'T LOVE YOU ANYMORE" to 161, "ARE WE STILL FRIENDS?" to 265,
)

internal val SummerSongs: List<Song> = listOf(
    queueSong("l-n2", "Delilah", "Fred again.. & Delilah Montagu"), queueSong("l-f3", "Sexy to Someone", "Clairo"), queueSong("l-g4", "BIRDS OF A FEATHER", "Billie Eilish"),
    queueSong("l-g3", "Nights", "Frank Ocean"), queueSong("l-m4", "Instant Crush", "Daft Punk & Julian Casablancas"), queueSong("l-g1", "Kill Bill", "SZA"),
    queueSong("l-f2", "Redbone", "Childish Gambino"), queueSong("l-n3", "Man I Need", "Olivia Dean"),
).plus((1..16).map { queueSong("n$it", "Song number $it", "Another artist") }).map { it.copy(duration = 205_500L) }
internal val Summer = Playlist("p1", "Summer 26", SummerSongs.map { it.id }, coverImageUri = cover("l-f4"))

internal fun someMix(songs: List<Song> = SummerSongs, reading: Boolean = false) = Mix(
    name = "Daily Mix",
    songs = songs,
    reasons = mapOf("l-f3" to MixReason(WhyLine.nameOf(WhyLine.ON_REPEAT), ""), "l-g3" to MixReason(WhyLine.nameOf(WhyLine.BECAUSE_LIKED), "SZA")),
    newIds = setOf("l-g4", "l-g1"),
    isReading = reading,
)
