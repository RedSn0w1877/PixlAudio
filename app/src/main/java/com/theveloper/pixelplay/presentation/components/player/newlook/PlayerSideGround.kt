package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import com.theveloper.pixelplay.data.preferences.PlayerAmbientStyle
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import com.theveloper.pixelplay.ui.theme.CoverColors
import com.theveloper.pixelplay.ui.theme.accentFill
import kotlin.math.max

/**
 * Under the player on its side: the cover's colours, and over them the [background] the listener
 * picked, if any. The colours alone need nothing between them and the text. Over a background as
 * much of them comes back beside the cover as text and buttons need, and nothing behind the cover.
 *
 * @param change how the colours of a new song come in, as in [PlayerGround].
 */
@Composable
internal fun PlayerSideGround(
    albumArtUri: String?,
    look: GroundLook,
    scheme: PageScheme,
    change: () -> PlayerGroundMath.Change,
    style: PlayerAmbientStyle,
    background: @Composable (Modifier) -> Unit,
) {
    val grounds = rememberPassingGrounds(albumArtUri, change)
    Box(Modifier.fillMaxSize()) {
        PassingGroundFill(grounds, look, Modifier.fillMaxSize())
        if (style != PlayerAmbientStyle.OFF) {
            background(Modifier.fillMaxSize())
            SideCalm(grounds, look, scheme, style)
        }
    }
}

@Composable
private fun SideCalm(grounds: FadeTrack<CoverColors?>, look: GroundLook, scheme: PageScheme, style: PlayerAmbientStyle) {
    // Worked out for the song the page is heading for, so once per song, and then it glides there.
    val target = scheme.target
    val colors = grounds.stops.last().value
    val goal = remember(style, look, target, colors) {
        sideCalmingShare(style, look, target, colors?.darkest ?: 0f, colors?.brightest ?: 1f)
    }
    val share = animateFloatAsState(goal, spring(stiffness = PlayerGroundMath.COVER_STIFFNESS), label = "sideCalm")
    // A layer of its own: the moving background under it does not draw this again.
    CalmingGroundFill(grounds, look, { share.value }, Modifier.fillMaxSize().graphicsLayer { })
}

/**
 * How much of the ground has to come back over a background of [style]. [darkest] and [brightest]
 * are the greys of the cover, for the style that shows the cover itself.
 */
internal fun sideCalmingShare(
    style: PlayerAmbientStyle,
    look: GroundLook,
    scheme: ColorScheme,
    darkest: Float,
    brightest: Float,
): Float {
    val surface = scheme.surface.grey()
    val range = if (look.darkTheme) CoverColorMath.DARK_GROUND else CoverColorMath.LIGHT_GROUND
    fun ground(lightness: Double) = if (look.colorful) CoverColorMath.greyOfLightness(lightness).toFloat() else surface
    // The spot of the ground that is closest to the text.
    val under = ground(if (look.darkTheme) range.endInclusive else range.start)
    fun over(grey: Float, opacity: Float) = under + (grey - under) * opacity
    // The strongest each style gets.
    val behind = when (style) {
        PlayerAmbientStyle.OFF -> return 0f
        PlayerAmbientStyle.BLENDED_COVER -> floatArrayOf(over(darkest, SideBackground.COVER), over(brightest, SideBackground.COVER))
        PlayerAmbientStyle.FLOWING_GRADIENT -> scheme.glows().map { over(it.grey(), SideBackground.GLOWS_TOGETHER) }.toFloatArray()
        PlayerAmbientStyle.LOW_POLY_MESH -> floatArrayOf(
            over(scheme.tertiary.grey(), SideBackground.MESH_LINE),
            over(scheme.tertiaryContainer.grey(), SideBackground.MESH_DOT),
        )
        PlayerAmbientStyle.AUDIO_WAVEFORM -> floatArrayOf(over(scheme.accentFill.grey(), SideBackground.WAVE_TOP))
    }
    val forText = PlayerGroundMath.calmingShare(behind, under, PlayerInk.quiet(scheme).grey())
    // Lines, dots and bars are thin: a button keeps its edge between them. The cover lies behind it as a whole.
    if (style != PlayerAmbientStyle.BLENDED_COVER) return forText
    // [surface] is the ground at its lower end, in the hue it has there; its middle can be brighter or darker.
    val forButtons = floatArrayOf(surface, ground((range.start + range.endInclusive) / 2)).maxOf { middle ->
        val spots = floatArrayOf(darkest, brightest).map { middle + (it - middle) * SideBackground.COVER }.toFloatArray()
        SideBackground.shareForButtons(spots, middle, scheme.secondaryContainer.grey(), look.darkTheme)
    }
    return max(forText, forButtons)
}

/** The three colours of the flowing gradient, see [SideBackground.glow]. */
internal fun ColorScheme.glows(): List<Color> = listOf(primaryContainer, tertiaryContainer, secondaryContainer).map {
    Color(SideBackground.glow(surface = surface.toArgb(), button = secondaryContainer.toArgb(), tint = it.toArgb()))
}
