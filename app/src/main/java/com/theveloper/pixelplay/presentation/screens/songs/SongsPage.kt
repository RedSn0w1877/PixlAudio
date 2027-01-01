package com.theveloper.pixelplay.presentation.screens.songs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.CoverPage
import com.theveloper.pixelplay.presentation.components.newlook.EmptyRow
import com.theveloper.pixelplay.presentation.components.newlook.InPlaceOfList
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.PageEdgesOverBars
import com.theveloper.pixelplay.presentation.components.newlook.PageGroundFill
import com.theveloper.pixelplay.presentation.components.newlook.PageScrollBar
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PageTopFade
import com.theveloper.pixelplay.presentation.components.newlook.PageTopGap
import com.theveloper.pixelplay.presentation.components.newlook.SongRowGap
import com.theveloper.pixelplay.presentation.components.newlook.listBottom
import com.theveloper.pixelplay.presentation.components.newlook.rememberHeadShape
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerStatusBarIcons
import kotlinx.coroutines.delay

/** The buttons at the top are this high, and so is the line that takes their place. */
private val TopLine = 48.dp

/** The rows come up out of the status bar over this length. */
internal val UnderClock = 6.dp
internal val FadeUnderClock = 46.dp

/** Most lists are read sooner than this. Empty places would only flash. */
private const val READING_WAIT_MS = 200L

private const val HEAD = "songs head"

/**
 * The page of an album, a playlist or a mix: a cover that melts into the page, the name in the player's
 * stretched letters, and the songs. The ground is made of the cover's colours and stands still while all
 * of it scrolls; the songs fade out at both ends of the page.
 *
 * It knows no ViewModel. Nothing in here is composed while it scrolls: the cover is one layer that moves,
 * the two ends are strips whose strength is read while drawing.
 *
 * @param bar what is being done with the songs: it takes the place of the buttons at the top, and stays.
 * @param frame the system bars and cutouts, the menu bar and the mini player.
 * @param buttons a [com.theveloper.pixelplay.presentation.components.newlook.PlayButtons].
 * @param listModifier for whatever listens to the scrolling.
 * @param rows the songs; or what stands there in place of them.
 */
@Composable
internal fun SongsPage(
    head: SongsHead,
    cover: CoverPage,
    listState: LazyListState,
    frame: SongsPageFrame,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    listModifier: Modifier = Modifier,
    bar: SongsBar? = null,
    topButtons: (@Composable () -> Unit)? = null,
    buttons: @Composable () -> Unit,
    rows: LazyListScope.() -> Unit,
) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val window = LocalWindowInfo.current.containerSize
    val shape = rememberHeadShape()
    val insets = frame.insets
    val bars = frame.bars
    val top = insets.calculateTopPadding()
    val start = insets.calculateStartPadding(direction)
    val end = insets.calculateEndPadding(direction)
    val sizes = remember(shape, window, density.density, start, end, top, frame.mostBars) {
        val width = window.width / density.density
        SongsHeadMath.sizes(
            shape = shape,
            width = width,
            height = window.height / density.density,
            room = width - 2 * SongsHeadMath.SIDE - start.value - end.value,
            top = top.value,
            bars = frame.mostBars.value,
        )
    }
    val finding = bar is SongsBar.Finding
    val gone = remember(listState, sizes, density.density, finding) {
        {
            if (finding || listState.firstVisibleItemIndex > 0) 1f
            else SongsHeadMath.gone(listState.firstVisibleItemScrollOffset / density.density, sizes.cover)
        }
    }
    StatusBarIcons(gone)

    Box(modifier.fillMaxSize()) {
        PageGroundFill(cover.ground, Modifier.fillMaxSize())
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().then(listModifier),
            contentPadding = PaddingValues(start = PageSide + start, end = PageSide + end, bottom = listBottom(bars)),
            verticalArrangement = Arrangement.spacedBy(SongRowGap),
        ) {
            item(key = HEAD, contentType = HEAD) {
                // While something is looked for, the first songs have to be above the keyboard.
                if (finding) {
                    Spacer(Modifier.height(top + PageTopGap + TopLine + 12.dp))
                } else {
                    SongsHeader(
                        head = head,
                        cover = cover,
                        sizes = sizes,
                        topPadding = top,
                        startPadding = start,
                        endPadding = end,
                        onBack = onBack,
                        showTop = bar == null,
                        topButtons = topButtons,
                        buttons = buttons,
                        modifier = Modifier.toTheEdges(PageSide + start, PageSide + end),
                    )
                }
            }
            rows()
        }
        // Under a line that stays, nothing of the songs may show through.
        val underBar = top + PageTopGap + TopLine
        PageTopFade(
            ground = cover.ground,
            share = gone,
            solid = if (bar == null) (top - UnderClock).coerceAtLeast(0.dp) else underBar,
            end = if (bar == null) top + FadeUnderClock else underBar + 18.dp,
            modifier = Modifier.fillMaxSize(),
        )
        // Only the lower end: nothing begins at the top of this list.
        PageEdgesOverBars(cover.ground, { 0 }, 0.dp, bars, Modifier.fillMaxSize())
        PageScrollBar(
            listState = listState,
            colors = cover.colors,
            modifier = Modifier.align(Alignment.CenterEnd).padding(top = top + PageTopGap + TopLine, bottom = listBottom(bars)),
        )
        if (bar != null) {
            SongsBarLine(bar, cover.colors, Modifier.padding(start = PageSide + start, top = top + PageTopGap, end = PageSide + end))
        }
    }
}

/** White over the cover. Alone in here, or the page would be composed when that changes. */
@Composable
internal fun StatusBarIcons(gone: () -> Float) {
    val overCover by remember(gone) { derivedStateOf { gone() < 0.5f } }
    PlayerStatusBarIcons(open = overCover)
}

/** Out of the padding of its list, over the whole width. */
private fun Modifier.toTheEdges(start: Dp, end: Dp): Modifier = layout { measurable, constraints ->
    val before = start.roundToPx()
    val width = constraints.maxWidth + before + end.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.placeRelative(-before, 0) }
}

/** Places without anything in them, when the songs take a moment. */
internal fun LazyListScope.readingRows(cover: CoverPage) {
    item(key = "reading", contentType = "reading") {
        val late by produceState(false) {
            delay(READING_WAIT_MS)
            value = true
        }
        if (late) Column(verticalArrangement = Arrangement.spacedBy(SongRowGap)) {
            repeat(6) { EmptyRow(cover.colors) }
        }
    }
}

/** The list is gone, or cannot be read: a word about it, and the way back. */
@Composable
internal fun NoSongsPage(title: String, text: String, cover: CoverPage, insets: PaddingValues, bars: Dp, onBack: () -> Unit) {
    val direction = LocalLayoutDirection.current
    val top = insets.calculateTopPadding() + PageTopGap
    Box(Modifier.fillMaxSize()) {
        PageGroundFill(cover.ground, Modifier.fillMaxSize())
        InPlaceOfList(R.drawable.symbol_error_24, title, text, cover.colors, bottom = bars, top = top + TopLine)
        PageButton(
            icon = R.drawable.symbol_arrow_back_24,
            name = stringResource(R.string.common_back),
            onClick = onBack,
            colors = cover.colors,
            iconSize = 26.dp,
            modifier = Modifier.padding(start = PageSide + insets.calculateStartPadding(direction), top = top),
        )
    }
}

/** Back first ends what is being done with the songs. */
@Composable
internal fun BackEnds(bar: SongsBar?) {
    BackHandler(enabled = bar != null) {
        when (bar) {
            is SongsBar.Choosing -> bar.onStop()
            is SongsBar.Doing -> bar.onDone()
            is SongsBar.Finding -> bar.find.hide()
            null -> Unit
        }
    }
}
