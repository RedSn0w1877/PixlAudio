package com.theveloper.pixelplay.presentation.screens.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.presentation.components.AdaptiveModalBottomSheet
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedPlace
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedShapes
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.SheetTitle
import com.theveloper.pixelplay.presentation.components.newlook.TabSliderHeight
import com.theveloper.pixelplay.presentation.components.newlook.WordButton
import com.theveloper.pixelplay.presentation.components.newlook.rememberSwitchShare
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress
import kotlin.math.abs

/*
 * The compact way through the library (Settings, Appearance): in place of the slider one pill with the
 * name of the tab. The pages go round in a circle, and the pill opens a sheet with all tabs.
 */

/** The pill, and under it a dot for every tab. */
@Composable
internal fun CompactTabs(tab: LibraryTabId, count: Int, selected: Int, isOpen: Boolean, onOpen: () -> Unit, colors: PageColors) {
    val turn = animateFloatAsState(if (isOpen) 180f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "arrow")
    Column(Modifier.padding(horizontal = PageSide)) {
        PillButton(onOpen, colors, on = true, name = stringResource(R.string.library_tabs_sheet_title), state = stringResource(tab.titleRes)) {
            Icon(painterResource(tab.symbolOn), tint = colors.onAccent, contentDescription = null, modifier = Modifier.size(22.dp))
            BasicText(stringResource(tab.titleRes), style = PageText.PlayingTitle, color = colors.onAccent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(
                painter = painterResource(R.drawable.symbol_arrow_down_24),
                tint = colors.onAccent,
                contentDescription = null,
                modifier = Modifier.size(22.dp).graphicsLayer { rotationZ = turn.value },
            )
        }
        if (count > 1) Row(Modifier.padding(start = 8.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(count) { i ->
                val on = rememberSwitchShare(i == selected)
                Spacer(
                    Modifier.size(22.dp, 4.dp).drawBehind {
                        val width = size.width * (0.45f + 0.55f * on())
                        drawRoundRect(colors.accent(), Offset((size.width - width) / 2f, 0f), Size(width, size.height), CornerRadius(size.height / 2f), alpha = 0.35f + 0.65f * on())
                    }
                )
            }
        }
    }
}

@Composable
private fun PillButton(
    onClick: () -> Unit,
    colors: PageColors,
    on: Boolean,
    modifier: Modifier = Modifier,
    name: String? = null,
    state: String? = null,
    content: @Composable () -> Unit,
) {
    val press = rememberButtonPress()
    val shapes = remember { ConnectedShapes(ConnectedPlace.ALONE, TabSliderHeight.value / 2f) }
    PressButton(
        press = press,
        onClick = onClick,
        container = { if (on) colors.accent() else colors.box() },
        contentColor = if (on) colors.onAccent else colors.onBox,
        shape = { shapes.at(0f, press.amount) },
        name = name,
        state = state,
        modifier = modifier.heightIn(min = TabSliderHeight),
    ) {
        Row(Modifier.padding(horizontal = 18.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { content() }
    }
}

/** All tabs to jump to, and the way to their order. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryTabsSheet(
    tabs: List<LibraryTabId>,
    selected: Int,
    onTab: (Int) -> Unit,
    onArrange: () -> Unit,
    onDismiss: () -> Unit,
    colors: PageColors,
) {
    PageTheme(colors) {
        AdaptiveModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.target.surfaceContainerLow,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                SheetTitle(stringResource(R.string.library_tabs_sheet_title))
                BasicText(stringResource(R.string.library_tabs_sheet_subtitle), style = PageText.Subtitle, color = colors.quiet)
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 150.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(top = 20.dp, bottom = 24.dp),
                ) {
                    itemsIndexed(tabs, key = { _, tab -> tab }) { i, tab ->
                        val on = i == selected
                        PillButton({ onTab(i) }, colors, on, Modifier.fillMaxWidth()) {
                            val ink = if (on) colors.onAccent else colors.onBox
                            Icon(painterResource(if (on) tab.symbolOn else tab.symbol), tint = ink, contentDescription = null, modifier = Modifier.size(22.dp))
                            BasicText(stringResource(tab.titleRes), style = PageText.RowTitle, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Spacer(Modifier.height(8.dp))
                        WordButton(stringResource(R.string.library_reorder_tabs_label), onArrange, colors, Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }
}

// ---- The circle of pages

/** The pages of a pager that goes round: far from both ends, starting at [tab]. */
internal fun firstCirclePage(count: Int, tab: Int): Int {
    if (count <= 0) return 0
    val middle = Int.MAX_VALUE / 2
    return middle - middle.mod(count) + tab.mod(count)
}

/** The nearest page that shows [tab], seen from [page]. */
internal fun nearestCirclePage(page: Int, tab: Int, count: Int): Int {
    if (count <= 0) return 0
    val here = page - page.mod(count) + tab.mod(count)
    return listOf(here - count, here, here + count).minBy { abs(it - page) }
}
