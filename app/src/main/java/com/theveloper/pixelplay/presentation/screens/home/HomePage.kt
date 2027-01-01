package com.theveloper.pixelplay.presentation.screens.home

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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.CoverPage
import com.theveloper.pixelplay.presentation.components.newlook.PageEdgesOverBars
import com.theveloper.pixelplay.presentation.components.newlook.PageGroundFill
import com.theveloper.pixelplay.presentation.components.newlook.PageTopFade
import com.theveloper.pixelplay.presentation.components.newlook.TileGap
import com.theveloper.pixelplay.presentation.components.newlook.listBottom
import com.theveloper.pixelplay.presentation.components.newlook.rememberHeadShape
import com.theveloper.pixelplay.presentation.screens.songs.FadeUnderClock
import com.theveloper.pixelplay.presentation.screens.songs.SongsHeadMath
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.screens.songs.StatusBarIcons
import com.theveloper.pixelplay.presentation.screens.songs.UnderClock
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import kotlinx.collections.immutable.toImmutableList

private const val MIXES = "mixes"
private const val FRESH = "fresh"

/**
 * Home: today's mix as the big picture, whose colours the whole page wears, then what was played from last,
 * the mixes, the friends, what is new, and a quiet list with everything else.
 *
 * It knows no ViewModel. The ground stands still while the page scrolls over it, and nothing is composed
 * for that. Each part is an item of its own and only composed when it comes near the screen or changes.
 *
 * @param ask gets every tap. Always the same object.
 * @param style how the covers' colours are made, for the tiles that wear their own.
 */
@Composable
internal fun HomePage(
    content: HomeContent,
    cover: CoverPage,
    style: AlbumArtPaletteStyle,
    listState: LazyListState,
    frame: SongsPageFrame,
    ask: (HomeAsk) -> Unit,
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
    val room = window.width / density.density - 2 * HomeHeadMath.SIDE - start.value - end.value
    val sizes = remember(shape, window, density.density, room, top, frame.mostBars) {
        HomeHeadMath.sizes(shape, window.width / density.density, window.height / density.density, room, top.value, frame.mostBars.value)
    }
    val widths = remember(room, start, end) {
        val columns = HomeHeadMath.columns(room)
        HomeWidths(HomeHeadMath.SIDE.dp + start, HomeHeadMath.SIDE.dp + end, columns, HomeHeadMath.tileWidth(room, columns).dp)
    }
    // Which parts show all they have.
    var opened by rememberSaveable { mutableStateOf(listOf<String>()) }
    val open = remember { { id: String -> opened = if (id in opened) opened - id else opened + id } }

    val firstMixes = HomeHeadMath.firstMixes(widths.columns)
    val allMixes = MIXES in opened
    val mixRows = remember(content.mixes, allMixes, widths.columns) {
        (if (allMixes) content.mixes else content.mixes.take(firstMixes)).chunked(widths.columns) { it.toImmutableList() }
    }
    val gone = remember(listState, sizes, density.density) {
        {
            if (listState.firstVisibleItemIndex > 0) 1f
            else SongsHeadMath.gone(listState.firstVisibleItemScrollOffset / density.density, sizes.cover)
        }
    }
    // White over the picture. Without one the clock lies on the page, as the greeting does.
    val hasPicture = content.mix.hasPicture
    val isLate = content.places == null && isReadingLate()
    StatusBarIcons(remember(gone, hasPicture) { if (hasPicture) gone else ({ 1f }) })

    Box(modifier.fillMaxSize()) {
        PageGroundFill(cover.ground, Modifier.fillMaxSize())
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = listBottom(frame.bars)),
        ) {
            item(key = "mix", contentType = "mix") {
                HomeHead(content.greeting, content.initial, content.mix, cover, sizes, top, start, end, ask)
            }
            if (content.wantsArtists) item(key = "artists", contentType = "notice") {
                NoticeTile(
                    icon = R.drawable.symbol_artist_24,
                    title = stringResource(R.string.pick_artists_title),
                    text = stringResource(R.string.home_artist_picker_card),
                    onClick = { ask(HomeAsk.PickArtists) },
                    colors = colors,
                    modifier = Modifier.animateItem().fillMaxWidth().padding(widths.sides).padding(top = 20.dp),
                )
            }

            val places = content.places
            if (places == null || places.isNotEmpty()) {
                item(key = "places head", contentType = "head") {
                    if (places == null && !isLate) Spacer(Modifier.height(FirstPartGap + HeadHeight + HeadGap))
                    else PartHead(stringResource(R.string.home_jump_back_in), colors, widths, Modifier.animateItem(), if (content.hasPlays) ({ ask(HomeAsk.AllPlays) }) else null, gap = if (content.wantsArtists) PartGap else FirstPartGap)
                }
                item(key = "places", contentType = "places") { Places(places, isLate, widths, colors, ask, Modifier.animateItem()) }
            }

            if (content.mixes.isNotEmpty()) {
                item(key = "mixes head", contentType = "head") {
                    PartHead(
                        name = stringResource(R.string.home_made_for_you),
                        colors = colors,
                        widths = widths,
                        modifier = Modifier.animateItem(),
                        onArrow = if (content.mixes.size > firstMixes) ({ open(MIXES) }) else null,
                        open = allMixes,
                    )
                }
                mixRows.forEachIndexed { i, row ->
                    item(key = "mix " + row.first().key, contentType = "mixes") {
                        MixRow(row, widths, style, colors, ask, Modifier.animateItem().padding(top = if (i == 0) 0.dp else TileGap))
                    }
                }
            }

            item(key = "friends head", contentType = "head") {
                PartHead(stringResource(R.string.home_friends), colors, widths, Modifier.animateItem(), { ask(HomeAsk.AllFriends) })
            }
            if (content.friends.areThere) item(key = "friends", contentType = "friends") {
                FriendsRow(content.friends, widths, style, colors, ask, Modifier.animateItem().padding(bottom = 14.dp))
            }
            item(key = "party", contentType = "party") {
                Box(Modifier.animateItem().fillMaxWidth().padding(widths.sides)) {
                    BigButton(
                        text = stringResource(R.string.home_start_party),
                        onClick = { ask(HomeAsk.Party) },
                        colors = colors,
                        icon = R.drawable.symbol_groups_filled_24,
                        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().height(56.dp),
                    )
                }
            }

            val fresh = content.fresh
            if (fresh != null) {
                val hasMore = content.moreFresh.isNotEmpty()
                item(key = "fresh head", contentType = "head") {
                    PartHead(stringResource(R.string.home_new_for_you), colors, widths, Modifier.animateItem(), if (hasMore) ({ open(FRESH) }) else null, FRESH in opened)
                }
                item(key = "fresh", contentType = "cards") {
                    SongCards(fresh.songs, content.playing, widths, colors, { ask(HomeAsk.PlaySong(fresh, it)) }, Modifier.animateItem(), onSeen = { ask(HomeAsk.Saw(fresh.id)) })
                }
                if (FRESH in opened) for (shelf in content.moreFresh) item(key = "fresh ${shelf.id}", contentType = "more fresh") {
                    MoreFresh(shelf, content.playing, widths, style, colors, ask, Modifier.animateItem())
                }
            }

            more(content, opened, open, widths, colors, ask)
        }
        PageTopFade(cover.ground, gone, solid = (top - UnderClock).coerceAtLeast(0.dp), end = top + FadeUnderClock, modifier = Modifier.fillMaxSize())
        // Only the lower end: nothing begins at the top of this page.
        PageEdgesOverBars(cover.ground, { 0 }, 0.dp, frame.bars, Modifier.fillMaxSize())
    }
}
