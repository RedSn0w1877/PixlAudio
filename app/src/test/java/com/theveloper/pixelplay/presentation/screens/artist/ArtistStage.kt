package com.theveloper.pixelplay.presentation.screens.artist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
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
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import com.theveloper.pixelplay.data.artist.AndroidPictureWork
import com.theveloper.pixelplay.data.artist.CatalogSongs
import com.theveloper.pixelplay.data.artist.Lettering
import com.theveloper.pixelplay.data.artist.LetteringMath
import com.theveloper.pixelplay.data.artist.OnlineArtistRef
import com.theveloper.pixelplay.data.artist.OnlineTrack
import com.theveloper.pixelplay.data.artist.ReleaseKind
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.BarsStage
import com.theveloper.pixelplay.presentation.components.newlook.SystemBars
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowLayerHost
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.screens.ArtistDetailScreen
import com.theveloper.pixelplay.presentation.screens.library.cover
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.utils.BlockedArtistsUi
import com.theveloper.pixelplay.presentation.utils.BrainUi
import com.theveloper.pixelplay.presentation.utils.LocalBlockedArtistsUi
import com.theveloper.pixelplay.presentation.utils.LocalBrainUi
import com.theveloper.pixelplay.presentation.viewmodel.ArtistDetailUiState
import com.theveloper.pixelplay.presentation.viewmodel.ArtistDetailViewModel
import com.theveloper.pixelplay.presentation.viewmodel.ArtistPageModel
import com.theveloper.pixelplay.presentation.viewmodel.ArtistParts
import com.theveloper.pixelplay.presentation.viewmodel.ArtistRelease
import com.theveloper.pixelplay.presentation.viewmodel.ArtistSong
import com.theveloper.pixelplay.presentation.viewmodel.ArtistSongsUi
import com.theveloper.pixelplay.presentation.viewmodel.ArtistSongsViewModel
import com.theveloper.pixelplay.presentation.viewmodel.MultiSelectionStateHolder
import com.theveloper.pixelplay.presentation.viewmodel.NameLook
import com.theveloper.pixelplay.presentation.viewmodel.OnlineAlbumUi
import com.theveloper.pixelplay.presentation.viewmodel.OnlineAlbumViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistViewModel
import com.theveloper.pixelplay.presentation.viewmodel.StablePlayerState
import com.theveloper.pixelplay.presentation.viewmodel.buildAlbumSections
import com.theveloper.pixelplay.ui.theme.LocalHighContrastText
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.time.LocalDate
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow

/** The artist's pages as the app shows them, over pretended ViewModels. */
internal class ArtistStage(private val covers: PlayerPageCovers, private val context: Context) {
    val player = mockk<PlayerViewModel>(relaxed = true)
    val artist = mockk<ArtistDetailViewModel>(relaxed = true)
    val songs = mockk<ArtistSongsViewModel>(relaxed = true)
    val album = mockk<OnlineAlbumViewModel>(relaxed = true)
    val playlists = mockk<PlaylistViewModel>(relaxed = true)
    val nav = mockk<NavController>(relaxed = true)
    val brain = mockk<BrainUi>(relaxed = true)
    val blocked = mockk<BlockedArtistsUi>(relaxed = true)

    val state = MutableStateFlow(ArtistDetailUiState())
    val loved = MutableStateFlow(true)
    val list = MutableStateFlow(ArtistSongsUi(""))
    val words = MutableStateFlow("")
    val online = MutableStateFlow(OnlineAlbumUi())
    val selection = MultiSelectionStateHolder(mockk(relaxed = true), mockk(relaxed = true))

    var playing by mutableStateOf(PlaybackRowState())
    var highContrastText = false
    var bars: Dp = 168.dp
    var insets = PaddingValues(top = 46.dp, bottom = 24.dp)
    var clockOverCover by mutableStateOf(true)
    val barsStage = BarsStage().apply { route = Screen.Home.route }
    val today: LocalDate = LocalDate.of(2026, 12, 30)

    init {
        val schemes = { uri: String -> covers.schemes(queueSong(uri.substringAfterLast('/'))).vivid }
        every { player.themeStateHolder.peekPlayerSchemes(any()) } answers { firstArg<String?>()?.let(schemes) }
        coEvery { player.themeStateHolder.pageSchemes(any()) } answers { schemes(firstArg()) }
        every { nav.currentBackStackEntry!!.lifecycle.currentState } returns Lifecycle.State.RESUMED
        every { player.favoriteSongIds } returns MutableStateFlow(emptySet())
        every { player.multiSelectionStateHolder } returns selection
        every { player.selectedSongForInfo } returns MutableStateFlow(null)
        every { player.stablePlayerState } returns MutableStateFlow(StablePlayerState())
        every { artist.uiState } returns state
        every { artist.isLoved } returns loved
        every { artist.songsToPlay(any()) } answers { state.value.parts?.top.orEmpty().map { it.song } }
        coEvery { artist.songsToShuffle(any()) } answers { state.value.parts?.top.orEmpty().map { it.song } }
        every { songs.ui } returns list
        every { songs.words } returns words
        every { album.ui } returns online
    }

    private val frame
        get() = SongsPageFrame(insets, menuBar = 90.dp, bars = bars, playback = object : State<PlaybackRowState> { override val value get() = playing })

    @Composable
    fun ArtistPage(dark: Boolean) = Page(dark, state.value.effectiveImageUrl) { ArtistDetailScreen("5", nav, player, artist, playlists, frame, today) }

    @Composable
    fun SongsPage(dark: Boolean) = Page(dark, list.value.cover) { ArtistSongsScreen(nav, player, songs, playlists, frame) }

    @Composable
    fun AlbumPage(dark: Boolean) = Page(dark, online.value.release?.cover) { OnlineAlbumScreen("a1", nav, player, album, playlists, frame) }

    @Composable
    private fun Page(dark: Boolean, picture: String?, page: @Composable () -> Unit) {
        PixelPlayTheme(darkTheme = dark) {
            CompositionLocalProvider(LocalHighContrastText provides highContrastText, LocalBrainUi provides brain, LocalBlockedArtistsUi provides blocked) {
                WindowLayerHost(Modifier.testTag("page")) {
                    Box(Modifier.fillMaxSize()) {
                        page()
                        if (bars == 168.dp) {
                            val themes = player.themeStateHolder
                            val colors = rememberCoverPage(picture, themes::peekPlayerSchemes, themes::pageSchemes).colors
                            with(barsStage) { Bars(colors) }
                            SystemBars(colors.target.onSurface, clock = if (clockOverCover) Color.White else colors.target.onSurface)
                        }
                    }
                }
            }
        }
    }

    fun lettering(id: String, words: String, color: Int): Lettering = someLettering(context, id, words, color)
}

/** The one of the drawing, if it lies in `build/shot-covers`. Else one that is painted here. */
internal fun someLettering(context: Context, id: String, words: String, color: Int): Lettering {
    val real = File("build/shot-covers/$id-logo.png").takeIf { it.isFile }?.readBytes()
    val picture = AndroidPictureWork.read(real ?: painted(words, color))!!
    val cut = LetteringMath.cut(picture)!!
    val pixels = IntArray(cut.width * cut.height) { i -> picture.argb[(cut.top + i / cut.width) * picture.width + cut.left + i % cut.width] }
    val file = File(context.cacheDir, "$id-lettering.png").apply { writeBytes(AndroidPictureWork.png(pixels, cut.width, cut.height)) }
    return Lettering(file, cut.width, cut.height, LetteringMath.ink(picture, cut)!!)
}

private fun painted(words: String, color: Int): ByteArray {
    val bitmap = Bitmap.createBitmap(1000, 260, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
        textSize = 200f
        textScaleX = 1f
    }
    paint.textScaleX = 960f / paint.measureText(words)
    Canvas(bitmap).drawText(words, 20f, 190f, paint)
    val pixels = IntArray(1000 * 260).also { bitmap.getPixels(it, 0, 1000, 0, 0, 1000, 260) }
    return AndroidPictureWork.png(pixels, 1000, 260)
}

private fun row(id: String, title: String, artist: String, album: String, year: Int) =
    ArtistSong(CatalogSongs.songOf(OnlineTrack(id, title, artist, listOf(artist), album, "$year", 190_000, cover = cover(id))), "$album · $year")

private fun release(id: String, title: String, year: Int, kind: ReleaseKind = ReleaseKind.ALBUM, date: String = "$year-05-01") =
    ArtistRelease(title, year, cover(id), kind, onlineId = id, date = date)

private fun faces(id: String, vararg names: String) = names.mapIndexed { i, name -> OnlineArtistRef("$id$i", name, cover("a-$id-f$i")) }.toImmutableList()

/** The four artists of the approved pictures (`pictures/artist-page-round-2-top.jpg`), with words of our own about them. */
internal val ZaraParts = ArtistParts(
    line = "Pop · Stockholm",
    latest = release("a-zara-l", "Fast Emotion", 2026, ReleaseKind.SINGLE, "2026-11-19"),
    top = listOf(
        row("a-zara-s0", "Stateside (with Zara Larsson)", "PinkPantheress", "Fancy Some More?", 2025), row("a-zara-s1", "Midnight Sun", "Zara Larsson", "Midnight Sun", 2025),
        row("a-zara-s2", "Lush Life", "Zara Larsson", "So Good", 2017), row("a-zara-s3", "Never Forget You", "Zara Larsson", "So Good", 2017),
        row("a-zara-s4", "SHE DID IT AGAIN", "Tyla", "SHE DID IT AGAIN", 2026),
    ).toImmutableList(),
    albums = listOf(release("a-zara-b1", "Midnight Sun: Girls Trip", 2026), release("a-zara-b2", "Midnight Sun", 2025), release("a-zara-b3", "VENUS", 2024), release("a-zara-b4", "Poster Girl", 2021)).toImmutableList(),
    smaller = listOf(release("a-zara-l", "Fast Emotion", 2026, ReleaseKind.SINGLE), release("a-zara-s0", "Four Songs", 2023, ReleaseKind.EP)).toImmutableList(),
    about = "Zara Larsson grew up in Stockholm and won the Swedish talent show Talang when she was ten. Since then she has filled dance floors with Lush Life, Never Forget You and Symphony. " +
        "These last sentences are only here so that the text does not fit, and has to be opened with a tap. It goes on for a while, as such texts do.",
    similar = faces("zara", "Dua Lipa", "Bebe Rexha", "Ava Max", "Tate McRae", "Sigrid", "Mabel"),
)

/** Nothing but what the library has of them. */
internal fun ArtistStage.libraryOnly(withParts: Boolean = true) {
    val songs = listOf("a-clairo-s0" to "Bags", "a-clairo-s1" to "Sofia", "a-clairo-s3" to "Juna").mapIndexed { i, (id, title) ->
        queueSong(id, title, "Clairo").copy(album = if (i < 2) "Immunity" else "Charm", albumId = i / 2L, year = if (i < 2) 2019 else 2024)
    }
    val sections = buildAlbumSections(songs)
    state.value = ArtistDetailUiState(
        name = "Clairo", artist = Artist(5L, "Clairo", 3), songs = songs, albumSections = sections, effectiveImageUrl = cover("a-clairo"),
        parts = if (withParts) ArtistPageModel.library(songs, sections, emptyList()) else null, look = NameLook.Written, isLoading = false, isAsking = !withParts,
    )
    loved.value = false
}

internal fun ArtistStage.zara() {
    state.value = ArtistDetailUiState(
        name = "Zara Larsson", artist = Artist(5L, "Zara Larsson", 4), effectiveImageUrl = cover("a-zara"), parts = ZaraParts,
        look = NameLook.Drawn(lettering("a-zara", "Zara Larsson", 0xFFE0177B.toInt())), onlineId = "11", isLoading = false,
    )
}

internal fun ArtistStage.billie() {
    state.value = ArtistDetailUiState(
        name = "Billie Eilish", effectiveImageUrl = cover("a-billie"), onlineId = "12", isLoading = false,
        look = NameLook.Drawn(lettering("a-billie", "BILLIE EILISH", 0xFFF4F8FF.toInt())),
        parts = ZaraParts.copy(
            line = "Alternative · Los Angeles", latest = release("a-billie-l", "INTRO (HIT ME HARD AND SOFT TOUR)", 2026, ReleaseKind.SINGLE, "2026-04-24"),
            top = listOf(row("a-billie-s0", "ocean eyes", "Billie Eilish", "dont smile at me", 2016)).toImmutableList(),
        ),
    )
}

internal fun ArtistStage.kendrick() {
    state.value = ArtistDetailUiState(
        name = "Kendrick Lamar", effectiveImageUrl = cover("a-kendrick"), onlineId = "13", isLoading = false,
        look = NameLook.Drawn(lettering("a-kendrick", "KENDRICK", 0xFFFFFFFF.toInt())),
        parts = ZaraParts.copy(line = "Hip-hop · Compton", latest = null, top = listOf(row("a-kendrick-s0", "30 For 30", "SZA", "SOS Deluxe: LANA", 2025), row("a-kendrick-s2", "Like That", "Future", "WE DON'T TRUST YOU", 2024)).toImmutableList()),
    )
}

internal fun ArtistStage.clairo(name: String = "Clairo") {
    state.value = ArtistDetailUiState(
        name = name, effectiveImageUrl = cover("a-clairo"), onlineId = "14", isLoading = false, look = NameLook.Written,
        parts = ZaraParts.copy(line = "Alternative · Atlanta", latest = null, top = listOf(row("a-clairo-s0", "Bags", "Clairo", "Immunity", 2019), row("a-clairo-s1", "Sofia", "Clairo", "Immunity", 2019)).toImmutableList()),
    )
}

internal fun someSongs(count: Int): List<Song> = (0 until count).map { queueSong("m$it", "Song number $it", "Zara Larsson") }
