package com.theveloper.pixelplay.presentation.screens.search

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.presentation.components.newlook.ChosenButtons
import com.theveloper.pixelplay.presentation.components.newlook.CoverPage
import com.theveloper.pixelplay.presentation.components.newlook.HeadShape
import com.theveloper.pixelplay.presentation.components.player.newlook.MinButtonSize
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageEdgesOverBars
import com.theveloper.pixelplay.presentation.components.newlook.PageGroundFill
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PageTopGap
import com.theveloper.pixelplay.presentation.components.newlook.SliderPages
import com.theveloper.pixelplay.presentation.components.newlook.SliderTab
import com.theveloper.pixelplay.presentation.components.newlook.SongRowGap
import com.theveloper.pixelplay.presentation.components.newlook.TabSlider
import com.theveloper.pixelplay.presentation.components.newlook.TileGap
import com.theveloper.pixelplay.presentation.components.newlook.ViewSwitch
import com.theveloper.pixelplay.presentation.components.newlook.listBottom
import com.theveloper.pixelplay.presentation.components.newlook.rememberHeadShape
import com.theveloper.pixelplay.presentation.screens.library.CoverColumns
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.viewmodel.SearchFound

/** Whatever has no padding of its own stands this much further in than the field. */
private val InnerSide = 24.dp

/** From the field to the name of the first part. */
private val BrowseTop = 22.dp

/** Lists fade out under the field and the slider in this much. */
private val HeadFade = 14.dp

/**
 * Search: its name, the field, and below it what was looked for last and genres to browse, or, as soon as
 * something has been found for the words, the slider with the filters and the results.
 *
 * It knows no ViewModel. The name, the field and the slider stay where they are while the lists below
 * scroll, fade into one another and change; the ground wears the cover of the best match.
 *
 * @param keyboard how much of the lower edge the keyboard takes, 0 while it is not there. It lies over the
 *   bars, and the last row has to come out from under it all the same.
 * @param field the [SearchField]. It reads what is typed by itself.
 */
@Composable
internal fun SearchPage(
    content: SearchContent,
    choice: SearchChoice,
    cover: CoverPage,
    style: AlbumArtPaletteStyle,
    ownSigns: Map<String, Int>,
    slide: SliderPages,
    tab: SearchTab,
    reduceMotion: Boolean,
    tools: SearchTools,
    frame: SongsPageFrame,
    keyboard: Dp,
    browseState: LazyGridState,
    field: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = cover.colors
    val ask = tools.ask
    val direction = LocalLayoutDirection.current
    val shape = rememberHeadShape()
    val start = frame.insets.calculateStartPadding(direction)
    val end = frame.insets.calculateEndPadding(direction)
    val bottom = maxOf(listBottom(frame.bars), keyboard + 16.dp)
    val sides = remember(start, end, bottom) {
        SearchSides(
            rows = PaddingValues(start = PageSide + start, end = PageSide + end),
            tiles = PaddingValues(start = InnerSide + start, end = InnerSide + end),
            bottom = bottom,
        )
    }
    var headHeight by remember { mutableIntStateOf(0) }
    var sliderHeight by remember { mutableIntStateOf(0) }
    val showsResults = content.shows == SearchShows.RESULTS
    val inLine = shape == HeadShape.LINE
    val slider: @Composable (Modifier) -> Unit = { FilterSlider(tab, slide, colors, reduceMotion, it) }

    Box(modifier.fillMaxSize()) {
        PageGroundFill(cover.ground, Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { headHeight = it.height }
                    .padding(start = start, top = frame.insets.calculateTopPadding() + PageTopGap, end = end)
            ) {
                if (shape == HeadShape.TALL) {
                    SearchName(choice.count, colors, ask)
                    Spacer(Modifier.height(16.dp))
                    field(Modifier.padding(horizontal = PageSide))
                } else Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = SearchFieldHeight).padding(horizontal = PageSide),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // A low window has no room for the name, which the field says too.
                    if (choice.count != null) SearchName(choice.count, colors, ask, Modifier.weight(1f)) else field(Modifier.weight(1f))
                    if (inLine && showsResults) slider(Modifier.weight(1.2f))
                }
            }
            // What fades out keeps showing what it had.
            AnimatedContent(
                targetState = if (showsResults) content.found else null,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = { fades() },
                contentKey = { it != null },
                label = "browse or results",
            ) { found ->
                if (found == null) {
                    Browse(content, choice, style, ownSigns, colors, sides, browseState, ask)
                } else Column(Modifier.fillMaxSize()) {
                    if (!inLine) Box(Modifier.onSizeChanged { sliderHeight = it.height }.padding(start = start, top = 12.dp, end = end)) { slider(Modifier.padding(horizontal = PageSide)) }
                    AnimatedContent(found, Modifier.weight(1f).fillMaxWidth(), transitionSpec = { fades() }, contentKey = SearchFound::filter, label = "filter") {
                        SearchResults(it, content.fetching, choice, tools, colors, sides)
                    }
                }
            }
        }
        PageEdgesOverBars(cover.ground, { headHeight + if (showsResults && !inLine) sliderHeight else 0 }, HeadFade, frame.bars, Modifier.fillMaxSize())
    }
}

/** The old list is gone quickly, so that the two are never read through one another. */
private fun fades() = ContentTransform(fadeIn(spring(stiffness = 500f)), fadeOut(spring(stiffness = 2_000f)), sizeTransform = null)

/** "Search". While things are chosen it says how many, and holds what can be done with them. */
@Composable
private fun SearchName(chosen: Int?, colors: PageColors, ask: (SearchAsk) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = MinButtonSize).padding(start = InnerSide, end = PageSide),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = if (chosen == null) stringResource(R.string.nav_bar_search) else stringResource(R.string.library_n_selected, chosen),
            style = PageText.name(),
            color = colors.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 32.sp, stepSize = 1.sp),
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (chosen != null) ChosenButtons(chosen, colors, { ask(SearchAsk.ChooseAll) }, { ask(SearchAsk.MoreForChosen) }, { ask(SearchAsk.StopChoosing) })
    }
}

@Composable
private fun FilterSlider(tab: SearchTab, slide: SliderPages, colors: PageColors, reduceMotion: Boolean, modifier: Modifier) {
    val names = SearchTab.entries.map { stringResource(it.words) }
    val tabs = remember(names) { SearchTab.entries.mapIndexed { i, it -> SliderTab(names[i], it.icon, it.iconOn) } }
    // Wide windows: icons further apart than this no longer read as one thing.
    TabSlider(tabs, tab.ordinal, slide, colors, reduceMotion, modifier.widthIn(max = 560.dp))
}

// ---- Before anything is typed

/**
 * The last few searches and the genres. When the field waits for words all searches come in place of the
 * genres, and the first ones stay where they are.
 */
@Composable
private fun Browse(
    content: SearchContent,
    choice: SearchChoice,
    style: AlbumArtPaletteStyle,
    ownSigns: Map<String, Int>,
    colors: PageColors,
    sides: SearchSides,
    state: LazyGridState,
    ask: (SearchAsk) -> Unit,
) {
    val waits = content.shows == SearchShows.RECENT
    BackToTheTiles(waits, state)
    val recents = remember(content.recents, waits) { if (waits) content.recents else content.recents.take(FEW_RECENTS) }
    val choose = stringResource(R.string.library_action_select)
    LazyVerticalGrid(
        columns = CoverColumns,
        state = state,
        modifier = Modifier.fillMaxSize().padding(sides.rows),
        contentPadding = PaddingValues(bottom = sides.bottom),
        horizontalArrangement = Arrangement.spacedBy(TileGap),
    ) {
        if (content.isPrivate) wide("private", "note") {
            BasicText(stringResource(R.string.search_history_private_hint), Modifier.padding(start = 8.dp, top = BrowseTop, end = 8.dp), style = PageText.Subtitle, color = colors.quiet)
        } else if (recents.isNotEmpty()) {
            wide("recent", "name") {
                PartName(
                    name = stringResource(R.string.search_recent_strip_title),
                    colors = colors,
                    modifier = Modifier.padding(horizontal = 8.dp),
                    top = BrowseTop,
                    action = stringResource(R.string.common_clear),
                    actionName = stringResource(R.string.search_action_clear_all),
                    onAction = { ask(SearchAsk.ClearRecents) },
                )
            }
            items(recents, key = { "recent ${it.key}" }, span = { GridItemSpan(maxLineSpan) }, contentType = { "recent" }) {
                RecentRow(it, fills = waits, colors, ask, Modifier.animateItem().padding(bottom = SongRowGap))
            }
        }
        val tiles = content.tiles
        if (waits || tiles == null) return@LazyVerticalGrid

        if (tiles.categories.isNotEmpty()) {
            wide("browse", "name") {
                val first = recents.isEmpty() && !content.isPrivate
                PartName(stringResource(R.string.search_browse_categories), colors, comesAndGoes().padding(horizontal = 8.dp), top = if (first) BrowseTop else PartTop, bottom = PartBottomOverTiles)
            }
            items(tiles.categories, key = { "category ${it.id}" }, contentType = { "tile" }) { category ->
                BrowseTile(category.name, category.id, tiles.covers[category.id], style, colors, { ask(SearchAsk.Browse(category)) }, comesAndGoes().padding(bottom = TileGap), ownSigns)
            }
        }
        wide("genres", "name") {
            Row(comesAndGoes(), verticalAlignment = Alignment.CenterVertically) {
                PartName(stringResource(R.string.browse_by_genre), colors, Modifier.weight(1f).padding(start = 8.dp, end = 12.dp), top = PartTop, bottom = PartBottomOverTiles)
                if (content.genres.isNotEmpty()) ViewSwitch(content.genresAsList, { ask(SearchAsk.GenresAsList(it)) }, colors, Modifier.padding(top = PartTop - 10.dp, bottom = 2.dp))
            }
        }
        if (content.genres.isEmpty()) wide("no genres", "note") {
            BasicText(stringResource(R.string.no_genres_available), comesAndGoes().padding(horizontal = 8.dp), style = PageText.Subtitle, color = colors.quiet)
        } else items(
            items = content.genres,
            key = { "genre ${it.id}" },
            span = { GridItemSpan(if (content.genresAsList) maxLineSpan else 1) },
            contentType = { "tile" },
        ) { genre ->
            val chosen = choice.genres.of(genre.id)
            BrowseTile(
                name = genre.name,
                genreId = genre.id,
                coverUri = tiles.genreCovers[genre.id],
                style = style,
                colors = colors,
                onClick = { ask(if (chosen != null) SearchAsk.ChooseGenre(genre) else SearchAsk.OpenGenre(genre)) },
                modifier = comesAndGoes().padding(bottom = TileGap),
                ownSigns = ownSigns,
                onLongClick = { ask(SearchAsk.ChooseGenre(genre)) },
                onLongClickLabel = choose,
                chosen = chosen,
                number = choice.genres.numberOf(genre.id),
            )
        }
    }
}

private fun LazyGridScope.wide(key: String, type: String, content: @Composable LazyGridItemScope.() -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = type, content = content)

/** The tiles make room for the other searches at once, and come back softly. */
private fun LazyGridItemScope.comesAndGoes(): Modifier = Modifier.animateItem(placementSpec = null)

/** All searches are seen from the first one on; afterwards the page stands where it stood. */
@Composable
private fun BackToTheTiles(waits: Boolean, state: LazyGridState) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    val before = remember { booleanArrayOf(waits) }
    SideEffect {
        if (before[0] == waits) return@SideEffect
        before[0] = waits
        if (waits) {
            index = state.firstVisibleItemIndex
            offset = state.firstVisibleItemScrollOffset
            state.requestScrollToItem(0)
        } else {
            state.requestScrollToItem(index, offset)
        }
    }
}
