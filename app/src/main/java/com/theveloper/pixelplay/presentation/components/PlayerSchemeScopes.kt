package com.theveloper.pixelplay.presentation.components

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/*
 * The player's album colours fade over ~40 frames after every skip. Reading the animated
 * scheme in a big composable (the sheet, the full player host) recomposes all of it on every
 * one of those frames. These helpers are small restart scopes: the scheme is read inside them,
 * so a colour frame re-runs only the helper and whoever reads the provided colours.
 */

/**
 * Provides [scheme] as [LocalMaterialTheme]. The lambda is read here, in this function's own
 * restart scope, never in the caller's.
 */
@Composable
internal fun ProvidePlayerScheme(
    scheme: () -> ColorScheme,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalMaterialTheme provides scheme(), content = content)
}

/**
 * `MaterialTheme(colorScheme = scheme(), …)` with the outer typography and shapes, reading
 * [scheme] in this function's own restart scope.
 */
@Composable
internal fun PlayerSchemeMaterialTheme(
    scheme: () -> ColorScheme,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = scheme(),
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content
    )
}
