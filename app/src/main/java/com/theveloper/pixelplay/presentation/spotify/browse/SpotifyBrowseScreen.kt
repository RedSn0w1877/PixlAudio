@file:OptIn(ExperimentalLayoutApi::class)

package com.theveloper.pixelplay.presentation.spotify.browse

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.network.spotify.SpotifyAlbumFull
import com.theveloper.pixelplay.data.network.spotify.SpotifyArtistFull
import com.theveloper.pixelplay.data.network.spotify.SpotifyArtistRef
import com.theveloper.pixelplay.data.network.spotify.SpotifyTrack
import com.theveloper.pixelplay.data.network.spotify.largestImageUrl
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.components.motion.springyPress
import com.theveloper.pixelplay.presentation.components.redesign.ActionTone
import com.theveloper.pixelplay.presentation.components.redesign.BadgeShape
import com.theveloper.pixelplay.presentation.components.redesign.GroupPosition
import com.theveloper.pixelplay.presentation.components.redesign.HomeSectionHeader
import com.theveloper.pixelplay.presentation.components.redesign.Redesign
import com.theveloper.pixelplay.presentation.components.redesign.RedesignActionButton
import com.theveloper.pixelplay.presentation.components.redesign.RedesignCover
import com.theveloper.pixelplay.presentation.components.redesign.RedesignGroupedRow
import com.theveloper.pixelplay.presentation.components.redesign.RedesignHeaderButton
import com.theveloper.pixelplay.presentation.components.redesign.RedesignScreenHeader
import com.theveloper.pixelplay.presentation.components.redesign.RedesignType
import com.theveloper.pixelplay.presentation.components.redesign.ShapeBadge
import com.theveloper.pixelplay.presentation.components.redesign.TwoToneTitle
import com.theveloper.pixelplay.presentation.components.redesign.calmOn
import com.theveloper.pixelplay.presentation.components.redesign.groupedRowShape
import com.theveloper.pixelplay.presentation.components.redesign.toComposeShape
import com.theveloper.pixelplay.presentation.spotify.auth.SpotifyLoginActivity
import com.theveloper.pixelplay.ui.theme.FlexFitPolicy
import com.theveloper.pixelplay.ui.theme.FlexFitText
import com.theveloper.pixelplay.ui.theme.FlexSpec
import com.theveloper.pixelplay.ui.theme.flexColor
import com.theveloper.pixelplay.ui.theme.flexStyle

/*
 * Browse Spotify, in the language of Home and Friends (components/redesign). Four levels, three pages:
 *
 *   search    Home and the results are one page, so the search field stays the same node of the same list while the level under
 *             it changes: typing never loses the field. Field: 56 dp, fully round, surfaceContainerHigh, 24 dp icon (a spinner
 *             while a new search runs over the old results), 48 dp clear button.
 *   artists   112 dp pictures cut to Cookie9 / Clover4 / Sunny / Cookie6 in turn, 12 dp apart, to the edge; name 14/20 centred.
 *   albums    Results: 140 dp covers, 24 dp corners, 12 dp apart, to the edge. Artist page: the Library's grid (2 columns, 12 dp
 *             across, 16 dp down, 28 dp corners).
 *   songs     Grouped rows, 64 dp (60 without covers): number 20/24 narrow cut with tabular figures (first of a ranking in
 *             primary), 48 dp cover, title, artist, add. Add = 40 dp secondaryContainer circle in a 48 dp target; once tapped it
 *             fades into a check in primary.
 *   artist    tertiaryContainer, 28 dp corners, 20 dp padding: 184 dp Cookie9 picture, 18 dp, name 38/40 fitted by width. A 240 dp
 *             Clover4 ends 188 dp down and a 64 dp SoftBurst 204 dp down; the name starts at 222 dp.
 *   album     primaryContainer, same card: 160 dp cover, 24 dp corners, 16 dp, name 30/34. A 216 dp Flower ends 172 dp down and a
 *             56 dp Cookie6 152 dp down; the name starts at 196 dp.
 *   states    28 dp card: 56 dp badge at 20/20, a 150 dp shape that ends 86 dp down, title 24/28 from 92 dp.
 *   waiting   The rows, tiles and covers to come as quiet blocks in their places, breathing slowly (alpha read in the layer).
 */

/**
 * Explore Spotify's catalog: search, open an artist (most played songs and albums) or an album, and add what you like to the
 * library.
 */
@Composable
fun SpotifyBrowseScreen(
    onBackClick: () -> Unit,
    initialQuery: String = "",
    viewModel: SpotifyBrowseViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isLoggedIn by viewModel.isLoggedIn.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    var searchText by remember { mutableStateOf(uiState.query) }
    // Saved, like the view model's empty results it explains: without it, coming back here would look like a search still running.
    var nothingFoundFor by rememberSaveable { mutableStateOf<String?>(null) }
    var signingIn by rememberSaveable { mutableStateOf(false) }
    val onBack: () -> Unit = { if (!viewModel.goBack()) onBackClick() }

    // Opened from a category of the Search screen: searched once. Without the guard, coming back from an artist would search
    // again and lose the listener's place.
    LaunchedEffect(initialQuery, isLoggedIn) {
        if (isLoggedIn && initialQuery.isNotBlank() && uiState.query.isBlank()) {
            viewModel.onQueryChange(initialQuery)
        }
    }

    // The field keeps its own text: the state's copy arrives a frame late, and writing that one back would eat letters typed in
    // between. When something else changed the query (back, the category), the view model's current value is the right one.
    LaunchedEffect(uiState.query) { searchText = viewModel.uiState.value.query }

    LaunchedEffect(uiState.message) {
        val text = uiState.message ?: return@LaunchedEffect
        // The page itself says when a search found nothing; a snackbar would only repeat it.
        if (uiState.level == BrowseLevel.Results && uiState.isPageEmpty) {
            nothingFoundFor = uiState.query
        } else {
            snackbarHostState.showSnackbar(text)
        }
        viewModel.clearMessage()
    }

    // Signing in happens in its own activity; on the way back the lists it unlocks are asked for.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (signingIn) {
            signingIn = false
            if (viewModel.uiState.value.query.isBlank()) viewModel.loadHome()
        }
    }

    // Back goes up inside the screen first (album, artist, results, home).
    BackHandler(enabled = uiState.level != BrowseLevel.Home, onBack = onBack)

    Scaffold(
        snackbarHost = {
            // Over the mini player, or over the keyboard while it is open.
            SnackbarHost(
                snackbarHostState,
                modifier = Modifier.windowInsetsPadding(
                    WindowInsets.navigationBars.add(WindowInsets(bottom = MiniPlayerHeight + 16.dp)).union(WindowInsets.ime)
                ),
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { _ ->
        SpotifyBrowseContent(
            state = uiState,
            isLoggedIn = isLoggedIn,
            searchText = searchText,
            nothingFoundFor = nothingFoundFor,
            onSearchTextChange = { text ->
                searchText = text
                viewModel.onQueryChange(text)
            },
            onBack = onBack,
            onOpenArtist = viewModel::openArtist,
            onOpenAlbum = viewModel::openAlbum,
            onAddTracks = viewModel::addToLibrary,
            onConnect = {
                signingIn = true
                SpotifyLoginActivity.start(context)
            },
            onReloadHome = viewModel::loadHome,
        )
    }
}

/**
 * The whole screen without its view model. [searchText] is what stands in the field (it can run ahead of the state's query), and
 * [nothingFoundFor] the last query that came back empty.
 */
@Composable
internal fun SpotifyBrowseContent(
    state: SpotifyBrowseUiState,
    isLoggedIn: Boolean,
    searchText: String,
    nothingFoundFor: String?,
    onSearchTextChange: (String) -> Unit,
    onBack: () -> Unit,
    onOpenArtist: (SpotifyArtistFull) -> Unit,
    onOpenAlbum: (SpotifyAlbumFull) -> Unit,
    onAddTracks: (List<SpotifyTrack>, String) -> Unit,
    onConnect: () -> Unit,
    onReloadHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Songs added since the screen opened: their plus is a check from the tap on, on every page they show up.
    var added by rememberSaveable(stateSaver = listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() })) {
        mutableStateOf(emptySet<String>())
    }
    val actions = remember(onBack, onOpenArtist, onOpenAlbum, onAddTracks, onConnect, onReloadHome) {
        BrowseActions(
            back = onBack,
            openArtist = onOpenArtist,
            openAlbum = onOpenAlbum,
            addTracks = { tracks, label ->
                added = added + tracks.mapNotNull { it.id }
                onAddTracks(tracks, label)
            },
            connect = onConnect,
            reloadHome = onReloadHome,
        )
    }

    // The state keeps the last page's songs while it asks for the next page's: a page waits until its own first answer (or while
    // it has nothing at all to show).
    var answered by remember(state.level) { mutableStateOf(!state.isLoading) }
    var answeredQuery by remember { mutableStateOf(state.query.takeIf { !state.isLoading }) }
    LaunchedEffect(state.level, state.isLoading) {
        if (!state.isLoading) {
            answered = true
            if (state.level == BrowseLevel.Results) answeredQuery = state.query
        }
    }
    val onResults = state.level == BrowseLevel.Results
    val shown = BrowsePage(
        state = state,
        connected = isLoggedIn,
        loading = (state.isLoading && (!answered || state.isPageEmpty)) ||
            (onResults && state.isPageEmpty && nothingFoundFor != state.query),
        searching = onResults && state.isLoading && answeredQuery != state.query,
        answeredQuery = answeredQuery,
    )

    // Coming back from an album finds the artist where it was left; opened anew from the search it starts at its top.
    val pages = rememberSaveableStateHolder()
    val opened = remember { mutableSetOf<String>() }
    LaunchedEffect(shown.key) {
        if (shown.key == SearchPageKey) {
            opened.forEach { pages.removeState(it) }
            opened.clear()
        } else {
            opened.add(shown.key)
        }
    }

    AnimatedContent(
        targetState = shown,
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
        contentKey = { it.key },
        label = "browsePage",
    ) { page ->
        pages.SaveableStateProvider(page.key) {
            val level = page.state.level
            when {
                !page.connected -> SignedOutPage(actions)
                level is BrowseLevel.Artist -> ArtistPage(level.artist, page, added, actions)
                level is BrowseLevel.Album -> AlbumPage(level.album, page, added, actions)
                else -> SearchPage(page, searchText, onSearchTextChange, added, actions)
            }
        }
    }
}

// ─── What the pages are drawn from ───────────────────────────────────────────────────────────

/** One page as it is drawn. A page that fades out keeps the last state it had, not the next page's. */
@Immutable
private data class BrowsePage(
    val state: SpotifyBrowseUiState,
    val connected: Boolean,
    /** The page's own answer isn't here yet. */
    val loading: Boolean,
    /** A new search is running (its old results can still be on the page). */
    val searching: Boolean,
    /** The query the lists in [state] belong to. */
    val answeredQuery: String?,
) {
    val key: String
        get() {
            if (!connected) return SignedOutPageKey
            return when (val level = state.level) {
                BrowseLevel.Home, BrowseLevel.Results -> SearchPageKey
                is BrowseLevel.Artist -> "artist:${level.artist.id}"
                is BrowseLevel.Album -> "album:${level.album.id}"
            }
        }
}

@Immutable
private class BrowseActions(
    val back: () -> Unit,
    val openArtist: (SpotifyArtistFull) -> Unit,
    val openAlbum: (SpotifyAlbumFull) -> Unit,
    val addTracks: (List<SpotifyTrack>, String) -> Unit,
    val connect: () -> Unit,
    val reloadHome: () -> Unit,
)

private const val SearchPageKey = "search"
private const val SignedOutPageKey = "signed-out"

/** Where the search field sits in the search page's list. */
private const val SearchFieldIndex = 1

/** The current level has nothing to list. */
private val SpotifyBrowseUiState.isPageEmpty: Boolean
    get() = when (level) {
        BrowseLevel.Home -> topArtists.isEmpty() && tracks.isEmpty()
        BrowseLevel.Results -> tracks.isEmpty() && artists.isEmpty() && albums.isEmpty()
        is BrowseLevel.Artist -> tracks.isEmpty() && artistAlbums.isEmpty()
        is BrowseLevel.Album -> tracks.isEmpty()
    }

private fun List<SpotifyArtistRef>?.names(): String = orEmpty().mapNotNull { it.name }.joinToString(", ")

private val SpotifyAlbumFull.year: String?
    get() = releaseDate?.take(4)?.takeIf { it.isNotBlank() }

/** "2017 · Album" */
private val SpotifyAlbumFull.yearAndType: String
    get() = listOfNotNull(year, albumType?.replaceFirstChar { it.uppercase() }).joinToString(" · ")

/** "3:07" */
private fun trackLength(ms: Long): String {
    val seconds = ms / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

private fun Set<String>.hasAll(tracks: List<SpotifyTrack>): Boolean = tracks.isNotEmpty() && tracks.all { it.id in this }

private val CardShape = RoundedCornerShape(28.dp)
private val AlbumRowShape = RoundedCornerShape(24.dp)
private val BarShape = RoundedCornerShape(percent = 50)

/** Small corners at the bottom of a tappable tile: its last line of text reaches both edges and must not be cut. */
private val ArtistClip = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
private val AlbumRowClip = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
private val AlbumGridClip = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomStart = 4.dp, bottomEnd = 4.dp)

private val PictureShapes = listOf(BadgeShape.Cookie9, BadgeShape.Clover4, BadgeShape.Sunny, BadgeShape.Cookie6)

private val ArtistNameBase = TextStyle(fontSize = 38.sp, lineHeight = 40.sp, letterSpacing = (-1).sp)
private val AlbumNameBase = TextStyle(fontSize = 30.sp, lineHeight = 34.sp, letterSpacing = (-0.6).sp)
private val HeroNameSpec = FlexSpec(weight = 750f, width = 125f)
private val HeroNamePolicy = FlexFitPolicy(minWidth = 50f, maxWidth = 125f, multiLineMaxWidth = 100f, maxLines = 3)
private val StateTitleBase = TextStyle(fontSize = 24.sp, lineHeight = 28.sp, letterSpacing = (-0.3).sp)
private val StateTitleSpec = FlexSpec(weight = 750f, width = 112f)
private val BodyText = RedesignType.Label.copy(fontWeight = FontWeight.Normal)

/** Every figure takes the same room, so 1 and 11 line up. */
private val NumberBase = TextStyle(
    fontSize = 20.sp,
    lineHeight = 24.sp,
    textAlign = TextAlign.Center,
    fontFeatureSettings = "tnum",
)
private val NumberSpec = FlexSpec(weight = 700f, width = 75f)

/** Room for one figure of [NumberBase]. */
private const val FIGURE_WIDTH_SP = 11

private val SectionSpace = Modifier.padding(top = 24.dp, bottom = 12.dp)
private val PageEnd = PaddingValues(bottom = 160.dp)
private const val WAITING_ROWS = 8

// ─── Pages ───────────────────────────────────────────────────────────────────────────────────

@Composable
private fun SignedOutPage(actions: BrowseActions) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PageEnd) {
        item(key = "header") { RedesignScreenHeader(wide = "Browse ", accent = "Spotify", onBack = actions.back) }
        item(key = "connect") {
            StateCard(
                mood = Mood.Primary,
                icon = Icons.Rounded.Link,
                badge = BadgeShape.Cookie9,
                decoration = BadgeShape.Clover4,
                title = "Connect Spotify first",
                text = "Then you can search the catalog here and add what you like to your library.",
            ) { colors ->
                RedesignActionButton(
                    label = "Connect Spotify",
                    onClick = actions.connect,
                    icon = Icons.Rounded.Link,
                    containerColor = colors.action,
                    contentColor = colors.onAction,
                )
            }
        }
    }
}

/** Home and results. */
@Composable
private fun SearchPage(
    page: BrowsePage,
    searchText: String,
    onSearchTextChange: (String) -> Unit,
    added: Set<String>,
    actions: BrowseActions,
) {
    val onResults = page.state.level == BrowseLevel.Results
    val listState = rememberLazyListState()
    HideKeyboardOnDrag(listState)

    // Results start at their top, and so does Home after them; but while the field is in sight nothing moves under the typing.
    var listedResults by rememberSaveable { mutableStateOf(onResults) }
    LaunchedEffect(onResults) {
        if (listedResults == onResults) return@LaunchedEffect
        listedResults = onResults
        if (listState.firstVisibleItemIndex > SearchFieldIndex) listState.scrollToItem(0)
    }

    val pulse = if (page.loading) rememberPulse() else null
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PageEnd) {
        item(key = "header") {
            RedesignScreenHeader(
                wide = if (onResults) "Search " else "Browse ",
                accent = if (onResults) "results" else "Spotify",
                onBack = actions.back,
            )
        }
        item(key = "field") {
            SearchField(
                text = searchText,
                onTextChange = onSearchTextChange,
                searching = page.searching,
                modifier = Modifier.padding(start = Redesign.Gutter, top = 16.dp, end = Redesign.Gutter),
            )
        }
        if (onResults) results(page, added, actions, pulse) else home(page, added, actions, pulse)
    }
}

private fun LazyListScope.home(page: BrowsePage, added: Set<String>, actions: BrowseActions, pulse: State<Float>?) {
    val state = page.state
    if (state.topReadDenied) {
        item(key = "reconnect") {
            StateCard(
                mood = Mood.Tertiary,
                icon = Icons.Rounded.QueryStats,
                badge = BadgeShape.Sunny,
                decoration = BadgeShape.Flower,
                title = "Reconnect to see your top songs",
                text = "Showing what you play most needs a permission that was added after you signed in. Search works without it.",
            ) { colors ->
                RedesignActionButton(
                    label = "Reconnect",
                    onClick = actions.connect,
                    modifier = Modifier.weight(1.3f).fillMaxHeight(),
                    position = GroupPosition.First,
                    containerColor = colors.action,
                    contentColor = colors.onAction,
                )
                RedesignActionButton(
                    label = "Try again",
                    onClick = actions.reloadHome,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    position = GroupPosition.Last,
                    busy = state.isLoading,
                    containerColor = calmOn(colors.text),
                    contentColor = colors.text,
                )
            }
        }
        return
    }

    if (state.topArtists.isNotEmpty()) {
        item(key = "top-artists-title") { HomeSectionHeader("Your top ", "artists", SectionSpace) }
        item(key = "top-artists") { ArtistRow(state.topArtists, actions.openArtist) }
    } else if (pulse != null) {
        item(key = "top-artists-title") { HomeSectionHeader("Your top ", "artists", SectionSpace) }
        item(key = "top-artists-waiting") { WaitingArtists(pulse) }
    }

    if (pulse != null) {
        item(key = "top-songs-title") { SongsHeader("Your top ", "songs", allAdded = false, onAddAll = null) }
        waitingRows(pulse, numbered = true, covers = true)
    } else if (state.tracks.isNotEmpty()) {
        item(key = "top-songs-title") {
            SongsHeader("Your top ", "songs", allAdded = added.hasAll(state.tracks)) {
                actions.addTracks(state.tracks, "your top songs")
            }
        }
        trackRows("top", state.tracks, added, actions, ranking = true)
    } else if (state.topArtists.isEmpty()) {
        item(key = "start") {
            StateCard(
                mood = Mood.Secondary,
                icon = Icons.Rounded.Search,
                badge = BadgeShape.Cookie9,
                decoration = BadgeShape.SoftBurst,
                title = "Start with a search",
                text = "Find artists, albums and songs above, and add what you like to your library.",
            )
        }
    }
}

private fun LazyListScope.results(page: BrowsePage, added: Set<String>, actions: BrowseActions, pulse: State<Float>?) {
    val state = page.state
    if (state.isPageEmpty && pulse == null) {
        item(key = "nothing-found") {
            StateCard(
                mood = Mood.Secondary,
                icon = Icons.Rounded.SearchOff,
                badge = BadgeShape.Cookie6,
                decoration = BadgeShape.SoftBurst,
                title = "Nothing found for “${state.query}”",
                text = "Check the spelling or your connection.",
            )
        }
        return
    }

    // Back from an artist or an album the same search runs again. Its artists and albums are still here, only the songs went.
    if (pulse == null || page.answeredQuery == state.query) {
        // Keyed by the search, so new results start at the first tile.
        val search = page.answeredQuery
        if (state.artists.isNotEmpty()) {
            item(key = "artists-title") { HomeSectionHeader("Artists", "", SectionSpace) }
            item(key = "artists:$search") { ArtistRow(state.artists, actions.openArtist) }
        }
        if (state.albums.isNotEmpty()) {
            item(key = "albums-title") { HomeSectionHeader("Albums", "", SectionSpace) }
            item(key = "albums:$search") { AlbumRow(state.albums, actions.openAlbum) }
        }
    } else {
        item(key = "artists-title") { HomeSectionHeader("Artists", "", SectionSpace) }
        item(key = "artists-waiting") { WaitingArtists(pulse) }
        item(key = "albums-title") { HomeSectionHeader("Albums", "", SectionSpace) }
        item(key = "albums-waiting") { WaitingAlbumRow(pulse) }
    }

    if (pulse != null) {
        item(key = "songs-title") { HomeSectionHeader("Songs", "", SectionSpace) }
        waitingRows(pulse, numbered = false, covers = true)
    } else if (state.tracks.isNotEmpty()) {
        item(key = "songs-title") { HomeSectionHeader("Songs", "", SectionSpace) }
        trackRows("found", state.tracks, added, actions, numbered = false)
    }
}

@Composable
private fun ArtistPage(artist: SpotifyArtistFull, page: BrowsePage, added: Set<String>, actions: BrowseActions) {
    val state = page.state
    val pulse = if (page.loading) rememberPulse() else null
    val albumPairs = remember(state.artistAlbums) { state.artistAlbums.chunked(2) }
    // The place the listener left is measured against the real page only; the shorter waiting page would pull it up.
    val listState = rememberLazyListState()
    val waitingState = remember { LazyListState() }
    LazyColumn(state = if (pulse == null) listState else waitingState, modifier = Modifier.fillMaxSize(), contentPadding = PageEnd) {
        item(key = "header") { CompactHeader(actions.back) }
        item(key = "hero") { ArtistHero(artist) }

        if (pulse != null) {
            item(key = "popular-title") { SongsHeader("Popular ", "songs", allAdded = false, onAddAll = null) }
            waitingRows(pulse, numbered = true, covers = true)
            item(key = "albums-title") { HomeSectionHeader("Albums", "", SectionSpace) }
            item(key = "albums-waiting") { WaitingAlbumPair(pulse) }
            return@LazyColumn
        }

        if (state.isPageEmpty) {
            item(key = "empty") {
                RetryCard(
                    title = "Nothing to show yet",
                    text = "Spotify didn't send any songs or albums for this artist. Give it a moment and try again.",
                    onRetry = { actions.openArtist(artist) },
                )
            }
        }
        if (state.tracks.isNotEmpty()) {
            item(key = "popular-title") {
                SongsHeader("Popular ", "songs", allAdded = added.hasAll(state.tracks)) {
                    actions.addTracks(state.tracks, artist.name?.let { "$it's top songs" } ?: "this artist's top songs")
                }
            }
            trackRows("popular", state.tracks, added, actions, ranking = true)
        }
        if (albumPairs.isNotEmpty()) {
            item(key = "albums-title") { HomeSectionHeader("Albums", "", SectionSpace) }
            itemsIndexed(albumPairs, key = { i, _ -> "albums-$i" }, contentType = { _, _ -> "album-pair" }) { i, pair ->
                AlbumPair(pair, actions.openAlbum, Modifier.padding(top = if (i == 0) 0.dp else 16.dp))
            }
        }
    }
}

@Composable
private fun AlbumPage(album: SpotifyAlbumFull, page: BrowsePage, added: Set<String>, actions: BrowseActions) {
    val state = page.state
    val pulse = if (page.loading) rememberPulse() else null
    LazyColumn(state = rememberLazyListState(), modifier = Modifier.fillMaxSize(), contentPadding = PageEnd) {
        item(key = "header") { CompactHeader(actions.back) }
        item(key = "hero") {
            AlbumHero(
                album = album,
                songs = album.totalTracks ?: state.tracks.size.takeIf { !page.loading && it > 0 },
                loading = page.loading,
                canAdd = state.tracks.isNotEmpty(),
                added = !page.loading && added.hasAll(state.tracks),
                onAdd = { actions.addTracks(state.tracks, album.name.orEmpty()) },
            )
        }
        item(key = "space") { Spacer(Modifier.height(20.dp)) }
        if (pulse != null) {
            waitingRows(pulse, numbered = true, covers = false)
        } else if (state.tracks.isEmpty()) {
            item(key = "empty") {
                RetryCard(
                    title = "The songs didn't load",
                    text = "Spotify didn't send this album's songs. Give it a moment and try again.",
                    onRetry = { actions.openAlbum(album) },
                    top = 0.dp,
                )
            }
        } else {
            trackRows("album", state.tracks, added, actions, covers = false, knownArtists = album.artists.names())
        }
    }
}

// ─── Header and search ───────────────────────────────────────────────────────────────────────

/** Back alone: the page's own card carries the name. */
@Composable
private fun CompactHeader(onBack: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = Redesign.Gutter, top = 8.dp, end = Redesign.Gutter, bottom = 12.dp)
    ) {
        RedesignHeaderButton(
            icon = rememberVectorPainter(Icons.AutoMirrored.Rounded.ArrowBack),
            contentDescription = stringResource(R.string.common_back),
            onClick = onBack,
            containerColor = scheme.surfaceContainerHigh,
            contentColor = scheme.onSurface,
        )
    }
}

@Composable
private fun SearchField(text: String, onTextChange: (String) -> Unit, searching: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val style = remember(scheme.onSurface) { RedesignType.RowTitle.copy(color = scheme.onSurface) }
    val cursor = remember(scheme.primary) { SolidColor(scheme.primary) }
    BasicTextField(
        value = text,
        onValueChange = onTextChange,
        modifier = modifier.fillMaxWidth().clip(CircleShape).background(scheme.surfaceContainerHigh),
        singleLine = true,
        textStyle = style,
        cursorBrush = cursor,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        // The search already ran while typing; the key only makes room for the results.
        keyboardActions = KeyboardActions(onSearch = {
            keyboard?.hide()
            focus.clearFocus()
        }),
        decorationBox = { field ->
            Row(
                modifier = Modifier.heightIn(min = 56.dp).padding(start = 18.dp, end = if (text.isEmpty()) 18.dp else 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                    if (searching) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) {
                        Text(
                            "Songs, artists, albums",
                            style = RedesignType.RowTitle.copy(fontWeight = FontWeight.Normal),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
                if (text.isNotEmpty()) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { onTextChange("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.common_clear_search),
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        },
    )
}

/** The listener's own drag, not a scroll the list does by itself (it brings the focused field into view). */
@Composable
private fun HideKeyboardOnDrag(listState: LazyListState) {
    val keyboard = LocalSoftwareKeyboardController.current
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) keyboard?.hide() }
}

// ─── Heroes ──────────────────────────────────────────────────────────────────────────────────

@Composable
private fun ArtistHero(artist: SpotifyArtistFull) {
    val scheme = MaterialTheme.colorScheme
    val picture = artist.images.largestImageUrl()
    val genres = artist.genres.orEmpty().filter { it.isNotBlank() }.take(2)
    Box(
        Modifier
            .padding(horizontal = Redesign.Gutter)
            .fillMaxWidth()
            .clip(CardShape)
            .background(scheme.tertiaryContainer)
    ) {
        Decoration(BadgeShape.Clover4, size = 240.dp, x = 64.dp, y = (-52).dp, color = scheme.tertiary)
        Decoration(BadgeShape.SoftBurst, size = 64.dp, x = (-28).dp, y = 140.dp, color = scheme.primary)
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            RedesignCover(
                url = picture,
                size = 184.dp,
                shape = BadgeShape.Cookie9.toComposeShape(),
                fallback = Icons.Rounded.Person,
                containerColor = if (picture == null) scheme.onTertiaryContainer else scheme.surfaceContainerHighest,
                contentColor = if (picture == null) scheme.tertiaryContainer else scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(18.dp))
            FlexFitText(
                text = artist.name ?: "Artist",
                style = ArtistNameBase,
                color = flexColor(scheme.onTertiaryContainer),
                modifier = Modifier.fillMaxWidth().semantics { heading() },
                spec = HeroNameSpec,
                policy = HeroNamePolicy,
            )
            if (genres.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    genres.joinToString(" · ").replaceFirstChar { it.uppercase() },
                    style = RedesignType.Label,
                    color = scheme.onTertiaryContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AlbumHero(
    album: SpotifyAlbumFull,
    songs: Int?,
    loading: Boolean,
    canAdd: Boolean,
    added: Boolean,
    onAdd: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val cover = album.images.largestImageUrl()
    val artists = album.artists.names()
    val facts = listOfNotNull(
        album.year,
        songs?.let { pluralStringResource(R.plurals.mix_song_count, it, it) },
    ).joinToString(" · ")
    Box(
        Modifier
            .padding(horizontal = Redesign.Gutter)
            .fillMaxWidth()
            .clip(CardShape)
            .background(scheme.primaryContainer)
    ) {
        Decoration(BadgeShape.Flower, size = 216.dp, x = 56.dp, y = (-44).dp, color = scheme.primary)
        Decoration(BadgeShape.Cookie6, size = 56.dp, x = (-120).dp, y = 96.dp, color = scheme.tertiary)
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            RedesignCover(
                url = cover,
                size = 160.dp,
                shape = AlbumRowShape,
                fallback = Icons.Rounded.Album,
                containerColor = if (cover == null) scheme.onPrimaryContainer else scheme.surfaceContainerHighest,
                contentColor = if (cover == null) scheme.primaryContainer else scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            FlexFitText(
                text = album.name ?: "Album",
                style = AlbumNameBase,
                color = flexColor(scheme.onPrimaryContainer),
                modifier = Modifier.fillMaxWidth().semantics { heading() },
                spec = HeroNameSpec,
                policy = HeroNamePolicy,
            )
            if (artists.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(artists, style = RedesignType.RowTitle, color = scheme.onPrimaryContainer, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (facts.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(facts, style = BodyText, color = scheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(18.dp))
            RedesignActionButton(
                label = if (added) "Album added to library" else "Add album to library",
                onClick = onAdd,
                modifier = Modifier.fillMaxWidth(),
                icon = if (added) Icons.Rounded.LibraryAddCheck else Icons.Rounded.LibraryAdd,
                enabled = loading || canAdd,
                busy = loading,
            )
        }
    }
}

/** A flat shape hung on a card's top end corner and cut by it. */
@Composable
private fun BoxScope.Decoration(shape: BadgeShape, size: Dp, x: Dp, y: Dp, color: Color) {
    Box(Modifier.align(Alignment.TopEnd).offset(x = x, y = y).size(size).clip(shape.toComposeShape()).background(color))
}

// ─── Artists and albums ──────────────────────────────────────────────────────────────────────

@Composable
private fun ArtistRow(artists: List<SpotifyArtistFull>, onOpen: (SpotifyArtistFull) -> Unit) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = Redesign.Gutter),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(artists, key = { i, artist -> "$i-${artist.id}" }, contentType = { _, _ -> "artist" }) { i, artist ->
            Column(
                modifier = Modifier
                    .width(112.dp)
                    .clip(ArtistClip)
                    .clickable(role = Role.Button) { onOpen(artist) }
                    .padding(bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RedesignCover(
                    url = artist.images.largestImageUrl(),
                    size = 112.dp,
                    shape = PictureShapes[i % PictureShapes.size].toComposeShape(),
                    fallback = Icons.Rounded.Person,
                )
                Text(
                    artist.name ?: "Artist",
                    style = RedesignType.Label,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun AlbumRow(albums: List<SpotifyAlbumFull>, onOpen: (SpotifyAlbumFull) -> Unit) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = Redesign.Gutter),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(albums, key = { i, album -> "$i-${album.id}" }, contentType = { _, _ -> "album" }) { _, album ->
            AlbumTile(
                album = album,
                coverShape = AlbumRowShape,
                bounds = AlbumRowClip,
                titleStyle = RedesignType.Label,
                artists = album.artists.names(),
                onClick = { onOpen(album) },
                modifier = Modifier.width(140.dp),
            )
        }
    }
}

/** One row of the artist page's grid; an odd last album keeps its half. */
@Composable
private fun AlbumPair(albums: List<SpotifyAlbumFull>, onOpen: (SpotifyAlbumFull) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = Redesign.Gutter),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        albums.forEach { album ->
            AlbumTile(
                album = album,
                coverShape = CardShape,
                bounds = AlbumGridClip,
                titleStyle = RedesignType.RowTitle,
                // The page is one artist's: only the year and the kind tell its albums apart.
                artists = "",
                onClick = { onOpen(album) },
                modifier = Modifier.weight(1f),
            )
        }
        if (albums.size == 1) Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun AlbumTile(
    album: SpotifyAlbumFull,
    coverShape: Shape,
    bounds: Shape,
    titleStyle: TextStyle,
    artists: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier.clip(bounds).clickable(role = Role.Button, onClick = onClick).padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // The tile's width decides the cover's size; the number below only sizes the stand-in icon.
        RedesignCover(
            url = album.images.largestImageUrl(),
            size = 140.dp,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            shape = coverShape,
            fallback = Icons.Rounded.Album,
            containerColor = scheme.surfaceContainerHigh,
        )
        Column(Modifier.padding(horizontal = 2.dp)) {
            Text(album.name ?: "Album", style = titleStyle, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (artists.isNotEmpty()) {
                Text(artists, style = RedesignType.RowSubtitle, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val facts = album.yearAndType
            if (facts.isNotEmpty()) {
                Text(facts, style = RedesignType.RowSubtitle, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ─── Songs ───────────────────────────────────────────────────────────────────────────────────

/** A list of songs' title with "Add all"; on a narrow phone or with big text the button goes under it. Null = nothing to add yet. */
@Composable
private fun SongsHeader(wide: String, accent: String, allAdded: Boolean, onAddAll: (() -> Unit)?) {
    FlowRow(
        modifier = SectionSpace.fillMaxWidth().padding(horizontal = Redesign.Gutter),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        // The cut of HomeSectionHeader, which would take the whole line.
        TwoToneTitle(wide = wide, accent = accent, fontSize = 22f, lineHeight = 26f, letterSpacing = -0.3f, weight = 650f)
        RedesignActionButton(
            label = if (allAdded) "All added" else "Add all",
            onClick = onAddAll ?: {},
            icon = if (allAdded) Icons.Rounded.LibraryAddCheck else Icons.Rounded.LibraryAdd,
            tone = ActionTone.Tonal,
            enabled = onAddAll != null,
        )
    }
}

/** [ranking]: the order means something, so the first number stands out. [knownArtists]: said above the list already. */
private fun LazyListScope.trackRows(
    list: String,
    tracks: List<SpotifyTrack>,
    added: Set<String>,
    actions: BrowseActions,
    numbered: Boolean = true,
    ranking: Boolean = false,
    covers: Boolean = true,
    knownArtists: String? = null,
) {
    val figures = tracks.size.toString().length
    itemsIndexed(tracks, key = { i, track -> "$list-$i-${track.id}" }, contentType = { _, _ -> "track" }) { i, track ->
        TrackRow(
            track = track,
            index = i,
            count = tracks.size,
            figures = if (numbered) figures else 0,
            first = ranking && i == 0,
            cover = covers,
            artists = track.artists.names().takeIf { it != knownArtists }.orEmpty(),
            // An album page has no covers, which leaves room for the length.
            length = track.durationMs?.takeIf { !covers && it > 0 }?.let(::trackLength),
            added = track.id in added,
            onAdd = { actions.addTracks(listOf(track), track.name.orEmpty()) },
            modifier = Modifier.animateItem(fadeInSpec = tween(200), placementSpec = null, fadeOutSpec = null),
        )
    }
}

@Composable
private fun TrackRow(
    track: SpotifyTrack,
    index: Int,
    count: Int,
    figures: Int,
    first: Boolean,
    cover: Boolean,
    artists: String,
    length: String?,
    added: Boolean,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = track.name.orEmpty()
    RedesignGroupedRow(
        title = name,
        subtitle = artists,
        value = length,
        shape = groupedRowShape(index, count),
        modifier = modifier
            .padding(start = Redesign.Gutter, top = if (index == 0) 0.dp else Redesign.GroupGap, end = Redesign.Gutter)
            .fillMaxWidth()
            // Read as one line (number, title, artist); the button stays its own stop.
            .semantics(mergeDescendants = true) {},
        leading = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (figures > 0) TrackNumber(index + 1, figures, first)
                if (cover) RedesignCover(url = track.album?.images.largestImageUrl(), size = 48.dp)
            }
        },
        trailing = { AddButton(name = name, added = added, onClick = onAdd) },
        minHeight = if (cover) 64.dp else 60.dp,
        // A list of songs keeps its rhythm; large text gets a second line, there one line is two words.
        subtitleMaxLines = if (LocalDensity.current.fontScale > 1.3f) 2 else 1,
    )
}

@Composable
private fun TrackNumber(number: Int, figures: Int, first: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = number.toString(),
        style = flexStyle(NumberBase, NumberSpec),
        color = if (first) scheme.primary else scheme.onSurfaceVariant,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
        modifier = Modifier.width(numberWidth(figures)),
    )
}

/** Grows with the listener's text size, so two figures never touch the cover. */
@Composable
private fun numberWidth(figures: Int): Dp = with(LocalDensity.current) { (FIGURE_WIDTH_SP * figures).sp.toDp() }

@Composable
private fun AddButton(name: String, added: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    // 0 = the plus on its circle, 1 = the check. Read in the layers only.
    val done = animateFloatAsState(if (added) 1f else 0f, tween(200), label = "added")
    val description = if (added) "$name added to library" else "Add $name to library"
    Box(
        modifier = Modifier
            .springyPress(interaction)
            .size(48.dp)
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = ripple(), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .graphicsLayer { alpha = 1f - done.value }
                .clip(CircleShape)
                .background(scheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, tint = scheme.onSecondaryContainer, modifier = Modifier.size(22.dp))
        }
        Icon(
            Icons.Rounded.Check,
            contentDescription = null,
            tint = scheme.primary,
            modifier = Modifier
                .size(26.dp)
                .graphicsLayer {
                    val t = done.value
                    alpha = t
                    scaleX = 0.6f + 0.4f * t
                    scaleY = 0.6f + 0.4f * t
                },
        )
    }
}

// ─── States ──────────────────────────────────────────────────────────────────────────────────

private enum class Mood { Primary, Secondary, Tertiary, Quiet }

@Immutable
private data class StateColors(
    val container: Color,
    val title: Color,
    val text: Color,
    val shape: Color,
    val badge: Color,
    val onBadge: Color,
    val action: Color,
    val onAction: Color,
)

@Composable
private fun stateColors(mood: Mood): StateColors {
    val s = MaterialTheme.colorScheme
    return when (mood) {
        Mood.Primary -> StateColors(
            container = s.primaryContainer, title = s.onPrimaryContainer, text = s.onPrimaryContainer, shape = s.primary,
            badge = s.onPrimaryContainer, onBadge = s.primaryContainer, action = s.primary, onAction = s.onPrimary,
        )
        Mood.Secondary -> StateColors(
            container = s.secondaryContainer, title = s.onSecondaryContainer, text = s.onSecondaryContainer, shape = s.secondary,
            badge = s.onSecondaryContainer, onBadge = s.secondaryContainer, action = s.secondary, onAction = s.onSecondary,
        )
        Mood.Tertiary -> StateColors(
            container = s.tertiaryContainer, title = s.onTertiaryContainer, text = s.onTertiaryContainer, shape = s.tertiary,
            badge = s.onTertiaryContainer, onBadge = s.tertiaryContainer, action = s.tertiary, onAction = s.onTertiary,
        )
        // Under a hero, which is the loud card already.
        Mood.Quiet -> StateColors(
            container = s.surfaceContainer, title = s.onSurface, text = s.onSurfaceVariant, shape = s.surfaceContainerHighest,
            badge = s.secondaryContainer, onBadge = s.onSecondaryContainer, action = s.secondaryContainer, onAction = s.onSecondaryContainer,
        )
    }
}

/** Says why there is nothing here and what to do about it. */
@Composable
private fun StateCard(
    mood: Mood,
    icon: ImageVector,
    badge: BadgeShape,
    decoration: BadgeShape,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    top: Dp = 24.dp,
    actions: (@Composable RowScope.(StateColors) -> Unit)? = null,
) {
    val colors = stateColors(mood)
    Box(
        modifier
            .padding(start = Redesign.Gutter, top = top, end = Redesign.Gutter)
            .fillMaxWidth()
            .clip(CardShape)
            .background(colors.container)
    ) {
        Decoration(decoration, size = 150.dp, x = 36.dp, y = (-64).dp, color = colors.shape)
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            ShapeBadge(
                icon = rememberVectorPainter(icon),
                shape = badge,
                containerColor = colors.badge,
                iconTint = colors.onBadge,
                size = 56.dp,
                iconSize = 28.dp,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                title,
                style = flexStyle(StateTitleBase, StateTitleSpec),
                color = colors.title,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(6.dp))
            Text(text, style = BodyText, color = colors.text)
            if (actions != null) {
                Spacer(Modifier.height(18.dp))
                // One height for a pair, also when one label takes two lines.
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Redesign.GroupGap)) {
                    actions(colors)
                }
            }
        }
    }
}

/** An artist or album whose lists came back empty: that is Spotify not answering far more often than a page without music. */
@Composable
private fun RetryCard(title: String, text: String, onRetry: () -> Unit, top: Dp = 20.dp) {
    StateCard(
        mood = Mood.Quiet,
        icon = Icons.Rounded.MusicOff,
        badge = BadgeShape.Cookie6,
        decoration = BadgeShape.SoftBurst,
        title = title,
        text = text,
        top = top,
    ) { colors ->
        RedesignActionButton(
            label = "Try again",
            onClick = onRetry,
            containerColor = colors.action,
            contentColor = colors.onAction,
        )
    }
}

// ─── Waiting ─────────────────────────────────────────────────────────────────────────────────

/** A slow breath for the stand-ins; only exists while something is on its way. */
@Composable
private fun rememberPulse(): State<Float> = rememberInfiniteTransition(label = "waiting").animateFloat(
    initialValue = 1f,
    targetValue = 0.5f,
    animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
    label = "waitingAlpha",
)

private fun Modifier.breathing(pulse: State<Float>): Modifier = graphicsLayer { alpha = pulse.value }

@Composable
private fun WaitingArtists(pulse: State<Float>) {
    val scheme = MaterialTheme.colorScheme
    LazyRow(
        modifier = Modifier.fillMaxWidth().breathing(pulse),
        contentPadding = PaddingValues(horizontal = Redesign.Gutter),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        userScrollEnabled = false,
    ) {
        items(count = PictureShapes.size) { i ->
            Column(Modifier.width(112.dp).padding(bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(112.dp).clip(PictureShapes[i].toComposeShape()).background(scheme.surfaceContainerHigh))
                Spacer(Modifier.height(12.dp))
                Box(Modifier.size(width = 72.dp, height = 12.dp).clip(BarShape).background(scheme.surfaceContainerHigh))
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun WaitingAlbumRow(pulse: State<Float>) {
    LazyRow(
        modifier = Modifier.fillMaxWidth().breathing(pulse),
        contentPadding = PaddingValues(horizontal = Redesign.Gutter),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        userScrollEnabled = false,
    ) {
        items(count = 4) { WaitingAlbum(AlbumRowShape, textHeight = 68.dp, modifier = Modifier.width(140.dp)) }
    }
}

@Composable
private fun WaitingAlbumPair(pulse: State<Float>) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Redesign.Gutter).breathing(pulse),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(2) { WaitingAlbum(CardShape, textHeight = 52.dp, modifier = Modifier.weight(1f)) }
    }
}

/** [textHeight]: what an [AlbumTile]'s words take under its cover, so nothing below moves when they arrive. */
@Composable
private fun WaitingAlbum(shape: Shape, textHeight: Dp, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(modifier) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape).background(color))
        Column(Modifier.height(textHeight).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth(0.75f).height(12.dp).clip(BarShape).background(color))
            Box(Modifier.fillMaxWidth(0.45f).height(10.dp).clip(BarShape).background(color))
        }
    }
}

private fun LazyListScope.waitingRows(pulse: State<Float>, numbered: Boolean, covers: Boolean) {
    items(count = WAITING_ROWS, key = { "waiting-$it" }, contentType = { "waiting" }) { i -> WaitingRow(i, pulse, numbered, covers) }
}

/** A [TrackRow] without its song: the same row, the same places. */
@Composable
private fun WaitingRow(index: Int, pulse: State<Float>, numbered: Boolean, covers: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val block = scheme.surfaceContainerHighest
    Row(
        modifier = Modifier
            .padding(start = Redesign.Gutter, top = if (index == 0) 0.dp else Redesign.GroupGap, end = Redesign.Gutter)
            .fillMaxWidth()
            .heightIn(min = if (covers) 64.dp else 60.dp)
            .clip(groupedRowShape(index, WAITING_ROWS))
            .background(scheme.surfaceContainer)
            // Said once, not for every row.
            .then(if (index == 0) Modifier.semantics { contentDescription = "Loading songs" } else Modifier)
            .padding(start = 12.dp, end = 16.dp)
            .breathing(pulse),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (numbered) {
            Box(Modifier.width(numberWidth(2)), contentAlignment = Alignment.Center) {
                Box(Modifier.size(width = 12.dp, height = 16.dp).clip(BarShape).background(block))
            }
            Spacer(Modifier.width(if (covers) 12.dp else 14.dp))
        }
        if (covers) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(block))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth(WaitingTitles[index % WaitingTitles.size]).height(12.dp).clip(BarShape).background(block))
            Box(Modifier.fillMaxWidth(WaitingTitles[index % WaitingTitles.size] * 0.6f).height(10.dp).clip(BarShape).background(block))
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(40.dp).clip(CircleShape).background(block))
    }
}

/** How much of the line the stand-in titles take, in turn. */
private val WaitingTitles = listOf(0.72f, 0.5f, 0.84f, 0.6f)
