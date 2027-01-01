package com.theveloper.pixelplay.presentation.components.newlook

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
 * @param whiteDownTo how far down, in dp, something white stands on it: the clock, or a line of text too.
 */
@Composable
internal fun MeltingCover(
    uri: String?,
    description: String?,
    sidePx: Int,
    melt: (Size) -> PlayerGroundMath.Melt,
    topLight: Float,
    modifier: Modifier = Modifier,
    whiteDownTo: Float = PlayerGroundMath.CLOCK_BOTTOM_DP,
    instead: @Composable () -> Unit,
) {
    val context = LocalContext.current
    var failed by remember(uri) { mutableStateOf(false) }
    Box(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val at = melt(size)
                val height = size.height.coerceAtLeast(1f)
                val mask = Brush.verticalGradient(
                    *Array(at.stops) { i -> (at.stopAt(i) / height).coerceIn(0f, 1f) to Color.Black.copy(alpha = at.shareAt(i)) },
                    startY = 0f,
                    endY = height,
                )
                val scrim = PlayerGroundMath.veil(topLight, whiteDownTo)
                val veilHeight = scrim.height.dp.toPx().coerceAtMost(height)
                val veil = statusScrim(veilHeight)
                val dark = scrim.alpha
                onDrawWithContent {
                    drawContent()
                    drawRect(veil, size = Size(size.width, veilHeight), alpha = dark)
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

/** Sizes in which the lists of the app ask for a cover, the largest first. */
private val ListSizes = listOf(768, 512, 256, 128)

/** The cover in whatever size a list has just shown it. Fine on the main thread: nothing is read or decoded. */
private fun coverInMemory(context: Context, uri: String): MemoryCache.Key? {
    val memory = context.imageLoader.memoryCache ?: return null
    // Some servers hand out other sizes under other addresses, and those are the keys then.
    val addresses = listOf(uri) + ListSizes.mapNotNull { RemoteThumbnailUrls.variantFor(uri, it) }
    return addresses.firstNotNullOfOrNull { address -> MemoryCache.Key(address).takeIf { memory[it] != null } }
}
