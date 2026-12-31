package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import com.theveloper.pixelplay.presentation.components.PlayerSchemeMaterialTheme
import com.theveloper.pixelplay.presentation.components.player.newlook.PageScheme
import com.theveloper.pixelplay.ui.theme.LocalHighContrastText
import com.theveloper.pixelplay.ui.theme.accentFill

/**
 * The colours of one page of the new look, for all its parts. They come from a cover and fade when the
 * song changes, so every one of them is read while drawing: a fade repaints and composes nothing.
 *
 * Material's own parts (switches, menus, dialogs) cannot do that; they go into [PageTheme].
 *
 * @param strongText the system's high contrast text is on: nothing is made paler than it is.
 */
@Stable
internal class PageColors(private val page: PageScheme, val dark: Boolean, private val strongText: Boolean = false) {

    /** The whole scheme of this frame. */
    val scheme: () -> ColorScheme = page.now

    /** Where a fade is heading: changes once per song, so it may be read in composition. */
    val target: ColorScheme get() = page.target

    /** Song titles and page names, on the ground. */
    val title = ColorProducer { scheme().onSurface }

    /** Artists, second lines, quiet icons, on the ground. */
    val quiet = ColorProducer { scheme().onSurfaceVariant }

    /** Words in the page's main colour, on the ground. */
    val accentText = ColorProducer { scheme().primary }

    /** The strongest fill: the playing song, whatever is switched on. */
    val accent = ColorProducer { scheme().accentFill }
    val onAccent = ColorProducer { scheme().onPrimary }

    /** A second line on [accent]. */
    val onAccentQuiet = ColorProducer { if (strongText) scheme().onPrimary else scheme().onPrimary.copy(alpha = 0.8f) }

    /** The second fill: buttons, a row that is lifted or chosen. */
    val box = ColorProducer { scheme().secondaryContainer }
    val onBox = ColorProducer { scheme().onSecondaryContainer }

    /** Buttons at the top of a page. The app's own light fill is only dark enough for its white when nothing shines through. */
    val topButton = ColorProducer { scheme().run { if (strongText || isAppsOwnLight()) secondaryContainer else secondaryContainer.copy(alpha = 0.82f) } }

    /** Buttons that lie on a cover. */
    val coverButton = ColorProducer {
        scheme().run { if (strongText || isAppsOwnLight()) secondaryContainer else secondaryContainer.copy(alpha = if (dark) 0.72f else 0.86f) }
    }
    val onCoverButton = ColorProducer { if (dark) Color.White else scheme().onSecondaryContainer }

    /** A switch that is off. In light the second fill would be louder than one that is on: only a shade of the accent. */
    val off = ColorProducer { if (dark) scheme().secondaryContainer else scheme().accentFill.copy(alpha = 0.13f) }

    /**
     * On [off]. The app's own light schemes (not made from a cover) may write white or pink on their second
     * fill, which nobody could read on that shade.
     */
    val onOff = ColorProducer { scheme().run { if (isAppsOwnLight()) onSurface else onSecondaryContainer } }

    /** Swiped away, deleted. The approved reds, the same on every page. */
    val remove: Color = if (dark) Color(0xFFFF5449) else Color(0xFFBA1A1A)
    val onRemove: Color = if (dark) Color(0xFF2D0001) else Color.White

    /** A light scheme that was not made from a cover. */
    private fun ColorScheme.isAppsOwnLight() = !dark && accentFill == primary
}

@Composable
internal fun rememberPageColors(page: PageScheme, dark: Boolean): PageColors {
    val strongText = LocalHighContrastText.current
    return remember(page, dark, strongText) { PageColors(page, dark, strongText) }
}

/** MaterialTheme in the page's colours, for Material's own parts. They change once per song, without a fade. */
@Composable
internal fun PageTheme(colors: PageColors, content: @Composable () -> Unit) {
    PlayerSchemeMaterialTheme(scheme = { colors.target }, content = content)
}
