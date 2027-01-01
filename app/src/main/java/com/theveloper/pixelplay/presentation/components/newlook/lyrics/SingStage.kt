package com.theveloper.pixelplay.presentation.components.newlook.lyrics

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.soft.CloudMath
import com.theveloper.pixelplay.presentation.components.newlook.soft.CloudWords
import com.theveloper.pixelplay.presentation.components.newlook.soft.GlassColors
import com.theveloper.pixelplay.presentation.components.newlook.soft.GlassPaint
import com.theveloper.pixelplay.presentation.components.newlook.soft.SoftShapes
import com.theveloper.pixelplay.presentation.components.newlook.soft.become
import com.theveloper.pixelplay.presentation.components.newlook.soft.canPaintSoftly
import com.theveloper.pixelplay.presentation.components.newlook.soft.glass
import com.theveloper.pixelplay.presentation.components.newlook.soft.rememberJolt
import com.theveloper.pixelplay.presentation.components.newlook.soft.rememberSoftTime
import com.theveloper.pixelplay.presentation.components.newlook.soft.smooth
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.everyFrame
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress
import com.theveloper.pixelplay.presentation.viewmodel.SingPhase
import com.theveloper.pixelplay.presentation.viewmodel.SingUi
import com.theveloper.pixelplay.ui.theme.rememberReduceMotion
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * While Sing takes the voice out of a song for the first time, the lyrics step back and a shape of glass shows
 * that it works. Then it becomes the button that starts. The song keeps playing all along, and one can go back
 * to the words at any time: then it goes on by itself, and the song changes over when it is ready.
 */
@Stable
internal class SingStageState(private val scope: CoroutineScope) {
    private val way = Animatable(0f)
    private var run: Job? = null

    /** It is there, or on its way. */
    var isOpen by mutableStateOf(false)
        private set

    /** There is something of it to draw. */
    var isSeen by mutableStateOf(false)
        private set

    /** A tap on Sing asked for it; it comes once it is clear that the song has to be made ready first. */
    var isAskedFor = false

    /** 0 the lyrics, 1 the stage. Read while drawing. */
    val share: Float get() = way.value

    fun open() {
        isAskedFor = false
        if (isOpen) return
        isOpen = true
        isSeen = true
        run?.cancel()
        run = scope.launch { way.animateTo(1f, tween(420, easing = LinearOutSlowInEasing)) }
    }

    fun close() {
        isAskedFor = false
        if (!isOpen) return
        isOpen = false
        run?.cancel()
        run = scope.launch {
            way.animateTo(0f, tween(300))
            isSeen = false
        }
    }
}

/**
 * @param sing how far it is.
 * @param onStart the tap on the button at the end.
 * @param onLeave back to the lyrics, by going back or by a tap beside it.
 */
@Composable
internal fun SingStage(stage: SingStageState, sing: SingUi, colors: PageColors, onStart: () -> Unit, onLeave: () -> Unit, modifier: Modifier = Modifier) {
    if (!stage.isSeen) return
    BackHandler(enabled = stage.isOpen, onBack = onLeave)
    val reduceMotion = rememberReduceMotion()
    val isReady = sing.ready
    // Into the button: first the shape travels, then it is filled.
    val becoming = animateFloatAsState(if (isReady) 1f else 0f, if (reduceMotion) tween(0) else tween(620, easing = LinearOutSlowInEasing), label = "to the button")
    val filled = animateFloatAsState(if (isReady) 1f else 0f, tween(if (reduceMotion) 0 else 380, delayMillis = if (reduceMotion) 0 else 260), label = "filled")
    val words = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isReady, reduceMotion) {
        if (!isReady) {
            words.floatValue = 0f
            return@LaunchedEffect
        }
        if (reduceMotion) {
            words.floatValue = CloudMath.ENDS
            return@LaunchedEffect
        }
        everyFrame { seconds ->
            words.floatValue += seconds
            words.floatValue < CloudMath.ENDS
        }
    }
    val time = rememberSoftTime(stage.isSeen && !reduceMotion && (!isReady || words.floatValue < CloudMath.ENDS))
    val glass = remember { if (canPaintSoftly) GlassPaint() else null }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .graphicsLayer { alpha = smooth(0f, 0.8f, stage.share) }
            .background(Color.Black.copy(alpha = 0.52f))
            .clickable(interactionSource = null, indication = null, onClickLabel = stringResource(R.string.common_back), onClick = onLeave)
    ) {
        val high = maxHeight
        val density = LocalDensity.current
        // In a low window everything moves closer together.
        val radius = minOf(86.dp, high * 0.13f)
        val shapeAt = high * 0.48f
        val buttonAt = high * 0.795f
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                val fill = filled.value
                if (fill >= 1f) return@drawBehind
                val move = becoming.value
                val middle = Offset(size.width / 2f, shapeAt.toPx() + (buttonAt.toPx() - shapeAt.toPx()) * smooth(0f, 1f, move))
                val come = stage.share
                val look = colors.glass(if (colors.dark) 0.62f else 0.8f).let { if (colors.dark) GlassColors(Color(0xFF0A0509), it.fill, it.light, it.second, it.third) else it }
                val shape = SoftShapes.at(time())
                val asShape = 1f - smooth(0f, 0.85f, move)
                val size = (0.72f + 0.28f * come)
                if (glass != null && canPaintSoftly) with(glass) {
                    paint(
                        middle = middle,
                        body = Size(ButtonWidth.toPx(), ButtonHeight.toPx()),
                        corner = ButtonHeight.toPx() / 2f,
                        colors = look,
                        time = time(),
                        work = 1f - fill,
                        alpha = (1f - fill) * smooth(0f, 0.6f, come),
                        morph = asShape,
                        radius = radius.toPx() * size,
                        shape = shape,
                        spread = 1f + 0.5f * asShape,
                    )
                } else {
                    drawPath(Path().apply { become(shape, middle, radius.toPx() * size * (1f - 0.6f * move)) }, look.light, alpha = (1f - fill) * 0.8f)
                }
            }
        )
        // What it does, and how far it is.
        Column(
            Modifier
                .fillMaxWidth()
                .offset(y = high * 0.255f)
                .padding(horizontal = 24.dp)
                .graphicsLayer { alpha = smooth(0.5f, 1f, stage.share) * (1f - smooth(0f, 0.45f, becoming.value)) },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!isReady) {
                BasicText(
                    text = stringResource(R.string.sing_taking_voice),
                    style = PageText.stage().copy(textAlign = TextAlign.Center),
                    color = colors.title,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                val percent = animateFloatAsState((sing.progress ?: 0f) * 100f, tween(700), label = "percent")
                BasicText(
                    text = if (sing.progress == null) " " else stringResource(R.string.sing_percent, percent.value.roundToInt()),
                    style = PageText.RowNumber.copy(textAlign = TextAlign.Center),
                    color = colors.quiet,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        if (isReady) {
            CloudWords(
                text = stringResource(R.string.sing_ready),
                style = PageText.cloud(),
                colors = colors,
                time = { words.floatValue },
                cloudTime = { time() * 0.84f },
                modifier = Modifier.offset(y = high * 0.43f - 120.dp),
            )
            val press = rememberButtonPress()
            PressButton(
                press = press,
                onClick = onStart,
                container = { colors.accent() },
                contentColor = colors.onAccent,
                shape = { RoundedCornerShape(ButtonHeight / 2) },
                jolt = rememberJolt(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = buttonAt - ButtonHeight / 2)
                    .size(ButtonWidth, ButtonHeight)
                    .graphicsLayer { alpha = filled.value },
            ) {
                BasicText(stringResource(R.string.lyrics_sing), style = PageText.PlayingTitle, color = colors.onAccent, maxLines = 1)
            }
        }
    }
}

/**
 * The stage in a scope of its own: every step of the work composes only this, not the lyrics page.
 *
 * @param isFront the lyrics are on the screen. Left open behind the library the stage is not.
 * @param onHold while it is there the song does not change over by itself.
 */
@Composable
internal fun SingStageHost(stage: SingStageState, singFlow: StateFlow<SingUi>, songId: String?, isFront: Boolean, colors: PageColors, onHold: (Boolean) -> Unit) {
    val sing by singFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val currentHold by rememberUpdatedState(onHold)
    val isWorking = sing.rendering && !sing.ready && (sing.phase == SingPhase.CLOUD || sing.phase == SingPhase.ON_DEVICE)
    LaunchedEffect(stage, songId, isFront) { if (!isFront || stage.isOpen) stage.close() }
    LaunchedEffect(stage, isWorking, sing.ready, sing.active) {
        when {
            isWorking -> if (stage.isAskedFor) stage.open()
            // It failed, it waits for Wi-Fi, nobody waits any more, or the voice is off already.
            !sing.ready -> stage.close()
        }
    }
    LaunchedEffect(stage.isOpen) { currentHold(stage.isOpen) }
    DisposableEffect(stage) { onDispose { currentHold(false) } }
    SingStage(
        stage = stage,
        sing = sing,
        colors = colors,
        onStart = {
            scope.launch {
                // The button answers first.
                delay(160)
                stage.close()
            }
        },
        onLeave = stage::close,
    )
}

/** What lies behind the stage goes soft while that comes, and sharp again when it leaves. */
internal fun Modifier.behindStage(stage: SingStageState): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return this
    // A step at a time, each made once.
    val steps = arrayOfNulls<BlurEffect>(BLUR_STEPS + 1)
    return graphicsLayer {
        val step = (stage.share * BLUR_STEPS).roundToInt().coerceIn(0, BLUR_STEPS)
        renderEffect = if (step == 0) null else steps[step] ?: BlurEffect(13.dp.toPx() * step / BLUR_STEPS, 13.dp.toPx() * step / BLUR_STEPS, TileMode.Clamp).also { steps[step] = it }
    }
}

private const val BLUR_STEPS = 16

private val ButtonWidth = 206.dp
private val ButtonHeight = 64.dp
