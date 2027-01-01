package com.theveloper.pixelplay.presentation.components.newlook

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.presentation.components.SmartImage
import com.theveloper.pixelplay.ui.theme.CoverBox
import com.theveloper.pixelplay.ui.theme.CoverColorsCache
import com.theveloper.pixelplay.ui.theme.coverBox

/** Between tiles that stand side by side. */
internal val TileGap = 8.dp

private val CoverTileShape = RoundedCornerShape(24.dp)
private val PictureTileShape = RoundedCornerShape(28.dp)

/** A face is above the middle of its picture. */
private val FaceUp = BiasAlignment(0f, -0.6f)

/**
 * Something with a square cover and two lines below it: an album in a grid, a song in a row.
 *
 * @param textSide how much further in than the cover the lines begin, and [textTop] how far below it.
 * @param titleInk another colour for the title: the song that plays.
 * @param under a third line.
 * @param over lies on the picture, in its corners: a small button.
 */
@Composable
internal fun CoverTile(
    title: String,
    second: String,
    coverUri: String?,
    colors: PageColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    chosen: Boolean? = null,
    chosenNumber: Int? = null,
    shape: Shape = CoverTileShape,
    @DrawableRes missing: Int = R.drawable.symbol_album_24,
    textSide: Dp = 4.dp,
    textTop: Dp = 8.dp,
    titleInk: ColorProducer = colors.title,
    under: (@Composable () -> Unit)? = null,
    over: (@Composable BoxScope.() -> Unit)? = null,
) {
    val touch = remember { MutableInteractionSource() }
    Column(modifier.fillMaxWidth().tileTouch(touch, onClick, onLongClick, onLongClickLabel, chosen)) {
        Box {
            TilePicture(coverUri, missing, shape, colors, touch, Modifier.fillMaxWidth().aspectRatio(1f)) {
                if (chosen != null) TileNumber(chosen, chosenNumber, shape, colors)
            }
            over?.invoke(this)
        }
        Column(Modifier.padding(start = textSide, end = textSide, top = textTop)) {
            BasicText(title, style = PageText.CoverTitle, color = titleInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(second, style = PageText.CoverSecond, color = colors.quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
            under?.invoke()
        }
    }
}

/** An artist in a grid: a round picture and the name under it. [over] lies on the corner of the square around it. */
@Composable
internal fun RoundTile(
    name: String,
    pictureUri: String?,
    colors: PageColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    over: (@Composable BoxScope.() -> Unit)? = null,
) {
    val touch = remember { MutableInteractionSource() }
    Column(modifier.fillMaxWidth().tileTouch(touch, onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            TilePicture(pictureUri, R.drawable.symbol_artist_24, CircleShape, colors, touch, Modifier.fillMaxWidth().aspectRatio(1f), FaceUp)
            over?.invoke(this)
        }
        BasicText(
            text = name,
            style = PageText.ArtistName.copy(textAlign = TextAlign.Center),
            color = colors.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/**
 * A tile that is its picture: the picture runs out into the colour of its own cover, and the name stands
 * on that. A playlist in a grid.
 *
 * @param box the tile's colours, see [rememberCoverBox]. Null until they are made: then the page's own.
 * @param big across the whole page, with larger letters.
 * @param bias which part of the cover is seen, -1 its top and 1 its bottom.
 * @param glyph stands in the middle of a tile that has a sign in place of a picture.
 * @param stretched how wide the name has to be in the player's stretched letters; null for plain ones.
 * @param busy what it was tapped for takes a while.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PictureTile(
    name: String,
    pictureUri: String?,
    box: CoverBox?,
    colors: PageColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    bias: Float = -0.4f,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    chosen: Boolean? = null,
    chosenNumber: Int? = null,
    stretched: Dp? = null,
    busy: Boolean = false,
    glyph: (@Composable (ColorProducer) -> Unit)? = null,
) {
    // While the colours of another picture are being made it keeps the ones it has.
    val last = remember { mutableStateOf<CoverBox?>(null) }
    val worn = box ?: if (pictureUri == null) null else Snapshot.withoutReadObservation { last.value }
    SideEffect { last.value = worn }
    // The first colours it gets are there at once: fading in from the page's, every tile would flash.
    val fill = key(worn == null) { animateColorAsState(worn?.fill ?: colors.target.secondaryContainer, spring(stiffness = 300f), label = "tile") }
    val inkColor = worn?.ink ?: colors.target.onSecondaryContainer
    val ink = remember(inkColor) { ColorProducer { inkColor } }
    val alignment = remember(bias) { BiasAlignment(0f, bias) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(if (big) BigTileHeight else SmallTileHeight)
            .graphicsLayer {
                shape = PictureTileShape
                clip = true
            }
            .drawBehind { drawRect(fill.value) }
            .combinedClickable(
                interactionSource = null,
                indication = remember(ink) { ripple(color = ink) },
                role = Role.Button,
                onLongClickLabel = onLongClickLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .then(if (chosen != null) Modifier.semantics { selected = chosen } else Modifier),
    ) {
        if (pictureUri != null) {
            SmartImage(
                model = pictureUri,
                contentDescription = null,
                alignment = alignment,
                placeHolderBackgroundColor = Color.Transparent,
                showsNote = false,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 24.dp)
                    // The tile's colour over the picture, more and more of it: as if the picture ran out.
                    .drawWithCache {
                        val from = size.height * 0.4f
                        val to = size.height * 0.96f
                        // One white gradient for all colours; the tint is the tile's.
                        val fade = Brush.verticalGradient(listOf(Color.Transparent, Color.White), startY = from, endY = to)
                        val rest = Size(size.width, size.height - from)
                        val tint = TintCache()
                        onDrawWithContent {
                            drawContent()
                            drawRect(fade, topLeft = Offset(0f, from), size = rest, colorFilter = tint.of(fill.value))
                        }
                    },
            )
        } else {
            Box(Modifier.fillMaxSize().padding(bottom = if (big) 40.dp else 32.dp), contentAlignment = Alignment.Center) {
                glyph?.invoke(ink)
            }
        }
        if (chosen != null) TileNumber(chosen, chosenNumber, PictureTileShape, colors)
        if (busy) {
            Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(40.dp).drawBehind { drawCircle(fill.value) }, contentAlignment = Alignment.Center) {
                LoadingIndicator(color = inkColor, modifier = Modifier.size(32.dp))
            }
        }
        if (stretched != null) {
            val density = LocalDensity.current
            // They are large already: with large system text they grow only a little, or they would hide the picture.
            val size = StretchedSize * (MOST_STRETCHED_SCALE / density.fontScale).coerceAtMost(1f)
            val set = with(density) { rememberWideName(name, stretched.roundToPx(), StretchedRoom.roundToPx(), size, oneLine = true) }
            WideName(name, set, ink, Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 14.dp).width(stretched), size)
        } else BasicText(
            text = name,
            style = PageText.tile(big),
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = if (big) 26.sp else 18.sp, stepSize = 1.sp),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = if (big) 20.dp else 16.dp)
                .padding(bottom = if (big) 16.dp else 13.dp),
        )
    }
}

/** A name in stretched letters on a small tile: as approved, and never over the whole picture. */
private const val StretchedSize = 24f
private val StretchedRoom = 72.dp
private const val MOST_STRETCHED_SCALE = 1.25f

internal val BigTileHeight = 164.dp
internal val SmallTileHeight = 142.dp

/**
 * The colours of a [PictureTile], from its picture. Null while they are not made, or cannot be.
 *
 * @param strong the picture's main colour in place of its second fill.
 */
@Composable
internal fun rememberCoverBox(uri: String?, style: AlbumArtPaletteStyle, dark: Boolean, strong: Boolean = false): CoverBox? {
    val context = LocalContext.current.applicationContext
    var main by remember(uri) { mutableStateOf(CoverColorsCache.peekMain(uri)) }
    if (main == null && uri != null) LaunchedEffect(uri) { main = CoverColorsCache.main(context, uri) }
    return remember(main, style, dark, strong) { main?.let { coverBox(it, style, dark, strong) } }
}

@Composable
private fun TilePicture(
    uri: String?,
    @DrawableRes missing: Int,
    shape: Shape,
    colors: PageColors,
    touch: MutableInteractionSource,
    modifier: Modifier,
    alignment: Alignment = Alignment.Center,
    over: @Composable BoxScope.() -> Unit = {},
) {
    Box(
        modifier = modifier
            .clip(shape)
            // Seen while the picture loads, and for good when there is none.
            .drawBehind { drawRect(colors.off()) }
            .indication(touch, remember(colors) { ripple(color = colors.title) }),
        contentAlignment = Alignment.Center,
    ) {
        if (uri != null) {
            SmartImage(
                model = uri,
                // The name below says it all.
                contentDescription = null,
                alignment = alignment,
                placeHolderBackgroundColor = Color.Transparent,
                showsNote = false,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(painterResource(missing), tint = colors.onOff, contentDescription = null, modifier = Modifier.size(40.dp))
        }
        over()
    }
}

/** The picture of a row that is not a song: an artist, a folder. [missing] stands in for one that is not there. */
@Composable
internal fun RowPicture(uri: String?, @DrawableRes missing: Int, side: Dp, shape: Shape, colors: PageColors, face: Boolean = false) {
    Box(Modifier.size(side).clip(shape).drawBehind { drawRect(colors.box()) }, contentAlignment = Alignment.Center) {
        if (uri != null) {
            SmartImage(
                model = uri,
                contentDescription = null,
                alignment = if (face) FaceUp else Alignment.Center,
                placeHolderBackgroundColor = Color.Transparent,
                showsNote = false,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(painterResource(missing), tint = colors.onBox, contentDescription = null, modifier = Modifier.size(24.dp))
        }
    }
}

/** On a big picture the mark stays small, so it is still clear what was chosen: a ring, and its place in the order. */
@Composable
private fun BoxScope.TileNumber(chosen: Boolean, number: Int?, shape: Shape, colors: PageColors) {
    val on = rememberSwitchShare(chosen)
    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer { alpha = on() }
            .drawWithCache {
                val outline = shape.createOutline(size, layoutDirection, this)
                val stroke = Stroke(8.dp.toPx())
                onDrawBehind { drawOutline(outline, colors.accent(), style = stroke) }
            }
    ) {
        Box(Modifier.align(Alignment.TopEnd).padding(12.dp).size(32.dp)) { ChosenMark(chosen, number, CircleShape, colors) }
    }
}

private fun Modifier.tileTouch(
    touch: MutableInteractionSource,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    chosen: Boolean? = null,
): Modifier = this
    // The ripple is the picture's: it has the shape, the names below have none.
    .combinedClickable(
        interactionSource = touch,
        indication = null,
        role = Role.Button,
        onLongClickLabel = onLongClickLabel,
        onLongClick = onLongClick,
        onClick = onClick,
    )
    .then(if (chosen != null) Modifier.semantics { selected = chosen } else Modifier)

/** Tiles in place of the ones that are still being read: the same places, without anything in them. */
@Composable
internal fun EmptyTile(kind: EmptyTileKind, colors: PageColors, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = if (kind == EmptyTileKind.ROUND) Alignment.CenterHorizontally else Alignment.Start) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).emptyPlace(if (kind == EmptyTileKind.ROUND) CircleShape else CoverTileShape, colors))
        if (kind == EmptyTileKind.ROUND) {
            Box(Modifier.padding(top = 9.dp, bottom = 3.dp).size(64.dp, 12.dp).emptyPlace(CircleShape, colors))
        } else {
            Box(Modifier.padding(start = 4.dp, top = 12.dp).size(96.dp, 12.dp).emptyPlace(CircleShape, colors))
            Box(Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp).size(60.dp, 10.dp).emptyPlace(CircleShape, colors))
        }
    }
}

internal enum class EmptyTileKind { COVER, ROUND }

/** The same for a [PageSongRow]. */
@Composable
internal fun EmptyRow(colors: PageColors, modifier: Modifier = Modifier, round: Boolean = false) {
    Row(modifier.fillMaxWidth().height(SongRowHeight).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(RowCoverSize).emptyPlace(if (round) CircleShape else RowCoverShape, colors))
        Column(Modifier.padding(start = 16.dp)) {
            Box(Modifier.size(168.dp, 13.dp).emptyPlace(CircleShape, colors))
            Box(Modifier.padding(top = 9.dp).size(104.dp, 11.dp).emptyPlace(CircleShape, colors))
        }
    }
}

internal fun Modifier.emptyPlace(shape: Shape, colors: PageColors): Modifier = clip(shape).drawBehind { drawRect(colors.box(), alpha = 0.5f) }
