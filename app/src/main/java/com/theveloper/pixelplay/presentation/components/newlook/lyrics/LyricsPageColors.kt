package com.theveloper.pixelplay.presentation.components.newlook.lyrics

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/**
 * The colours of the lyrics page's buttons for a song without colours of its own. The page is dark in both
 * themes, so they come from the roles that are the same in both.
 */
internal fun lyricsPageScheme(scheme: ColorScheme): ColorScheme = darkColorScheme(
    primary = scheme.primaryFixedDim,
    onPrimary = scheme.onPrimaryFixed,
    surfaceTint = scheme.primaryFixedDim,
    secondaryContainer = scheme.onPrimaryFixedVariant,
    onSecondaryContainer = scheme.primaryFixed,
    surface = scheme.onPrimaryFixed.copy(alpha = 0.4f).compositeOver(Color.Black),
    onSurface = Color.White,
    onSurfaceVariant = scheme.primaryFixed.copy(alpha = 0.8f).compositeOver(Color.Black),
)
