package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.LayoutDirection
import com.theveloper.pixelplay.data.preferences.PlayerAmbientStyle
import com.theveloper.pixelplay.presentation.components.hero.ScrimTint
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import com.theveloper.pixelplay.ui.theme.CoverColors

/**
 * Under the player on its side: the cover's colours, and over them the [background] the listener
 * picked, if any. The colours alone need nothing between them and the text. A background gets
 * exactly as much plain surface behind the text as keeps it readable, and none behind the cover.
 */
@Composable
internal fun PlayerSideGround(
    albumArtUri: String?,
    look: GroundLook,
    scheme: () -> ColorScheme,
    style: PlayerAmbientStyle,
    background: @Composable (Modifier) -> Unit,
) {
    val ground = rememberFadingCoverGround(albumArtUri)
    Box(Modifier.fillMaxSize()) {
        GroundFill(ground, look.colorful, look.darkTheme, look.surface, Modifier.fillMaxSize())
        if (style != PlayerAmbientStyle.OFF) {
            background(Modifier.fillMaxSize())
            SideCalm(ground, look, scheme, style)
        }
    }
}

@Composable
private fun SideCalm(ground: CoverGround, look: GroundLook, scheme: () -> ColorScheme, style: PlayerAmbientStyle) {
    val tint = remember { ScrimTint() }
    val share = remember(style, look) { CalmingShare(style, look) }
    Spacer(
        Modifier
            .fillMaxSize()
            // A layer of its own: the moving background under it does not draw this again.
            .graphicsLayer { }
            .drawWithCache {
                val stops = arrayOf(0.26f to Color.Transparent, 0.52f to Color.Black, 1f to Color.Black)
                val mask = if (layoutDirection == LayoutDirection.Ltr) {
                    Brush.horizontalGradient(*stops)
                } else {
                    Brush.horizontalGradient(*stops, startX = size.width, endX = 0f)
                }
                onDrawBehind {
                    val now = scheme()
                    val alpha = share.of(now, ground.colors)
                    if (alpha > 0f) drawRect(mask, alpha = alpha, colorFilter = tint.filterFor(now.surface))
                }
            }
    )
}

/** [PlayerGroundMath.calmingShare] for a background style, worked out once per song. */
private class CalmingShare(private val style: PlayerAmbientStyle, private val look: GroundLook) {
    private var scheme: ColorScheme? = null
    private var colors: CoverColors? = null
    private var share = 0f

    fun of(scheme: ColorScheme, colors: CoverColors?): Float {
        if (scheme !== this.scheme || colors !== this.colors) {
            this.scheme = scheme
            this.colors = colors
            share = sideCalmingShare(style, look, scheme, colors?.darkest ?: 0f, colors?.brightest ?: 1f)
        }
        return share
    }
}

/** [darkest] and [brightest] are the greys of the cover, for the style that shows the cover itself. */
internal fun sideCalmingShare(
    style: PlayerAmbientStyle,
    look: GroundLook,
    scheme: ColorScheme,
    darkest: Float,
    brightest: Float,
): Float {
    val surface = scheme.surface.grey()
    // The spot of the ground that is closest to the text.
    val under = if (!look.colorful) surface else CoverColorMath.greyOfLightness(
        if (look.darkTheme) CoverColorMath.DARK_GROUND.endInclusive else CoverColorMath.LIGHT_GROUND.start
    ).toFloat()
    fun over(grey: Float, opacity: Float) = under + (grey - under) * opacity
    // The strongest each style gets, as PlayerAmbientEffects draws it.
    val behind = when (style) {
        PlayerAmbientStyle.OFF -> return 0f
        PlayerAmbientStyle.BLENDED_COVER -> floatArrayOf(over(darkest, 0.5f), over(brightest, 0.5f))
        PlayerAmbientStyle.FLOWING_GRADIENT -> floatArrayOf(
            over(scheme.primaryContainer.grey(), 0.77f),
            over(scheme.tertiaryContainer.grey(), 0.77f),
        )
        PlayerAmbientStyle.LOW_POLY_MESH -> floatArrayOf(
            over(scheme.tertiary.grey(), 0.18f),
            over(scheme.tertiaryContainer.grey(), 0.35f),
        )
        PlayerAmbientStyle.AUDIO_WAVEFORM -> floatArrayOf(over(scheme.primary.grey(), 0.35f))
    }
    return PlayerGroundMath.calmingShare(behind, surface, PlayerInk.quiet(scheme).grey())
}

private fun Color.grey(): Float = CoverColorMath.greyOf(CoverColorMath.luminance(toArgb())).toFloat()
