package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.theveloper.pixelplay.R

/** While things are chosen in a list these stand where the page has its buttons: all of them, what to do with them, and enough. */
@Composable
internal fun ChosenButtons(chosen: Int, colors: PageColors, onAll: () -> Unit, onMore: () -> Unit, onStop: () -> Unit) {
    PageButtonGroup {
        PageButton(
            icon = R.drawable.symbol_select_all_24,
            name = stringResource(R.string.common_select_all),
            onClick = onAll,
            colors = colors,
            place = ConnectedPlace.FIRST,
        )
        PageButton(
            icon = R.drawable.symbol_more_horiz_24,
            name = stringResource(R.string.library_selection_more_options),
            onClick = onMore,
            colors = colors,
            place = ConnectedPlace.MIDDLE,
            enabled = chosen > 0,
        )
        PageButton(
            icon = R.drawable.symbol_close_24,
            name = stringResource(R.string.common_cancel),
            onClick = onStop,
            colors = colors,
            place = ConnectedPlace.LAST,
        )
    }
}
