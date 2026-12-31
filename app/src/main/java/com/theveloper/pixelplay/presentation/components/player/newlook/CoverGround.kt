package com.theveloper.pixelplay.presentation.components.player.newlook

import android.graphics.BitmapShader
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.hero.ScrimTint
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import com.theveloper.pixelplay.ui.theme.CoverColors
import com.theveloper.pixelplay.ui.theme.CoverColorsCache
import kotlin.math.min

/*
 * The ground of the player: the cover's own blurred colours over the whole page ([CoverColors]).
 * Until they are made, and with high contrast text for good, it is the scheme's plain surface.
 *
 * Shaders are built once per size and cover. A frame only draws rects with them.
 */

/** The colours of one cover. When they are made only now, they fade in over the plain surface. */
@Stable
internal class CoverGround(colors: CoverColors?) {
    var colors by mutableStateOf(colors)
        private set

    private val fade = Animatable(1f)

    /** 0 = still the plain surface, 1 = these colours alone. Read it while drawing. */
    val share: Float get() = if (colors == null) 0f else fade.value

    internal suspend fun arrive(made: CoverColors) {
        fade.snapTo(0f)
        colors = made
        // The buttons get the same colours in the same moment, on the same spring.
        fade.animateTo(1f, spring(stiffness = PlayerGroundMath.COVER_STIFFNESS, visibilityThreshold = 0.002f))
    }
}

/** For a page that belongs to one cover: another [uri] starts afresh, at once when it is in memory. */
@Composable
internal fun rememberCoverGround(uri: String?): CoverGround {
    val context = LocalContext.current.applicationContext
    val ground = remember(uri) { CoverGround(CoverColorsCache.peek(uri)) }
    LaunchedEffect(ground) {
        if (ground.colors == null && !uri.isNullOrBlank()) CoverColorsCache.get(context, uri)?.let { ground.arrive(it) }
    }
    return ground
}

/**
 * For a page that stays while the song changes: the old colours turn into the new ones once those
 * are made. Null among them stands for the plain surface: a song without a cover.
 */
@Composable
internal fun rememberPassingGrounds(uri: String?, change: () -> PlayerGroundMath.Change): FadeTrack<CoverColors?> {
    val context = LocalContext.current.applicationContext
    val grounds = remember { FadeTrack(CoverColorsCache.peek(uri)) }
    fun show(colors: CoverColors?) {
        if (colors !== grounds.current) grounds.show(colors, change())
    }
    // During composition, as for the buttons' colours: an effect would come a frame later than they do.
    val ready = remember(uri) {
        val made = CoverColorsCache.peek(uri)
        (made != null || uri.isNullOrBlank()).also { if (it) Snapshot.withoutReadObservation { show(made) } }
    }
    LaunchedEffect(uri) {
        if (!ready && uri != null) show(CoverColorsCache.get(context, uri))
    }
    LaunchedEffect(grounds, grounds.run) { everyFrame(grounds::advance) }
    return grounds
}

/**
 * The bare ground under a cover, which only a drag or a cover that is still loading shows: it ends
 * at [melt], where the cover's own [CoverMelt] takes over.
 */
@Composable
internal fun GroundFill(
    ground: CoverGround,
    look: GroundLook,
    melt: (Size) -> PlayerGroundMath.Melt,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier.drawWithCache {
            if (size.isEmpty()) return@drawWithCache onDrawBehind { }
            val colored = if (look.colorful) ground.colors?.let { groundBrush(it, look.darkTheme, size) } else null
            val upper = Size(size.width, melt(size).end.coerceIn(0f, size.height))
            onDrawBehind {
                val share = if (colored == null) 0f else ground.share
                if (share < 1f) drawRect(look.surface(), size = upper)
                if (colored != null) drawRect(colored, size = upper, alpha = share)
            }
        }
    )
}

/** The grounds of a page that stays, over all of it. */
@Composable
internal fun PassingGroundFill(grounds: FadeTrack<CoverColors?>, look: GroundLook, modifier: Modifier = Modifier) {
    Spacer(
        modifier.drawWithCache {
            if (size.isEmpty()) return@drawWithCache onDrawBehind { }
            val stops = grounds.stops
            val brushes = stops.map { stop ->
                if (look.colorful) stop.value?.let { groundBrush(it, look.darkTheme, size) } else null
            }
            onDrawBehind {
                // Everything under the last opaque one is out of sight.
                val from = stops.indexOfLast { grounds.alpha(it.step) >= 1f }.coerceAtLeast(0)
                for (i in from until stops.size) {
                    val alpha = grounds.alpha(stops[i].step)
                    if (alpha <= 0f) continue
                    val brush = brushes[i]
                    if (brush != null) drawRect(brush, alpha = alpha) else drawRect(look.surface(), alpha = alpha)
                }
            }
        }
    )
}

/**
 * The same grounds once more, over a background that would take text and buttons their contrast:
 * nothing at the cover's side, [share] of them (read while drawing) from the middle of the page on.
 */
@Composable
internal fun CalmingGroundFill(
    grounds: FadeTrack<CoverColors?>,
    look: GroundLook,
    share: () -> Float,
    modifier: Modifier = Modifier,
) {
    val tint = remember { ScrimTint() }
    Spacer(
        modifier.drawWithCache {
            if (size.isEmpty()) return@drawWithCache onDrawBehind { }
            val toRight = layoutDirection == LayoutDirection.Ltr
            val mask = LinearGradient(
                if (toRight) 0f else size.width, 0f, if (toRight) size.width else 0f, 0f,
                intArrayOf(0, 0, 0xFF shl 24, 0xFF shl 24),
                floatArrayOf(0f, 0.26f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
            val plain = ShaderBrush(mask)
            val stops = grounds.stops
            val brushes = stops.map { stop ->
                if (look.colorful) stop.value?.let { maskedGround(it, look.darkTheme, size, mask) } else null
            }
            onDrawBehind {
                val whole = share()
                if (whole <= 0f) return@onDrawBehind
                for (i in stops.indices) {
                    // What lies over it takes its part, so that all of them together make [whole].
                    val above = if (i < stops.lastIndex) grounds.alpha(stops[i + 1].step) else 0f
                    val alpha = grounds.alpha(stops[i].step) * whole * (1f - above) / (1f - whole * above)
                    if (above >= 1f || alpha <= 0f) continue
                    val brush = brushes[i]
                    if (brush != null) drawRect(brush, alpha = alpha)
                    else drawRect(plain, alpha = alpha, colorFilter = tint.filterFor(look.surface()))
                }
            }
        }
    )
}

/**
 * Paints the grounds of a page over whatever is there already, inside [strips] and as opaque as the
 * mask is there (only its alpha counts): the same picture as if the things under it faded out.
 *
 * At rest that is one rectangle per strip. While one ground turns into the next, the two are first put
 * together in a small layer of the strip's size: laid through the mask one after the other, the old one
 * would be seen for too long where the mask is half open.
 *
 * @param share how much of all that, 0 to 1. Read while drawing.
 * @param strips made once per size, and whenever a state read in it changes.
 */
internal fun Modifier.groundThrough(
    grounds: FadeTrack<CoverColors?>,
    look: GroundLook,
    share: () -> Float = { 1f },
    strips: CacheDrawScope.() -> GroundStrips,
): Modifier = drawWithCache {
    if (size.isEmpty()) return@drawWithCache onDrawBehind { }
    val at = strips()
    val mask = ShaderBrush(at.mask)
    val tint = ScrimTint()
    val stops = grounds.stops
    val last = stops.last().value?.takeIf { look.colorful }?.let { maskedGround(it, look.darkTheme, size, at.mask) }
    val passing = if (stops.size < 2) emptyList() else stops.map { stop ->
        if (look.colorful) stop.value?.let { groundBrush(it, look.darkTheme, size) } else null
    }
    val layer = Paint()
    onDrawBehind {
        val whole = share()
        if (whole <= 0f) return@onDrawBehind
        layer.alpha = whole
        val changing = passing.isNotEmpty() && grounds.alpha(stops.last().step) < 1f
        for (strip in at.strips) {
            if (!changing) {
                if (last != null) drawRect(last, strip.topLeft, strip.size, whole)
                else drawRect(mask, strip.topLeft, strip.size, whole, colorFilter = tint.filterFor(look.surface()))
                continue
            }
            drawIntoCanvas { canvas ->
                canvas.saveLayer(strip, layer)
                for (i in stops.indices) {
                    val alpha = grounds.alpha(stops[i].step)
                    if (alpha <= 0f) continue
                    val brush = passing[i]
                    if (brush != null) drawRect(brush, strip.topLeft, strip.size, alpha = alpha)
                    else drawRect(look.surface(), strip.topLeft, strip.size, alpha = alpha)
                }
                drawRect(mask, strip.topLeft, strip.size, blendMode = BlendMode.DstIn)
                canvas.restore()
            }
        }
    }
}

/** Where a ground is painted once more, see [groundThrough]. */
internal class GroundStrips(val mask: Shader, val strips: List<Rect>)

/**
 * What lies over a cover: the ground rising through it from below, and the scrim that carries the
 * white clock. Nothing else is in between, so the cover melts straight into its own colours.
 */
@Composable
internal fun CoverMelt(
    ground: CoverGround,
    look: GroundLook,
    melt: (Size) -> PlayerGroundMath.Melt,
    modifier: Modifier = Modifier,
) {
    val tint = remember { ScrimTint() }
    // Without its colours there is most likely no picture either, but its light placeholder
    // (OptimizedAlbumArt). The clock over it is white all the same.
    val bareScrim = PlayerGroundMath.statusScrimAlpha(MaterialTheme.colorScheme.surfaceContainerHigh.grey())
    Spacer(
        modifier.drawWithCache {
            if (size.isEmpty()) return@drawWithCache onDrawBehind { }
            val at = melt(size)
            val mask = meltMask(at)
            val plain = ShaderBrush(mask)
            val colors = ground.colors
            val colored = if (look.colorful && colors != null) {
                maskedGround(colors, look.darkTheme, size, mask)
            } else {
                null
            }
            val top = at.start.coerceIn(0f, size.height)
            val rest = Size(size.width, size.height - top)
            val scrimHeight = min(PlayerGroundMath.STATUS_SCRIM_DP.dp.toPx(), size.height)
            val scrim = statusScrim(scrimHeight)
            val scrimAlpha = colors?.let { PlayerGroundMath.statusScrimAlpha(it.topLight) } ?: bareScrim
            onDrawBehind {
                val share = if (colored == null) 0f else ground.share
                if (share < 1f) {
                    drawRect(plain, Offset(0f, top), rest, alpha = 1f - share, colorFilter = tint.filterFor(look.surface()))
                }
                if (colored != null) drawRect(colored, Offset(0f, top), rest, alpha = share)
                val dark = bareScrim + (scrimAlpha - bareScrim) * ground.share
                drawRect(scrim, size = Size(size.width, scrimHeight), alpha = dark)
            }
        }
    )
}

/** The grey, 0..1 as the screen counts, that is as bright as this colour. */
internal fun Color.grey(): Float = CoverColorMath.greyOf(CoverColorMath.luminance(toArgb())).toFloat()

private fun groundBrush(colors: CoverColors, dark: Boolean, size: Size): Brush = ShaderBrush(groundShader(colors, dark, size))

/** ComposeShader(dst, src, DST_IN): the ground's colour, the mask's alpha. */
private fun maskedGround(colors: CoverColors, dark: Boolean, size: Size, mask: Shader): Brush =
    ShaderBrush(ComposeShader(groundShader(colors, dark, size), mask, PorterDuff.Mode.DST_IN))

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
    IntArray(at.stops) { i -> ((1f - at.shareAt(i)) * 255f + 0.5f).toInt() shl 24 },
    FloatArray(at.stops) { i -> (at.stopAt(i) - at.start) / (at.end - at.start) },
    Shader.TileMode.CLAMP,
)

private const val SCRIM_STEPS = 6

/** Black, from the upper edge down to [height], where it is gone. */
internal fun statusScrim(height: Float): Brush = Brush.verticalGradient(
    *Array(SCRIM_STEPS + 1) { i ->
        val part = i / SCRIM_STEPS.toFloat()
        part to Color.Black.copy(alpha = PlayerGroundMath.statusScrimAt(part))
    },
    startY = 0f,
    endY = height,
)
