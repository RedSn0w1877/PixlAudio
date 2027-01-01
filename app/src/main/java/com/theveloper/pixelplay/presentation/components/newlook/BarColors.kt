package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavBackStackEntry
import com.theveloper.pixelplay.presentation.components.player.newlook.PageScheme
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath.Change
import com.theveloper.pixelplay.presentation.components.player.newlook.everyFrame
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import com.theveloper.pixelplay.ui.theme.LocalPixelPlayDarkTheme
import com.theveloper.pixelplay.ui.theme.rememberReduceMotion
import com.theveloper.pixelplay.ui.theme.withPlainAccent

/**
 * What the pages behind the menu bar and the mini player wear. The bars stand on whichever page is in
 * front and take its colours, so every page says here what those are. A page goes by its entry in the
 * back stack.
 */
@Stable
internal class BarPages {
    private class Worn(val colors: PageColors, val ready: () -> Boolean)

    /** Null for a page in the app's own colours. */
    private val pages = mutableStateMapOf<String, Worn?>()

    /** A page is there. If it has not said by now what it wears, it wears nothing of its own. */
    fun came(id: String) {
        if (id !in pages) pages[id] = null
    }

    fun went(id: String) {
        pages.remove(id)
    }

    /** @param ready false while its colours are still being made. */
    fun wears(id: String, colors: PageColors, ready: () -> Boolean) {
        pages[id] = Worn(colors, ready)
    }

    fun tookOff(id: String) {
        if (id in pages) pages[id] = null
    }

    /**
     * What the bars are to wear over page [id]. Null while nobody knows: the page has only just been asked
     * for, or its cover is still being read. Then they stay as they are, and do not fade through the app's
     * own colours on their way from one cover to the next.
     */
    fun over(id: String?, plain: ColorScheme): ColorScheme? {
        if (id == null || id !in pages) return null
        val page = pages[id] ?: return plain
        return if (page.ready()) page.colors.target else null
    }
}

internal val LocalBarPages = staticCompositionLocalOf<BarPages?> { null }

/** The bars wear [colors] while this page is in front. */
@Composable
internal fun WornByBars(colors: PageColors, ready: () -> Boolean) {
    val pages = LocalBarPages.current ?: return
    val id = (LocalLifecycleOwner.current as? NavBackStackEntry)?.id ?: return
    val isReady = rememberUpdatedState(ready)
    DisposableEffect(pages, id, colors) {
        pages.wears(id, colors) { isReady.value() }
        onDispose { pages.tookOff(id) }
    }
}

/** For the frame around every page. Put it after the page itself, which speaks first. */
@Composable
internal fun PageUnderBars() {
    val pages = LocalBarPages.current ?: return
    val id = (LocalLifecycleOwner.current as? NavBackStackEntry)?.id ?: return
    DisposableEffect(pages, id) {
        pages.came(id)
        onDispose { pages.went(id) }
    }
}

/**
 * The colours of the menu bar and the mini player. Another page's come in on the spring all pages fade on.
 * Nothing is composed for that: like on the pages, they are read while drawing.
 *
 * @param page the page in front.
 * @param seen false while the open player covers the bars: then there is nothing to fade.
 */
@Composable
internal fun rememberBarColors(pages: BarPages, page: () -> String?, seen: () -> Boolean): PageColors {
    val dark = LocalPixelPlayDarkTheme.current
    val reduceMotion = rememberReduceMotion()
    val own = MaterialTheme.colorScheme
    val plain = remember(own) { own.withPlainAccent().withReadableBoxes() }
    val scheme = remember { PageScheme(plain.forBars()) }
    // The first page of all: the bars come with it, in its colours.
    val began = remember { System.nanoTime() }
    BarsFollow(scheme, pages, page, plain) {
        PlayerGroundMath.changeOf(live = seen() && System.nanoTime() - began > OPENING_NANOS, reduceMotion = reduceMotion)
    }
    return rememberPageColors(scheme, dark)
}

/** In a scope of its own: another page composes only this again. */
@Composable
private fun BarsFollow(scheme: PageScheme, pages: BarPages, page: () -> String?, plain: ColorScheme, change: () -> Change) {
    val next = remember(pages, page, plain) { derivedStateOf { pages.over(page(), plain)?.forBars() } }.value
    // During composition on purpose, as for the pages: an effect would come a frame late.
    remember(next) { Snapshot.withoutReadObservation { if (next != null) scheme.show(next, change()) } }
    LaunchedEffect(scheme, scheme.fade.run) { everyFrame(scheme.fade::advance) }
}

/**
 * The bars are boxes that lie over lists, and song titles stand on them. The app's fixed light scheme has
 * a second fill one can see through, and with the system's own "colour contrast" turned up that fill is so
 * strong that only the colour made for it can be read there.
 */
internal fun ColorScheme.forBars(): ColorScheme {
    val solid = if (secondaryContainer.alpha >= 1f) this else copy(secondaryContainer = secondaryContainer.compositeOver(surface))
    return solid.run {
        fun reads(ink: Color) = CoverColorMath.contrast(ink.compositeOver(secondaryContainer).toArgb(), secondaryContainer.toArgb()) >= 4.5
        if (reads(onSurface) && reads(onSurfaceVariant)) this
        else copy(onSurface = onSecondaryContainer, onSurfaceVariant = onSecondaryContainer)
    }
}
