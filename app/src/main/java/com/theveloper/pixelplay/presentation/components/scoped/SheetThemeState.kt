package com.theveloper.pixelplay.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.lerp
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.ThemePreference
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemePair
import com.theveloper.pixelplay.ui.theme.LocalHighContrastText
import com.theveloper.pixelplay.ui.theme.hasSameColorsAs
import com.theveloper.pixelplay.ui.theme.withPlainAccent

/**
 * Theme state for the player sheet.
 *
 * Expansion-dependent values ([miniAlpha], elevation) are **no longer** included here.
 * They are computed inline in the consuming composable's `graphicsLayer` / `derivedStateOf`,
 * reading directly from the [Animatable] expansion fraction during the draw phase.
 * This eliminates per-frame recomposition that the old [Transition]-based approach caused.
 *
 * The album colour fade is exposed as [State]s, never as values: whoever reads
 * `albumSchemeState.value` subscribes to every frame of the ~0.35 s fade, so it must only be
 * read inside a small restart scope (see `ProvidePlayerScheme`) or at draw time.
 * Subtrees that are not on screen read [targetSchemeState] instead, which only changes once
 * per song. [miniAppearProgress] is read in `graphicsLayer` only.
 *
 * All of them are the cover's colours turned up ([ColorSchemePair.vivid]). The lyrics keep the
 * quieter scheme they always had: [lyricsSchemeState] and [lyricsTargetSchemeState].
 */
@Stable
internal class SheetThemeState(
    val albumSchemeState: State<ColorScheme>,
    val targetSchemeState: State<ColorScheme>,
    val lyricsSchemeState: State<ColorScheme>,
    val lyricsTargetSchemeState: State<ColorScheme>,
    /** The player stands on the cover's own colours, not on a plain surface. */
    val coverGround: Boolean,
    val isPreparingPlayback: Boolean,
    val miniAppearProgress: Animatable<Float, AnimationVector1D>
)

/** What the player wears, and what the lyrics over it keep wearing. */
@Immutable
internal class SheetSchemes(val player: ColorScheme, val lyrics: ColorScheme) {
    companion object {
        /**
         * With the system's high contrast text on, the player stays with the calm scheme: its plain
         * surface is further away from the text than any colour of the cover.
         */
        fun of(pair: ColorSchemePair, isDarkTheme: Boolean, highContrastText: Boolean): SheetSchemes {
            val calm = if (isDarkTheme) pair.dark else pair.light
            val vivid = pair.vivid?.takeUnless { highContrastText } ?: return plain(calm)
            return SheetSchemes(player = if (isDarkTheme) vivid.dark else vivid.light, lyrics = calm)
        }

        /** Not made from a cover: the player's fills have the colour of the accented words. */
        fun plain(scheme: ColorScheme) = SheetSchemes(player = scheme.withPlainAccent(), lyrics = scheme)
    }
}

internal fun <T : Any> resolvePlayerSheetTargetScheme(
    isAlbumArtTheme: Boolean,
    hasAlbumArt: Boolean,
    currentSongActiveScheme: T?,
    lastAlbumScheme: T?,
    systemColorScheme: T
): T {
    return when {
        !isAlbumArtTheme || !hasAlbumArt -> systemColorScheme
        currentSongActiveScheme != null -> currentSongActiveScheme
        lastAlbumScheme != null -> lastAlbumScheme
        else -> systemColorScheme
    }
}

@Composable
internal fun rememberSheetThemeState(
    activePlayerSchemePair: ColorSchemePair?,
    isDarkTheme: Boolean,
    playerThemePreference: String,
    currentSong: Song?,
    themedAlbumArtUri: String?,
    preparingSongId: String?,
    systemColorScheme: ColorScheme
): SheetThemeState {
    val isAlbumArtTheme = playerThemePreference == ThemePreference.ALBUM_ART
    val hasAlbumArt = !currentSong?.albumArtUriString.isNullOrBlank()

    val highContrastText = LocalHighContrastText.current
    val activePlayerScheme = remember(activePlayerSchemePair, isDarkTheme, highContrastText) {
        activePlayerSchemePair?.let { SheetSchemes.of(it, isDarkTheme, highContrastText) }
    }
    val currentSongActiveScheme = remember(
        activePlayerScheme,
        currentSong?.albumArtUriString,
        themedAlbumArtUri
    ) {
        if (
            activePlayerScheme != null &&
            hasAlbumArt &&
            currentSong.albumArtUriString == themedAlbumArtUri
        ) {
            activePlayerScheme
        } else {
            null
        }
    }

    var lastAlbumScheme by remember { mutableStateOf<SheetSchemes?>(null) }
    var lastAlbumSchemeSongId by remember { mutableStateOf<String?>(null) }
    // When song changes, keep lastAlbumScheme as cross-song fallback
    // to prevent flicker to system color while new color loads.
    // Only update the tracked song ID so the new scheme replaces it once ready.
    LaunchedEffect(currentSong?.id) {
        if (currentSong?.id != lastAlbumSchemeSongId) {
            lastAlbumSchemeSongId = currentSong?.id
        }
    }
    LaunchedEffect(currentSongActiveScheme, currentSong?.id) {
        val currentSongId = currentSong?.id
        if (currentSongId != null && currentSongActiveScheme != null) {
            lastAlbumScheme = currentSongActiveScheme
            lastAlbumSchemeSongId = currentSongId
        }
    }

    val isPreparingPlayback = remember(preparingSongId, currentSong?.id) {
        preparingSongId != null && preparingSongId == currentSong?.id
    }

    // Capture nullable var for smart-cast
    val lastAlbumSchemeSnapshot = lastAlbumScheme

    val systemSchemes = remember(systemColorScheme) { SheetSchemes.plain(systemColorScheme) }

    // Cross-song fallback is only valid while a new track with usable album art is still loading.
    // Tracks without art must resolve directly to the system scheme, otherwise previous colors stick.
    val rawAlbumColorScheme = resolvePlayerSheetTargetScheme(
        isAlbumArtTheme = isAlbumArtTheme,
        hasAlbumArt = hasAlbumArt,
        currentSongActiveScheme = currentSongActiveScheme,
        lastAlbumScheme = lastAlbumSchemeSnapshot,
        systemColorScheme = systemSchemes
    )

    // --- Batch Color Animation ---
    // Instead of 34×2 = 68 independent animateColorAsState (one Spring coroutine each),
    // we use a single Animatable<Float> progress [0,1] that interpolates between the
    // previous and the new target ColorScheme manually. The mini player and the full player
    // share this one animation (their targets are identical).
    val batchScheme = rememberBatchAnimatedColorScheme(rawAlbumColorScheme)

    val miniAppearProgress = remember { Animatable(0f) }
    LaunchedEffect(currentSong?.id) {
        if (currentSong == null) {
            miniAppearProgress.snapTo(0f)
        } else if (miniAppearProgress.value < 1f) {
            miniAppearProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
            )
        }
    }

    // NOTE: miniAlpha, the mini-appear alpha/scale and effectivePlayerAreaElevation are not
    // computed here. Reading an animating value in this (non-restartable) function would
    // recompose the whole UnifiedPlayerSheetV2 on every frame. They are read at their
    // consumption sites instead:
    //   - miniAlpha / miniAppearProgress → inside graphicsLayer
    //   - elevation → inside derivedStateOf for visualCardShadowElevation
    //   - card background → drawn from albumSchemeState at draw time

    val coverGround = isAlbumArtTheme && !highContrastText
    return remember(batchScheme, miniAppearProgress, isPreparingPlayback, coverGround) {
        SheetThemeState(
            albumSchemeState = batchScheme.animated,
            targetSchemeState = batchScheme.target,
            lyricsSchemeState = batchScheme.lyricsAnimated,
            lyricsTargetSchemeState = batchScheme.lyricsTarget,
            coverGround = coverGround,
            isPreparingPlayback = isPreparingPlayback,
            miniAppearProgress = miniAppearProgress
        )
    }
}

internal class BatchAnimatedColorScheme(
    /** The interpolated scheme; changes on every frame of a fade. */
    val animated: State<ColorScheme>,
    /** The scheme the fade is heading to; changes once per target change. */
    val target: State<ColorScheme>,
    /** Both again for the lyrics: the same fade, worked out only while something reads it. */
    val lyricsAnimated: State<ColorScheme>,
    val lyricsTarget: State<ColorScheme>
)

/**
 * Animates a [ColorScheme] transition using a single [Animatable]<Float> progress value
 * instead of 34 independent [animateColorAsState] calls.
 *
 * When [target] changes, a spring from 0→1 is run once, and the interpolated scheme is
 * derived from it. This reduces the number of running Springs from 34 → 1 and eliminates
 * the 34 concurrent [State] reads that were triggering recomposition on every animation frame.
 */
@Composable
private fun rememberBatchAnimatedColorScheme(target: SheetSchemes): BatchAnimatedColorScheme {
    val progress = remember { Animatable(1f) }
    val fromSchemeState = remember { mutableStateOf(target) }
    val toSchemeState = remember { mutableStateOf(target) }

    LaunchedEffect(target) {
        // ColorScheme has no equals, so `==` is identity. A new instance with the very same colours
        // would otherwise run a full fade that changes no pixel (and recompose every reader of it).
        val to = toSchemeState.value
        if (to.player.hasSameColorsAs(target.player) && to.lyrics.hasSameColorsAs(target.lyrics)) {
            return@LaunchedEffect
        }
        // Snapshot current interpolated state as the new "from"
        val from = fromSchemeState.value
        fromSchemeState.value = SheetSchemes(
            player = lerpColorScheme(from.player, to.player, progress.value),
            lyrics = lerpColorScheme(from.lyrics, to.lyrics, progress.value)
        )
        toSchemeState.value = target
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            // Snappier than the old StiffnessLow so the palette resolves in step with the
            // (now faster) carousel skip animation instead of trailing behind it.
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
        )
    }

    // Returned as State: only the scopes that read `.value` follow the fade.
    return remember {
        fun animated(which: (SheetSchemes) -> ColorScheme) = derivedStateOf {
            val p = progress.value
            val to = which(toSchemeState.value)
            if (p >= 1f) to else lerpColorScheme(which(fromSchemeState.value), to, p)
        }
        BatchAnimatedColorScheme(
            animated = animated { it.player },
            target = derivedStateOf { toSchemeState.value.player },
            lyricsAnimated = animated { it.lyrics },
            lyricsTarget = derivedStateOf { toSchemeState.value.lyrics }
        )
    }
}

/**
 * Manually interpolates every field of two [ColorScheme]s by [t] ∈ [0, 1].
 * Called once per animation frame (inside [derivedStateOf]) — O(29) lerp ops, negligible CPU.
 */
internal fun lerpColorScheme(from: ColorScheme, to: ColorScheme, t: Float): ColorScheme =
    to.copy(
        primary                = lerp(from.primary, to.primary, t),
        onPrimary              = lerp(from.onPrimary, to.onPrimary, t),
        primaryContainer       = lerp(from.primaryContainer, to.primaryContainer, t),
        onPrimaryContainer     = lerp(from.onPrimaryContainer, to.onPrimaryContainer, t),
        secondary              = lerp(from.secondary, to.secondary, t),
        onSecondary            = lerp(from.onSecondary, to.onSecondary, t),
        secondaryContainer     = lerp(from.secondaryContainer, to.secondaryContainer, t),
        onSecondaryContainer   = lerp(from.onSecondaryContainer, to.onSecondaryContainer, t),
        tertiary               = lerp(from.tertiary, to.tertiary, t),
        onTertiary             = lerp(from.onTertiary, to.onTertiary, t),
        tertiaryContainer      = lerp(from.tertiaryContainer, to.tertiaryContainer, t),
        onTertiaryContainer    = lerp(from.onTertiaryContainer, to.onTertiaryContainer, t),
        surface                = lerp(from.surface, to.surface, t),
        onSurface              = lerp(from.onSurface, to.onSurface, t),
        surfaceVariant         = lerp(from.surfaceVariant, to.surfaceVariant, t),
        onSurfaceVariant       = lerp(from.onSurfaceVariant, to.onSurfaceVariant, t),
        background             = lerp(from.background, to.background, t),
        onBackground           = lerp(from.onBackground, to.onBackground, t),
        inverseSurface         = lerp(from.inverseSurface, to.inverseSurface, t),
        inverseOnSurface       = lerp(from.inverseOnSurface, to.inverseOnSurface, t),
        inversePrimary         = lerp(from.inversePrimary, to.inversePrimary, t),
        surfaceContainerLowest = lerp(from.surfaceContainerLowest, to.surfaceContainerLowest, t),
        surfaceContainerLow    = lerp(from.surfaceContainerLow, to.surfaceContainerLow, t),
        surfaceContainer       = lerp(from.surfaceContainer, to.surfaceContainer, t),
        surfaceContainerHigh   = lerp(from.surfaceContainerHigh, to.surfaceContainerHigh, t),
        surfaceContainerHighest = lerp(from.surfaceContainerHighest, to.surfaceContainerHighest, t),
        outline                = lerp(from.outline, to.outline, t),
        outlineVariant         = lerp(from.outlineVariant, to.outlineVariant, t),
        surfaceTint            = lerp(from.surfaceTint, to.surfaceTint, t),
        error                  = lerp(from.error, to.error, t),
        onError                = lerp(from.onError, to.onError, t),
        errorContainer         = lerp(from.errorContainer, to.errorContainer, t),
        onErrorContainer       = lerp(from.onErrorContainer, to.onErrorContainer, t),
        scrim                  = lerp(from.scrim, to.scrim, t),
        surfaceBright          = lerp(from.surfaceBright, to.surfaceBright, t),
        surfaceDim             = lerp(from.surfaceDim, to.surfaceDim, t),
    )
