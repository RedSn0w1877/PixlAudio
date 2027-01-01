package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.theveloper.pixelplay.presentation.components.player.newlook.GroundLook
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberPageScheme
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemePair
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import com.theveloper.pixelplay.ui.theme.LocalHighContrastText
import com.theveloper.pixelplay.ui.theme.LocalPixelPlayDarkTheme
import com.theveloper.pixelplay.ui.theme.rememberReduceMotion
import com.theveloper.pixelplay.ui.theme.withPlainAccent
import kotlinx.coroutines.delay

/** A page that wears one cover: its ground, and the colours of everything that stands on it. */
@Stable
internal class CoverPage(val colors: PageColors, val ground: PageGround)

/** A cover whose colours are made. Without schemes the page has the app's own colours. */
@Immutable
private class WornCover(val uri: String?, val schemes: ColorSchemePair?)

/** This long after a page was opened it is still sliding in: its colours may simply be there. */
internal const val OPENING_NANOS = 450_000_000L

/**
 * The page follows [coverUri]: another cover fades in as soon as its colours are made, ground and buttons
 * in the same moment, and until then the old one stays. Without a cover, or with the system's high
 * contrast text on, it is the app's plain surface.
 *
 * @param peek the schemes of a cover if they are there already.
 * @param make makes them; null when the cover cannot be had.
 */
@Composable
internal fun rememberCoverPage(
    coverUri: String?,
    peek: (String) -> ColorSchemePair?,
    make: suspend (String) -> ColorSchemePair?,
): CoverPage {
    val dark = LocalPixelPlayDarkTheme.current
    val colorful = !LocalHighContrastText.current
    val reduceMotion = rememberReduceMotion()
    val own = MaterialTheme.colorScheme
    val plain by rememberUpdatedState(remember(own) { own.withPlainAccent().withReadableBoxes() })
    var worn by remember { mutableStateOf(WornCover(coverUri, coverUri?.let(peek))) }
    LaunchedEffect(coverUri) {
        if (worn.uri == coverUri && (worn.schemes != null || coverUri == null)) return@LaunchedEffect
        val schemes = coverUri?.let { peek(it) ?: make(it) }
        // A cover that cannot be had changes nothing: the page keeps what it wears.
        if (schemes != null || coverUri == null) worn = WornCover(coverUri, schemes)
    }
    // The first colours of a page that has just been opened do not fade in: that would look like a flash.
    val opened = remember { System.nanoTime() }
    var isWorn by remember { mutableStateOf(worn.schemes != null) }
    val change = remember(reduceMotion) {
        { PlayerGroundMath.changeOf(live = isWorn || System.nanoTime() - opened > OPENING_NANOS, reduceMotion = reduceMotion) }
    }
    // After ground and buttons have both asked, or one of them would fade.
    SideEffect { if (worn.schemes != null) isWorn = true }
    val scheme = rememberPageScheme(
        key = Triple(worn, dark, colorful),
        target = {
            val schemes = if (colorful) worn.schemes else null
            if (schemes == null) plain else if (dark) schemes.dark else schemes.light
        },
        change = change,
    )
    val colors = rememberPageColors(scheme, dark)
    // The bars wait for the colours of a page that opens, but not for a cover that cannot be had.
    var opening by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(OPENING_NANOS / 1_000_000L)
        opening = false
    }
    WornByBars(colors) { !colorful || worn.schemes != null || !opening }
    val look = remember(colors, colorful) { GroundLook(colorful, colors.dark, surface = { colors.scheme().surface }) }
    val ground = rememberPageGround(if (worn.schemes == null) null else worn.uri, look, change)
    return remember(colors, ground) { CoverPage(colors, ground) }
}

/**
 * The app's fixed light scheme, worn when there is neither a cover nor an accent, writes pink on pink on its
 * second fill. All buttons of a page stand on that fill, so there they get the colour of the titles.
 */
internal fun ColorScheme.withReadableBoxes(): ColorScheme {
    val box = secondaryContainer.compositeOver(surface)
    val contrast = CoverColorMath.contrast(onSecondaryContainer.compositeOver(box).toArgb(), box.toArgb())
    return if (contrast >= 4.5) this else copy(onSecondaryContainer = onSurface)
}
