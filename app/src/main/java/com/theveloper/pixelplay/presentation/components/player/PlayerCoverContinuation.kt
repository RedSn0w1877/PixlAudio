package com.theveloper.pixelplay.presentation.components.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.platform.LocalContext
import com.theveloper.pixelplay.presentation.lyrics.background.ArtworkSpriteBaker
import com.theveloper.pixelplay.presentation.lyrics.background.SpriteBlur
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import timber.log.Timber

/*
 * The blurred continuation under the player's sharp cover ([PlayerFullBleed]): two pre-blurred
 * copies of the picture, baked once per cover on a background thread, drawn as two textured rects.
 *
 * Why baked bitmaps and not a RenderEffect blur on API 31+: HWUI re-runs a RenderEffect every time
 * the node is drawn, and the player redraws every frame while anything moves (the progress bar, the
 * swipe, the video), so the blur would be recomputed 60-120 times a second for a picture that never
 * changes. The 128 px copies are blurred once (a few ms), cost one bilinear-filtered rect each per
 * frame and look the same on API 30 (minSdk). The upscale is part of the softening.
 */

/**
 * The two blurred copies of one picture (opaque, real colours): [PlayerFullBleed.BLUR_TEXELS] wide,
 * the picture's rows then [PlayerFullBleed.reflectRows] of them mirrored below.
 */
@Immutable
internal class PlayerCoverBlur(val key: String, val soft: Bitmap, val deep: Bitmap)

/** Bakes [PlayerCoverBlur]s off the main thread, once per picture; the last few stay cached. */
internal object PlayerCoverBlurBaker {
    private val cache = LruCache<String, PlayerCoverBlur>(8)

    fun peek(key: String?): PlayerCoverBlur? = if (key.isNullOrBlank()) null else cache.get(key)

    /** The cover at [uri] (Coil fetches it, from its disk cache after the first time). */
    suspend fun bake(context: Context, uri: String): PlayerCoverBlur? {
        peek(uri)?.let { return it }
        return withContext(Dispatchers.Default) {
            try {
                val art = ArtworkSpriteBaker.decodeArt(context.applicationContext, uri, PlayerFullBleed.BLUR_TEXELS)
                    ?: return@withContext null
                ensureActive()
                bakePixels(uri, art, PlayerFullBleed.BLUR_TEXELS)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Player cover: failed to bake the blurred continuation")
                null
            }
        }
    }

    /** A picture already in memory ([art] = [size]² unpremultiplied ARGB), e.g. a video frame. */
    suspend fun bake(key: String, art: IntArray, size: Int): PlayerCoverBlur? {
        peek(key)?.let { return it }
        return withContext(Dispatchers.Default) {
            try {
                bakePixels(key, art, size)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Player cover: failed to bake a frame's continuation")
                null
            }
        }
    }

    /** Blocking: blurs [art] twice and caches the result under [key]. */
    fun bakePixels(key: String, art: IntArray, size: Int): PlayerCoverBlur {
        val softSigma = PlayerFullBleed.SOFT_SIGMA_FRACTION * size
        val deepSigma = PlayerFullBleed.DEEP_SIGMA_FRACTION * size
        // opaque = mirrored edges, so the blur at the picture's bottom edge already is the blur of
        // the picture continuing as its own reflection: extending it below is seamless.
        val soft = SpriteBlur.bakeSprite(art, size, 0, softSigma, opaque = true)
        val deep = SpriteBlur.bakeSprite(art, size, 0, deepSigma, opaque = true)
        val reflect = PlayerFullBleed.reflectRows(size)
        return PlayerCoverBlur(
            key = key,
            soft = extendedBitmap(soft, size, reflect),
            deep = extendedBitmap(deep, size, reflect),
        ).also { cache.put(key, it) }
    }

    /**
     * The [size]² blurred [pixels] with their last [reflect] rows mirrored below them: the
     * continuation is drawn with CLAMP, so the picture reflects for a short while, then its last
     * extended row (the picture's row size - reflect, blurred) carries on to the bottom edge
     * instead of the whole picture repeating upside down (sky at the bottom of a sea cover).
     */
    private fun extendedBitmap(pixels: IntArray, size: Int, reflect: Int): Bitmap {
        val rows = size + reflect
        val out = IntArray(size * rows)
        System.arraycopy(pixels, 0, out, 0, size * size)
        for (k in 0 until reflect) {
            System.arraycopy(pixels, (size - 1 - k) * size, out, (size + k) * size, size)
        }
        return Bitmap.createBitmap(out, size, rows, Bitmap.Config.ARGB_8888)
    }
}

/**
 * The blurred copies of the cover at [uri], baked in the background. Until a new one is ready the
 * previous one stays (the continuation cross-fades between them); no picture gives null.
 */
@Composable
internal fun rememberPlayerCoverBlur(uri: String?): androidx.compose.runtime.State<PlayerCoverBlur?> {
    val context = LocalContext.current.applicationContext
    val state = remember { mutableStateOf(PlayerCoverBlurBaker.peek(uri)) }
    LaunchedEffect(uri) {
        if (uri.isNullOrBlank()) {
            state.value = null
            return@LaunchedEffect
        }
        state.value = PlayerCoverBlurBaker.peek(uri) ?: PlayerCoverBlurBaker.bake(context, uri)
    }
    return state
}

/** The copies on screen, the ones leaving, and the fade between them (read while drawing). */
@Stable
internal class PlayerCoverBlurFade {
    var shown by mutableStateOf<PlayerCoverBlur?>(null)
        internal set
    var leaving by mutableStateOf<PlayerCoverBlur?>(null)
        internal set
    val progress = Animatable(1f)
}

/** Cross-fades between the old and the new copies over [durationMillis] (a skip). */
@Composable
internal fun rememberPlayerCoverBlurFade(blur: PlayerCoverBlur?, durationMillis: Int = 320): PlayerCoverBlurFade {
    val fade = remember { PlayerCoverBlurFade().also { it.shown = blur } }
    LaunchedEffect(blur) {
        if (blur === fade.shown) return@LaunchedEffect
        fade.leaving = fade.shown
        fade.shown = blur
        fade.progress.snapTo(0f)
        try {
            fade.progress.animateTo(1f, tween(durationMillis = durationMillis, easing = FastOutSlowInEasing))
        } finally {
            fade.leaving = null
        }
    }
    return fade
}

/**
 * The continuation over the whole player, drawn above the sharp picture: the soft copy melting in
 * over the picture's lower part and carrying on below it, then the deep copy. [areaAspect] is the
 * picture's width / height at the top (1 = the square cover, 0.75 = a tall video), [ramps] where the
 * copies fade in. Shaders are built once per size and blur in `drawWithCache`; a frame draws at most
 * two rects per blur (four for the ~320 ms of a cross-fade). [hidden] is read while drawing: true
 * skips the draw (the opaque video and its own continuation are over it). [crop]: the picture is a
 * square cover that fills the area and is cut at the sides; a video frame was squeezed into the copies
 * instead and is stretched out again.
 */
@Composable
internal fun PlayerCoverContinuation(
    fade: PlayerCoverBlurFade,
    areaAspect: Float,
    ramps: PlayerFullBleed.Continuation,
    modifier: Modifier = Modifier,
    crop: Boolean = false,
    hidden: () -> Boolean = { false },
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val w = size.width
            val areaH = PlayerFullBleed.topAreaHeight(w.toInt(), areaAspect).toFloat()
            val shown = fade.shown?.let { continuationBrushes(it, w, areaH, ramps, crop) }
            val leaving = fade.leaving?.let { continuationBrushes(it, w, areaH, ramps, crop) }
            onDrawBehind {
                if (hidden()) return@onDrawBehind
                if (leaving != null) {
                    drawRect(leaving.soft)
                    drawRect(leaving.deep)
                }
                if (shown != null) {
                    val a = fade.progress.value
                    drawRect(shown.soft, alpha = a)
                    drawRect(shown.deep, alpha = a)
                }
            }
        }
    )
}

private val RAMP_POSITIONS = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)
private val RAMP_COLORS = IntArray(RAMP_POSITIONS.size) { i ->
    val t = RAMP_POSITIONS[i]
    val a = (t * t * (3f - 2f * t) * 255f + 0.5f).toInt().coerceIn(0, 255)
    a shl 24
}

private class ContinuationBrushes(val soft: Brush, val deep: Brush)

private fun continuationBrushes(
    blur: PlayerCoverBlur,
    width: Float,
    areaHeight: Float,
    ramps: PlayerFullBleed.Continuation,
    crop: Boolean,
) = ContinuationBrushes(
    soft = maskedCopy(blur.soft, width, areaHeight, ramps.softStart * areaHeight, ramps.softEnd * areaHeight, crop),
    deep = maskedCopy(blur.deep, width, areaHeight, ramps.deepStart * areaHeight, ramps.deepEnd * areaHeight, crop),
)

/**
 * [bitmap] (square picture + its reflected rows) scaled so its square lines up with the
 * [width]×[areaHeight] picture at the top, the reflection and then its last row carrying on below,
 * shown only where the vertical mask is opaque: clear above [rampStart], opaque from [rampEnd] down.
 */
private fun maskedCopy(
    bitmap: Bitmap,
    width: Float,
    areaHeight: Float,
    rampStart: Float,
    rampEnd: Float,
    crop: Boolean,
): Brush {
    val side = bitmap.width.toFloat()
    val image = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(
            Matrix().apply {
                if (crop) {
                    // As ContentScale.Crop draws the sharp square, so the copies lie exactly on it.
                    val drawn = maxOf(width, areaHeight)
                    setScale(drawn / side, drawn / side)
                    postTranslate((width - drawn) / 2f, (areaHeight - drawn) / 2f)
                } else {
                    setScale(width / side, areaHeight / side)
                }
            }
        )
        // Bilinear, explicitly: inside a ComposeShader the paint's filter flag isn't always honoured,
        // and nearest sampling shows the 128 px copy's texels as steps.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) filterMode = BitmapShader.FILTER_MODE_LINEAR
    }
    // Smoothstep over five stops, so neither end of the ramp shows as a line.
    val mask = LinearGradient(
        0f, rampStart, 0f, rampEnd.coerceAtLeast(rampStart + 1f),
        RAMP_COLORS, RAMP_POSITIONS,
        Shader.TileMode.CLAMP
    )
    // ComposeShader(dst, src, DST_IN): the picture's colour, the gradient's alpha.
    return ShaderBrush(ComposeShader(image, mask, PorterDuff.Mode.DST_IN))
}
