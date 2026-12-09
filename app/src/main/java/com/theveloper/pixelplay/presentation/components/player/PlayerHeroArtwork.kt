package com.theveloper.pixelplay.presentation.components.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Size
import com.theveloper.pixelplay.data.image.ArtworkSizing
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.AlbumArtQuality
import com.theveloper.pixelplay.presentation.components.albumArtMemoryCacheKey
import com.theveloper.pixelplay.presentation.components.safeAlbumArtTargetSize
import com.theveloper.pixelplay.utils.LocalArtworkUri
import kotlinx.collections.immutable.ImmutableList

/**
 * Art size the player's cover requests: the screen's longest side (the cover is centre-cropped
 * into the whole player), capped at 2048 px and at the quality setting's own cap
 * ([ArtworkSizing.playerRequestPx]). (The full-bleed blurred hero that used to live in this file
 * was replaced by a cover card on 2026-12-03, then by the full-bleed cover [PlayerFullBleedCover]
 * on 2026-12-04.)
 */
internal fun heroArtTargetSize(quality: AlbumArtQuality, screenLongestPx: Int): Size {
    val px = ArtworkSizing.playerRequestPx(quality.maxSize, screenLongestPx)
    return Size(px, px)
}

/** The screen's longest side in pixels; changes only with the configuration (rotation, resize). */
@Composable
internal fun rememberScreenLongestPx(): Int {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current.density
    return remember(configuration.screenWidthDp, configuration.screenHeightDp, density) {
        (maxOf(configuration.screenWidthDp, configuration.screenHeightDp) * density).toInt()
    }
}

/**
 * Warms the next and previous songs' covers (Coil, at the card's size), so a skip or a swipe shows
 * the new cover at once instead of a placeholder.
 */
@Composable
internal fun PrefetchHeroNeighbors(
    queue: ImmutableList<Song>,
    currentIndex: Int?,
    albumArtQuality: AlbumArtQuality,
) {
    val context = LocalContext.current.applicationContext
    val screenLongestPx = rememberScreenLongestPx()
    val requestSize = remember(albumArtQuality, screenLongestPx) {
        safeAlbumArtTargetSize(heroArtTargetSize(albumArtQuality, screenLongestPx))
    }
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
        }
    }
}
