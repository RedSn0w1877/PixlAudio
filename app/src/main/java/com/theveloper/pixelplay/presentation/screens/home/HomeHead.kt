package com.theveloper.pixelplay.presentation.screens.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedPlace
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedShapes
import com.theveloper.pixelplay.presentation.components.newlook.CoverPage
import com.theveloper.pixelplay.presentation.components.newlook.MeltingCover
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PageTopGap
import com.theveloper.pixelplay.presentation.components.newlook.PlayButtons
import com.theveloper.pixelplay.presentation.components.newlook.SideButton
import com.theveloper.pixelplay.presentation.components.newlook.WideName
import com.theveloper.pixelplay.presentation.components.newlook.WordsOnCover
import com.theveloper.pixelplay.presentation.components.newlook.rememberWideName
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress
import com.theveloper.pixelplay.presentation.screens.songs.MAX_PICTURE_PX
import com.theveloper.pixelplay.presentation.screens.songs.Sign
import com.theveloper.pixelplay.presentation.screens.songs.SongsSign

private val LineHeight = HomeHeadMath.LINE.dp
private val TopHeight = 48.dp

/**
 * The top of Home: the greeting with two buttons, and today's mix as the big picture that melts into the
 * page, with its name in the player's stretched letters, who is in it, and Play, shuffle and new mix.
 *
 * All of it keeps its place while the mix is read and when there is none, so nothing jumps.
 */
@Composable
internal fun HomeHead(
    greeting: String,
    initial: String?,
    mix: HomeMix,
    cover: CoverPage,
    sizes: HomeHeadMath.Sizes,
    topPadding: Dp,
    startPadding: Dp,
    endPadding: Dp,
    ask: (HomeAsk) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = cover.colors
    val density = LocalDensity.current
    val name = with(density) { rememberWideName(mix.name, sizes.name.dp.roundToPx(), sizes.nameRoom.dp.roundToPx()) }
    // White on the picture, whatever the theme, and a title like any other until there is one.
    val onPicture = animateFloatAsState(if (mix.hasPicture) 1f else 0f, tween(200), label = "greeting")
    val greetingInk = remember(colors) { ColorProducer { lerp(colors.title(), Color.White, onPicture.value) } }
    // Where the greeting ends up, for the shade behind it. Only the picture reads it, while it is drawn.
    val greetingPlace = remember { mutableStateOf<Rect?>(null) }
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            Picture(mix, cover, sizes, name?.height ?: 0) { greetingPlace.value }
            // In one piece for TalkBack, and for the finger: picture, name and line lead to the mix.
            Box(
                if (!mix.opens) Modifier else Modifier
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        onClickLabel = stringResource(R.string.home_your_mix_check_out_action),
                        role = Role.Button,
                    ) { ask(HomeAsk.OpenMix) }
                    .semantics {
                        contentDescription = if (mix.line.isEmpty()) mix.name else "${mix.name}, ${mix.line}"
                        heading()
                    }
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = HomeHeadMath.SIDE.dp + startPadding, end = PageSide + endPadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Greeting(greeting, greetingInk, Modifier.weight(1f)) { words ->
                    // In the middle of its line.
                    greetingPlace.value = with(density) {
                        Rect(Offset((HomeHeadMath.SIDE.dp + startPadding).toPx(), (topPadding + PageTopGap + TopHeight / 2).toPx() - words.height / 2f), words.toSize())
                    }
                }
                PageButton(R.drawable.symbol_groups_filled_24, stringResource(R.string.listenparty_title), { ask(HomeAsk.Party) }, colors, overCover = mix.hasPicture)
                AccountButton(initial, { ask(HomeAsk.Settings) }, colors, overCover = mix.hasPicture)
            }
            Box(if (mix.opens) Modifier.clearAndSetSemantics { } else Modifier) { WideName(mix.name, name, colors.title) }
            Box(Modifier.heightIn(min = LineHeight).then(if (mix.opens) Modifier.clearAndSetSemantics { } else Modifier)) { Line(mix, colors) }
            Box { Buttons(mix, colors, ask) }
        },
    ) { parts, constraints ->
        val (coverPart, touchPart, topPart, namePart, linePart) = parts
        val buttonsPart = parts[5]
        val width = constraints.maxWidth
        val side = HomeHeadMath.SIDE.dp.roundToPx()
        val left = side + startPadding.roundToPx()
        val right = (width - side - endPadding.roundToPx()).coerceAtLeast(left)
        val nameWidth = sizes.name.dp.roundToPx().coerceIn(0, right - left)
        val coverHeight = sizes.cover.dp.roundToPx()
        val stands = coverHeight - HomeHeadMath.NAME_ABOVE_END.dp.roundToPx()
        val coverPlaced = coverPart.measure(Constraints.fixed(width, coverHeight))
        val top = topPart.measure(Constraints.fixedWidth(width))
        val namePlaced = namePart.measure(Constraints.fixedWidth(nameWidth))
        val line = linePart.measure(Constraints(maxWidth = nameWidth))
        val row = buttonsPart.measure(Constraints.fixedWidth(sizes.buttons.dp.roundToPx().coerceAtMost(right - left)))
        val lineTop = stands + HomeHeadMath.TO_LINE.dp.roundToPx()
        val lineEnd = lineTop + line.height
        val rowTop = if (sizes.besides) lineTop + LineHeight.roundToPx() - row.height else lineEnd + sizes.toButtons.dp.roundToPx()
        val topAt = (topPadding + PageTopGap).roundToPx()
        val touchTop = topAt + top.height
        val touch = touchPart.measure(Constraints.fixed(if (sizes.besides) nameWidth else right - left, (lineEnd - touchTop).coerceAtLeast(0)))
        layout(width, maxOf(lineEnd, rowTop + row.height)) {
            coverPlaced.place(0, 0)
            touch.placeRelative(left, touchTop)
            top.place(0, topAt)
            namePlaced.placeRelative(left, stands - namePlaced.height)
            line.placeRelative(left, lineTop)
            row.placeRelative(if (sizes.besides) right - row.width else left, rowTop)
        }
    }
}

@Composable
private fun Picture(mix: HomeMix, cover: CoverPage, sizes: HomeHeadMath.Sizes, nameHeight: Int, greeting: () -> Rect?) {
    val density = LocalDensity.current
    val colors = cover.colors
    val window = LocalWindowInfo.current.containerSize
    val melt = remember(nameHeight, density.density, colors.dark) {
        { size: Size ->
            val stands = size.height - HomeHeadMath.NAME_ABOVE_END * density.density
            PlayerGroundMath.melt(
                coverHeight = size.height,
                titleTop = stands - nameHeight,
                artistTop = stands + HomeHeadMath.TO_LINE * density.density,
                density = density.density,
                dark = colors.dark,
            )
        }
    }
    val grounds = cover.ground.grounds.current
    val light = grounds?.run {
        // In a window much wider than high the greeting does not lie on the cover's upper third.
        if (window.width > window.height) brightest else headLight
    } ?: if (colors.dark) 0.3f else 0.8f
    if (!mix.hasPicture) {
        // Nothing while it is read: a sign would only flash.
        Box(contentAlignment = Alignment.Center) {
            if (mix.state == HomeMix.State.NOTHING) Icon(painterResource(R.drawable.symbol_library_music_24), tint = colors.box, contentDescription = null, modifier = Modifier.size(96.dp))
        }
        return
    }
    Box {
        MeltingCover(
            uri = mix.coverUri,
            description = null,
            sidePx = with(density) { maxOf(sizes.cover.dp.roundToPx(), window.width) }.coerceAtMost(MAX_PICTURE_PX),
            melt = melt,
            topLight = grounds?.topLight ?: if (colors.dark) 0.3f else 0.8f,
            words = remember(light, greeting) { WordsOnCover(light, greeting) },
            modifier = Modifier.fillMaxSize(),
        ) { Sign(SongsSign(plain = R.drawable.symbol_library_music_24), colors) }
    }
}

/** Another line comes in softly: what is known about the week arrives a moment after the page. */
@Composable
private fun Greeting(words: String, ink: ColorProducer, modifier: Modifier, onSize: (IntSize) -> Unit) {
    Crossfade(words, modifier.height(TopHeight), tween(200), label = "greeting") { shown ->
        Box(Modifier.fillMaxSize(), Alignment.CenterStart) {
            BasicText(
                text = shown,
                style = PageText.Greeting,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 20.sp, stepSize = 1.sp),
                onTextLayout = { if (shown == words) onSize(it.size) },
                modifier = Modifier.semantics { heading() },
            )
        }
    }
}

/** The listener's first letter. It leads to the settings, which begin with the accounts. */
@Composable
private fun AccountButton(initial: String?, onClick: () -> Unit, colors: PageColors, overCover: Boolean) {
    val container = if (overCover) colors.coverButton else colors.topButton
    val ink = if (overCover) colors.onCoverButton else colors.onBox
    val press = rememberButtonPress()
    val shapes = remember { ConnectedShapes(ConnectedPlace.ALONE, TopHeight.value / 2f) }
    PressButton(
        press = press,
        onClick = onClick,
        container = { container() },
        contentColor = ink,
        shape = { shapes.at(0f, press.amount) },
        name = stringResource(R.string.home_account),
        modifier = Modifier.size(TopHeight),
    ) {
        when {
            initial == null -> Unit
            initial.isEmpty() -> Icon(painterResource(R.drawable.symbol_person_filled_24), tint = ink, contentDescription = null, modifier = Modifier.size(24.dp))
            else -> BasicText(initial, Modifier.clearAndSetSemantics { }, style = PageText.PlayingTitle, color = ink, maxLines = 1)
        }
    }
}

@Composable
private fun Line(mix: HomeMix, colors: PageColors) {
    if (mix.state == HomeMix.State.NOTHING) {
        // One line in every language, or the buttons would move when the music arrives.
        BasicText(
            text = stringResource(if (mix.canConnect) R.string.home_empty_placeholder_subtitle else R.string.home_empty_placeholder_title),
            style = PageText.NameLine,
            color = colors.quiet,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 15.sp, stepSize = 0.5.sp),
        )
    } else {
        BasicText(mix.line, style = PageText.NameLine, color = colors.quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Buttons(mix: HomeMix, colors: PageColors, ask: (HomeAsk) -> Unit) {
    val isReady = mix.state == HomeMix.State.READY
    if (mix.state == HomeMix.State.NOTHING) {
        EmptyButtons(mix.canConnect, colors, ask)
        return
    }
    PlayButtons(
        onPlay = { ask(HomeAsk.PlayMix) },
        onShuffle = { ask(HomeAsk.ShuffleMix) },
        shuffleName = stringResource(R.string.common_shuffle),
        colors = colors,
        enabled = isReady,
    ) {
        SideButton(R.drawable.symbol_refresh_24, stringResource(R.string.mix_remix), { ask(HomeAsk.NewMix) }, colors, enabled = isReady, busy = mix.mixing)
    }
}

/** In the places of the other buttons: sign in, and look again. */
@Composable
private fun EmptyButtons(canConnect: Boolean, colors: PageColors, ask: (HomeAsk) -> Unit) {
    val refresh = stringResource(R.string.home_empty_placeholder_refresh)
    Row(Modifier.fillMaxWidth().height(EmptyButtonHeight), Arrangement.spacedBy(8.dp)) {
        BigButton(
            text = if (canConnect) stringResource(R.string.library_connect_spotify) else refresh,
            onClick = { ask(if (canConnect) HomeAsk.Connect else HomeAsk.LookAgain) },
            strong = true,
            colors = colors,
            modifier = Modifier.weight(1f).height(EmptyButtonHeight),
        )
        if (canConnect) SideButton(R.drawable.symbol_refresh_24, refresh, { ask(HomeAsk.LookAgain) }, colors)
    }
}

private val EmptyButtonHeight = 64.dp
