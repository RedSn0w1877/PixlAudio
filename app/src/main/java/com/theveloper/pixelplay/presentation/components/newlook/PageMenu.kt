package com.theveloper.pixelplay.presentation.components.newlook

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonCard
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.newlook.window.CardRow

/**
 * The menu a [PageButton] of a page becomes, in the page's colours. Give both the same [window], and fill the
 * menu with its [PageMenuScope.Item]s.
 *
 * @param name what TalkBack calls it: the name of the button.
 */
@Composable
internal fun PageMenu(window: ButtonWindow, name: String, colors: PageColors, items: @Composable PageMenuScope.() -> Unit) {
    if (!window.isMade) return
    PageTheme(colors) {
        ButtonCard(window, name) { PageMenuScope(window).items() }
    }
}

internal class PageMenuScope(private val window: ButtonWindow) {
    /** Something to do. A tap does it, and the menu goes back into its button. */
    @Composable
    fun Item(@DrawableRes icon: Int, words: String, onClick: () -> Unit, second: String? = null) = CardRow(
        icon = icon,
        words = words,
        onClick = {
            window.close()
            onClick()
        },
        second = second,
    )
}
