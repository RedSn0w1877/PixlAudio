package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.icons.LocalIconMotion
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.icons.rememberIconMotion
import com.theveloper.pixelplay.presentation.components.newlook.soft.Jolt
import com.theveloper.pixelplay.presentation.components.newlook.soft.jolting
import com.theveloper.pixelplay.presentation.components.newlook.soft.looseEdge
import com.theveloper.pixelplay.presentation.components.newlook.soft.rememberEdgePaint
import com.theveloper.pixelplay.presentation.components.newlook.soft.rememberJolt
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.newlook.window.emptyWhileAway
import com.theveloper.pixelplay.presentation.components.newlook.window.opensWindow
import com.theveloper.pixelplay.ui.theme.QuantizedCornerShapeCache
import com.theveloper.pixelplay.ui.theme.accentFill
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Height of the row; a placeholder for it must be exactly as high. */
internal val TransportRowHeight = 96.dp
private val TransportGap = 8.dp
private val SkipIconSize = 34.dp
private val PlayIconSize = 46.dp

/** No button of the new player is smaller than this. */
internal val MinButtonSize = 48.dp

/** Same waits as the old transport row (AnimatedPlaybackControls). */
private const val SKIP_HOLD_MS = 600L
private const val PAUSE_WAIT_MS = 220L

/** How long a song may load before the button says so. */
private const val LOADING_WAIT_MS = 700L

/**
 * Previous, play or pause, next. The pressed button pushes its neighbours aside while the finger is
 * down; the command goes out on the tap itself and never waits for the picture.
 *
 * [isPlayingProvider] must be the transport state (loading counts as playing), not the "real sound"
 * one the wave uses, else the button flashes "Play" while the next song loads.
 *
 * [scheme] is read while drawing only, so the colour fade after a skip repaints and never
 * recomposes. With [reduceMotion] the widths stay still; the corners still answer the finger.
 *
 * [isLoadingProvider]: the song is wanted but has no sound yet. If that lasts, the play button shows
 * a loading shape in place of its icon; it still pauses.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TransportRow(
    isPlayingProvider: () -> Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    scheme: () -> ColorScheme,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = TransportRowHeight,
    isLoadingProvider: () -> Boolean = { false },
) {
    val isPlaying = isPlayingProvider()
    val scope = rememberCoroutineScope()
    val glyph = remember(scope) { PlayGlyph(isPlaying, scope) }
    LaunchedEffect(glyph, isPlaying) { glyph.follow(isPlaying) }
    val waits = isLoadingProvider() && glyph.isPlaying
    var showLoading by remember { mutableStateOf(false) }
    LaunchedEffect(waits) {
        // Most songs start sooner than this: nothing should flash on a normal skip.
        if (waits) delay(LOADING_WAIT_MS)
        showLoading = waits
    }

    val previous = rememberButtonPress()
    val play = rememberButtonPress()
    val next = rememberButtonPress()
    val open = animateFloatAsState(if (glyph.isPlaying) 1f else 0f, PressSpring, label = "playCorner")

    val corners = remember { QuantizedCornerShapeCache() }
    val currentScheme by rememberUpdatedState(scheme)
    val skipContent = remember { ColorProducer { currentScheme().onSecondaryContainer } }
    val playContent = remember { ColorProducer { currentScheme().onPrimary } }
    // The icons keep their share of the button when a low window asks for a lower row.
    val iconScale = height / TransportRowHeight

    val measurePolicy = remember(previous, play, next, reduceMotion) {
        transportMeasurePolicy(previous, play, next, pushes = !reduceMotion)
    }
    Layout(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
        measurePolicy = measurePolicy,
        content = {
            PressButton(
                press = previous,
                onClick = {
                    glyph.onSkip()
                    onPrevious()
                },
                container = { currentScheme().secondaryContainer },
                contentColor = skipContent,
                shape = { corners.get(PushRowMath.skipCorner(height.value, previous.amount).dp) },
                name = stringResource(R.string.common_previous_track),
            ) {
                Icon(movingIcon(R.drawable.player_skip_previous_24), tint = skipContent, contentDescription = null, modifier = Modifier.size(SkipIconSize * iconScale))
            }
            PressButton(
                press = play,
                onClick = {
                    glyph.onPlayTap()
                    onPlayPause()
                },
                container = { currentScheme().accentFill },
                contentColor = playContent,
                shape = { corners.get(PushRowMath.playCorner(height.value, open.value, play.amount).dp) },
                jolt = rememberJolt(),
                // The name is what a tap does, so it carries the state too.
                name = stringResource(if (glyph.isPlaying) R.string.common_pause else R.string.common_play),
                state = if (showLoading) stringResource(R.string.player_cd_loading) else null,
            ) {
                val size = Modifier.size(PlayIconSize * iconScale)
                if (showLoading) {
                    LoadingIndicator(color = Color.White, modifier = size.inked(playContent))
                    return@PressButton
                }
                Icon(movingIcon(playIcon(glyph.isPlaying)), tint = playContent, contentDescription = null, modifier = size)
            }
            PressButton(
                press = next,
                onClick = {
                    glyph.onSkip()
                    onNext()
                },
                container = { currentScheme().secondaryContainer },
                contentColor = skipContent,
                shape = { corners.get(PushRowMath.skipCorner(height.value, next.amount).dp) },
                name = stringResource(R.string.common_next_track),
            ) {
                Icon(movingIcon(R.drawable.player_skip_next_24), tint = skipContent, contentDescription = null, modifier = Modifier.size(SkipIconSize * iconScale))
            }
        },
    )
}

/**
 * Colours what is drawn here with [ink], read while drawing. For parts that take their colour as a
 * value: they would compose again on every frame of the colour fade.
 */
internal fun Modifier.inked(ink: ColorProducer): Modifier = graphicsLayer {
    colorFilter = ColorFilter.tint(ink())
}

/** What a tap on the button does: while it plays, pause. */
@DrawableRes
internal fun playIcon(isPlaying: Boolean): Int = if (isPlaying) R.drawable.player_pause_24 else R.drawable.player_play_24

/** Reads the presses while measuring: a push lays the row out again, it never recomposes it. */
private fun transportMeasurePolicy(
    previous: ButtonPress,
    play: ButtonPress,
    next: ButtonPress,
    pushes: Boolean,
): MeasurePolicy {
    // Kept between frames so a push allocates no arrays. Layout runs on one thread.
    val rest = FloatArray(3)
    val pressed = FloatArray(3)
    val widths = FloatArray(3)
    val edges = IntArray(4)
    return MeasurePolicy { measurables, constraints ->
        val gap = TransportGap.roundToPx()
        val natural = (PushRowMath.SKIP_WEIGHT * 2 + PushRowMath.PLAY_WEIGHT).dp.roundToPx() + 2 * gap
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else maxOf(natural, constraints.minWidth)
        val height = constraints.constrainHeight(TransportRowHeight.roundToPx())
        val room = (width - 2 * gap).coerceAtLeast(0)

        PushRowMath.transportWidths(room.toFloat(), MinButtonSize.toPx(), rest)
        if (pushes) {
            pressed[0] = previous.amount
            pressed[1] = play.amount
            pressed[2] = next.amount
        }
        PushRowMath.pushed(rest, pressed, widths) { PushRowMath.transportPush(it) }
        PushRowMath.edges(widths, room, edges)

        val first = measurables[0].measure(Constraints.fixed(edges[1] - edges[0], height))
        val second = measurables[1].measure(Constraints.fixed(edges[2] - edges[1], height))
        val third = measurables[2].measure(Constraints.fixed(edges[3] - edges[2], height))
        // Copied out: the arrays may be filled again before the row is placed.
        val secondX = edges[1] + gap
        val thirdX = edges[2] + 2 * gap
        layout(width, height) {
            // place, not placeRelative: a transport row is never mirrored, not in Arabic either.
            first.place(0, 0)
            second.place(secondX, 0)
            third.place(thirdX, 0)
        }
    }
}

/**
 * Which icon the play button shows. It follows the player, except that it holds still for a moment
 * after a skip and before turning to "Play" by itself: a song that loads briefly must not flash it.
 */
@Stable
internal class PlayGlyph(playing: Boolean, private val scope: CoroutineScope) {
    var isPlaying by mutableStateOf(playing)
        private set

    private var held by mutableStateOf(false)
    private var holdJob: Job? = null
    private var justTapped = false
    private var tapJob: Job? = null

    fun onSkip() {
        justTapped = false
        held = true
        holdJob?.cancel()
        holdJob = scope.launch {
            delay(SKIP_HOLD_MS)
            held = false
        }
    }

    /** A tap on the button itself always shows its result at once, right after a skip too. */
    fun onPlayTap() {
        holdJob?.cancel()
        held = false
        justTapped = true
        tapJob?.cancel()
        tapJob = scope.launch {
            delay(PAUSE_WAIT_MS)
            justTapped = false
        }
    }

    /** Restarted with every change of the player's state, so a short dip never gets to the end. */
    suspend fun follow(playing: Boolean) {
        if (playing == isPlaying) return
        if (!playing && !justTapped) delay(PAUSE_WAIT_MS)
        snapshotFlow { held }.first { !it }
        isPlaying = playing
    }
}

// ---- Shared by all buttons of the new player (transport, group of three, Lyrics, top buttons).

/** How far a button is pressed: 0 at rest, 1 under the finger, a little past both on the way. */
@Stable
internal class ButtonPress(private val scope: CoroutineScope) {
    private val value = Animatable(0f)
    private var touch = 0

    /** Changes on every frame of a press: read it in layout or draw, never in composition. */
    val amount: Float get() = value.value

    fun down() {
        touch++
        scope.launch { value.animateTo(1f, PressSpring) }
    }

    /**
     * The finger left. After a tap the push first gets far enough to be seen; a drag that took the
     * finger over ([tapped] = false) lets go at once.
     */
    fun release(tapped: Boolean) {
        val mine = touch
        scope.launch {
            if (tapped && value.value < PushRowMath.SEEN) {
                snapshotFlow { value.value }.first { it >= PushRowMath.SEEN || touch != mine }
            }
            // Pressed again meanwhile: that touch decides now.
            if (touch == mine) value.animateTo(0f, PressSpring)
        }
    }
}

@Composable
internal fun rememberButtonPress(): ButtonPress {
    val scope = rememberCoroutineScope()
    return remember(scope) { ButtonPress(scope) }
}

/**
 * The base of every button: a filled shape that answers the finger as it lands. [container],
 * [contentColor] and [shape] are read while drawing. [name] is what TalkBack says; leave it null
 * when the content is a text that says it already.
 *
 * A [movingIcon] in it moves with every tap.
 *
 * @param opens the window this button becomes. [onClick] still has to open it, or [onLongClick] if there is one.
 * @param jolt a tap goes through the whole button as one short jolt. Only for play.
 * @param onLongClick what holding it does, and [onLongClickLabel] how TalkBack calls that.
 */
@Composable
internal fun PressButton(
    press: ButtonPress,
    onClick: () -> Unit,
    container: () -> Color,
    contentColor: ColorProducer,
    shape: () -> Shape,
    modifier: Modifier = Modifier,
    name: String? = null,
    state: String? = null,
    enabled: Boolean = true,
    opens: ButtonWindow? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    jolt: Jolt? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val icon = rememberIconMotion()
    val edge = if (jolt == null) null else rememberEdgePaint()
    val indication = remember(contentColor) {
        ripple(color = contentColor, bounded = true, radius = Dp.Unspecified)
    }
    Box(
        modifier = modifier
            .semantics {
                if (name != null) contentDescription = name
                if (state != null) stateDescription = state
            }
            .jolting(jolt)
            .looseEdge(jolt, edge, shape, container)
            .graphicsLayer {
                this.shape = shape()
                clip = true
            }
            .emptyWhileAway(opens)
            .drawBehind { if (edge == null || jolt?.isOn != true) drawRect(container()) }
            .then(
                if (onLongClick == null) Modifier.clickable(
                    interactionSource = null,
                    indication = indication,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = {
                        // One that becomes a page moves when the page has fallen back into it.
                        if (opens == null) icon.play()
                        jolt?.go()
                        onClick()
                    },
                ) else Modifier.combinedClickable(
                    interactionSource = null,
                    indication = indication,
                    enabled = enabled,
                    role = Role.Button,
                    onLongClickLabel = onLongClickLabel,
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    },
                    onClick = {
                        icon.play()
                        onClick()
                    },
                )
            )
            // An own look at the finger: clickable may report a press later, to tell it from a
            // scroll, but the push has to start in the next frame. Inside clickable, so it sees the
            // lifted finger before clickable uses it up. It consumes nothing.
            .pointerInput(press, haptics, enabled, opens) {
                if (enabled) awaitEachGesture {
                    val down = awaitFirstDown()
                    jolt?.finger = down.position - Offset(size.width / 2f, size.height / 2f)
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    press.down()
                    opens?.prepare()
                    var tapped = false
                    try {
                        tapped = waitForUpOrCancellation() != null
                    } finally {
                        press.release(tapped)
                        if (!tapped) opens?.forget()
                    }
                }
            }
            .opensWindow(opens, container, shape, icon),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalIconMotion provides icon) { content() }
    }
}

/** The threshold is small because the last bit of a push is several pixels wide. */
internal val PressSpring: SpringSpec<Float> =
    spring(PushRowMath.PRESS_DAMPING, PushRowMath.PRESS_STIFFNESS, visibilityThreshold = 0.002f)
