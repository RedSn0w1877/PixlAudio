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
import com.theveloper.pixelplay.ui.theme.CoverColorsCache
import com.theveloper.pixelplay.utils.LocalArtworkUri
import kotlinx.collections.immutable.ImmutableList

/**
 * Art size the player's cover requests: the side it is drawn at, the screen's shortest side (the
 * portrait cover is a full-width square; the landscape carousel is at most the screen's height),
 * capped at 2048 px and at the quality setting's own cap ([ArtworkSizing.playerRequestPx]). (The
 * full-bleed blurred hero that used to live in this file was replaced by a cover card on 2026-12-03,
 * then by the full-bleed cover on 2026-12-04 and the one of newlook/PlayerGround: drawn at the
 * screen's width, so asking for the longest side, as the 12-04 crop needed, only cost memory.)
 */
internal fun heroArtTargetSize(quality: AlbumArtQuality, coverSidePx: Int): Size {
    val px = ArtworkSizing.playerRequestPx(quality.maxSize, coverSidePx)
    return Size(px, px)
}

/** [PlayerFullBleed.stillAspect] of the upright player on this screen, the same while it is turned. */
@Composable
internal fun rememberPlayerCoverAspect(): Float {
    val configuration = LocalConfiguration.current
    return PlayerFullBleed.stillAspect(
        width = minOf(configuration.screenWidthDp, configuration.screenHeightDp),
        height = maxOf(configuration.screenWidthDp, configuration.screenHeightDp),
    )
}

/**
 * The side the player's square cover is drawn at, in pixels: it fills the screen's shortest side and
 * the height that goes with it. Changes only with the configuration (resize; rotation keeps it, so
 * the cache key holds across a turn).
 */
@Composable
internal fun rememberPlayerCoverSidePx(): Int {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current.density
    val aspect = rememberPlayerCoverAspect()
    return remember(configuration.screenWidthDp, configuration.screenHeightDp, density, aspect) {
        (minOf(configuration.screenWidthDp, configuration.screenHeightDp) * density / aspect).toInt()
    }
}

/**
 * Warms the next and previous songs' covers (Coil, at the cover's size), their blurred copies
 * ([PlayerCoverBlurBaker]), their grounds ([CoverColorsCache]) and the colours of text and buttons,
 * so a skip or a swipe shows the new song at once instead of a placeholder.
 */
@Composable
internal fun PrefetchHeroNeighbors(
    queue: ImmutableList<Song>,
    currentIndex: Int?,
    albumArtQuality: AlbumArtQuality,
    /** Makes the buttons' colours from the cover at this address, off the main thread. */
    prepareColors: suspend (String) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val coverSidePx = rememberPlayerCoverSidePx()
    val requestSize = remember(albumArtQuality, coverSidePx) {
        safeAlbumArtTargetSize(heroArtTargetSize(albumArtQuality, coverSidePx))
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
            PlayerCoverBlurBaker.bake(context, uri)
            CoverColorsCache.get(context, uri)
            prepareColors(uri)
        }
    }
}
