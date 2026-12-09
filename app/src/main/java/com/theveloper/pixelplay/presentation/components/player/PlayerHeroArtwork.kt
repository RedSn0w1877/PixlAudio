package com.theveloper.pixelplay.presentation.components.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Size
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.AlbumArtQuality
import com.theveloper.pixelplay.presentation.components.SafeOriginalAlbumArtSize
import com.theveloper.pixelplay.presentation.components.albumArtMemoryCacheKey
import com.theveloper.pixelplay.presentation.components.safeAlbumArtTargetSize
import com.theveloper.pixelplay.utils.LocalArtworkUri
import kotlinx.collections.immutable.ImmutableList

/**
 * Art size the player's cover requests, the same as the old carousel's so both share Coil's
 * cache. (The full-bleed blurred hero that used to live in this file was replaced by
 * a cover card on 2026-12-03, then by the full-bleed cover [PlayerFullBleedCover] on 2026-12-04, which
 * became the extended cover, a sharp square over its blurred continuation, on 2026-12-09.)
 */
internal fun heroArtTargetSize(quality: AlbumArtQuality): Size =
    if (quality.maxSize == 0) SafeOriginalAlbumArtSize else Size(quality.maxSize, quality.maxSize)

/**
 * Warms the next and previous songs' covers (Coil, at the cover's size) and their blurred
 * continuations ([PlayerCoverBlurBaker]), so a skip or a swipe shows the new cover at once instead
 * of a placeholder.
 */
@Composable
internal fun PrefetchHeroNeighbors(
    queue: ImmutableList<Song>,
    currentIndex: Int?,
    albumArtQuality: AlbumArtQuality,
) {
    val context = LocalContext.current.applicationContext
    val requestSize = remember(albumArtQuality) { safeAlbumArtTargetSize(heroArtTargetSize(albumArtQuality)) }
    LaunchedEffect(queue, currentIndex, requestSize) {
        val index = currentIndex ?: return@LaunchedEffect
        val loader = coil.Coil.imageLoader(context)
        for (neighbour in intArrayOf(index + 1, index - 1)) {
            val uri = queue.getOrNull(neighbour)?.albumArtUriString?.takeIf { it.isNotBlank() } ?: continue
            val memoryKey = albumArtMemoryCacheKey(uri, requestSize)
            loader.enqueue(
                ImageRequest.Builder(context)
                    .data(uri)
                    .size(requestSize)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .apply { if (memoryKey != null) memoryCacheKey(memoryKey) }
                    .diskCachePolicy(
                        if (LocalArtworkUri.isLocalArtworkUri(uri)) CachePolicy.DISABLED else CachePolicy.ENABLED
                    )
                    .allowHardware(true)
                    .build()
            )
            PlayerCoverBlurBaker.bake(context, uri)
        }
    }
}
