package com.theveloper.pixelplay.presentation.components.redesign

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.size.Size
import com.theveloper.pixelplay.data.image.ArtworkSizing
import com.theveloper.pixelplay.data.image.MixCoverPick
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.SmartImage
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

/*
 * A mix's real album art (owner 2026-12-09): four covers distinct by album make a 2 x 2 collage, 1-3 show the first one full
 * size ([MixCoverPick]). Used by Home's mix cards and the mix page's cover.
 *
 *   collage   2 x 2 cells, [MixCoverGap] (2 dp) between them, no corners of their own: the caller's shape clips the whole
 *             collage (Home card 28 dp, mix page edge to edge); the gaps show the caller's background (the mix's container
 *             colour). Each cell asks Coil for its own pixel size, so the four decode at a quarter of the card each.
 *   single    one cover, the whole area.
 *
 * Nothing here runs per frame: the cell size is remembered per view size, the URIs come from the caller's remember.
 */

/** Space between the collage's cells. */
val MixCoverGap: Dp = 2.dp

/**
 * The mix's covers in [covers] (already picked: [rememberMixCovers] or the plan's list). [viewSizePx] is the longest side of the
 * area in pixels, so each cell asks Coil for exactly what it shows; 0 = not known, Coil then reads the size from the layout.
 * [placeholderColor] is what a cover shows while it loads (the mix's container colour, so the card never flashes grey).
 */
@Composable
fun MixCoverArt(
    covers: ImmutableList<String>,
    viewSizePx: Int,
    placeholderColor: Color,
    modifier: Modifier = Modifier,
) {
    val layout = MixCoverPick.layoutFor(covers.size)
    if (layout == MixCoverPick.Layout.NONE) return
    val gapPx = with(LocalDensity.current) { MixCoverGap.roundToPx() }
    val cells = if (layout == MixCoverPick.Layout.COLLAGE) 2 else 1
    val targetSize = remember(viewSizePx, gapPx, cells) {
        if (viewSizePx <= 0) null else ArtworkSizing.collageCellPx(viewSizePx, cells, gapPx).let { Size(it, it) }
    }
    if (layout == MixCoverPick.Layout.SINGLE) {
        SmartImage(
            model = covers[0],
            contentDescription = null,
            modifier = modifier.fillMaxSize(),
            targetSize = targetSize,
            crossfadeDurationMillis = 200,
            placeHolderBackgroundColor = placeholderColor,
        )
        return
    }
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(MixCoverGap)) {
        for (row in 0 until 2) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MixCoverGap)) {
                for (col in 0 until 2) {
                    SmartImage(
                        model = covers[row * 2 + col],
                        contentDescription = null,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        targetSize = targetSize,
                        crossfadeDurationMillis = 200,
                        placeHolderBackgroundColor = placeholderColor,
                    )
                }
            }
        }
    }
}

/** The covers of [songs] by [MixCoverPick] (album id, artwork URI), worked out once per list. */
@Composable
fun rememberMixCovers(songs: List<Song>): ImmutableList<String> = remember(songs) { mixCoversOf(songs) }

/** [MixCoverPick] over songs, as an immutable list (for a remember or a state holder). */
fun mixCoversOf(songs: List<Song>): ImmutableList<String> {
    if (songs.isEmpty()) return persistentListOf()
    return MixCoverPick.pick(songs, albumId = { it.albumId }, artUri = { it.albumArtUriString }).toImmutableList()
}
