package com.theveloper.pixelplay.presentation.screens.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.brain.MixKinds
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.data.recommendation.HomeMusicSection
import com.theveloper.pixelplay.data.social.FriendRow
import com.theveloper.pixelplay.data.social.LeaderboardEntry
import com.theveloper.pixelplay.data.social.web.FriendFeedState
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.BarsStage
import com.theveloper.pixelplay.presentation.components.newlook.SystemBars
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowLayerHost
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.components.rememberAppListState
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.screens.library.cover
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.viewmodel.HeroUi
import com.theveloper.pixelplay.presentation.viewmodel.HomeShelfUi
import com.theveloper.pixelplay.presentation.viewmodel.MixCardUi
import com.theveloper.pixelplay.presentation.viewmodel.StationCardUi
import com.theveloper.pixelplay.ui.theme.LocalHighContrastText
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList

/** Home as the app shows it, with plain values in place of what the ViewModels know. */
internal class HomeStage(private val covers: PlayerPageCovers) {
    var content by mutableStateOf(ApprovedHome)
    var highContrastText = false
    var bars: Dp = 168.dp
    var insets = PaddingValues(top = 46.dp, bottom = 24.dp)

    /** White while the picture is under it. Only for the pictures: the app sets the colour of the real clock. */
    var clockOverPicture by mutableStateOf(true)

    /** The real bars, drawn over the page while [bars] is what they take on the phone of the approved picture. */
    val barsStage = BarsStage().apply { route = Screen.Home.route }
    lateinit var list: LazyListState

    /** What was asked for. */
    val asked = mutableListOf<HomeAsk>()
    private val ask: (HomeAsk) -> Unit = { asked += it }
    private val playback = object : State<PlaybackRowState> { override val value get() = PlaybackRowState() }

    @Composable
    fun Page(dark: Boolean) {
        PixelPlayTheme(darkTheme = dark) {
            CompositionLocalProvider(LocalHighContrastText provides highContrastText) {
                WindowLayerHost(Modifier.testTag("home")) {
                    Box(Modifier.fillMaxSize()) {
                        val schemes = { uri: String -> covers.schemes(queueSong(uri.substringAfterLast('/'))).vivid }
                        val cover = rememberCoverPage(content.mix.coverUri, peek = schemes, make = { schemes(it) })
                        list = rememberAppListState()
                        HomePage(content, cover, AlbumArtPaletteStyle.TONAL_SPOT, list, remember { SongsPageFrame(insets, menuBar = 90.dp, bars = bars, playback = playback) }, ask)
                        if (bars == 168.dp) {
                            with(barsStage) { Bars(cover.colors) }
                            SystemBars(cover.colors.target.onSurface, clock = if (clockOverPicture) Color.White else cover.colors.target.onSurface)
                        }
                    }
                }
            }
        }
    }
}

private fun song(id: String, title: String, artist: String): Song = queueSong(id, title, artist)

internal val FreshSongs = listOf(
    song("l-n1", "Anxiety", "Doechii"),
    song("l-n2", "Delilah", "Fred again.. & Delilah Montagu"),
    song("l-n3", "Man I Need", "Olivia Dean"),
    song("l-a1", "Somewhere Else", "Another Artist"),
    song("l-a2", "A Song with a Rather Long Name", "An artist with a long name"),
)

internal fun shelf(id: String, title: String, second: String, songs: List<Song>, why: String? = null) = HomeMusicSection(
    id = id, title = title, subtitle = second, songs = songs.toImmutableList(),
    reasons = if (why == null) persistentMapOf() else persistentMapOf<String, String>().putAll(songs.associate { it.id to why }),
)

private const val NOW_MS = 60_000L

internal fun friend(name: String, song: String, title: String, live: Boolean, minutesAgo: Long = 0L) = FriendRow(
    key = name, name = name, imageUrl = null, onPixlAudio = true, playlistId = null, title = title, artist = "Somebody", trackId = "t-$name",
    artUrl = cover(song), activeAtMs = System.currentTimeMillis() - minutesAgo * NOW_MS, isLive = live, weekMinutes = 90,
)

/** The approved picture: `pictures/home-round-1-dark-and-light.jpg`. */
internal val ApprovedHome = HomeContent(
    greeting = "Good evening",
    initial = "H",
    mix = HomeMix("Your Mix", cover("l-g5"), "SZA, Tame Impala, Frank Ocean and more", HomeMix.State.READY, opens = true),
    places = listOf(
        "l-g1" to "SOS", "l-g2" to "Currents", "l-g3" to "Blonde", "l-m3" to "H.E.R.", "l-g4" to "Hit Me Hard and Soft", "l-g6" to "GNX",
    ).map { (id, name) -> HomePlace(id, name, cover(id)) }.toImmutableList(),
    hasPlays = true,
    mixes = listOf(
        "l-m1" to "Slow Mornings", "l-m2" to "Gym", "l-f2" to "Night Drive", "l-f3" to "Soft Hours", "l-a3" to "First Listen", "l-a4" to "On Repeat",
    ).map { (id, name) -> HomeMixTile(id, name, cover(id)) }.toImmutableList(),
    friends = HomeFriendsContent(
        areThere = true,
        rows = persistentListOf(
            friend("Mia", "l-f1", "Espresso", live = true), friend("Jay", "l-g6", "luther", live = true),
            friend("Noah", "l-f4", "DtMF", live = false, minutesAgo = 20), friend("Ava", "l-n2", "Delilah", live = false, minutesAgo = 75),
        ),
        feed = FriendFeedState.CONNECTED,
        signedIn = true,
        race = persistentListOf(
            LeaderboardEntry("mia", "Mia", null, 512, false), LeaderboardEntry("me", "You", null, 252, true), LeaderboardEntry("jay", "Jay", null, 90, false),
        ),
    ),
    fresh = shelf("new_from_loved", "New from artists you love", "Fresh releases", FreshSongs),
    moreFresh = persistentListOf(
        HomeShelfUi.Mixes("made_for_you", "Made for you", "", persistentListOf(MixCardUi("first", MixKinds.FIRST_LISTEN, 0, "First Listen", "Week of 28 Dec", 30, persistentListOf(cover("l-a3"))))),
    ),
    more = HomeMore(
        pick = HeroUi(0, "Blinding Lights", "New from The Weeknd", cover("l-g5"), "", song("l-g5", "Blinding Lights", "The Weeknd")),
        shelves = persistentListOf(
            shelf("because", "Because you listened to SZA", "Music you don't have yet", FreshSongs.reversed(), why = "Fans of SZA play this"),
            shelf("evenings", "Your weekday evenings", "Music from the side of your taste you play at this time of the week", FreshSongs),
        ),
        stations = persistentListOf(
            HomeShelfUi.Stations("stations", "Stations for you", "Start one from a genre or a mood in your library", persistentListOf(
                StationCardUi(0, 1, "Alternative R&B", 214, persistentListOf(cover("l-a5"))), StationCardUi(0, 2, "Neo Soul", 96, persistentListOf(cover("l-a6"))), StationCardUi(1, 3, "Calm", 61, persistentListOf(cover("l-a7"))),
            )),
        ),
        added = FreshSongs.toImmutableList(),
        stats = HomeStats("212 plays this week and counting.", "7 h 32 min", "1 h 04 min", HomeStats.TopSong("Kill Bill", "SZA", 14)),
        example = "Kill Bill",
        jobs = 2,
        offersHistory = true,
    ),
)

/** The first start: no music, no account, no friends. */
internal val EmptyHome = HomeContent(
    greeting = "Good evening",
    initial = "",
    mix = HomeMix("Your Mix", state = HomeMix.State.NOTHING, canConnect = true),
    places = persistentListOf(),
)
