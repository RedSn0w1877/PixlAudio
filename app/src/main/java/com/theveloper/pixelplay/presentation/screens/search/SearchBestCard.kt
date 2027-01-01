package com.theveloper.pixelplay.presentation.screens.search

import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.artist.Lettering
import com.theveloper.pixelplay.presentation.components.SmartImage
import com.theveloper.pixelplay.presentation.components.newlook.ChosenMark
import com.theveloper.pixelplay.presentation.components.newlook.HeadShape
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.RowButton
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.rememberHeadShape
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.PushRowMath
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress
import com.theveloper.pixelplay.presentation.screens.artist.LetteringPicture
import com.theveloper.pixelplay.presentation.screens.artist.rememberLetteringArt
import com.theveloper.pixelplay.ui.theme.QuantizedCornerShapeCache

private val CardHeight = 190.dp

/** Wider than this, too little of a face would be left of its photo. */
private val MostCardWidth = 480.dp

/** In a low window the whole card fits between the slider and the bars, in the shape it has elsewhere. */
private val LowCardHeight = 132.dp
private val MostLowCardWidth = 340.dp

private val BestCardShape = RoundedCornerShape(32.dp)
private val PlaySide = 64.dp

/** Faces are above the middle. */
private val PhotoPart = BiasAlignment(0f, -0.36f)

/** Behind a picture while it loads. White can be read on it in both modes. */
private val NoPhoto = Color(0xFF2B2B2B)
private val White = ColorProducer { Color.White }
private val PaleWhite = ColorProducer { Color.White.copy(alpha = 0.8f) }
private val PlayInk = ColorProducer { Color(0xFF111111) }

/** What the card says: whatever the match is, it comes down to this. */
@Immutable
internal data class BestCardWords(val name: String, val line: String, val picture: String?, @DrawableRes val missing: Int)

/**
 * How dark the photo gets under the words: most at the start and at the lower edge, as approved. Where words
 * can stand the lower one is stronger than drawn, so that they can be read on any photo. The face is above them.
 */
internal object BestCardVeil {
    val FROM_START = arrayOf(0f to 0.733f, 0.7f to 0.133f, 1f to 0.133f)
    val FROM_TOP = arrayOf(0f to 0f, 0.22f to 0f, 0.39f to 0.34f, 0.58f to 0.47f, 1f to 0.65f)

    /** How much of the photo is left, at a place given in shares of the card. */
    fun left(x: Float, y: Float): Float = (1f - at(FROM_START, x)) * (1f - at(FROM_TOP, y))

    private fun at(stops: Array<Pair<Float, Float>>, place: Float): Float {
        val next = stops.indexOfFirst { it.first >= place }.coerceAtLeast(1)
        val (from, a) = stops[next - 1]
        val (to, b) = stops[next]
        return a + (b - a) * ((place - from) / (to - from)).coerceIn(0f, 1f)
    }
}

/**
 * What was most likely meant, large: its photo with the name on it, and Play.
 *
 * @param onMore the menu of a song, on three dots. Null for everything else.
 * @param busy it is being fetched, and plays as soon as it is there.
 * @param chosen null while nobody is choosing things like this one.
 * @param lettering an artist's own, in place of the name.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BestCard(
    words: BestCardWords,
    colors: PageColors,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    onChoose: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null,
    busy: Boolean = false,
    chosen: Boolean? = null,
    number: Int? = null,
    lettering: Lettering? = null,
) {
    val low = rememberHeadShape() != HeadShape.TALL
    val hasPicture = words.picture != null
    val nameInk = if (hasPicture) White else colors.onBox
    val lineInk = if (hasPicture) PaleWhite else colors.onBox
    val playInk = if (hasPicture) PlayInk else colors.onAccent
    Box(
        modifier = modifier
            .widthIn(max = if (low) MostLowCardWidth else MostCardWidth)
            .fillMaxWidth()
            .height(if (low) LowCardHeight else CardHeight)
            .graphicsLayer {
                shape = BestCardShape
                clip = true
            }
            .drawBehind { drawRect(if (hasPicture) NoPhoto else colors.box()) }
            .combinedClickable(
                interactionSource = null,
                indication = remember(nameInk) { ripple(color = nameInk) },
                role = Role.Button,
                onLongClickLabel = if (onChoose == null) null else stringResource(R.string.library_action_select),
                onLongClick = onChoose,
                onClick = { if (chosen != null) onChoose?.invoke() else onOpen() },
            )
            .then(if (chosen != null) Modifier.semantics { selected = chosen } else Modifier),
    ) {
        if (words.picture != null) SmartImage(
            model = words.picture,
            contentDescription = null,
            alignment = PhotoPart,
            placeHolderBackgroundColor = Color.Transparent,
            showsNote = false,
            modifier = Modifier.fillMaxSize().drawWithCache {
                val mirrored = layoutDirection == LayoutDirection.Rtl
                val start = BestCardVeil.FROM_START.map { (at, dark) -> at to Color.Black.copy(alpha = dark) }.toTypedArray()
                val fromStart = Brush.horizontalGradient(*start, startX = if (mirrored) size.width else 0f, endX = if (mirrored) 0f else size.width)
                val fromTop = Brush.verticalGradient(*BestCardVeil.FROM_TOP.map { (at, dark) -> at to Color.Black.copy(alpha = dark) }.toTypedArray())
                onDrawWithContent {
                    drawContent()
                    drawRect(fromStart)
                    drawRect(fromTop)
                }
            },
        ) else Icon(
            painter = painterResource(words.missing),
            tint = colors.onBox,
            contentDescription = null,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = if (low) 14.dp else 20.dp, end = 20.dp).size(if (low) 32.dp else 44.dp),
        )
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 22.dp, end = PlaySide + 16.dp + 12.dp, bottom = 18.dp)) {
            val room = if (low) LowNameRoom else NameRoom
            val art = rememberLetteringArt(lettering)
            // It stands on the same line as the name did, and fades in once.
            Crossfade(art, Modifier.fillMaxWidth(), tween(220), label = "best name") { drawn ->
                Box(Modifier.fillMaxWidth(), Alignment.BottomStart) {
                    if (drawn == null || lettering == null) BasicText(
                        text = words.name,
                        style = PageText.tile(big = true).copy(lineHeight = 1.08.em),
                        color = nameInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        autoSize = TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 30.sp, stepSize = 1.sp),
                        // Two lines of the largest size, and no more with enlarged text: the face is above them.
                        modifier = Modifier.heightIn(max = room),
                    ) else {
                        val scale = minOf(LetteringWidth.value / lettering.width, room.value / lettering.height)
                        // The photo is dark here. What is not pale would be lost on it.
                        val isPale = lettering.ink.lightness >= PALE_ENOUGH || !hasPicture
                        LetteringPicture(
                            art = drawn,
                            tint = { if (isPale && hasPicture) Color.Unspecified else nameInk() },
                            shadow = { Color.Transparent },
                            modifier = Modifier
                                .padding(bottom = 4.dp)
                                .size((lettering.width * scale).dp, (lettering.height * scale).dp)
                                .semantics { contentDescription = words.name },
                        )
                    }
                }
            }
            BasicText(words.line, Modifier.padding(top = 4.dp), style = PageText.Subtitle, color = lineInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onMore != null && chosen == null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 10.dp, end = 10.dp)
                    // White dots on a bright sky could not be seen.
                    .drawBehind { if (hasPicture) drawCircle(Color.Black, radius = 18.dp.toPx(), alpha = 0.35f) }
            ) {
                RowButton(R.drawable.symbol_more_horiz_24, stringResource(R.string.common_more_options_for, words.name), nameInk, onMore)
            }
        }
        if (chosen != null) {
            Box(Modifier.align(Alignment.TopEnd).padding(16.dp).size(32.dp)) { ChosenMark(chosen, number, CircleShape, colors) }
        } else {
            val press = rememberButtonPress()
            val corners = remember { QuantizedCornerShapeCache() }
            PressButton(
                press = press,
                onClick = { if (!busy) onPlay() },
                container = { if (hasPicture) Color.White else colors.accent() },
                contentColor = playInk,
                shape = { corners.get(PushRowMath.mix(32f, PushRowMath.PRESSED_CORNER, press.amount).coerceAtLeast(0f).dp) },
                name = "${stringResource(R.string.common_play)}, ${words.name}",
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp).size(PlaySide),
            ) {
                if (busy) LoadingIndicator(color = playInk(), modifier = Modifier.size(40.dp))
                else Icon(movingIcon(R.drawable.player_play_24), tint = playInk, contentDescription = null, modifier = Modifier.size(34.dp))
            }
        }
    }
}

private val LetteringWidth = 168.dp

/** As the eye counts, 0 to 1. The dark photo behind it is far enough from that. */
private const val PALE_ENOUGH = 0.74f
private val NameRoom = 70.dp
private val LowNameRoom = 52.dp
