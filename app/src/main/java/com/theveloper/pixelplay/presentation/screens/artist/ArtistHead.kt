package com.theveloper.pixelplay.presentation.screens.artist

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.artist.Lettering
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedPlace
import com.theveloper.pixelplay.presentation.components.newlook.CoverPage
import com.theveloper.pixelplay.presentation.components.newlook.MeltingCover
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.PageButtonGroup
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PageTopGap
import com.theveloper.pixelplay.presentation.components.newlook.PlayButtons
import com.theveloper.pixelplay.presentation.components.newlook.SideButton
import com.theveloper.pixelplay.presentation.components.newlook.WideName
import com.theveloper.pixelplay.presentation.components.newlook.rememberWideName
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
import com.theveloper.pixelplay.presentation.components.player.newlook.SetTitle
import com.theveloper.pixelplay.presentation.screens.artist.ArtistNameMath.Fill
import com.theveloper.pixelplay.presentation.screens.songs.MAX_PICTURE_PX
import com.theveloper.pixelplay.presentation.screens.songs.Sign
import com.theveloper.pixelplay.presentation.screens.songs.SongsSign
import com.theveloper.pixelplay.presentation.viewmodel.NameLook

/** How much shorter the photo runs out below a white name. */
private const val LATE_MELT = 0.38f

/** What is in the place of the name: nothing yet, the written name, or the lettering. */
@Immutable
private sealed interface ShownName {
    data object Nothing : ShownName
    data class Written(val name: String, val set: SetTitle) : ShownName
    data class Drawn(val lettering: Lettering, val art: LetteringArt) : ShownName
}

/**
 * The photo that melts into the page, the artist's own lettering or the name in the player's stretched letters, one
 * line, and Play, shuffle and the heart. It scrolls away with the page.
 *
 * The name has its place from the first frame. Whatever comes later fades in there and moves nothing.
 */
@Composable
internal fun ArtistHead(
    content: ArtistContent,
    cover: CoverPage,
    sizes: ArtistHeadMath.Sizes,
    topPadding: Dp,
    startPadding: Dp,
    endPadding: Dp,
    showTop: Boolean,
    menu: ButtonWindow,
    ask: (ArtistAsk) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = cover.colors
    val density = LocalDensity.current
    val shown = rememberShownName(content.name, content.look, sizes)
    val ground = cover.ground.grounds.current
    val ink = (shown as? ShownName.Drawn)?.lettering?.ink
    val dress = remember(ink, ground, colors.dark) { ArtistNameMath.dress(ink, ground?.nameGround, ground?.main, colors.dark) }
    val late = animateFloatAsState(if (dress.late) 1f else 0f, tween(200), label = "late")
    val showName = showTop || sizes.pastBack == 0f
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            Box {
                val window = LocalWindowInfo.current.containerSize
                val high = with(density) { shown.height(sizes, this.density) }
                val melt = remember(shown, high, dress, density.density, colors.dark) {
                    { size: Size ->
                        val stands = size.height - ArtistHeadMath.NAME_ABOVE_END * density.density
                        val usual = if (shown is ShownName.Drawn) PlayerGroundMath.meltUnder(size.height, stands - high, dress.most)
                        else PlayerGroundMath.melt(size.height, stands - high, size.height, density.density, colors.dark)
                        val share = late.value
                        if (share == 0f) usual else PlayerGroundMath.Melt(size.height, usual.lift * (1f - share), 1f - (1f - LATE_MELT) * share)
                    }
                }
                MeltingCover(
                    uri = content.picture,
                    description = stringResource(R.string.artist_picture_of, content.name),
                    sidePx = with(density) { maxOf(sizes.photo.dp.roundToPx(), window.width) }.coerceAtMost(MAX_PICTURE_PX),
                    melt = melt,
                    topLight = ground?.topLight ?: if (colors.dark) 0.3f else 0.8f,
                    modifier = Modifier.fillMaxSize(),
                ) { if (!content.isReading) Sign(SongsSign(plain = R.drawable.symbol_artist_24), colors) }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = PageSide + startPadding, end = PageSide + endPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showTop) {
                    PageButton(R.drawable.symbol_arrow_back_24, stringResource(R.string.common_back), { ask(ArtistAsk.Back) }, colors, iconSize = 26.dp, overCover = true)
                    Spacer(Modifier.weight(1f))
                    PageButtonGroup {
                        PageButton(R.drawable.symbol_share_24, stringResource(R.string.common_share), { ask(ArtistAsk.Share) }, colors, place = ConnectedPlace.FIRST, overCover = true)
                        PageButton(R.drawable.symbol_more_horiz_24, stringResource(R.string.artist_cd_more_options), menu::open, colors, place = ConnectedPlace.LAST, iconSize = 26.dp, overCover = true, opens = menu)
                    }
                }
            }
            Box(
                contentAlignment = Alignment.BottomStart,
                modifier = Modifier.clearAndSetSemantics {
                    contentDescription = content.name
                    heading()
                },
            ) { if (showName) Name(shown, sizes, dress, colors) }
            Box(
                contentAlignment = if (sizes.besides) Alignment.CenterStart else Alignment.Center,
                modifier = Modifier.heightIn(min = ArtistHeadMath.LINE.dp).then(if (showName) Modifier else Modifier.alpha(0f).clearAndSetSemantics { }),
            ) {
                BasicText(
                    text = content.line,
                    style = PageText.NameLine.copy(textAlign = if (sizes.besides) TextAlign.Start else TextAlign.Center),
                    color = colors.quiet,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                PlayButtons(
                    onPlay = { ask(ArtistAsk.Play) },
                    onShuffle = { ask(ArtistAsk.Shuffle) },
                    shuffleName = stringResource(R.string.artist_cd_shuffle_play),
                    colors = colors,
                    enabled = content.canPlay,
                ) {
                    SideButton(
                        icon = R.drawable.player_favorite_24,
                        iconOn = R.drawable.player_favorite_filled_24,
                        name = stringResource(R.string.artist_love),
                        on = content.isLoved,
                        onClick = { ask(ArtistAsk.Love(!content.isLoved)) },
                        colors = colors,
                    )
                }
            }
        },
    ) { (photoPart, topPart, namePart, linePart, buttonsPart), constraints ->
        val width = constraints.maxWidth
        val side = ArtistHeadMath.SIDE.dp.roundToPx()
        val left = side + startPadding.roundToPx()
        val right = (width - side - endPadding.roundToPx()).coerceAtLeast(left)
        val nameLeft = left + sizes.pastBack.dp.roundToPx()
        val nameWidth = sizes.name.dp.roundToPx().coerceIn(0, (right - nameLeft).coerceAtLeast(0))
        val photoHeight = sizes.photo.dp.roundToPx()
        val stands = photoHeight - ArtistHeadMath.NAME_ABOVE_END.dp.roundToPx()

        val photo = photoPart.measure(Constraints.fixed(width, photoHeight))
        val top = topPart.measure(Constraints.fixedWidth(width))
        val name = namePart.measure(Constraints.fixed(nameWidth, sizes.nameRoom.dp.roundToPx().coerceIn(0, stands.coerceAtLeast(0))))
        val line = linePart.measure(Constraints(minWidth = nameWidth, maxWidth = nameWidth))
        val row = buttonsPart.measure(Constraints.fixedWidth(sizes.buttons.dp.roundToPx().coerceAtMost(right - left)))
        val rowTop = if (sizes.besides) photoHeight + line.height - row.height else photoHeight + line.height + sizes.toButtons.dp.roundToPx()
        layout(width, maxOf(photoHeight + line.height, rowTop + row.height)) {
            // A name that is narrower than the page stands in its middle, with the line and the buttons.
            val at = if (sizes.besides) nameLeft else left + (right - left - nameWidth) / 2
            photo.place(0, 0)
            top.place(0, (topPadding + PageTopGap).roundToPx())
            name.placeRelative(at, stands - name.height)
            line.placeRelative(at, photoHeight)
            row.placeRelative(if (sizes.besides) right - row.width else left + (right - left - row.width) / 2, rowTop)
        }
    }
}

/** What was there stays until the next one is ready to be drawn. */
@Composable
private fun rememberShownName(name: String, look: NameLook, sizes: ArtistHeadMath.Sizes): ShownName {
    val art = rememberLetteringArt((look as? NameLook.Drawn)?.lettering)
    val set = if (look != NameLook.Written) null else with(LocalDensity.current) {
        rememberWideName(name, sizes.name.dp.roundToPx(), sizes.nameRoom.dp.roundToPx(), ArtistHeadMath.NAME_SP)
    }
    val ready = when (look) {
        NameLook.Unknown -> null
        NameLook.Written -> set?.let { ShownName.Written(name, it) }
        is NameLook.Drawn -> art?.let { ShownName.Drawn(look.lettering, it) }
    }
    val last = remember { mutableStateOf<ShownName>(ShownName.Nothing) }
    val shown = ready ?: Snapshot.withoutReadObservation { last.value }
    SideEffect { last.value = shown }
    return shown
}

/** How high it is, in px. */
private fun ShownName.height(sizes: ArtistHeadMath.Sizes, dp: Float): Float = when (this) {
    ShownName.Nothing -> ArtistHeadMath.NAME_SP * dp
    is ShownName.Written -> set.height.toFloat()
    is ShownName.Drawn -> ArtistHeadMath.lettering(lettering.width, lettering.height, sizes.name * dp, sizes.nameRoom * dp, dp).second
}

@Composable
private fun Name(shown: ShownName, sizes: ArtistHeadMath.Sizes, dress: ArtistNameMath.Dress, colors: PageColors) {
    // Each keeps the dress it was shown in while it fades out.
    Crossfade(shown to dress, Modifier.fillMaxSize(), tween(220), label = "name") { (name, worn) ->
        val ink = remember(colors, worn) { ColorProducer { if (worn.fill == Fill.WHITE) Color.White else colors.title() } }
        val higher = if (worn.late && !sizes.besides) ArtistHeadMath.NAME_HIGHER.dp else 0.dp
        Box(Modifier.fillMaxSize().padding(bottom = higher), contentAlignment = if (sizes.besides) Alignment.BottomStart else Alignment.BottomCenter) {
            when (name) {
                ShownName.Nothing -> Unit
                is ShownName.Written -> {
                    // A short one does not reach the edge: then it stands in the middle too.
                    val spare = if (sizes.besides) 0 else remember(name.set) { name.set.spare() }
                    WideName(name.name, name.set, ink, Modifier.absoluteOffset { IntOffset(spare / 2, 0) }, ArtistHeadMath.NAME_SP)
                }
                is ShownName.Drawn -> BoxWithConstraints(contentAlignment = Alignment.BottomCenter) {
                    val density = LocalDensity.current
                    val (wide, high) = ArtistHeadMath.lettering(name.lettering.width, name.lettering.height, maxWidth.value, maxHeight.value, 1f)
                    LetteringPicture(
                        art = name.art,
                        tint = { if (worn.fill == Fill.OWN) Color.Unspecified else ink() },
                        shadow = { if (worn.late) Color.Black.copy(alpha = 0.35f) else if (colors.dark) colors.scheme().surface.copy(alpha = 0.55f) else Color.Transparent },
                        modifier = Modifier.size(wide.dp, high.dp),
                    )
                }
            }
        }
    }
}

/** What a name of one line leaves free beside it, in px; negative where it stands at the right edge. */
private fun SetTitle.spare(): Int {
    val line = lines.singleOrNull()?.takeIf { !it.overflows } ?: return 0
    val free = (width - line.whole.size.width).coerceAtLeast(0)
    return if (line.left > 0f) -free else free
}
