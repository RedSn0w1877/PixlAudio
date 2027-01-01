package com.theveloper.pixelplay.presentation.screens.artist

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.Choice
import com.theveloper.pixelplay.presentation.components.newlook.CoverPage
import com.theveloper.pixelplay.presentation.components.newlook.EmptyRow
import com.theveloper.pixelplay.presentation.components.newlook.ListSongRow
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageEdgesOverBars
import com.theveloper.pixelplay.presentation.components.newlook.PageGroundFill
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PageTopFade
import com.theveloper.pixelplay.presentation.components.newlook.PageTopGap
import com.theveloper.pixelplay.presentation.components.newlook.SongListTools
import com.theveloper.pixelplay.presentation.components.newlook.SongRowGap
import com.theveloper.pixelplay.presentation.components.newlook.listBottom
import com.theveloper.pixelplay.presentation.components.newlook.rememberHeadShape
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.screens.home.BigButton
import com.theveloper.pixelplay.presentation.screens.home.HeadHeight
import com.theveloper.pixelplay.presentation.screens.home.HomeHeadMath
import com.theveloper.pixelplay.presentation.screens.home.HomeWidths
import com.theveloper.pixelplay.presentation.screens.home.PartGap
import com.theveloper.pixelplay.presentation.screens.home.PartHead
import com.theveloper.pixelplay.presentation.screens.home.isReadingLate
import com.theveloper.pixelplay.presentation.screens.songs.FadeUnderClock
import com.theveloper.pixelplay.presentation.screens.songs.SongsBar
import com.theveloper.pixelplay.presentation.screens.songs.SongsBarLine
import com.theveloper.pixelplay.presentation.screens.songs.SongsHeadMath
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.screens.songs.StatusBarIcons
import com.theveloper.pixelplay.presentation.screens.songs.UnderClock
import com.theveloper.pixelplay.presentation.viewmodel.ArtistPageModel
import com.theveloper.pixelplay.presentation.viewmodel.ArtistParts
import java.time.LocalDate

private val TopLine = 48.dp
private const val ALBUMS = "albums"
private const val SIMILAR = "similar"
private const val ABOUT = "about"

/** So many albums are seen without the arrow. */
private const val FIRST_RELEASES = 10

/** What the songs of the page need, one object for all rows. */
internal class ArtistSongsTools(val tools: SongListTools, val playback: State<PlaybackRowState>)

/**
 * The page of an artist. The ground is made of the photo's colours and stands still while all of it scrolls.
 *
 * It knows no ViewModel. While it is found out what there is, the places of the songs and the albums are kept, so
 * nothing moves when they come. The newest release has its place only when nothing of the artist is in the library:
 * else the library's songs stand there first, and it comes in softly above them.
 *
 * @param bar songs are being chosen: it takes the place of the buttons at the top.
 * @param menu what the three dots become.
 */
@Composable
internal fun ArtistPage(
    content: ArtistContent,
    cover: CoverPage,
    choice: Choice<String>,
    bar: SongsBar?,
    songs: ArtistSongsTools,
    menu: ButtonWindow,
    listState: LazyListState,
    frame: SongsPageFrame,
    today: LocalDate,
    ask: (ArtistAsk) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = cover.colors
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val window = LocalWindowInfo.current.containerSize
    val shape = rememberHeadShape()
    val top = frame.insets.calculateTopPadding()
    val start = frame.insets.calculateStartPadding(direction)
    val end = frame.insets.calculateEndPadding(direction)
    val room = window.width / density.density - 2 * ArtistHeadMath.SIDE - start.value - end.value
    val sizes = remember(shape, window, density.density, room, top, frame.mostBars) {
        ArtistHeadMath.sizes(shape, window.width / density.density, window.height / density.density, room, top.value, frame.mostBars.value)
    }
    val widths = remember(room, start, end) {
        val columns = HomeHeadMath.columns(room)
        HomeWidths(ArtistHeadMath.SIDE.dp + start, ArtistHeadMath.SIDE.dp + end, columns, HomeHeadMath.tileWidth(room, columns).dp)
    }
    val rowSides = remember(start, end) { PaddingValues(start = PageSide + start, end = PageSide + end) }
    var opened by rememberSaveable { mutableStateOf(listOf<String>()) }
    val open = remember { { id: String -> opened = if (id in opened) opened - id else opened + id } }
    val gone = remember(listState, sizes, density.density) {
        {
            if (listState.firstVisibleItemIndex > 0) 1f
            else SongsHeadMath.gone(listState.firstVisibleItemScrollOffset / density.density, sizes.photo)
        }
    }
    StatusBarIcons(gone)
    val parts = content.parts
    val isLate = parts == null && isReadingLate()
    val faces = (((room + 10f) / (FaceWidth.value + 10f)).toInt()).coerceIn(3, 10)

    Box(modifier.fillMaxSize()) {
        PageGroundFill(cover.ground, Modifier.fillMaxSize())
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = listBottom(frame.bars))) {
            item(key = "head", contentType = "head") {
                ArtistHead(content, cover, sizes, top, start, end, showTop = bar == null, menu = menu, ask = ask)
            }
            if (parts == null) reading(content, isLate && content.isAsking, widths, rowSides, colors) else {
                val latest = parts.latest
                if (latest != null) item(key = "latest", contentType = "latest") {
                    LatestCard(latest, today, busy = content.fetching == latest.key, colors, ask, Modifier.animateItem().padding(widths.sides).padding(top = LatestGap).widthIn(max = 560.dp))
                }
                topSongs(content.name, parts, hasLatest = latest != null, widths, rowSides, choice, songs, colors, ask)
                albums(parts, ALBUMS in opened, { open(ALBUMS) }, widths, colors, ask)
                if (parts.about.isNotBlank()) {
                    item(key = "about head", contentType = "part") { PartHead(stringResource(R.string.artist_about), colors, widths, Modifier.animateItem(), below = Below) }
                    item(key = ABOUT, contentType = ABOUT) {
                        AboutCard(parts.about, ABOUT in opened, { open(ABOUT) }, colors, Modifier.animateItem().padding(widths.sides).widthIn(max = 720.dp))
                    }
                }
                if (parts.similar.isNotEmpty()) {
                    val all = SIMILAR in opened
                    item(key = "similar head", contentType = "part") {
                        PartHead(stringResource(R.string.artist_similar), colors, widths, Modifier.animateItem(), if (parts.similar.size > faces) ({ open(SIMILAR) }) else null, open = all, below = Below)
                    }
                    if (!all) item(key = SIMILAR, contentType = "faces") { FacesRow(parts.similar, widths, colors, ask, Modifier.animateItem()) }
                    else parts.similar.chunked(faces).forEachIndexed { i, row ->
                        item(key = "similar " + row[0].id, contentType = "faces row") { FacesGridRow(row, faces, widths, colors, ask, Modifier.animateItem().padding(top = if (i == 0) 0.dp else 14.dp)) }
                    }
                }
            }
        }
        // Under a line that stays, nothing of the page may show through.
        val underBar = top + PageTopGap + TopLine
        PageTopFade(
            ground = cover.ground,
            share = gone,
            solid = if (bar == null) (top - UnderClock).coerceAtLeast(0.dp) else underBar,
            end = if (bar == null) top + FadeUnderClock else underBar + 18.dp,
            modifier = Modifier.fillMaxSize(),
        )
        PageEdgesOverBars(cover.ground, { 0 }, 0.dp, frame.bars, Modifier.fillMaxSize())
        if (bar != null) SongsBarLine(bar, colors, Modifier.padding(rowSides).padding(top = top + PageTopGap))
    }
}

private fun LazyListScope.topSongs(
    name: String,
    parts: ArtistParts,
    hasLatest: Boolean,
    widths: HomeWidths,
    sides: PaddingValues,
    choice: Choice<String>,
    songs: ArtistSongsTools,
    colors: PageColors,
    ask: (ArtistAsk) -> Unit,
) {
    if (parts.top.isEmpty()) return
    item(key = "songs head", contentType = "part") { PartHead(stringResource(R.string.artist_top_songs), colors, widths, Modifier.animateItem(), gap = if (hasLatest) TopSongsGap else FirstGap, below = Below) }
    items(parts.top, key = { it.song.id }, contentType = { "song" }) { row ->
        ListSongRow(
            song = row.song,
            playback = songs.playback,
            chosen = choice.of(row.song.id),
            number = choice.numberOf(row.song.id),
            colors = colors,
            tools = songs.tools,
            second = row.line.takeIf { it.isNotEmpty() },
            title = row.title,
            modifier = Modifier.animateItem().padding(sides).padding(bottom = SongRowGap),
        )
    }
    item(key = "every song", contentType = "every song") {
        BigButton(
            text = stringResource(R.string.artist_every_song_by, name),
            onClick = { ask(ArtistAsk.EverySong) },
            colors = colors,
            icon = R.drawable.player_queue_music_24,
            modifier = Modifier.animateItem().padding(widths.sides).padding(top = 8.dp).widthIn(max = 420.dp).fillMaxWidth().height(56.dp),
        )
    }
}

/** As drawn: the newest release 24 under the buttons, and the first line of letters at 704 with it and at 592 without. */
private val LatestGap = 24.dp
private val TopSongsGap = 27.dp
private val FirstGap = 27.dp

/** Under the name of a part. A little less than on Home. */
private val Below = 9.dp

private fun LazyListScope.albums(parts: ArtistParts, all: Boolean, onArrow: () -> Unit, widths: HomeWidths, colors: PageColors, ask: (ArtistAsk) -> Unit) {
    if (parts.albums.isEmpty() && parts.smaller.isEmpty()) return
    val first = parts.albums.ifEmpty { parts.smaller }
    val rest = if (parts.albums.isEmpty()) emptyList() else parts.smaller
    item(key = "albums head", contentType = "part") {
        val name = stringResource(if (parts.albums.isEmpty()) R.string.artist_singles else R.string.artist_section_albums)
        PartHead(name, colors, widths, Modifier.animateItem(), if (first.size + rest.size > 2) onArrow else null, open = all, below = Below)
    }
    if (!all) {
        item(key = ALBUMS, contentType = "releases") { ReleaseRow(first.take(FIRST_RELEASES).toImmutable(), widths, colors, ask, Modifier.animateItem()) }
        return
    }
    first.chunked(widths.columns).forEachIndexed { i, row ->
        item(key = "album " + row[0].key, contentType = "release row") { ReleaseGridRow(row, widths, colors, ask, Modifier.animateItem().padding(top = if (i == 0) 0.dp else 14.dp)) }
    }
    if (rest.isEmpty()) return
    item(key = "singles head", contentType = "part") { PartHead(stringResource(R.string.artist_singles), colors, widths, Modifier.animateItem(), below = Below) }
    rest.chunked(widths.columns).forEachIndexed { i, row ->
        item(key = "single " + row[0].key, contentType = "release row") { ReleaseGridRow(row, widths, colors, ask, Modifier.animateItem().padding(top = if (i == 0) 0.dp else 14.dp)) }
    }
}

private fun <T> List<T>.toImmutable() = kotlinx.collections.immutable.persistentListOf<T>().addAll(this)

/** The places of what comes, seen only once it takes a moment. The names of the parts are there as soon as they will stay. */
private fun LazyListScope.reading(content: ArtistContent, isLate: Boolean, widths: HomeWidths, sides: PaddingValues, colors: PageColors) {
    val hasLatest = !content.isInLibrary
    if (hasLatest) item(key = "latest", contentType = "reading") {
        val place = Modifier.padding(widths.sides).padding(top = LatestGap).widthIn(max = 560.dp)
        if (isLate) EmptyLatest(colors, place) else Spacer(place.height(LatestHeight))
    }
    item(key = "songs head", contentType = "part") {
        if (content.isAsking) PartHead(stringResource(R.string.artist_top_songs), colors, widths, Modifier.animateItem(), gap = if (hasLatest) TopSongsGap else FirstGap, below = Below)
        else Spacer(Modifier.height(FirstGap + HeadHeight + Below))
    }
    items(ArtistPageModel.TOP_SONGS, key = { "empty $it" }, contentType = { "reading row" }) {
        Box(Modifier.padding(sides).padding(bottom = SongRowGap).height(64.dp).fillMaxWidth()) { if (isLate) EmptyRow(colors) }
    }
    item(key = "every song", contentType = "reading") { Spacer(Modifier.height(64.dp)) }
    item(key = "albums head", contentType = "part") {
        if (content.isAsking) PartHead(stringResource(R.string.artist_section_albums), colors, widths, below = Below) else Spacer(Modifier.height(PartGap + HeadHeight + Below))
    }
    item(key = ALBUMS, contentType = "reading") { Box(Modifier.height(EmptyReleaseHeight)) { if (isLate) EmptyReleases(widths, colors) } }
}
