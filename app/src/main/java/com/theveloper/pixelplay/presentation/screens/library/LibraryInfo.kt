package com.theveloper.pixelplay.presentation.screens.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.data.model.SortOption
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedPlace
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedShapes
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.ViewSwitch
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.newlook.window.emptyWhileAway
import com.theveloper.pixelplay.presentation.components.newlook.window.opensWindow
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** What stands at the end of the line about a tab. */
internal enum class LibraryTools { NONE, PLAY, VIEW }

/** What the line under the slider says about one tab. */
@Immutable
internal data class LibraryLine(
    /** "1,204 songs", blank while it is not known. */
    val count: String = "",
    /** The order the list is in; a tap opens the options. Null when there is nothing to put in order. */
    val order: String? = null,
    val tools: LibraryTools = LibraryTools.NONE,
    /** For [LibraryTools.VIEW]: a list, or tiles. Null for neither (Cover Flow). */
    val list: Boolean? = false,
    /** For [LibraryTools.PLAY]. */
    val canPlay: Boolean = true,
)

/** How an order is called in the line. "Date added" is a question there; the answer is what came last. */
@Composable
internal fun orderName(order: SortOption): String = stringResource(
    when (order) {
        SortOption.SongDateAdded, SortOption.AlbumDateAdded, SortOption.ArtistDateAdded -> R.string.library_sort_recently_added
        else -> order.displayNameRes
    }
)

private val LineHeight = 48.dp
private val LineShape = RoundedCornerShape(16.dp)

/**
 * How many, in which order, and what can be done with all of them. Between two tabs the lines of both
 * cross over; what they have in common stays where it is.
 *
 * @param sort the options of the tab, which the words about it become.
 */
@Composable
internal fun LibraryInfo(
    tabs: List<LibraryTabId>,
    pager: PagerState,
    tabAt: (page: Int) -> Int,
    lineOf: @Composable (LibraryTabId) -> LibraryLine,
    colors: PageColors,
    actions: LibraryActions,
    sort: ButtonWindow,
) {
    // One page at rest, two while they move. Everything else about the way is read while drawing.
    val near by remember(pager) {
        derivedStateOf {
            val at = pager.currentPage + pager.currentPageOffsetFraction
            if (abs(at - pager.currentPage) < 0.001f) pager.currentPage..pager.currentPage else floor(at).toInt()..ceil(at).toInt()
        }
    }
    val pages = near.mapNotNull { page -> tabs.getOrNull(tabAt(page))?.let { page to it } }
    val lines = pages.map { (page, tab) -> key(page) { Shown(page, tab, lineOf(tab)) } }
    Box(Modifier.fillMaxWidth().heightIn(min = LineHeight).padding(horizontal = LibraryTileSide - 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                for (shown in lines) key(shown.page) {
                    LineText(
                        line = shown.line,
                        colors = colors,
                        onClick = { actions.onOptions() },
                        // The one that goes must not be read out or tapped any more.
                        modifier = Modifier
                            .graphicsLayer { alpha = crossing(openness(pager, shown.page)) }
                            .then(if (shown.page == pager.currentPage) Modifier else Modifier.clearAndSetSemantics { }),
                        enabled = shown.page == pager.currentPage,
                        opens = sort,
                    )
                }
            }
            // As wide as the wider of the two, or the text would jump when the tab changes.
            Box(Modifier.padding(end = 8.dp).height(LineHeight), contentAlignment = Alignment.CenterEnd) {
                for (tools in listOf(LibraryTools.PLAY, LibraryTools.VIEW)) {
                    val its = lines.filter { it.line.tools == tools }
                    val shown = its.minByOrNull { abs(it.page - pager.currentPage) } ?: continue
                    val enabled = shown.page == pager.currentPage
                    val fade = Modifier.graphicsLayer {
                        alpha = crossing(its.fold(0f) { sum, one -> sum + openness(pager, one.page) })
                    }
                    if (tools == LibraryTools.PLAY) {
                        PlayTools(
                            enabled = enabled && shown.line.canPlay,
                            colors = colors,
                            onShuffle = { actions.onShuffle(shown.tab) },
                            onPlay = { actions.onPlay(shown.tab) },
                            modifier = fade,
                        )
                    } else {
                        ViewSwitch(shown.line.list, { if (enabled) actions.onListView(shown.tab, it) }, colors, fade)
                    }
                }
            }
        }
    }
}

@Immutable
private class Shown(val page: Int, val tab: LibraryTabId, val line: LibraryLine)

/** 1 while a page is the one on screen, 0 when it is a whole page away. */
private fun openness(pager: PagerState, page: Int): Float =
    (1f - abs(pager.currentPage + pager.currentPageOffsetFraction - page)).coerceIn(0f, 1f)

/** Two things in the same place: one is gone before the other one comes. */
private fun crossing(openness: Float): Float = (openness * 1.8f - 0.8f).coerceIn(0f, 1f)

@Composable
private fun LineText(line: LibraryLine, colors: PageColors, onClick: () -> Unit, modifier: Modifier, enabled: Boolean, opens: ButtonWindow) {
    val options = stringResource(R.string.library_cd_sort_options)
    val order = line.order
    Column(
        modifier
            .clip(LineShape)
            .emptyWhileAway(opens.takeIf { order != null && enabled })
            .then(
                if (order == null) Modifier else Modifier.clickable(
                    interactionSource = null,
                    indication = remember(colors) { ripple(color = colors.title) },
                    enabled = enabled,
                    onClickLabel = options,
                    role = Role.Button,
                    onClick = onClick,
                )
            )
            .heightIn(min = LineHeight)
            // Words without a fill: the menu's colour comes and goes around them.
            .opensWindow(opens.takeIf { order != null && enabled }, color = { colors.box().copy(alpha = 0f) }, shape = { LineShape })
            .padding(start = 8.dp, top = 2.dp, end = 8.dp),
    ) {
        BasicText(line.count, style = PageText.RowTitle, color = colors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (order != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(order, Modifier.weight(1f, fill = false), style = PageText.Subtitle, color = colors.quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(painterResource(R.drawable.symbol_arrow_down_24), tint = colors.quiet, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** All of them: in a new order, or from the first one on. */
@Composable
private fun PlayTools(enabled: Boolean, colors: PageColors, onShuffle: () -> Unit, onPlay: () -> Unit, modifier: Modifier) {
    Row(modifier.graphicsLayer { alpha = if (enabled) 1f else 0.5f }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (plays in listOf(false, true)) {
            val press = rememberButtonPress()
            val shapes = remember { ConnectedShapes(ConnectedPlace.ALONE, LineHeight.value / 2f) }
            val ink = if (plays) colors.onAccent else colors.onBox
            PressButton(
                press = press,
                onClick = if (plays) onPlay else onShuffle,
                container = { if (plays) colors.accent() else colors.box() },
                contentColor = ink,
                shape = { shapes.at(0f, press.amount) },
                name = stringResource(if (plays) R.string.common_play else R.string.common_shuffle_play),
                enabled = enabled,
                modifier = Modifier.size(if (plays) 64.dp else 56.dp, LineHeight),
            ) {
                Icon(
                    painter = movingIcon(if (plays) R.drawable.player_play_24 else R.drawable.symbol_shuffle_24),
                    tint = ink,
                    contentDescription = null,
                    modifier = Modifier.size(if (plays) 28.dp else 24.dp),
                )
            }
        }
    }
}
