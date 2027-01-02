package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.presentation.lyrics.LongSource
import com.theveloper.pixelplay.presentation.lyrics.LyricsClock
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** The touch area of the bar; its line runs through the middle. */
private val SeekBarHeight = 48.dp

/** Top of the times from the top of the touch area, which reaches a little over them. */
private val TimesTop = 40.dp

private val TimeLineHeight = 16.sp

private val LineThickness = 6.dp
private val ThumbWidth = 5.dp
private val ThumbHalfLine = 11.dp

/** The line has round ends, so it starts half its thickness in. */
private val LineInset = 3.dp
private val PlayedGap = 9.dp
private val RestGap = 12.dp

/** Height of [PlayerProgress] and its placeholder, also with large system text. */
internal fun Density.playerProgressHeight(): Int =
    maxOf(SeekBarHeight.roundToPx(), TimesTop.roundToPx() + TimeLineHeight.roundToPx())

private const val WAVE_POINT_DP = 2f

/** While paused only a seek made elsewhere can move the bar: look for one four times a second. */
private const val PAUSED_CHECK_MS = 250L

/** A light tick every 5 % under the finger, as before. */
private const val SEEK_TICKS = 20f

/**
 * Where the seek bar stands. Lives above the bar itself: the player drops and rebuilds its content
 * on every close, and the bar must not start over with it.
 */
@Stable
internal class PlayerProgressState internal constructor(private val clock: LyricsClock) {

    /** Length of the song, 0 while unknown. */
    var durationMs by mutableLongStateOf(0L)
        internal set

    /** Position in whole seconds, the finger's while it seeks. For the time on the left. */
    var elapsedMs by mutableLongStateOf(0L)
        private set

    var isScrubbing by mutableStateOf(false)
        private set

    private val shownState = mutableFloatStateOf(0f)
    private val phaseState = mutableFloatStateOf(0f)

    /** Thumb position 0..1. Changes every frame while playing: read it while drawing only. */
    val shown: Float get() = shownState.floatValue

    internal val wavePhase: Float get() = phaseState.floatValue

    /** 1 = full wave, 0 = flat. */
    internal val wave = Animatable(0f)

    internal var reduceMotion = false

    private val run = PlayerProgressMath.Run()
    private var songId: String? = null
    private var finger = NONE
    private var held = NONE
    private var heldSinceNanos = 0L
    private var lastFrameNanos = 0L
    private var asleep = true

    internal val isRunning: Boolean get() = run.running

    /** The old song's finger and seek target are void; the thumb itself runs on from where it is. */
    internal fun onSong(id: String) {
        if (id == songId) return
        if (songId != null) {
            clock.reset()
            release()
            held = NONE
        }
        songId = id
    }

    /** Nobody looks: on waking the thumb is simply where it belongs. */
    internal fun sleep() {
        asleep = true
        clock.rebase()
    }

    internal fun wake(playing: Boolean) {
        clock.isPlaying = playing
        clock.rebase()
        lastFrameNanos = 0L
    }

    internal fun frame(nanos: Long, waving: Boolean = false) {
        clock.tick(nanos)
        val seconds = if (lastFrameNanos == 0L) 0f else (nanos - lastFrameNanos) / 1e9f
        lastFrameNanos = nanos
        if (waving) {
            phaseState.floatValue =
                (phaseState.floatValue + seconds * PlayerProgressMath.WAVE_SPEED) % PlayerProgressMath.WAVE_LENGTH
        }
        val playing = PlayerProgressMath.fraction(clock.currentMs, durationMs)
        if (held != NONE &&
            PlayerProgressMath.seekArrived(abs(playing - held), (System.nanoTime() - heldSinceNanos) / 1_000_000L)
        ) {
            held = NONE
        }
        when {
            finger != NONE -> run.jump(finger)
            held != NONE -> run.jump(held)
            asleep || reduceMotion -> run.jump(playing)
            else -> run.follow(playing, seconds)
        }
        asleep = false
        publish(clock.currentMs)
    }

    /** Whether a frame would change anything although nothing plays. */
    internal fun isStale(): Boolean =
        clock.peekMs() != clock.currentMs || held != NONE ||
            (finger == NONE && shown != PlayerProgressMath.fraction(clock.currentMs, durationMs))

    internal fun scrubTo(fraction: Float) {
        isScrubbing = true
        finger = fraction
        run.jump(fraction)
        publish(0L)
    }

    /** Where the finger is, in ms, while it seeks; else null. For lyrics that follow it. */
    fun fingerMs(): Long? = if (finger == NONE) null else (finger.toDouble() * durationMs).roundToLong()

    /** The finger is gone, with or without a seek. */
    internal fun release() {
        isScrubbing = false
        finger = NONE
    }

    /** Keeps the thumb at [fraction] until the player arrives. Returns the position to seek to, in ms. */
    internal fun hold(fraction: Float): Long {
        held = fraction
        heldSinceNanos = System.nanoTime()
        run.jump(fraction)
        publish(0L)
        return (fraction.toDouble() * durationMs).roundToLong()
    }

    private fun publish(playingMs: Long) {
        shownState.floatValue = run.shown
        val target = if (finger != NONE) finger else held
        val ms = if (target != NONE) (target.toDouble() * durationMs).roundToLong() else playingMs
        elapsedMs = (if (durationMs > 0L) ms.coerceIn(0L, durationMs) else 0L) / 1000L * 1000L
    }

    private companion object {
        const val NONE = -1f
    }
}

private enum class ProgressPace {
    /** Closed, or covered by the lyrics. */
    ASLEEP,

    /** Paused, or something lies over the player: a look now and then. */
    SLOW,

    /** Playing in full view: every frame. */
    LIVE,
}

/**
 * Follows playback for [PlayerProgress]. Same sources as the old seek bar: [positionSource] is the
 * frame-accurate player position the lyrics use, [reportedDurationMs] the player's length and
 * [songDurationMs] the library's.
 *
 * @param isPlaying real sound (not "loading counts as playing"): the wave stands still while loading.
 * @param isVisible false while the player is closed or covered by the lyrics: nothing runs.
 * @param isLive false while the queue or another sheet lies over the player: no wave, no frame loop.
 */
@Composable
internal fun rememberPlayerProgressState(
    songId: String,
    positionSource: LongSource,
    reportedDurationMs: Long,
    songDurationMs: Long,
    isPlaying: () -> Boolean,
    isVisible: () -> Boolean,
    isLive: () -> Boolean,
    reduceMotion: Boolean,
): PlayerProgressState {
    val durationMs = PlayerProgressMath.duration(reportedDurationMs, songDurationMs)
    val state = remember(positionSource) {
        PlayerProgressState(LyricsClock(positionSource)).also {
            // Stand at the real position before the first frame, never at 0.
            it.durationMs = durationMs
            it.frame(System.nanoTime())
        }
    }
    state.durationMs = durationMs
    state.reduceMotion = reduceMotion

    val playing by rememberUpdatedState(isPlaying)
    val visible by rememberUpdatedState(isVisible)
    val live by rememberUpdatedState(isLive)
    val pace by remember {
        derivedStateOf {
            when {
                !visible() -> ProgressPace.ASLEEP
                playing() && live() -> ProgressPace.LIVE
                else -> ProgressPace.SLOW
            }
        }
    }
    LaunchedEffect(state, songId) {
        state.onSong(songId)
        snapshotFlow { pace }.collectLatest { now ->
            when (now) {
                ProgressPace.ASLEEP -> state.sleep()
                ProgressPace.SLOW -> {
                    state.wake(playing = false)
                    while (true) {
                        do {
                            withFrameNanos { state.frame(it) }
                        } while (state.isRunning)
                        do {
                            delay(PAUSED_CHECK_MS)
                        } while (!state.isStale())
                    }
                }
                ProgressPace.LIVE -> {
                    state.wake(playing = true)
                    while (true) withFrameNanos { state.frame(it, waving = true) }
                }
            }
        }
    }
    LaunchedEffect(state, reduceMotion) {
        snapshotFlow { pace == ProgressPace.LIVE && !state.isScrubbing && !reduceMotion }.collectLatest { waving ->
            state.wave.animateTo(if (waving) 1f else 0f, spring(dampingRatio = 1f, stiffness = 200f))
        }
    }
    return state
}

/**
 * The seek bar of the new player with the times under it: wavy up to the thumb while music plays,
 * flat when paused. Never mirrored, also in Arabic. The height is 56 dp at normal text size and is
 * the same in [PlayerProgressPlaceholder].
 *
 * @param label what TalkBack calls the bar.
 * @param onSeek position in ms, once per gesture or TalkBack step.
 * @param times the row under the bar, 16 sp high. The default shows both times with [badge] between
 *   them; pass another one ([PlayerProgressBadge] in its middle) to let the times roll.
 */
@Composable
internal fun PlayerProgress(
    state: PlayerProgressState,
    scheme: () -> ColorScheme,
    label: String,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    times: @Composable () -> Unit = { PlayerProgressTimes(state, scheme, badge) },
) {
    ProgressFrame(
        modifier = modifier,
        bar = { SeekBar(state, scheme, label, onSeek, it) },
        times = times,
    )
}

/** The bar of [PlayerProgress] alone, without the times. 48 dp high, its line in the middle. */
@Composable
internal fun PlayerProgressBar(state: PlayerProgressState, scheme: () -> ColorScheme, label: String, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) =
    SeekBar(state, scheme, label, onSeek, modifier.height(SeekBarHeight))

/** As high as [PlayerProgress], for the moment before the player's content is built. */
@Composable
internal fun PlayerProgressPlaceholder(color: () -> Color, modifier: Modifier = Modifier) {
    ProgressFrame(
        modifier = modifier.clearAndSetSemantics { },
        bar = {
            Spacer(
                it.drawBehind {
                    val inset = LineInset.toPx()
                    drawLine(
                        color = color(),
                        start = Offset(inset, center.y),
                        end = Offset(size.width - inset, center.y),
                        strokeWidth = LineThickness.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            )
        },
        // Only there to be measured.
        times = { BasicText("0:00", Modifier.graphicsLayer { alpha = 0f }, style = timeStyle()) },
    )
}

@Composable
private fun ProgressFrame(
    modifier: Modifier,
    bar: @Composable (Modifier) -> Unit,
    times: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(modifier.fillMaxWidth()) {
            bar(Modifier.fillMaxWidth().height(SeekBarHeight))
            Box(Modifier.fillMaxWidth().padding(top = TimesTop)) { times() }
        }
    }
}

/** Both times, and the quality text between them when there is one. */
@Composable
internal fun PlayerProgressTimes(
    state: PlayerProgressState,
    scheme: () -> ColorScheme,
    badge: String?,
    modifier: Modifier = Modifier,
) {
    val style = timeStyle()
    val currentScheme by rememberUpdatedState(scheme)
    val color = remember { ColorProducer { PlayerInk.quiet(currentScheme()) } }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BasicText(PlayerProgressMath.time(state.elapsedMs), style = style, color = color, maxLines = 1)
        PlayerProgressBadge(badge, scheme, Modifier.weight(1f))
        BasicText(PlayerProgressMath.time(state.durationMs), style = style, color = color, maxLines = 1)
    }
}

/** The quality text. Plain and in the style of the times: it may arrive late and must not change the height. */
@Composable
internal fun PlayerProgressBadge(text: String?, scheme: () -> ColorScheme, modifier: Modifier = Modifier) {
    val style = timeStyle()
    val currentScheme by rememberUpdatedState(scheme)
    val color = remember { ColorProducer { PlayerInk.quiet(currentScheme()) } }
    Crossfade(text.orEmpty(), modifier, label = "badge") { shown ->
        BasicText(
            text = shown,
            modifier = Modifier.fillMaxWidth(),
            style = remember(style) { style.copy(textAlign = TextAlign.Center) },
            color = color,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
        )
    }
}

/** 12 sp with digits of one width, so nothing shakes while the seconds count. */
@Composable
private fun timeStyle(): TextStyle {
    val base = MaterialTheme.typography.bodySmall
    return remember(base) {
        base.copy(
            fontSize = 12.sp,
            lineHeight = TimeLineHeight,
            // The full 16 also for a single line, as the rolling times have it.
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum",
        )
    }
}

@Composable
private fun SeekBar(
    state: PlayerProgressState,
    scheme: () -> ColorScheme,
    label: String,
    onSeek: (Long) -> Unit,
    modifier: Modifier,
) {
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    val seek by rememberUpdatedState(onSeek)
    // Spoken in steps of five seconds: a new value every second would never let TalkBack finish.
    val spokenMs by remember(state) { derivedStateOf { state.elapsedMs / 5_000L * 5_000L } }
    val canSeek = state.durationMs > 0L
    Spacer(
        modifier
            // A layer of its own: a frame repaints the bar, not the whole player.
            .graphicsLayer { }
            .semantics {
                contentDescription = label
                stateDescription = PlayerProgressMath.time(spokenMs)
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = spokenMs / 1000f,
                    range = 0f..(state.durationMs / 1000f).coerceAtLeast(1f),
                    steps = PlayerProgressMath.seekSteps(state.durationMs),
                )
                if (canSeek) {
                    setProgress { seconds ->
                        val fraction = PlayerProgressMath.fraction((seconds * 1000f).roundToLong(), state.durationMs)
                        seek(state.hold(fraction))
                        true
                    }
                }
            }
            // Swallows the vertical part of a drag that began here, or the player would close under it.
            .pointerInput(Unit) { detectVerticalDragGestures(onVerticalDrag = { _, _ -> }) }
            .pointerInput(state, canSeek) {
                if (!canSeek) return@pointerInput
                var tick = -1
                fun scrub(x: Float): Float {
                    val fraction = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val step = (fraction * SEEK_TICKS).toInt()
                    if (step != tick) {
                        tick = step
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    state.scrubTo(fraction)
                    return fraction
                }
                awaitEachGesture {
                    try {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        var fraction = scrub(down.position.x)
                        var finger = down.id
                        var letGo = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == finger }
                                ?: event.changes.firstOrNull { it.pressed }
                                ?: break
                            finger = change.id
                            if (!change.pressed) {
                                // A cancelled touch arrives as an "up" somebody already took: no seek then.
                                letGo = !change.isConsumed
                                change.consume()
                                break
                            }
                            if (change.position != change.previousPosition) {
                                change.consume()
                                fraction = scrub(change.position.x)
                            }
                        }
                        if (letGo) seek(state.hold(fraction))
                    } finally {
                        // Without a seek the thumb runs back to the playing position.
                        state.release()
                    }
                }
            }
            .drawWithCache {
                val played = Path()
                val thickness = LineThickness.toPx()
                val stroke = Stroke(width = thickness, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val thumbWidth = ThumbWidth.toPx()
                val halfThumb = ThumbHalfLine.toPx()
                val inset = LineInset.toPx()
                val playedGap = PlayedGap.toPx()
                val restGap = RestGap.toPx()
                val middle = size.height / 2f
                onDrawBehind {
                    val colors = scheme()
                    val accent = PlayerInk.accent(colors)
                    val edge = (thumbWidth / 2f).coerceAtMost(size.width / 2f)
                    val thumb = (size.width * state.shown).coerceIn(edge, size.width - edge)

                    val restEnd = size.width - inset
                    if (thumb + restGap < restEnd) {
                        drawLine(
                            PlayerInk.rest(colors),
                            Offset(thumb + restGap, middle),
                            Offset(restEnd, middle),
                            thickness,
                            StrokeCap.Round,
                        )
                    }

                    val playedEnd = thumb - playedGap
                    val height = PlayerProgressMath.WAVE_HEIGHT * state.wave.value.coerceIn(0f, 1f)
                    if (playedEnd > inset) {
                        if (height < 0.05f) {
                            drawLine(accent, Offset(inset, middle), Offset(playedEnd, middle), thickness, StrokeCap.Round)
                        } else {
                            val start = inset / density
                            val end = playedEnd / density
                            val phase = state.wavePhase
                            played.rewind()
                            played.moveTo(inset, middle)
                            var x = start + WAVE_POINT_DP
                            while (x < end) {
                                played.lineTo(
                                    x * density,
                                    middle + height * density * PlayerProgressMath.wave(x, start, end, phase),
                                )
                                x += WAVE_POINT_DP
                            }
                            played.lineTo(playedEnd, middle)
                            drawPath(played, accent, style = stroke)
                        }
                    }

                    drawLine(
                        accent,
                        Offset(thumb, middle - halfThumb),
                        Offset(thumb, middle + halfThumb),
                        thumbWidth,
                        StrokeCap.Round,
                    )
                }
            }
    )
}
