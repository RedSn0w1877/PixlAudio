package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath.Change
import com.theveloper.pixelplay.presentation.components.scoped.lerpColorScheme
import com.theveloper.pixelplay.ui.theme.accentFill

/**
 * The colours of the open player's text and buttons. They change with the cover, not after it: on
 * the same spring ([FadeTrack]) and from the tap on, not from when the player has got to the song.
 */
@Stable
internal class PageScheme(first: ColorScheme) {
    internal val fade = FadeTrack(first)
    private val shown by derivedStateOf { fade.between(::lerpColorScheme) }

    /** The colours of this frame. Read it while drawing: it changes all through a fade. */
    val now: () -> ColorScheme = { shown }

    /** Where they are heading. Changes once per song. */
    val target: ColorScheme get() = fade.current

    fun show(next: ColorScheme, change: Change) {
        if (!fade.current.looksLike(next)) fade.show(next, change)
    }
}

/**
 * True when the page would look the same in both. Schemes made ahead of a quick skip still have the
 * errors and "fixed" roles of the song before; getting the right ones is no reason to fade again.
 */
private fun ColorScheme.looksLike(other: ColorScheme): Boolean = this === other || (
    primary == other.primary && onPrimary == other.onPrimary && accentFill == other.accentFill &&
        surface == other.surface && onSurface == other.onSurface && onSurfaceVariant == other.onSurfaceVariant &&
        secondaryContainer == other.secondaryContainer && onSecondaryContainer == other.onSecondaryContainer &&
        primaryContainer == other.primaryContainer && tertiary == other.tertiary && tertiaryContainer == other.tertiaryContainer
    )

/**
 * @param key what [target] depends on besides the states it reads: the cover, the theme.
 * @param target the scheme of the song on the page; asked again when [key] or such a state changes.
 * @param change how a new one comes in, the same answer as for the cover.
 */
@Composable
internal fun rememberPageScheme(key: Any?, target: () -> ColorScheme, change: () -> Change): PageScheme {
    val scheme = remember { PageScheme(Snapshot.withoutReadObservation { target() }) }
    PageSchemeTarget(scheme, key, target, change)
    return scheme
}

/** In a scope of its own: a new target does not compose the page again, only this. */
@Composable
private fun PageSchemeTarget(scheme: PageScheme, key: Any?, target: () -> ColorScheme, change: () -> Change) {
    val next = remember(key, target) { derivedStateOf { target() } }.value
    // During composition on purpose, as for the cover: an effect would come a frame late.
    remember(next) { Snapshot.withoutReadObservation { scheme.show(next, change()) } }
    LaunchedEffect(scheme, scheme.fade.run) { everyFrame(scheme.fade::advance) }
}
