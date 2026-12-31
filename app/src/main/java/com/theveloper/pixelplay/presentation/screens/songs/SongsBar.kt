package com.theveloper.pixelplay.presentation.screens.songs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.FindInListState
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedPlace
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.PageButtonGroup
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageField
import com.theveloper.pixelplay.presentation.components.newlook.PageText

/** Something that is being done with the songs. It has its own line at the top, which stays while they scroll. */
@Immutable
internal sealed interface SongsBar {
    /** Songs are being chosen. */
    class Choosing(val count: Int, val onAll: () -> Unit, val onMore: () -> Unit, val onStop: () -> Unit) : SongsBar

    /** They are put in order, or taken out: [words] say which. */
    class Doing(val words: String, val onDone: () -> Unit) : SongsBar

    /** One is looked for. */
    class Finding(val find: FindInListState) : SongsBar
}

@Composable
internal fun SongsBarLine(bar: SongsBar, colors: PageColors, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        when (bar) {
            is SongsBar.Choosing -> {
                Words(stringResource(R.string.library_n_selected, bar.count), colors)
                PageButtonGroup {
                    PageButton(R.drawable.symbol_select_all_24, stringResource(R.string.common_select_all), bar.onAll, colors, place = ConnectedPlace.FIRST, overCover = true)
                    PageButton(R.drawable.symbol_more_horiz_24, stringResource(R.string.library_selection_more_options), bar.onMore, colors, place = ConnectedPlace.MIDDLE, overCover = true)
                    PageButton(R.drawable.symbol_close_24, stringResource(R.string.common_cancel), bar.onStop, colors, place = ConnectedPlace.LAST, overCover = true)
                }
            }

            is SongsBar.Doing -> {
                Words(bar.words, colors)
                PageButton(R.drawable.symbol_check_24, stringResource(R.string.common_done), bar.onDone, colors, overCover = true)
            }

            is SongsBar.Finding -> {
                val focus = remember { FocusRequester() }
                val keyboard = LocalSoftwareKeyboardController.current
                val focused = LocalFocusManager.current
                PageField(
                    text = bar.find.query,
                    onText = { bar.find.query = it },
                    hint = stringResource(R.string.find_in_list_label),
                    onDone = {
                        keyboard?.hide()
                        focused.clearFocus()
                    },
                    colors = colors,
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
                PageButton(R.drawable.symbol_close_24, stringResource(R.string.common_cancel), {
                    keyboard?.hide()
                    bar.find.hide()
                }, colors)
                LaunchedEffect(focus) { runCatching { focus.requestFocus() } }
            }
        }
    }
}

private val WordsShape = RoundedCornerShape(24.dp)

/** What is being done. It gets the room the buttons leave, and smaller letters when that is not enough. */
@Composable
private fun RowScope.Words(text: String, colors: PageColors) {
    Box(Modifier.weight(1f)) {
        Box(
            Modifier
                .heightIn(min = 48.dp)
                .clip(WordsShape)
                .drawBehind { drawRect(colors.coverButton()) }
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicText(
                text = text,
                style = PageText.RowTitle,
                color = colors.onCoverButton,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = PageText.RowTitle.fontSize, stepSize = 0.5.sp),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}
