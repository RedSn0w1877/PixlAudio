package com.theveloper.pixelplay.presentation.components.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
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
 * The blurred copy a cover passes through on a song change (newlook/PlayerGround), baked once per
 * picture on a background thread and drawn as one textured rect.
 *
 * Why a baked bitmap and not a RenderEffect blur on API 31+: HWUI runs a RenderEffect again every
 * time the node is drawn. The 128 px copy is blurred once (a few ms) and looks the same on API 30
 * (minSdk). The upscale is part of the softening.
 */

/** The blurred copy of one picture, opaque, [PlayerFullBleed.BLUR_TEXELS] a side. */
@Immutable
internal class PlayerCoverBlur(val key: String, val picture: Bitmap)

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
                Timber.w(e, "Player cover: failed to bake the blurred copy")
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
                Timber.w(e, "Player cover: failed to blur a video frame")
                null
            }
        }
    }

    /** Blocking: blurs [art] and caches the result under [key]. */
    fun bakePixels(key: String, art: IntArray, size: Int): PlayerCoverBlur {
        val soft = SpriteBlur.bakeSprite(art, size, 0, PlayerFullBleed.BLUR_SIGMA_FRACTION * size, opaque = true)
        return PlayerCoverBlur(key, Bitmap.createBitmap(soft, size, size, Bitmap.Config.ARGB_8888))
            .also { cache.put(key, it) }
    }
}

/** The blurred copy of the cover at [uri], baked in the background. Null until then or without a picture. */
@Composable
internal fun rememberPlayerCoverBlur(uri: String?): State<PlayerCoverBlur?> {
    val context = LocalContext.current.applicationContext
    val state = remember(uri) { mutableStateOf(PlayerCoverBlurBaker.peek(uri)) }
    LaunchedEffect(state) {
        if (state.value == null && !uri.isNullOrBlank()) state.value = PlayerCoverBlurBaker.bake(context, uri)
    }
    return state
}

/**
 * [blur] exactly where the picture itself is drawn: full width at the top, [areaAspect] wide over
 * high. [crop]: the picture is a square cover that fills the area and is cut at the sides; a video
 * frame was squeezed into the copy instead and is stretched out again.
 */
@Composable
internal fun PlayerCoverBlurred(
    blur: PlayerCoverBlur?,
    areaAspect: Float,
    crop: Boolean,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val width = size.width
            val height = PlayerFullBleed.topAreaHeight(width.toInt(), areaAspect).toFloat()
            val picture = blur?.picture
            if (picture == null || width <= 0f) return@drawWithCache onDrawBehind { }
            val side = picture.width.toFloat()
            val shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(
                    Matrix().apply {
                        if (crop) {
                            // As ContentScale.Crop draws the sharp square, so the copy lies exactly on it.
                            val drawn = maxOf(width, height)
                            setScale(drawn / side, drawn / side)
                            postTranslate((width - drawn) / 2f, (height - drawn) / 2f)
                        } else {
                            setScale(width / side, height / side)
                        }
                    }
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
            val brush = ShaderBrush(shader)
            onDrawBehind { drawRect(brush, size = Size(width, height)) }
        }
    )
}
