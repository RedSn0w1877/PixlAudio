package com.theveloper.pixelplay.presentation.screens.home

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.recommendation.HomeMusicSection
import com.theveloper.pixelplay.presentation.components.newlook.CoverTile
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PictureTile
import com.theveloper.pixelplay.presentation.components.newlook.SongCover
import com.theveloper.pixelplay.presentation.components.newlook.TileGap
import com.theveloper.pixelplay.presentation.components.newlook.emptyPlace
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverBox
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.PushRowMath
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress
import com.theveloper.pixelplay.presentation.viewmodel.HomeShelfUi
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.ui.theme.QuantizedCornerShapeCache
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.coroutines.delay

/** From the end of one part of the page to the name of the next, and from that to what it holds. */
internal val PartGap = 27.dp
internal val FirstPartGap = 25.dp
internal val HeadHeight = 40.dp
internal val HeadGap = 11.dp

private val SmallTileHeight = 64.dp
private val SmallTileShape = RoundedCornerShape(20.dp)
private val SmallCoverShape = RoundedCornerShape(12.dp)
private val CardShape = RoundedCornerShape(20.dp)
internal val CardWidth = 150.dp

/** Most of Home is read sooner than this. Empty places would only flash. */
private const val READING_WAIT_MS = 200L

/** How a page is laid out in this window, the sides with a cutout included. */
@Immutable
internal data class HomeWidths(val start: Dp, val end: Dp, val columns: Int, val tile: Dp) {
    val sides = PaddingValues(start = start, end = end)
}

/**
 * The name of a part of the page, and an arrow to all of it.
 *
 * @param gap to what is above it.
 * @param onArrow null when there is no more than what is shown.
 * @param open null when the arrow leads to a page. Else the rest comes up right here, and this says whether
 *   it has: the arrow then points down.
 */
@Composable
internal fun PartHead(
    name: String,
    colors: PageColors,
    widths: HomeWidths,
    modifier: Modifier = Modifier,
    onArrow: (() -> Unit)? = null,
    open: Boolean? = null,
    gap: Dp = PartGap,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(widths.sides)
            .padding(top = gap, bottom = HeadGap)
            .heightIn(min = HeadHeight),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = name,
            style = PageText.section(),
            color = colors.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // Other languages need more room, and the arrow keeps its size.
            autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 24.sp, stepSize = 1.sp),
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (onArrow != null) ArrowButton(name, onArrow, open, colors)
    }
}

@Composable
private fun ArrowButton(of: String, onClick: () -> Unit, open: Boolean?, colors: PageColors) {
    val press = rememberButtonPress()
    val corners = remember { QuantizedCornerShapeCache() }
    val turn = animateFloatAsState(if (open == true) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "arrow")
    PressButton(
        press = press,
        onClick = onClick,
        container = { colors.topButton() },
        contentColor = colors.onBox,
        shape = { corners.get(PushRowMath.mix(HeadHeight.value / 2f, 10f, press.amount).coerceAtLeast(0f).dp) },
        name = stringResource(if (open == true) R.string.home_show_less_of else R.string.home_see_all_of, of),
        // The finger gets 48 dp of it all the same.
        modifier = Modifier.size(HeadHeight),
    ) {
        Icon(
            painter = movingIcon(R.drawable.symbol_arrow_forward_24),
            tint = colors.onBox,
            contentDescription = null,
            modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = 90f * turn.value },
        )
    }
}

/** A word across the page, on its second fill, or on the main colour when it is the one thing to do. */
@Composable
internal fun BigButton(
    text: String,
    onClick: () -> Unit,
    colors: PageColors,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    strong: Boolean = false,
) {
    val press = rememberButtonPress()
    val corners = remember { QuantizedCornerShapeCache() }
    val ink = if (strong) colors.onAccent else colors.onBox
    PressButton(
        press = press,
        onClick = onClick,
        container = { if (strong) colors.accent() else colors.box() },
        contentColor = ink,
        shape = { corners.get(PushRowMath.mix(if (strong) 32f else 28f, PushRowMath.PRESSED_CORNER, press.amount).coerceAtLeast(0f).dp) },
        modifier = modifier,
    ) {
        Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            if (icon != null) Icon(movingIcon(icon), tint = ink, contentDescription = null, modifier = Modifier.size(24.dp))
            BasicText(
                text = text,
                style = if (strong) PageText.PlayingTitle else PageText.RowTitle,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = if (strong) 18.sp else 16.sp, stepSize = 1.sp),
            )
        }
    }
}

// ---- Jump back in

/** Whether reading takes so long that something should be seen in its place. */
@Composable
internal fun isReadingLate(): Boolean {
    val late by produceState(false) {
        delay(READING_WAIT_MS)
        value = true
    }
    return late
}

/** What was played from last, as small tiles. Their places are kept while they are read, and seen once that [isLate]. */
@Composable
internal fun Places(places: ImmutableList<HomePlace>?, isLate: Boolean, widths: HomeWidths, colors: PageColors, ask: (HomeAsk) -> Unit, modifier: Modifier = Modifier) {
    // Two beside each other leave too little of a name that is written large.
    val columns = if (LocalDensity.current.fontScale > LARGE_TEXT) widths.columns / 2 else widths.columns
    Column(modifier.fillMaxWidth().padding(widths.sides), verticalArrangement = Arrangement.spacedBy(TileGap)) {
        if (places == null) {
            EmptyPlaces(columns, isLate, colors)
            return@Column
        }
        for (first in places.indices step columns) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TileGap)) {
                for (i in first until first + columns) {
                    val place = places.getOrNull(i)
                    if (place == null) Spacer(Modifier.weight(1f))
                    else SmallTile(place.title, place.coverUri, { ask(HomeAsk.OpenPlace(place.key)) }, colors, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun EmptyPlaces(columns: Int, isLate: Boolean, colors: PageColors) {
    repeat((PLACES + columns - 1) / columns) {
        Row(Modifier.fillMaxWidth().height(SmallTileHeight), horizontalArrangement = Arrangement.spacedBy(TileGap)) {
            if (isLate) repeat(columns) { Spacer(Modifier.weight(1f).height(SmallTileHeight).emptyPlace(SmallTileShape, colors)) }
        }
    }
}

internal const val PLACES = 6
private const val LARGE_TEXT = 1.35f

/** A small cover and a name on the page's second fill. */
@Composable
internal fun SmallTile(title: String, coverUri: String?, onClick: () -> Unit, colors: PageColors, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .smallTile(colors, onClick)
            .padding(start = 8.dp, end = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SongCover(coverUri, 48.dp, SmallCoverShape, chosen = null, colors = colors)
        BasicText(title, Modifier.weight(1f), style = PageText.SmallTitle, color = colors.onBox, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Something the listener has to know or do now: one calm row in the same look, above everything else. */
@Composable
internal fun NoticeTile(@DrawableRes icon: Int, title: String, text: String, onClick: () -> Unit, colors: PageColors, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .smallTile(colors, onClick)
            .padding(start = 8.dp, top = 10.dp, end = 16.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp), Alignment.Center) {
            Icon(movingIcon(icon), tint = colors.onBox, contentDescription = null, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f)) {
            BasicText(title, style = PageText.RowTitle, color = colors.onBox, maxLines = 2, overflow = TextOverflow.Ellipsis)
            BasicText(text, style = PageText.RowSecond, color = colors.onBox, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Icon(movingIcon(R.drawable.symbol_arrow_forward_24), tint = colors.onBox, contentDescription = null, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Modifier.smallTile(colors: PageColors, onClick: () -> Unit): Modifier = this
    .heightIn(min = SmallTileHeight)
    .clip(SmallTileShape)
    .drawBehind { drawRect(colors.topButton()) }
    .clickable(interactionSource = null, indication = remember(colors) { ripple(color = colors.onBox) }, role = Role.Button, onClick = onClick)

// ---- Made for you

/** One row of mixes, each in the colours of its own cover and with its name as wide as the tile. */
@Composable
internal fun MixRow(
    row: ImmutableList<HomeMixTile>,
    widths: HomeWidths,
    style: AlbumArtPaletteStyle,
    colors: PageColors,
    ask: (HomeAsk) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().padding(widths.sides), horizontalArrangement = Arrangement.spacedBy(TileGap)) {
        for (tile in row) MixTile(tile, widths.tile, style, colors, ask, Modifier.weight(1f))
        repeat(widths.columns - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun MixTile(tile: HomeMixTile, width: Dp, style: AlbumArtPaletteStyle, colors: PageColors, ask: (HomeAsk) -> Unit, modifier: Modifier = Modifier) {
    PictureTile(
        name = tile.title,
        pictureUri = tile.coverUri,
        box = rememberCoverBox(tile.coverUri, style, colors.dark),
        colors = colors,
        onClick = { ask(HomeAsk.OpenTile(tile)) },
        modifier = modifier,
        stretched = (width - 28.dp).coerceAtLeast(0.dp),
        busy = tile.busy,
        glyph = { ink -> Icon(movingIcon(R.drawable.symbol_library_music_24), tint = ink, contentDescription = null, modifier = Modifier.size(40.dp)) },
    )
}

// ---- Rows that go sideways

/** A row that goes sideways gets three of its cards ready before it is scrolled into sight. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberCardsState(): LazyListState {
    val ahead = remember { LazyListPrefetchStrategy(nestedPrefetchItemCount = 3) }
    return rememberLazyListState(prefetchStrategy = ahead)
}

/**
 * The songs of a shelf, one beside the other.
 *
 * @param why whether each song says why it is there.
 * @param onSeen they were on the screen for a second.
 */
@Composable
internal fun SongCards(
    songs: ImmutableList<Song>,
    playing: String?,
    widths: HomeWidths,
    colors: PageColors,
    onPlay: (Song) -> Unit,
    modifier: Modifier = Modifier,
    why: ImmutableMap<String, String>? = null,
    onSeen: (() -> Unit)? = null,
) {
    LazyRow(
        state = rememberCardsState(),
        modifier = modifier
            .fillMaxWidth()
            .then(if (onSeen == null) Modifier else Modifier.onVisibilityChanged(minDurationMs = SEEN_MS, minFractionVisible = 0.5f) { if (it) onSeen() }),
        contentPadding = widths.sides,
        horizontalArrangement = Arrangement.spacedBy(TileGap),
    ) {
        items(songs, key = { it.id }, contentType = { "song" }) { song ->
            SongCard(song, song.id == playing, colors, { onPlay(song) }, if (why == null) null else why[song.id].orEmpty())
        }
    }
}

private const val SEEN_MS = 1_000L

@Composable
private fun SongCard(song: Song, isPlaying: Boolean, colors: PageColors, onClick: () -> Unit, why: String?) {
    CoverTile(
        title = song.title,
        second = song.displayArtist,
        coverUri = song.albumArtUriString?.takeIf { it.isNotBlank() },
        colors = colors,
        onClick = onClick,
        shape = CardShape,
        missing = R.drawable.symbol_music_note_24,
        textSide = 0.dp,
        textTop = 10.dp,
        titleInk = if (isPlaying) colors.accentText else colors.title,
        under = if (why == null) null else {
            // Two lines in any case, or the cards of a row would not be equally high.
            { BasicText(why, Modifier.padding(top = 2.dp), style = PageText.RowSmall, color = colors.accentText, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        },
        modifier = Modifier.width(CardWidth),
    )
}

/** Genres and moods of the listener's own music, each one tap from a station. */
@Composable
internal fun StationCards(stations: HomeShelfUi.Stations, widths: HomeWidths, colors: PageColors, ask: (HomeAsk) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(
        state = rememberCardsState(),
        modifier = modifier
            .fillMaxWidth()
            .onVisibilityChanged(minDurationMs = SEEN_MS, minFractionVisible = 0.5f) { if (it) ask(HomeAsk.Saw(stations.id)) },
        contentPadding = widths.sides,
        horizontalArrangement = Arrangement.spacedBy(TileGap),
    ) {
        items(stations.cards, key = { "${it.kind}:${it.atlasId}" }, contentType = { "station" }) { card ->
            CoverTile(
                title = card.name,
                second = stringResource(R.string.home_songs_count, card.count),
                coverUri = card.covers.firstOrNull(),
                colors = colors,
                onClick = { ask(HomeAsk.Station(card)) },
                shape = CardShape,
                missing = R.drawable.symbol_radio_24,
                textSide = 0.dp,
                textTop = 10.dp,
                modifier = Modifier.width(CardWidth),
            )
        }
    }
}

/** What else is new: another shelf of songs, or the mixes with nothing but new music. */
@Composable
internal fun MoreFresh(
    shelf: HomeShelfUi,
    playing: String?,
    widths: HomeWidths,
    style: AlbumArtPaletteStyle,
    colors: PageColors,
    ask: (HomeAsk) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (shelf) {
            is HomeShelfUi.Tracks -> {
                ShelfName(shelf.section.title, widths, colors)
                ShelfSongs(shelf.section, playing, widths, colors, ask)
            }
            is HomeShelfUi.Mixes -> {
                ShelfName(shelf.title, widths, colors)
                LazyRow(state = rememberCardsState(), contentPadding = widths.sides, horizontalArrangement = Arrangement.spacedBy(TileGap)) {
                    items(shelf.cards, key = { it.mixId }, contentType = { "mix" }) { card ->
                        MixTile(HomeMixTile(card.mixId, card.title, card.covers.firstOrNull()), widths.tile, style, colors, ask, Modifier.width(widths.tile))
                    }
                }
            }
            is HomeShelfUi.Stations -> {
                ShelfName(shelf.title, widths, colors)
                StationCards(shelf, widths, colors, ask)
            }
        }
    }
}

@Composable
private fun ShelfName(name: String, widths: HomeWidths, colors: PageColors) {
    BasicText(name, Modifier.padding(widths.sides).semantics { heading() }, style = PageText.PlayingTitle, color = colors.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** The songs of [shelf] with the reason for each, when it has any. */
@Composable
internal fun ShelfSongs(shelf: HomeMusicSection, playing: String?, widths: HomeWidths, colors: PageColors, ask: (HomeAsk) -> Unit, modifier: Modifier = Modifier) {
    SongCards(
        songs = shelf.songs,
        playing = playing,
        widths = widths,
        colors = colors,
        onPlay = { ask(HomeAsk.PlaySong(shelf, it)) },
        modifier = modifier,
        why = shelf.reasons.takeIf { it.isNotEmpty() },
        onSeen = { ask(HomeAsk.Saw(shelf.id)) },
    )
}
