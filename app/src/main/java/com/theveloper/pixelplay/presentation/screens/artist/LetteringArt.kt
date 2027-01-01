package com.theveloper.pixelplay.presentation.screens.artist

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.artist.Lettering
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A lettering ready to be drawn, and its soft shadow: a small, blurred copy, so that it costs nothing while drawing. */
@Immutable
internal class LetteringArt(val picture: ImageBitmap, val shadow: ImageBitmap)

/** The last ones, so that a page that comes back has its name in the first frame. */
internal object LetteringArts {
    private val made = LruCache<String, LetteringArt>(6)

    /** The shadow is made this small, with so much room around it for the blur. */
    private const val SHADOW_SIDE = 96
    const val SHADOW_ROOM = 8

    fun peek(lettering: Lettering): LetteringArt? = made.get(lettering.key)

    /** Null when its file is gone. */
    suspend fun get(lettering: Lettering): LetteringArt? = peek(lettering) ?: withContext(Dispatchers.IO) {
        runCatching {
            val picture = BitmapFactory.decodeFile(lettering.file.path) ?: return@runCatching null
            LetteringArt(picture.asImageBitmap().also { it.prepareToDraw() }, shadowOf(picture).asImageBitmap()).also { made.put(lettering.key, it) }
        }.getOrNull()
    }

    private fun shadowOf(picture: Bitmap): Bitmap {
        val scale = SHADOW_SIDE / maxOf(picture.width, picture.height).toFloat()
        val small = Bitmap.createScaledBitmap(picture, (picture.width * scale).roundToInt().coerceAtLeast(1), (picture.height * scale).roundToInt().coerceAtLeast(1), true)
        val width = small.width + 2 * SHADOW_ROOM
        val height = small.height + 2 * SHADOW_ROOM
        val pixels = IntArray(small.width * small.height).also { small.getPixels(it, 0, small.width, 0, 0, small.width, small.height) }
        var alpha = FloatArray(width * height)
        for (y in 0 until small.height) for (x in 0 until small.width) alpha[(y + SHADOW_ROOM) * width + x + SHADOW_ROOM] = (pixels[y * small.width + x] ushr 24).toFloat()
        repeat(3) { alpha = blurred(alpha, width, height) }
        return Bitmap.createBitmap(IntArray(width * height) { alpha[it].roundToInt().coerceIn(0, 255) shl 24 }, width, height, Bitmap.Config.ARGB_8888)
    }

    /** The mean of each pixel and its neighbours, two to each side. */
    private fun blurred(from: FloatArray, width: Int, height: Int): FloatArray {
        fun pass(source: FloatArray, step: Int, length: Int, lines: Int, lineStep: Int) = FloatArray(source.size).also { out ->
            for (line in 0 until lines) for (i in 0 until length) {
                var sum = 0f
                for (n in i - 2..i + 2) if (n in 0 until length) sum += source[line * lineStep + n * step]
                out[line * lineStep + i * step] = sum / 5f
            }
        }
        return pass(pass(from, 1, width, height, width), width, height, width, 1)
    }
}

/** Null until it is read, mostly within a frame or two. */
@Composable
internal fun rememberLetteringArt(lettering: Lettering?): LetteringArt? {
    var art by remember(lettering) { mutableStateOf(lettering?.let(LetteringArts::peek)) }
    if (art == null && lettering != null) LaunchedEffect(lettering) { art = LetteringArts.get(lettering) }
    return art
}

/**
 * A lettering as large as this place, which has its shape.
 *
 * @param tint all of it in this colour; unspecified: as it was drawn. Read while drawing.
 * @param shadow its colour, read while drawing. Transparent for none.
 */
@Composable
internal fun LetteringPicture(art: LetteringArt, tint: () -> Color, shadow: () -> Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier.drawBehind {
            val wide = size.width.roundToInt()
            val high = size.height.roundToInt()
            val under = shadow()
            if (under.alpha > 0f) {
                val scale = size.width / (art.shadow.width - 2 * LetteringArts.SHADOW_ROOM)
                val room = (LetteringArts.SHADOW_ROOM * scale).roundToInt()
                drawImage(
                    image = art.shadow,
                    dstOffset = IntOffset(-room, -room + 2.dp.roundToPx()),
                    dstSize = IntSize(wide + 2 * room, high + 2 * room),
                    colorFilter = ColorFilter.tint(under, BlendMode.SrcIn),
                    filterQuality = FilterQuality.Low,
                )
            }
            val ink = tint()
            drawImage(
                image = art.picture,
                dstSize = IntSize(wide, high),
                colorFilter = if (ink == Color.Unspecified) null else ColorFilter.tint(ink, BlendMode.SrcIn),
                filterQuality = FilterQuality.Medium,
            )
        }
    )
}
