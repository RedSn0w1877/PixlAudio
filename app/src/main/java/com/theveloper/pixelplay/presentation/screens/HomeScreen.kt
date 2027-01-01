package com.theveloper.pixelplay.presentation.screens

import android.app.Activity
import androidx.activity.compose.ReportDrawnWhen
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.brain.MixKinds
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.stats.StatsTimeRange
import com.theveloper.pixelplay.presentation.components.AdaptiveModalBottomSheet
import com.theveloper.pixelplay.presentation.components.BetaInfoBottomSheet
import com.theveloper.pixelplay.presentation.components.ChangelogBottomSheet
import com.theveloper.pixelplay.presentation.components.JobsBottomSheet
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageHint
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.rememberAppListState
import com.theveloper.pixelplay.presentation.components.taizo.AskTaizoSheet
import com.theveloper.pixelplay.presentation.model.RecentlyPlayedSongUiModel
import com.theveloper.pixelplay.presentation.model.collectRecentlyPlayedSongIds
import com.theveloper.pixelplay.presentation.model.mapRecentlyPlayedSongs
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.navigation.navigateSafely
import com.theveloper.pixelplay.presentation.screens.home.HomeAsk
import com.theveloper.pixelplay.presentation.screens.home.HomeContent
import com.theveloper.pixelplay.presentation.screens.home.HomeFriendsContent
import com.theveloper.pixelplay.presentation.screens.home.HomeMix
import com.theveloper.pixelplay.presentation.screens.home.HomeMixTile
import com.theveloper.pixelplay.presentation.screens.home.HomeMore
import com.theveloper.pixelplay.presentation.screens.home.HomePage
import com.theveloper.pixelplay.presentation.screens.home.HomePlace
import com.theveloper.pixelplay.presentation.screens.home.HomeStats
import com.theveloper.pixelplay.presentation.screens.home.PLACES
import com.theveloper.pixelplay.presentation.screens.home.rememberHomeGreeting
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.screens.songs.rememberSongsPageFrame
import com.theveloper.pixelplay.presentation.social.FriendsPolling
import com.theveloper.pixelplay.presentation.social.FriendsViewModel
import com.theveloper.pixelplay.presentation.social.openFriendRow
import com.theveloper.pixelplay.presentation.social.openInSpotify
import com.theveloper.pixelplay.presentation.viewmodel.HomeDiscoveryState
import com.theveloper.pixelplay.presentation.viewmodel.HomeDiscoveryViewModel
import com.theveloper.pixelplay.presentation.viewmodel.HomePlanUi
import com.theveloper.pixelplay.presentation.viewmodel.HomeShelfUi
import com.theveloper.pixelplay.presentation.viewmodel.ListeningHistoryViewModel
import com.theveloper.pixelplay.presentation.viewmodel.MixCardUi
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.StatsViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** So long a library without any mix counts as one that is still being read. */
private const val MIX_WAIT_MS = 1_200L

/** A little longer than the 350 ms shared-axis pop into Home. */
private const val RETURN_REFRESH_DELAY_MS = 450L

/** In the key of a mix that has no page: a tap plays it. */
private const val PLAYS = "play:"

/** Home: reads what there is to show and does what is asked for. What it looks like is [HomePage]'s. */
@OptIn(UnstableApi::class)
@Composable
internal fun HomeScreen(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    discoveryViewModel: HomeDiscoveryViewModel = hiltViewModel(),
    friendsViewModel: FriendsViewModel = hiltViewModel(),
    statsViewModel: StatsViewModel = hiltViewModel(),
    historyViewModel: ListeningHistoryViewModel = hiltViewModel(),
    frame: SongsPageFrame = rememberSongsPageFrame(playerViewModel),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val connectSpotify = LocalConnectSpotify.current

    // ---- What there is

    val yourMix = rememberYourMix(playerViewModel)
    val dailySongs by playerViewModel.dailyMixSongs.collectAsStateWithLifecycle()
    val added by playerViewModel.homeMixPreviewSongs.collectAsStateWithLifecycle()
    val isMixing by playerViewModel.isRegeneratingYourMix.collectAsStateWithLifecycle()
    // The brain's Home plan (docs/brain-spec.md, 8.1, stage 2): read from its file before anything else; `owned` false is the legacy page.
    val plan by discoveryViewModel.planState.collectAsStateWithLifecycle()
    val discovery by discoveryViewModel.state.collectAsStateWithLifecycle()
    val stats by statsViewModel.homeOverview.collectAsStateWithLifecycle()
    val history by historyViewModel.status.collectAsStateWithLifecycle()
    val friends by friendsViewModel.uiState.collectAsStateWithLifecycle()
    val initial by friendsViewModel.initial.collectAsStateWithLifecycle()
    val jobs by remember(playerViewModel) { playerViewModel.activeJobs.map { it.size }.distinctUntilChanged() }.collectAsStateWithLifecycle(0)
    // Only which song it is: lyrics, duration and buffering must not reach the page.
    val playing by remember(playerViewModel) {
        playerViewModel.stablePlayerState.map { state -> state.currentSong?.let { it.id to it.title } }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(null)
    val plays = rememberRecentPlays(playerViewModel)

    HomeVisits(discoveryViewModel, hasAdded = added.isNotEmpty())
    // Today's saved brain mix is read back once the first seconds have passed (no state load).
    LaunchedEffect(Unit) { playerViewModel.onMixSurfaceOpened(full = false) }
    // Only reads: seeing Home never turns sharing on.
    FriendsPolling(friendsViewModel, markOpened = false)
    Say(snackbar, discovery.message, discoveryViewModel::clearMessage)
    Say(snackbar, plan.message, discoveryViewModel::clearPlanMessage)
    Say(snackbar, friendsViewModel.messages.collectAsStateWithLifecycle().value, friendsViewModel::consumeMessage)
    // "Import your listening history" from the setup page: the existing import opens once, as soon as Home is here.
    val pendingImport by discoveryViewModel.pendingHistoryImport.collectAsStateWithLifecycle(initialValue = false)
    LaunchedEffect(pendingImport) {
        if (pendingImport) {
            discoveryViewModel.clearPendingHistoryImport()
            navController.navigateSafely(Screen.ListeningHistory.route)
        }
    }

    // ---- Today's mix

    var lookedAgain by rememberSaveable { mutableIntStateOf(0) }
    var hasWaited by rememberSaveable(lookedAgain) { mutableStateOf(false) }
    LaunchedEffect(lookedAgain, yourMix.songs.isEmpty()) {
        if (yourMix.songs.isEmpty()) {
            hasWaited = false
            delay(MIX_WAIT_MS)
        }
        hasWaited = true
    }
    val isBenchmark = remember { (context as? Activity)?.intent?.getBooleanExtra("is_benchmark", false) ?: false }
    ReportDrawnWhen { yourMix.songs.isNotEmpty() || hasWaited || isBenchmark }

    val mixCards = remember(plan.shelves, plan.allMixes) { plan.mixCards() }
    val yourCard = remember(mixCards) { mixCards.firstOrNull { it.mixId == YOUR_MIX_ID } }
    val artists = remember(yourMix) { yourMix.songs.mainArtists() }
    val mix = HomeMix(
        name = stringResource(R.string.home_your_mix_name),
        coverUri = remember(yourMix, yourCard) { yourMix.songs.coverOfFirst() ?: yourCard?.covers?.firstOrNull() },
        line = when {
            artists.size > NAMED_ARTISTS -> stringResource(R.string.home_mix_artists, artists.take(NAMED_ARTISTS).joinToString(", "))
            artists.isNotEmpty() -> artists.joinToString(", ")
            // The songs are there in a moment: other words before them would only flash.
            else -> if (hasWaited) yourCard?.subtitle.orEmpty() else ""
        },
        state = when {
            yourMix.songs.isNotEmpty() -> HomeMix.State.READY
            !hasWaited || yourCard != null -> HomeMix.State.READING
            else -> HomeMix.State.NOTHING
        },
        opens = yourMix.songs.isNotEmpty() || yourCard != null,
        mixing = isMixing,
        canConnect = connectSpotify != null && !plan.owned,
    )
    val themes = playerViewModel.themeStateHolder
    val cover = rememberCoverPage(mix.coverUri, peek = themes::peekPlayerSchemes, make = themes::pageSchemes)

    // ---- The rest of the page. Until the saved plan has been looked for nobody knows whose shelves are
    // shown, the plan's or the app's own: then it is neither, and nothing changes under the eye.

    val dailyName = stringResource(R.string.daily_mix_title)
    val tiles = remember(mixCards, plan.owned, plan.resolved, dailySongs, dailyName, discovery.mixes, discovery.preparingSection) {
        if (plan.resolved) mixTiles(mixCards, plan.owned, dailySongs, dailyName, discovery) else persistentListOf()
    }
    val places = remember(plan.tiles, plan.resolved, plays) {
        when {
            !plan.resolved -> null
            plan.tiles.isNotEmpty() -> plan.tiles.map { HomePlace(it.key, it.title, it.art) }.toImmutableList()
            // Their places are kept until they are read: an empty list now would take the part away and bring it back.
            else -> plays?.take(PLACES)?.map { HomePlace(SONG + it.song.id, it.song.title, it.song.albumArtUriString) }?.toImmutableList()
        }
    }
    val shelves = remember(plan.owned, plan.resolved, plan.shelves, discovery.shelves) {
        when {
            plan.owned -> plan.shelves.filterIsInstance<HomeShelfUi.Tracks>().map { it.section }
            plan.resolved -> discovery.shelves
            else -> emptyList()
        }
    }
    val fresh = shelves.firstOrNull()
    val week = stats?.takeIf { it.range == StatsTimeRange.WEEK }
    val topSong = week?.topSongs?.firstOrNull()
    val greeting = rememberHomeGreeting(week?.totalPlayCount, if (topSong?.title.isNullOrBlank()) 0 else topSong.playCount)
    val content = HomeContent(
        greeting = greeting.words,
        initial = initial,
        mix = mix,
        wantsArtists = plan.offerPicker,
        places = places,
        hasPlays = !plays.isNullOrEmpty(),
        mixes = tiles,
        friends = remember(friends) { HomeFriendsContent(friends.loaded && friends.hasFriends, friends.friends, friends.feed, friends.signedIn, friends.leaderboard) },
        fresh = fresh,
        moreFresh = remember(plan.newShelves, fresh) { plan.newShelves.filter { it.id != fresh?.id }.toImmutableList() },
        more = HomeMore(
            pick = plan.hero,
            shelves = remember(shelves) { shelves.drop(1).toImmutableList() },
            stations = remember(plan.owned, plan.shelves) {
                if (plan.owned) plan.shelves.filterIsInstance<HomeShelfUi.Stations>().toImmutableList() else persistentListOf()
            },
            added = added,
            preparing = discovery.preparingSection,
            stats = stats?.let {
                val top = it.topSongs.firstOrNull()
                HomeStats(greeting.week, lengthText(it.totalDurationMs), lengthText(it.averageDailyDurationMs), if (top == null) null else HomeStats.TopSong(top.title, top.artist, top.playCount))
            },
            example = topSong?.title ?: playing?.second,
            known = plan.knowingDone,
            toKnow = plan.knowingTotal,
            jobs = jobs,
            offersHistory = !history.homeCardDismissed && !history.hasSpotifyExport,
            looksAgain = if (plan.owned || discovery.mixes.isEmpty()) null else discovery.isRefreshing,
        ),
        playing = playing?.first,
    )

    // ---- What is asked for

    var sheet by remember { mutableStateOf<HomeSheet?>(null) }

    fun openMix(id: String, name: String, coverUri: String?) {
        PageHints.putMix(id, PageHint(name, coverUri))
        coverUri?.let(themes::preparePageColors)
        navController.navigateSafely(
            when (id) {
                YOUR_MIX_ID -> Screen.YourMixScreen.route
                DAILY_MIX_ID -> Screen.DailyMixScreen.route
                else -> Screen.MixDetail.createRoute(id)
            }
        )
    }

    fun openTile(tile: HomeMixTile) {
        if (tile.key.startsWith(PLAYS)) {
            val section = discovery.mixes.firstOrNull { PLAYS + it.id == tile.key } ?: return
            val first = section.songs.firstOrNull() ?: return
            discoveryViewModel.play(section, first) { songs, start -> playerViewModel.showAndPlaySong(start, songs, section.title) }
            return
        }
        if (mixCards.any { it.mixId == tile.key }) discoveryViewModel.onShelfActivated("made_for_you")
        openMix(tile.key, tile.title, tile.coverUri)
    }

    fun openPlace(key: String) {
        val tile = plan.tiles.firstOrNull { it.key == key }
        when {
            tile == null -> {
                val queue = plays.orEmpty().map { it.song }
                val song = queue.firstOrNull { SONG + it.id == key } ?: return
                playerViewModel.playSongs(songsToPlay = queue, startSong = song, queueName = "Recently Played")
            }
            tile.mixId.isNotEmpty() -> openMix(tile.mixId, tile.title, tile.art)
            else -> discoveryViewModel.playTile(tile) { songs, start -> playerViewModel.showAndPlaySong(start, songs, tile.title) }
        }
    }

    fun openEndless() {
        discoveryViewModel.onShelfActivated("made_for_you")
        scope.launch {
            // First open shows the introduction; every other starts (or picks up) the station and opens the full player on it.
            if (playerViewModel.brainSession.endless.isIntroSeen()) playerViewModel.openEndlessInPlayer()
            else navController.navigateSafely(Screen.EndlessIntro.route)
        }
    }

    val answer by rememberUpdatedState<(HomeAsk) -> Unit> { asked ->
        when (asked) {
            HomeAsk.OpenMix -> openMix(YOUR_MIX_ID, mix.name, mix.coverUri)
            HomeAsk.PlayMix -> yourMix.playAll()
            HomeAsk.ShuffleMix -> yourMix.shuffle()
            HomeAsk.NewMix -> playerViewModel.regenerateYourMix()
            HomeAsk.Connect -> connectSpotify?.invoke()
            HomeAsk.LookAgain -> {
                lookedAgain++
                discoveryViewModel.refreshLibrary()
                playerViewModel.forceUpdateDailyMix()
            }
            HomeAsk.Party -> navController.navigateSafely(Screen.ListenParty.route)
            HomeAsk.Settings -> navController.navigateSafely(Screen.Settings.route)
            HomeAsk.PickArtists -> navController.navigateSafely(Screen.ArtistPicker.route)
            HomeAsk.AllPlays -> navController.navigateSafely(Screen.RecentlyPlayed.route)
            is HomeAsk.OpenPlace -> openPlace(asked.key)
            is HomeAsk.OpenTile -> openTile(asked.tile)
            HomeAsk.AllFriends -> navController.navigateSafely(Screen.SpotifyFriends.route)
            HomeAsk.ConnectFriends -> navController.navigateSafely(Screen.SpotifyWebLogin.route)
            HomeAsk.Invite -> friendsViewModel.invite(context)
            is HomeAsk.PlayFriend -> openFriendRow(
                scope, friendsViewModel, asked.row,
                onPlaySong = { playerViewModel.playSongs(listOf(it), it, "Friends") },
                onSearch = { navController.navigateSafely(Screen.SpotifyBrowse.createRoute(it)) },
            )
            is HomeAsk.FriendInSpotify -> openInSpotify(context, asked.row)
            is HomeAsk.PlaySong -> {
                val play = { songs: List<Song>, start: Song -> playerViewModel.showAndPlaySong(start, songs, asked.shelf.title) }
                if (plan.owned) discoveryViewModel.playPlanShelf(asked.shelf, asked.song, play) else discoveryViewModel.play(asked.shelf, asked.song, play)
            }
            is HomeAsk.PlayAdded -> playerViewModel.showAndPlaySongFromLibrary(asked.song, queueName = "Just Added")
            is HomeAsk.Saw -> if (plan.owned) discoveryViewModel.onShelfSeen(asked.shelf)
            is HomeAsk.Station -> {
                discoveryViewModel.onShelfActivated("stations")
                playerViewModel.startGenreStation(asked.card.kind, asked.card.atlasId, asked.card.name)
            }
            HomeAsk.Pick -> plan.hero?.let { hero ->
                val song = hero.song
                if (song != null) discoveryViewModel.playHeroRelease(song) { songs, start -> playerViewModel.showAndPlaySong(start, songs, hero.title) }
                else if (hero.mixId.isNotEmpty()) openMix(hero.mixId, hero.title, hero.art)
            }
            HomeAsk.Endless -> openEndless()
            HomeAsk.EndlessExplained -> navController.navigateSafely(Screen.EndlessIntro.route)
            HomeAsk.Assistant -> sheet = HomeSheet.ASSISTANT
            HomeAsk.Stats -> navController.navigateSafely(Screen.Stats.route)
            HomeAsk.Spatial -> navController.navigateSafely(Screen.CloudProcessing.route)
            HomeAsk.ShuffleAll -> playerViewModel.shuffleAllSongs(queueName = "Shuffle All")
            HomeAsk.NewPicks -> discoveryViewModel.refresh(force = true)
            HomeAsk.Jobs -> sheet = HomeSheet.JOBS
            HomeAsk.ImportHistory -> navController.navigateSafely(Screen.ListeningHistory.route)
            HomeAsk.NoHistory -> historyViewModel.dismissHomeCard()
            HomeAsk.WhatsNew -> sheet = HomeSheet.NEWS
            HomeAsk.AboutBeta -> sheet = HomeSheet.BETA
        }
    }

    val listState = rememberAppListState()
    KeepPlace(listState, yourMix.songs.isNotEmpty(), dailySongs.isNotEmpty(), plays?.size, stats)
    Box(Modifier.fillMaxSize()) {
        HomePage(content, cover, themes.paletteStyle, listState, frame, ask = remember { { answer(it) } })
        PageTheme(cover.colors) {
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = frame.bars + 8.dp))
        }
    }
    HomeSheets(sheet, { sheet = null }, playerViewModel, cover.colors)
}

private const val SONG = "song:"
private const val NAMED_ARTISTS = 3

/** The artists of a mix in their order, each once. One more than are named is enough. */
private fun List<Song>.mainArtists(): List<String> =
    asSequence().map { it.primaryArtist.name }.filter { it.isNotBlank() }.distinct().take(NAMED_ARTISTS + 1).toList()

/** Every list that is made for the listener, in the plan's order. Endless Listening is no list and has its own row. */
private fun HomePlanUi.mixCards(): List<MixCardUi> =
    (shelves.filterIsInstance<HomeShelfUi.Mixes>().flatMap { it.cards } + allMixes).distinctBy { it.mixId }.filter { it.kind != MixKinds.ENDLESS }

/** "Made for you", without the one at the top of the page. */
private fun mixTiles(cards: List<MixCardUi>, owned: Boolean, daily: ImmutableList<Song>, dailyName: String, discovery: HomeDiscoveryState): ImmutableList<HomeMixTile> {
    val planned = cards.filter { it.mixId != YOUR_MIX_ID }.map { HomeMixTile(it.mixId, it.title, it.covers.firstOrNull()) }
    if (owned) return planned.toImmutableList()
    val first = planned.ifEmpty { if (daily.isEmpty()) emptyList() else listOf(HomeMixTile(DAILY_MIX_ID, dailyName, daily.coverOfFirst())) }
    return (first + discovery.mixes.map { HomeMixTile(PLAYS + it.id, it.title, it.songs.coverOfFirst(), busy = discovery.preparingSection == it.id) }).toImmutableList()
}

@Composable
private fun lengthText(ms: Long): String {
    val minutes = (ms / 60_000L).toInt()
    return if (minutes >= 60) stringResource(R.string.duration_hours_minutes_long, minutes / 60, minutes % 60) else stringResource(R.string.duration_minutes_long, minutes)
}

/**
 * The songs played last; null until both the history and its songs have been read. What is on the screen stays
 * as it is and only changes while nobody looks: the tiles must not move under the thumb.
 */
@Composable
private fun rememberRecentPlays(player: PlayerViewModel): List<RecentlyPlayedSongUiModel>? {
    val lifecycleOwner = LocalLifecycleOwner.current
    val history by player.playbackHistory.collectAsStateWithLifecycle()
    val isRead by player.isPlaybackHistoryRead.collectAsStateWithLifecycle()
    val ids = remember(history) { collectRecentlyPlayedSongIds(playbackHistory = history, maxItems = RECENT_PLAYS) }
    // With what they were asked for: the answer to the history before this one is none.
    val answer by remember(ids, player) { player.observeSongs(ids).map { ids to it } }.collectAsStateWithLifecycle(initialValue = null)
    val latest = remember(history, answer, isRead) {
        val songs = if (ids.isEmpty()) emptyList() else answer?.takeIf { it.first == ids }?.second
        if (!isRead || songs == null) null else mapRecentlyPlayedSongs(playbackHistory = history, songs = songs, maxItems = RECENT_PLAYS)
    }
    var shown by rememberSaveable { mutableStateOf(latest) }
    LaunchedEffect(latest, lifecycleOwner) {
        if (latest == null) return@LaunchedEffect
        if (shown.isNullOrEmpty() || !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) shown = latest
    }
    val newest by rememberUpdatedState(latest)
    OnEvent { if (it == Lifecycle.Event.ON_STOP) shown = newest ?: shown }
    return shown
}

private const val RECENT_PLAYS = 64

@Composable
private fun OnEvent(action: (Lifecycle.Event) -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val now by rememberUpdatedState(action)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> now(event) }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

/** Tells the holders that Home is seen: they show what was planned meanwhile, and plan anew when it is due. */
@Composable
private fun HomeVisits(discovery: HomeDiscoveryViewModel, hasAdded: Boolean) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { discovery.onHomeShown() }
    LaunchedEffect(hasAdded) { discovery.refresh() }
    var pending by remember { mutableStateOf<Job?>(null) }
    OnEvent { event ->
        if (event == Lifecycle.Event.ON_START) {
            // Coming back to Home is a pop transition: start the whole-library pass once it
            // has settled instead of during it (the holder still throttles repeat passes).
            pending?.cancel()
            pending = scope.launch {
                delay(RETURN_REFRESH_DELAY_MS)
                discovery.refresh()
                discovery.onHomeShown()
            }
        }
    }
}

@Composable
private fun Say(snackbar: SnackbarHostState, message: String?, onSaid: () -> Unit) {
    LaunchedEffect(message) {
        if (message != null) {
            snackbar.showSnackbar(message)
            onSaid()
        }
    }
}

/**
 * Persist the scroll position across navigation away and back. Parts that come and go can shift indices
 * while data re-emits when returning, which would otherwise leave the list scrolled to the wrong place or
 * jump to the top. Whenever one of [parts] changes before the place is found, it is looked for again.
 */
@Composable
private fun KeepPlace(listState: LazyListState, vararg parts: Any?) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var isLost by rememberSaveable { mutableStateOf(false) }
    OnEvent { event ->
        if (event == Lifecycle.Event.ON_PAUSE) {
            index = listState.firstVisibleItemIndex
            offset = listState.firstVisibleItemScrollOffset
            isLost = true
        }
    }
    LaunchedEffect(isLost, *parts) {
        val items = listState.layoutInfo.totalItemsCount
        if (!isLost || items == 0) return@LaunchedEffect
        listState.scrollToItem(index.coerceIn(0, items - 1), offset)
        isLost = false
    }
}

private enum class HomeSheet { ASSISTANT, JOBS, NEWS, BETA }

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeSheets(sheet: HomeSheet?, onDismiss: () -> Unit, player: PlayerViewModel, colors: PageColors) {
    when (sheet) {
        null -> Unit
        HomeSheet.ASSISTANT -> PageTheme(colors) { AskTaizoSheet(playerViewModel = player, onDismissRequest = onDismiss) }
        else -> PageTheme(colors) {
            AdaptiveModalBottomSheet(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                onDismissRequest = onDismiss,
                sheetState = rememberModalBottomSheetState(),
            ) {
                Box(Modifier.fillMaxWidth()) {
                    when (sheet) {
                        HomeSheet.JOBS -> JobsBottomSheet(player.activeJobs.collectAsStateWithLifecycle().value)
                        HomeSheet.NEWS -> ChangelogBottomSheet()
                        else -> BetaInfoBottomSheet()
                    }
                }
            }
        }
    }
}
