package com.theveloper.pixelplay.presentation.viewmodel

import androidx.compose.material3.ColorScheme

data class ColorSchemePair(
    val light: ColorScheme,
    val dark: ColorScheme,
    /**
     * The same cover with its colours turned up ([com.theveloper.pixelplay.ui.theme.CoverColors]).
     * Only the playing song's pair has it, for the player, its queue and its menus. Null for
     * everything else, and when the cover could not be read.
     */
    val vivid: ColorSchemePair? = null
)
