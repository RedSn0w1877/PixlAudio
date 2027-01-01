package com.theveloper.pixelplay.presentation.components.newlook

import android.content.Context
import android.graphics.ComposeShader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.memory.MemoryCache
import coil.request.ImageRequest
import com.theveloper.pixelplay.data.image.RemoteThumbnailInterceptor
import com.theveloper.pixelplay.data.image.RemoteThumbnailUrls
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
import com.theveloper.pixelplay.presentation.components.player.newlook.statusScrim

/**
 * The cover at the top of a page, whole at its upper edge and running out into whatever is behind it: the
 * page's ground, which keeps its place while the cover scrolls away over it.
 *
 * The fade is drawn once into a layer of the cover's size. Scrolling only moves that layer.
 *
 * @param uri its picture; null, or one that cannot be had, shows [instead].
 * @param sidePx how large to load it. The size a list has shown already stands in until then.
 * @param melt where it fades, for the size it is drawn at.
 * @param topLight how bright its upper edge is, 0 to 1, for the dark veil behind the white clock.
 * @param words other white words on it. They have a shade of their own, so that the rest stays as bright as it is.
 */
@Composable
internal fun MeltingCover(
    uri: String?,
    description: String?,
    sidePx: Int,
    melt: (Size) -> PlayerGroundMath.Melt,
    topLight: Float,
    modifier: Modifier = Modifier,
    words: WordsOnCover? = null,
    instead: @Composable () -> Unit,
) {
    val context = LocalContext.current
    var failed by remember(uri) { mutableStateOf(false) }
    Box(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val melted = melt(size)
                val height = size.height.coerceAtLeast(1f)
                val mask = Brush.verticalGradient(
                    *Array(melted.stops) { i -> (melted.stopAt(i) / height).coerceIn(0f, 1f) to Color.Black.copy(alpha = melted.shareAt(i)) },
                    startY = 0f,
                    endY = height,
                )
                val veilHeight = PlayerGroundMath.STATUS_SCRIM_DP.dp.toPx().coerceAtMost(height)
                val veil = statusScrim(veilHeight)
                val dark = PlayerGroundMath.statusScrimAlpha(topLight)
                val at = words?.place?.invoke()?.let { if (layoutDirection == LayoutDirection.Rtl) Rect(size.width - it.right, it.top, size.width - it.left, it.bottom) else it }
                val shade = if (words == null || at == null) null else shadeAround(at, size, words.light, topLight, density)
                onDrawWithContent {
                    drawContent()
                    drawRect(veil, size = Size(size.width, veilHeight), alpha = dark)
                    if (shade != null) drawRect(shade)
                    drawRect(mask, blendMode = BlendMode.DstIn)
                }
            }
    ) {
        if (uri == null || failed) {
            instead()
        } else {
            val request = remember(context, uri, sidePx) {
                ImageRequest.Builder(context)
                    .data(uri)
                    .size(sidePx, sidePx)
                    .crossfade(200)
                    .placeholderMemoryCacheKey(coverInMemory(context, uri))
                    .apply { RemoteThumbnailInterceptor.optIn(this) }
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = description,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * White words that lie on a [MeltingCover].
 *
 * @param light how bright the cover is there, a grey of 0..1.
 * @param place where they are, in px from the upper edge and the start side; read while drawing. Null as long as there are none.
 */
@Immutable
internal class WordsOnCover(val light: Float, val place: () -> Rect?)

/** The shade behind [words] on a cover of this [size]. Null when they can be read without it. */
private fun shadeAround(words: Rect, size: Size, light: Float, topLight: Float, density: Float): Brush? {
    val bottom = words.bottom / density
    val strongest = PlayerGroundMath.wordsShade(bottom, light, topLight, bottom)
    if (strongest <= 0f || size.isEmpty()) return null
    val end = bottom + PlayerGroundMath.SHADE_UNDER_DP
    val down = LinearGradientShader(
        from = Offset.Zero,
        to = Offset(0f, end * density),
        colors = List(SHADE_STEPS + 1) { i -> Color.Black.copy(alpha = PlayerGroundMath.wordsShade(end * i / SHADE_STEPS, light, topLight, bottom)) },
    )
    val beside = PlayerGroundMath.shadeBeside(strongest)
    if (beside >= 1f) return ShaderBrush(down)
    val reach = PlayerGroundMath.SHADE_BESIDE_DP * density
    val across = LinearGradientShader(
        from = Offset.Zero,
        to = Offset(size.width, 0f),
        colors = List(SHADE_STEPS + 1) { i ->
            val x = size.width * i / SHADE_STEPS
            val away = maxOf(words.left - x, x - words.right, 0f) / reach
            Color.Black.copy(alpha = beside + (1f - beside) * PlayerGroundMath.statusScrimAt(away))
        },
    )
    // The one times the other, without a layer for it.
    return ShaderBrush(ComposeShader(down, across, android.graphics.BlendMode.DST_IN))
}

private const val SHADE_STEPS = 32

/** Sizes in which the lists of the app ask for a cover, the largest first. */
private val ListSizes = listOf(768, 512, 256, 128)

/** The cover in whatever size a list has just shown it. Fine on the main thread: nothing is read or decoded. */
private fun coverInMemory(context: Context, uri: String): MemoryCache.Key? {
    val memory = context.imageLoader.memoryCache ?: return null
    // Some servers hand out other sizes under other addresses, and those are the keys then.
    val addresses = listOf(uri) + ListSizes.mapNotNull { RemoteThumbnailUrls.variantFor(uri, it) }
    return addresses.firstNotNullOfOrNull { address -> MemoryCache.Key(address).takeIf { memory[it] != null } }
}
