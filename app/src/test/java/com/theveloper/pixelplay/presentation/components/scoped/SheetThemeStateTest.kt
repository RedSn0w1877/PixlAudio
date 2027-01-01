package com.theveloper.pixelplay.presentation.components.scoped

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemePair
import org.junit.Test

class SheetThemeStateTest {

    private val systemScheme = lightColorScheme(primary = Color(0xFF336699))
    private val activeAlbumScheme = lightColorScheme(primary = Color(0xFFAA2244))
    private val previousAlbumScheme = lightColorScheme(primary = Color(0xFF228855))

    @Test
    fun resolvePlayerSheetTargetScheme_withoutAlbumArt_usesSystemScheme() {
        val resolved = resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = true,
            hasAlbumArt = false,
            currentSongActiveScheme = null,
            lastAlbumScheme = previousAlbumScheme,
            systemColorScheme = systemScheme
        )

        assertThat(resolved).isSameInstanceAs(systemScheme)
    }

    @Test
    fun resolvePlayerSheetTargetScheme_withPendingAlbumPalette_reusesPreviousAlbumScheme() {
        val resolved = resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = true,
            hasAlbumArt = true,
            currentSongActiveScheme = null,
            lastAlbumScheme = previousAlbumScheme,
            systemColorScheme = systemScheme
        )

        assertThat(resolved).isSameInstanceAs(previousAlbumScheme)
    }

    @Test
    fun resolvePlayerSheetTargetScheme_withReadyAlbumPalette_usesCurrentAlbumScheme() {
        val resolved = resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = true,
            hasAlbumArt = true,
            currentSongActiveScheme = activeAlbumScheme,
            lastAlbumScheme = previousAlbumScheme,
            systemColorScheme = systemScheme
        )

        assertThat(resolved).isSameInstanceAs(activeAlbumScheme)
    }

    private val calm = ColorSchemePair(light = systemScheme, dark = activeAlbumScheme)
    private val turnedUp = calm.copy(vivid = ColorSchemePair(light = previousAlbumScheme, dark = previousAlbumScheme))

    @Test
    fun sheetSchemes_playerTakesTheTurnedUpColours_lyricsKeepTheirs() {
        val schemes = SheetSchemes.of(turnedUp, isDarkTheme = true, highContrastText = false)

        assertThat(schemes.player).isSameInstanceAs(previousAlbumScheme)
        assertThat(schemes.lyrics).isSameInstanceAs(activeAlbumScheme)
    }

    @Test
    fun sheetSchemes_withHighContrastText_playerStaysCalm() {
        val schemes = SheetSchemes.of(turnedUp, isDarkTheme = false, highContrastText = true)

        assertThat(schemes.player).isSameInstanceAs(systemScheme)
        assertThat(schemes.lyrics).isSameInstanceAs(systemScheme)
    }

    @Test
    fun sheetSchemes_withoutColoursFromTheCover_playerUsesTheCalmScheme() {
        val schemes = SheetSchemes.of(calm, isDarkTheme = false, highContrastText = false)

        assertThat(schemes.player).isSameInstanceAs(systemScheme)
    }
}
