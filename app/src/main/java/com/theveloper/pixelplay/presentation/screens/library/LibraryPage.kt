package com.theveloper.pixelplay.presentation.screens.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.presentation.components.motion.LocalStaggers
import com.theveloper.pixelplay.presentation.components.newlook.CoverPage
import com.theveloper.pixelplay.presentation.components.newlook.PageEdges
import com.theveloper.pixelplay.presentation.components.newlook.PageGroundFill
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PagerSlide

/** Between the head and the first row. A scrolled row fades out in here. */
internal val LibraryTopFade = 18.dp

/** Tiles stand a little further in than rows, whose own padding brings their covers to the same line. */
internal val LibraryTileSide = 24.dp

/** The list fades out from this far above the mini player on, and is gone this far below its top. */
private val FadeAboveBars = 26.dp
private val GoneBelowBars = 59.dp

/** Under this height name, slider and buttons share one line. */
private val LowWindow = 480.dp

/** The places of what a page of the library shows: rows run to the page's side, tiles stand further in. */
@Immutable
internal class LibraryPadding(val rows: PaddingValues, val tiles: PaddingValues, val bottom: Dp)

/**
 * The library: its name with two buttons, the slider with the tabs, a line about the tab, and the lists
 * themselves, which follow the finger on the slider and on the pages. The ground is the colours of the
 * newest album. It stands still while lists scroll and pages change, and the lists fade out at both ends.
 *
 * It knows no ViewModel. While a page moves nothing in here is composed, only drawn; what is composed for
 * a new tab is that tab's line and its list.
 *
 * @param tabs in the user's order, without the hidden ones.
 * @param tabAt which tab a page of [pager] shows. In the compact mode the pages go round in a circle.
 * @param slide moves pages and slider together. Null in the compact mode: then [compactTabs] is shown.
 * @param lineOf the line about a tab. Called in a scope of its own.
 * @param chosen how many things are chosen, null while nobody is choosing.
 * @param bars how much of the lower edge the menu bar and the mini player take, the system bar included.
 * @param beside stands left of the buttons at the top (a transfer to the watch).
 * @param news a line that comes and goes over the lists (the library is being read again).
 * @param instead stands in place of the lists (the very first reading).
 */
@Composable
internal fun LibraryPage(
    tabs: List<LibraryTabId>,
    pager: PagerState,
    tabAt: (page: Int) -> Int,
    slide: PagerSlide?,
    lineOf: @Composable (LibraryTabId) -> LibraryLine,
    chosen: Int?,
    cover: CoverPage,
    actions: LibraryActions,
    reduceMotion: Boolean,
    insets: PaddingValues,
    bars: Dp,
    modifier: Modifier = Modifier,
    compactTabs: @Composable () -> Unit = {},
    beside: (@Composable () -> Unit)? = null,
    news: @Composable () -> Unit = {},
    instead: (@Composable BoxScope.() -> Unit)? = null,
    page: @Composable (tab: LibraryTabId, padding: LibraryPadding) -> Unit,
) {
    val colors = cover.colors
    val direction = LocalLayoutDirection.current
    val density = LocalDensity.current
    val low = with(density) { LocalWindowInfo.current.containerSize.height.toDp() } < LowWindow
    val start = insets.calculateStartPadding(direction)
    val end = insets.calculateEndPadding(direction)
    var listTop by remember { mutableIntStateOf(0) }
    val padding = remember(start, end, bars) {
        val bottom = bars + FadeAboveBars + 8.dp
        LibraryPadding(
            rows = PaddingValues(start = PageSide + start, top = LibraryTopFade, end = PageSide + end, bottom = bottom),
            tiles = PaddingValues(start = LibraryTileSide + start, top = LibraryTopFade, end = LibraryTileSide + end, bottom = bottom),
            bottom = bottom,
        )
    }
    val slider: (@Composable (Modifier) -> Unit)? = if (slide == null) null else {
        { LibrarySlider(tabs, tabAt(pager.currentPage), slide, colors, reduceMotion, actions, it) }
    }

    Box(modifier.fillMaxSize()) {
        PageGroundFill(cover.ground, Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { listTop = it.height }
                    .padding(start = start, top = insets.calculateTopPadding(), end = end)
            ) {
                LibraryHeader(chosen, colors, actions, beside, slider = if (low) slider else null)
                if (!low && slider != null) {
                    Spacer(Modifier.height(20.dp))
                    slider(Modifier.padding(horizontal = PageSide))
                } else if (slider == null) {
                    Spacer(Modifier.height(if (low) 8.dp else 20.dp))
                    compactTabs()
                }
                Spacer(Modifier.height(if (low) 8.dp else 14.dp))
                LibraryInfo(tabs, pager, tabAt, lineOf, colors, actions)
                news()
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (instead != null) instead() else LibraryPages(tabs, pager, tabAt, key = if (slide == null) null else ({ tabs.getOrNull(it) ?: it }), padding, page)
            }
        }
        PageEdges(cover.ground, { listTop }, LibraryTopFade, bars + FadeAboveBars, Modifier.fillMaxSize(), gone = (bars - GoneBelowBars).coerceAtLeast(0.dp))
    }
}

@Composable
private fun LibraryPages(
    tabs: List<LibraryTabId>,
    pager: PagerState,
    tabAt: (Int) -> Int,
    key: ((Int) -> Any)?,
    padding: LibraryPadding,
    page: @Composable (LibraryTabId, LibraryPadding) -> Unit,
) {
    val openedAt = remember(pager) { pager.currentPage }
    HorizontalPager(
        state = pager,
        modifier = Modifier.fillMaxSize(),
        // The neighbours are there before the finger pulls them in.
        beyondViewportPageCount = 1,
        key = key,
    ) { index ->
        // Only the tab the library opens with builds up. The others are pulled in, complete.
        CompositionLocalProvider(LocalStaggers provides (index == openedAt)) {
            tabs.getOrNull(tabAt(index))?.let { page(it, padding) }
        }
    }
}
