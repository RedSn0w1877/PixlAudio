package com.theveloper.pixelplay.presentation.components.newlook.soft

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress
import com.theveloper.pixelplay.presentation.viewmodel.PillNews
import com.theveloper.pixelplay.ui.theme.rememberReduceMotion
import kotlinx.coroutines.delay

internal val SmartPillHeight = 56.dp

/**
 * Glass that floats over the bars and says what the app does on the side, and then what came of it. It is alive
 * only for a moment after each piece of news: a long job does not keep the screen busy.
 *
 * @param news null for nothing to say: the pill leaves.
 * @param onAct its button: play the new mix, let the guest in.
 * @param onOpen a tap on the pill itself, where that leads somewhere.
 */
@Composable
internal fun SmartPill(news: PillNews?, colors: PageColors, onAct: (PillNews) -> Unit, onOpen: (PillNews) -> Unit, modifier: Modifier = Modifier) {
    // What it said last stays on it while it leaves.
    var said by remember { mutableStateOf(news) }
    if (news != null && said != news) said = news
    val here = remember { Animatable(0f) }
    val reduceMotion = rememberReduceMotion()
    LaunchedEffect(news != null, reduceMotion) {
        when {
            news != null && reduceMotion -> here.snapTo(1f)
            news != null -> here.animateTo(1f, spring(dampingRatio = 0.68f, stiffness = 260f))
            else -> {
                here.animateTo(0f, tween(if (reduceMotion) 0 else 170))
                said = null
            }
        }
    }
    val now = said ?: return
    var isLively by remember { mutableStateOf(false) }
    LaunchedEffect(now) {
        isLively = now.works
        if (now.works) delay(LIVELY_MS)
        isLively = false
    }
    val time = rememberSoftTime(isLively && !reduceMotion)
    val work = animateFloatAsState(if (now.works) 1f else 0f, tween(500), label = "pill works")
    val glass = remember { if (canPaintSoftly) GlassPaint() else null }
    val ink = remember(colors) { ColorProducer { if (colors.dark) Color.White else colors.title() } }
    val sign = remember(colors) { ColorProducer { if (colors.dark) Color.White else colors.accent() } }

    Box(
        modifier
            .graphicsLayer {
                val share = here.value
                alpha = (share * 1.5f).coerceIn(0f, 1f)
                translationY = (1f - share) * 26.dp.toPx()
                scaleX = 0.86f + 0.14f * share
                scaleY = scaleX
            }
            .padding(horizontal = 16.dp)
            .drawBehind {
                // Nearly all of it: titles that pass under it must not mix with its own words.
                val glassColors = colors.glass(0.96f)
                if (glass != null && canPaintSoftly) with(glass) {
                    paint(Offset(size.width / 2f, size.height / 2f), size, size.height / 2f, glassColors, time(), work.value, spread = 0.8f, shadow = if (colors.dark) 0.42f else 0.16f)
                } else {
                    val round = CornerRadius(size.height / 2f)
                    drawRoundRect(glassColors.base, cornerRadius = round)
                    drawRoundRect(Brush.verticalGradient(listOf(glassColors.light.copy(alpha = 0.1f), glassColors.light.copy(alpha = 0.6f))), cornerRadius = round, style = Stroke(1.5.dp.toPx()))
                }
            }
            .animateContentSize(spring(dampingRatio = 0.8f, stiffness = 420f))
            .then(
                if (now !is PillNews.Asks) Modifier
                else Modifier.clickable(interactionSource = null, indication = null, role = Role.Button) { onOpen(now) }
            )
    ) {
        AnimatedContent(
            targetState = now,
            transitionSpec = { fadeIn(tween(160, 70)) togetherWith fadeOut(tween(90)) using null },
            contentAlignment = Alignment.Center,
            contentKey = { it::class },
            label = "pill",
        ) { says ->
            Row(
                modifier = Modifier
                    .height(SmartPillHeight)
                    .padding(start = 15.dp, end = if (says.acts) 6.dp else 20.dp),
                horizontalArrangement = Arrangement.spacedBy(11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PillSign(says, time, sign)
                val sweep = remember { Animatable(if (reduceMotion) 1f else 0f) }
                LaunchedEffect(Unit) { sweep.animateTo(1f, tween(460, delayMillis = 90, easing = LinearOutSlowInEasing)) }
                BasicText(
                    text = says.words(),
                    style = PageText.RowTitle,
                    color = ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .widthIn(max = 280.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .sweptIn { sweep.value },
                )
                if (says.acts) PressButton(
                    press = rememberButtonPress(),
                    onClick = { onAct(says) },
                    container = { colors.accent() },
                    contentColor = colors.onAccent,
                    shape = { CircleShape },
                    name = stringResource(if (says is PillNews.Asks) R.string.listenparty_let_in else R.string.common_play),
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(movingIcon(if (says is PillNews.Asks) R.drawable.symbol_check_24 else R.drawable.player_play_24), tint = colors.onAccent, contentDescription = null, modifier = Modifier.size(26.dp))
                }
            }
        }
    }
}

/** For as long as this after something new it moves. */
private const val LIVELY_MS = 9_000L

@Composable
private fun PillNews.words(): String = when (this) {
    PillNews.Mixing -> stringResource(R.string.pill_mixing)
    is PillNews.Mixed -> pluralStringResource(R.plurals.pill_mixed, songs, songs)
    is PillNews.Saving -> if (of == 1) stringResource(R.string.pill_saving_one) else stringResource(R.string.pill_saving, number, of)
    is PillNews.Saved -> when {
        of == 1 -> stringResource(R.string.pill_saved_one)
        songs == of -> stringResource(R.string.pill_saved_all, of)
        else -> stringResource(R.string.pill_saved_some, songs, of)
    }
    is PillNews.Asks -> stringResource(R.string.pill_asks, name)
    is PillNews.TakingVoice -> if (percent == null) stringResource(R.string.sing_taking_voice) else stringResource(R.string.pill_taking_voice, percent)
    PillNews.ReadyToSing -> stringResource(R.string.sing_ready)
}

@DrawableRes
private fun PillNews.icon(): Int? = when (this) {
    PillNews.Mixing, is PillNews.Mixed, is PillNews.TakingVoice -> null
    is PillNews.Saving -> R.drawable.symbol_download_24
    is PillNews.Saved -> R.drawable.rounded_check_circle_24
    is PillNews.Asks -> R.drawable.symbol_person_add_24
    PillNews.ReadyToSing -> R.drawable.symbol_mic_24
}

/** An icon, or for what has none the shape that always becomes another one. */
@Composable
private fun PillSign(news: PillNews, time: () -> Float, ink: ColorProducer) {
    val icon = news.icon()
    if (icon != null) {
        Icon(movingIcon(icon), tint = ink, contentDescription = null, modifier = Modifier.size(26.dp))
        return
    }
    val path = remember { Path() }
    Spacer(
        Modifier.size(26.dp).drawBehind {
            path.become(SoftShapes.at(time() * 1.2f), Offset(size.width / 2f, size.height / 2f), size.minDimension * 0.42f)
            drawPath(path, ink())
        }
    )
}

/** Words that come in from their beginning, letter by letter. */
internal fun Modifier.sweptIn(share: () -> Float): Modifier = this
    .graphicsLayer { compositingStrategy = if (share() < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    .drawWithContent {
        drawContent()
        val now = share()
        if (now >= 1f) return@drawWithContent
        val soft = 34.dp.toPx()
        val head = (size.width + soft) * now
        val mirrored = layoutDirection == LayoutDirection.Rtl
        val from = if (mirrored) size.width - head + soft else head - soft
        val to = if (mirrored) size.width - head else head
        drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = from, endX = to), blendMode = BlendMode.DstIn)
    }
