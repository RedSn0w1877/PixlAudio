package com.theveloper.pixelplay.presentation.screens.search

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.presentation.components.SmartImage
import com.theveloper.pixelplay.presentation.components.newlook.ChosenMark
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.TintCache
import com.theveloper.pixelplay.presentation.components.newlook.WholeWords
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverBox
import com.theveloper.pixelplay.presentation.utils.GenreIconProvider
import com.theveloper.pixelplay.ui.theme.CoverBox
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import com.theveloper.pixelplay.ui.theme.GenreThemeUtils
import com.theveloper.pixelplay.ui.theme.coverBox
import kotlin.math.atan2
import kotlin.math.hypot

private val BrowseTileHeight = 92.dp
private val BrowseTileShape = RoundedCornerShape(26.dp)

/** The picture takes this much of the tile, from its end. */
private const val PICTURE = 0.6f

/** From its inner edge the picture comes up out of the tile's colour; here it is all there. */
private const val ALL_THERE = 0.7f

private const val UNDER_NAME = 0.6f

/** A little above the middle: faces are there. */
private val PicturePart = BiasAlignment(0f, -0.2f)

/** What a picture of its own looks like when there is none: the sign of the genre, pale. */
private const val SIGN = 0.55f

/**
 * A genre to browse: its name on the colour of a cover from it, and the cover at the end.
 *
 * @param genreId gives it a colour when there is no cover. With one it is as quiet as the page until that one's
 *   colours are made: a colour that stays for a moment only would flash.
 * @param ownSigns signs the listener has picked for genres.
 * @param chosen null while nobody is choosing genres. [number] is the place in the order then.
 */
@Composable
internal fun BrowseTile(
    name: String,
    genreId: String,
    coverUri: String?,
    style: AlbumArtPaletteStyle,
    colors: PageColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ownSigns: Map<String, Int> = emptyMap(),
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    chosen: Boolean? = null,
    number: Int? = null,
) {
    val haptics = LocalHapticFeedback.current
    val plain = remember(genreId, style, colors.dark) { genreBox(genreId, style, colors.dark) }
    // While the colours of another cover are being made it keeps the ones it has.
    val last = remember { mutableStateOf<CoverBox?>(null) }
    val worn = rememberCoverBox(coverUri, style, colors.dark) ?: if (coverUri == null) plain else Snapshot.withoutReadObservation { last.value }
    SideEffect { last.value = worn }
    // The first colours it gets are there at once, as on the other tiles.
    val fill = key(worn == null) { animateColorAsState(worn?.fill ?: colors.target.secondaryContainer, spring(stiffness = 300f), label = "browse tile") }
    val inkColor by key(worn == null) { animateColorAsState(worn?.ink ?: colors.target.onSecondaryContainer, spring(stiffness = 300f), label = "browse name") }
    val ink = remember { ColorProducer { inkColor } }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(BrowseTileHeight)
            .graphicsLayer {
                shape = BrowseTileShape
                clip = true
            }
            .drawBehind { drawRect(fill.value) }
            .combinedClickable(
                interactionSource = null,
                indication = remember(ink) { ripple(color = ink) },
                role = Role.Button,
                onLongClickLabel = onLongClickLabel,
                onLongClick = if (onLongClick == null) null else ({
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                }),
                onClick = onClick,
            )
            .then(if (chosen != null) Modifier.semantics { selected = chosen } else Modifier),
    ) {
        if (coverUri != null) SmartImage(
            model = coverUri,
            contentDescription = null,
            alignment = PicturePart,
            placeHolderBackgroundColor = Color.Transparent,
            showsNote = false,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxWidth(PICTURE)
                .fillMaxHeight()
                .drawWithCache {
                    // The tile's colour over the picture, less and less of it. No layer of its own, as on the other tiles.
                    val inner = if (layoutDirection == LayoutDirection.Rtl) size.width else 0f
                    val fade = Brush.horizontalGradient(listOf(Color.White, Color.Transparent), startX = inner, endX = inner + (if (inner > 0f) -1 else 1) * size.width * ALL_THERE)
                    // A name that is long lies over the lower corner of the picture: a little more of the colour there.
                    val corner = Brush.radialGradient(listOf(Color.White.copy(alpha = UNDER_NAME), Color.Transparent), Offset(inner, size.height), size.width * ALL_THERE)
                    val tint = TintCache()
                    onDrawWithContent {
                        drawContent()
                        val color = tint.of(fill.value)
                        drawRect(fade, colorFilter = color)
                        drawRect(corner, colorFilter = color)
                    }
                },
        ) else Icon(
            painter = painterResource(signOf(name, ownSigns)),
            tint = ink,
            contentDescription = null,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 14.dp).size(48.dp).graphicsLayer { alpha = SIGN },
        )
        BasicText(
            text = name,
            style = PageText.lowTile(),
            color = ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            autoSize = NameSize,
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(NAME).padding(start = 18.dp, top = 12.dp, bottom = 14.dp),
        )
        if (chosen != null) {
            Box(Modifier.fillMaxSize().padding(10.dp), Alignment.TopEnd) {
                Box(Modifier.size(32.dp)) { ChosenMark(chosen, number, CircleShape, colors) }
            }
        }
    }
}

/** The name stays on the part of the tile where its colour still covers the picture, and clear of a sign. */
private const val NAME = 0.64f

private val NameSize = WholeWords(largest = 19, smallest = 12)

@DrawableRes
private fun signOf(genre: String, own: Map<String, Int>): Int = GenreIconProvider.getGenreImageResource(genre, own) as? Int ?: R.drawable.symbol_music_note_24

/** A genre keeps the hue it has always had, brought to the brightness and strength all tiles have. */
private fun genreBox(genreId: String, style: AlbumArtPaletteStyle, dark: Boolean): CoverBox {
    val (_, a, b) = CoverColorMath.labOf(GenreThemeUtils.getGenreThemeColor(genreId, dark).container.toArgb())
    return coverBox(CoverColorMath.MainColor(hue = atan2(b, a), chroma = hypot(a, b).takeIf { it > GREY } ?: 0.0), style, dark)
}

private const val GREY = 0.01
