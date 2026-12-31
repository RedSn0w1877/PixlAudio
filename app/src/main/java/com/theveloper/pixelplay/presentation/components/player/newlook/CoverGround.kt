package com.theveloper.pixelplay.presentation.components.player.newlook

import android.graphics.BitmapShader
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.hero.ScrimTint
import com.theveloper.pixelplay.ui.theme.CoverColors
import com.theveloper.pixelplay.ui.theme.CoverColorsCache
import kotlin.math.min

/*
 * The ground of the player: the cover's own blurred colours over the whole page ([CoverColors]).
 * Until they are made, and with high contrast text for good, it is the scheme's plain surface.
 *
 * Shaders are built once per size and cover. A frame only draws rects with them.
 */

private const val GROUND_FADE_MS = 320

/** The colours of one cover on their way in. */
@Stable
internal class CoverGround(colors: CoverColors?) {
    var colors by mutableStateOf(colors)
        private set

    /** The colours before these, for a page that keeps its place while the song changes. */
    var before by mutableStateOf<CoverColors?>(null)
        private set

    private val fade = Animatable(1f)

    /** 0 = still what was there before, 1 = these colours alone. Read it while drawing. */
    val share: Float get() = if (colors == null && before == null) 0f else fade.value

    internal suspend fun fadeTo(next: CoverColors?) {
        if (next === colors) return
        before = colors
        colors = next
        fade.snapTo(0f)
        try {
            fade.animateTo(1f, tween(GROUND_FADE_MS))
        } finally {
            before = null
        }
    }
}

/** For a page that belongs to one cover: another [uri] starts afresh, at once when it is in memory. */
@Composable
internal fun rememberCoverGround(uri: String?): CoverGround {
    val context = LocalContext.current.applicationContext
    val ground = remember(uri) { CoverGround(CoverColorsCache.peek(uri)) }
    LaunchedEffect(ground) {
        if (ground.colors == null && !uri.isNullOrBlank()) ground.fadeTo(CoverColorsCache.get(context, uri))
    }
    return ground
}

/** For a page that stays: the old colours turn into the new ones. */
@Composable
internal fun rememberFadingCoverGround(uri: String?): CoverGround {
    val context = LocalContext.current.applicationContext
    val ground = remember { CoverGround(CoverColorsCache.peek(uri)) }
    LaunchedEffect(uri) {
        ground.fadeTo(if (uri.isNullOrBlank()) null else CoverColorsCache.get(context, uri))
    }
    return ground
}

/**
 * The bare ground. Upright the cover lies over it, so only a drag or a cover that is still loading
 * shows it there: with [melt] it ends where the cover's own [CoverMelt] takes over.
 */
@Composable
internal fun GroundFill(
    ground: CoverGround,
    colorful: Boolean,
    darkTheme: Boolean,
    surface: () -> Color,
    modifier: Modifier = Modifier,
    melt: ((Size) -> PlayerGroundMath.Melt)? = null,
) {
    Spacer(
        modifier.drawWithCache {
            if (size.isEmpty()) return@drawWithCache onDrawBehind { }
            val now = if (colorful) ground.colors?.let { groundBrush(it, darkTheme, size) } else null
            val before = if (colorful) ground.before?.let { groundBrush(it, darkTheme, size) } else null
            val upper = melt?.let { Size(size.width, it(size).end.coerceIn(0f, size.height)) } ?: size
            onDrawBehind {
                val share = if (now == null && before == null) 0f else ground.share
                if (share >= 1f && now != null) {
                    drawRect(now, size = upper)
                    return@onDrawBehind
                }
                drawRect(surface())
                if (before != null) drawRect(before, alpha = if (now != null) 1f else 1f - share)
                if (now != null) drawRect(now, alpha = share)
            }
        }
    )
}

/**
 * What lies over a cover: the ground rising through it from below, and the scrim that carries the
 * white clock. Nothing else is in between, so the cover melts straight into its own colours.
 */
@Composable
internal fun CoverMelt(
    ground: CoverGround,
    colorful: Boolean,
    darkTheme: Boolean,
    surface: () -> Color,
    melt: (Size) -> PlayerGroundMath.Melt,
    modifier: Modifier = Modifier,
) {
    val tint = remember { ScrimTint() }
    Spacer(
        modifier.drawWithCache {
            if (size.isEmpty()) return@drawWithCache onDrawBehind { }
            val at = melt(size)
            val mask = meltMask(at)
            val plain = ShaderBrush(mask)
            val colors = ground.colors
            val colored = if (colorful && colors != null) {
                // ComposeShader(dst, src, DST_IN): the ground's colour, the mask's alpha.
                ShaderBrush(ComposeShader(groundShader(colors, darkTheme, size), mask, PorterDuff.Mode.DST_IN))
            } else {
                null
            }
            val top = at.start.coerceIn(0f, size.height)
            val rest = Size(size.width, size.height - top)
            val scrimHeight = min(PlayerGroundMath.STATUS_SCRIM_DP.dp.toPx(), size.height)
            val scrim = statusScrim(scrimHeight)
            val scrimAlpha = colors?.let { PlayerGroundMath.statusScrimAlpha(it.topLight) }
            onDrawBehind {
                val share = if (colored == null) 0f else ground.share
                if (share < 1f) {
                    drawRect(plain, Offset(0f, top), rest, alpha = 1f - share, colorFilter = tint.filterFor(surface()))
                }
                if (colored != null) drawRect(colored, Offset(0f, top), rest, alpha = share)
                val calm = PlayerGroundMath.STATUS_SCRIM_ALPHA
                val dark = if (scrimAlpha == null) calm else calm + (scrimAlpha - calm) * ground.share
                drawRect(scrim, size = Size(size.width, scrimHeight), alpha = dark)
            }
        }
    )
}

private fun groundBrush(colors: CoverColors, dark: Boolean, size: Size): Brush = ShaderBrush(groundShader(colors, dark, size))

/** The tiny ground drawn over all of [size]. The enlarging is part of its blur. */
private fun groundShader(colors: CoverColors, dark: Boolean, size: Size): Shader {
    val picture = colors.ground(dark)
    return BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(Matrix().apply { setScale(size.width / picture.width, size.height / picture.height) })
        // Said outright: inside a ComposeShader the paint's own filter flag is not always honoured,
        // and without a filter the texels would show as blocks.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) filterMode = BitmapShader.FILTER_MODE_LINEAR
    }
}

/** Black, and as opaque as the ground is over the cover. */
private fun meltMask(at: PlayerGroundMath.Melt): Shader = LinearGradient(
    0f, at.start, 0f, at.end,
    intArrayOf(0, (at.groundAtKnee * 255f + 0.5f).toInt() shl 24, 0xFF shl 24),
    floatArrayOf(0f, (at.knee - at.start) / (at.end - at.start), 1f),
    Shader.TileMode.CLAMP,
)

private const val SCRIM_STEPS = 6

private fun statusScrim(height: Float): Brush = Brush.verticalGradient(
    *Array(SCRIM_STEPS + 1) { i ->
        val part = i / SCRIM_STEPS.toFloat()
        part to Color.Black.copy(alpha = PlayerGroundMath.statusScrimAt(part))
    },
    startY = 0f,
    endY = height,
)
