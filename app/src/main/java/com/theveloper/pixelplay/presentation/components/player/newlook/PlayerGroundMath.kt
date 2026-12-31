package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The numbers of the ground under the new player: how much of the song's surface colour lies over
 * the cover at which height, and how the old cover makes room for the new one. No Android, tested
 * in PlayerGroundMathTest. Heights are fractions of the player's height unless a name says px or dp.
 */
internal object PlayerGroundMath {

    /** The melt of the approved picture: clear at 38 % of the height, closed at the bottom edge. */
    private const val MELT_START = 0.38f
    private const val MELT_KNEE = 0.58f
    private const val MELT_LOW = 0.80f
    private const val KNEE_SHARE = 0.72f
    private const val LOW_SHARE = 0.94f

    /**
     * Light theme only: the blurred copy shows at 55 %, so 45 % surface lies over it. It comes in
     * where the approved picture lets the sharp cover go, measured in cover widths from the top.
     */
    private const val VEIL_SHARE = 0.45f
    private const val VEIL_START = 0.771f
    private const val VEIL_KNEE = 0.952f
    private const val VEIL_END = 1.205f
    private const val VEIL_KNEE_PART = 0.267f

    /** From the top of a one-line title to the artist: the line, 48, and the gap. */
    private const val ARTIST_BELOW_TITLE_DP = 56f

    /** The soft dark scrim that carries the white status bar icons, in both themes. */
    const val STATUS_SCRIM_DP = 130f
    const val STATUS_SCRIM_ALPHA = 0.40f

    /**
     * How much surface the title and the artist need behind them so that even a pure white cover
     * (dark theme) or a pure black one (light theme) leaves 4.5:1. Every other cover lies between.
     * Measured over all palette styles and hues; the greyed schemes of grey covers need the most.
     */
    class Need(val title: Float, val artist: Float)

    val DARK_NEED = Need(title = 0.67f, artist = 0.76f)
    val LIGHT_NEED = Need(title = 0.54f, artist = 0.765f)

    /** The share of surface over the picture at height [at], the melt pulled up by [lift]. */
    fun meltShare(at: Float, lift: Float = 0f): Float {
        val start = MELT_START - lift
        val knee = MELT_KNEE - lift
        return when {
            at <= start -> 0f
            at <= knee -> KNEE_SHARE * (at - start) / (knee - start)
            at <= MELT_LOW -> KNEE_SHARE + (LOW_SHARE - KNEE_SHARE) * (at - knee) / (MELT_LOW - knee)
            at < 1f -> LOW_SHARE + (1f - LOW_SHARE) * (at - MELT_LOW) / (1f - MELT_LOW)
            else -> 1f
        }
    }

    /** Light theme: the share of surface the 55 % copy lets through, [coverWidths] below the top edge. */
    fun veilShare(coverWidths: Float): Float = VEIL_SHARE * when {
        coverWidths <= VEIL_START -> 0f
        coverWidths <= VEIL_KNEE -> VEIL_KNEE_PART * (coverWidths - VEIL_START) / (VEIL_KNEE - VEIL_START)
        coverWidths < VEIL_END ->
            VEIL_KNEE_PART + (1f - VEIL_KNEE_PART) * (coverWidths - VEIL_KNEE) / (VEIL_END - VEIL_KNEE)
        else -> 1f
    }

    /**
     * How far the melt has to move up so the title at [titleTopPx] and the artist at [artistTopPx]
     * (0 = below a full-size title of one line) stay readable on any cover. Next to nothing for the
     * approved one-line picture; two lines or a short screen put the title higher, where the melt
     * would still be thin.
     */
    fun lift(
        widthPx: Float,
        heightPx: Float,
        titleTopPx: Float,
        artistTopPx: Float,
        density: Float,
        dark: Boolean,
    ): Float {
        // 0 = not laid out yet.
        if (widthPx <= 0f || heightPx <= 0f || titleTopPx <= 0f) return 0f
        val need = if (dark) DARK_NEED else LIGHT_NEED
        fun liftFor(topPx: Float, share: Float): Float {
            val veil = if (dark) 0f else veilShare(topPx / widthPx)
            return liftToReach(topPx / heightPx, 1f - (1f - share) / (1f - veil))
        }
        return max(
            liftFor(titleTopPx, need.title),
            liftFor(if (artistTopPx > 0f) artistTopPx else titleTopPx + ARTIST_BELOW_TITLE_DP * density, need.artist),
        )
    }

    /** The smallest lift with which the melt has [share] at [at] ([share] at most [LOW_SHARE]). */
    private fun liftToReach(at: Float, share: Float): Float {
        if (meltShare(at) >= share) return 0f
        if (share <= KNEE_SHARE) return MELT_START + (MELT_KNEE - MELT_START) * share / KNEE_SHARE - at
        val part = (share - KNEE_SHARE) / (LOW_SHARE - KNEE_SHARE)
        return MELT_KNEE - (at - part * MELT_LOW) / (1f - part)
    }

    /**
     * The whole ground as one gradient of the surface colour over the player's height: pairs of
     * height and alpha, both rising. One gradient, so a frame of the colour fade draws one rect.
     */
    fun groundStops(
        widthPx: Float,
        heightPx: Float,
        titleTopPx: Float,
        artistTopPx: Float,
        density: Float,
        dark: Boolean,
    ): List<Pair<Float, Float>> {
        val lift = lift(widthPx, heightPx, titleTopPx, artistTopPx, density, dark)
        val knots = sortedSetOf(0f, 1f, MELT_LOW)
        for (knot in floatArrayOf(MELT_START - lift, MELT_KNEE - lift)) if (knot in 0f..1f) knots += knot
        if (!dark) {
            val coverHeight = widthPx / heightPx
            for (knot in floatArrayOf(VEIL_START, VEIL_KNEE, VEIL_END)) (knot * coverHeight).let { if (it < 1f) knots += it }
            // Melt times veil is a curve: a few steps between the knots.
            for (i in 1 until CURVE_STEPS) knots += i / CURVE_STEPS.toFloat()
        }
        return knots.map { at ->
            val veil = if (dark) 0f else veilShare(at * heightPx / widthPx)
            at to 1f - (1f - meltShare(at, lift)) * (1f - veil)
        }
    }

    private const val CURVE_STEPS = 24

    // ---- The song change of the cover. "away" = position - step of a cover: 0 at its own place,
    // 1 when the next song is, -1 when the previous one is.

    /** Travel sideways and growth of a cover that is one whole song away. */
    const val COVER_TRAVEL_DP = 14f
    const val COVER_GROWTH = 0.09f
    private const val COVER_STIFFNESS = 120f
    const val FADE_SECONDS = 0.2f

    /** The higher step lies on top and fades, the lower one stays full under it: no gap between them. */
    fun coverAlpha(away: Float): Float = when {
        away <= -1f || away >= 1f -> 0f
        away < 0f -> 1f + away
        else -> 1f
    }

    /** Next pushes to the left, previous to the right: a share of [COVER_TRAVEL_DP]. */
    fun coverTravel(away: Float): Float = -away.coerceIn(-1f, 1f)

    fun coverScale(away: Float): Float = 1f + COVER_GROWTH * min(1f, abs(away))

    /** How much of the blurred copy covers the sharp picture: most of it half way. */
    fun coverBlur(away: Float): Float {
        val q = min(1f, abs(away))
        return 4f * q * (1f - q)
    }

    /**
     * A spring stepped by hand. Its speed survives a new target, so quick taps add up; and unlike
     * the Compose springs it needs no coroutine per change.
     */
    class Spring(private val stiffness: Float, damping: Float, start: Float = 0f) {
        private val friction = 2f * damping * sqrt(stiffness)
        var value = start
            private set
        var velocity = 0f
            private set

        fun rest(at: Float) {
            value = at
            velocity = 0f
        }

        fun advance(target: Float, seconds: Float) {
            // A late frame moves on by a short step instead of skipping the motion.
            val time = seconds.coerceIn(0f, MAX_FRAME_SECONDS)
            val steps = ceil(time * STEPS_PER_SECOND).toInt()
            if (steps == 0) return
            val dt = time / steps
            repeat(steps) {
                velocity += (stiffness * (target - value) - friction * velocity) * dt
                value += velocity * dt
            }
        }

        fun isAt(target: Float, distance: Float, speed: Float): Boolean =
            abs(value - target) < distance && abs(velocity) < speed
    }

    private const val STEPS_PER_SECOND = 480f
    private const val MAX_FRAME_SECONDS = 0.064f

    /** What a cover needs to be drawn once its song is no longer the playing one. */
    data class Cover(val songId: String, val uri: String?, val title: String)

    /** A cover and its place in the row of songs passed by. Steps only count skips, never the queue. */
    data class Stop(val step: Int, val cover: Cover)

    enum class Change {
        /** Swap at once: the player is closed or covered. */
        CUT,

        /** "Remove animations": a plain fade. */
        FADE,

        /** Blur out, blur in, a little sideways. */
        ROLL,
    }

    /**
     * Which covers are on screen and where the change between them stands. [current] is always the
     * playing song; [passing] holds the ones on the way out or passed by, and is empty at rest.
     */
    @Stable
    class CoverTrack(first: Cover) {
        var current by mutableStateOf(Stop(0, first))
            private set
        var passing by mutableStateOf(emptyList<Stop>())
            private set

        /** Goes up with every change, so the frame loop starts again. */
        var run by mutableIntStateOf(0)
            private set
        var plain by mutableStateOf(false)
            private set

        private val spring = Spring(COVER_STIFFNESS, damping = 1f)
        private val positionState = mutableFloatStateOf(0f)

        /** Changes every frame of a change: read it while drawing only. */
        val position: Float get() = positionState.floatValue

        /** The playing cover changed. [direction] below 0 = back, else on. */
        fun show(cover: Cover, direction: Int, change: Change) {
            val old = current
            if (cover.songId == old.cover.songId) {
                // The same song with a better picture is no change of song.
                if (cover != old.cover) current = old.copy(cover = cover)
                return
            }
            when (change) {
                Change.CUT -> {
                    current = Stop(old.step, cover)
                    settle()
                }
                Change.FADE -> {
                    plain = true
                    passing = listOf(old)
                    current = Stop(old.step + 1, cover)
                    moveTo(old.step.toFloat())
                }
                Change.ROLL -> {
                    plain = false
                    if (passing.size >= MAX_PASSING && abs(position - old.step) >= 1f) {
                        // Skipped so fast that the old one was never seen: it gives up its place.
                        current = Stop(old.step, cover)
                    } else {
                        val step = old.step + if (direction < 0) -1 else 1
                        val low = min(floor(position).toInt(), step)
                        val high = max(ceil(position).toInt(), step)
                        passing = (passing + old)
                            .filter { it.step != step && it.step in low..high }
                            .sortedBy { it.step }
                        current = Stop(step, cover)
                    }
                }
            }
            run++
        }

        /** One frame of [seconds]. False once everything stands still. */
        fun advance(seconds: Float): Boolean {
            val target = current.step.toFloat()
            if (passing.isEmpty() && position == target) return false
            if (plain) {
                positionState.floatValue = min(target, position + max(0f, seconds) / FADE_SECONDS)
                if (position < target) return true
            } else {
                spring.advance(target, seconds)
                if (!spring.isAt(target, distance = 0.002f, speed = 0.03f)) {
                    // Never past the last cover there is: behind it is only the bare ground.
                    val low = min(current.step, passing.firstOrNull()?.step ?: current.step)
                    val high = max(current.step, passing.lastOrNull()?.step ?: current.step)
                    positionState.floatValue = spring.value.coerceIn(low.toFloat(), high.toFloat())
                    return true
                }
            }
            settle()
            return false
        }

        private fun settle() {
            passing = emptyList()
            plain = false
            moveTo(current.step.toFloat())
        }

        private fun moveTo(at: Float) {
            spring.rest(at)
            positionState.floatValue = at
        }

        private companion object {
            /** Two are visible at most; a third keeps quick taps from dropping the one that comes next. */
            const val MAX_PASSING = 3
        }
    }
}

/** The numbers of the seek bar. No Android, tested in PlayerProgressMathTest. */
internal object PlayerProgressMath {

    /** The wave, in dp. */
    const val WAVE_HEIGHT = 3.8f
    const val WAVE_LENGTH = 40f
    const val WAVE_SPEED = 26f

    /** The wave starts flat and ends flat within this many dp, so its ends sit on the line. */
    private const val WAVE_EASE = 12f

    /** How far the wave is off the line at [x], for a line from [start] to [end] (all dp), -1..1. */
    fun wave(x: Float, start: Float, end: Float, phase: Float): Float {
        val ease = min(1f, min(x - start, end - x) / WAVE_EASE)
        if (ease <= 0f) return 0f
        return ease * sin((x - phase) / WAVE_LENGTH * 2f * PI.toFloat())
    }

    /**
     * The length to show. The player's own value wins while it agrees with the library's; when they
     * differ by more than a rounding the shorter one is right (as in the old seek bar).
     */
    fun duration(reportedMs: Long, songMs: Long): Long {
        val reported = reportedMs.coerceAtLeast(0L)
        val song = songMs.coerceAtLeast(0L)
        return when {
            reported == 0L -> song
            song == 0L -> reported
            abs(reported - song) <= 1_500L -> reported
            else -> min(reported, song)
        }
    }

    /** 0 while the length is unknown, so a loading song starts at the left and not at the end. */
    fun fraction(positionMs: Long, durationMs: Long): Float =
        if (durationMs <= 0L) 0f else (positionMs.toDouble() / durationMs).toFloat().coerceIn(0f, 1f)

    /** "0:59", "12:03", "1:02:03". The same digits in every language, like the clock beside it. */
    fun time(ms: Long): String {
        val total = ms.coerceAtLeast(0L) / 1000L
        val hours = total / 3600L
        val minutes = total / 60L % 60L
        val seconds = (total % 60L).toString().padStart(2, '0')
        return if (hours > 0L) "$hours:${minutes.toString().padStart(2, '0')}:$seconds" else "$minutes:$seconds"
    }

    /**
     * After a seek the thumb waits where the finger left it until the player is there: [distance]
     * is how far they are apart, [waitedMs] how long it has waited. Close by is not enough at
     * first: after a short seek the old position is close too.
     */
    fun seekArrived(distance: Float, waitedMs: Long): Boolean =
        distance < 0.005f || (distance < 0.04f && waitedMs > 600L) || waitedMs > 5_000L

    /** TalkBack steps of about ten seconds, whatever the length; 0 = the system's own twentieths. */
    fun seekSteps(durationMs: Long): Int = (durationMs / 10_000L - 1L).coerceIn(0L, 10_000L).toInt()

    /**
     * Where the thumb is. It sits exactly on the playing position, and only when that jumps (a new
     * song, a restart, a seek made elsewhere) it runs there on a spring.
     */
    class Run {
        private val spring = PlayerGroundMath.Spring(stiffness = 150f, damping = 0.85f)
        var shown = 0f
            private set
        var running = false
            private set

        fun jump(goal: Float) {
            shown = goal
            running = false
        }

        fun follow(goal: Float, seconds: Float) {
            if (!running) {
                if (abs(goal - shown) <= JUMP) {
                    shown = goal
                    return
                }
                running = true
                spring.rest(shown)
            }
            spring.advance(goal, seconds)
            if (spring.isAt(goal, distance = 0.0015f, speed = 0.02f)) {
                jump(goal)
            } else {
                shown = spring.value.coerceIn(0f, 1f)
            }
        }

        private companion object {
            /** Playback itself never moves this far in one frame. */
            const val JUMP = 0.01f
        }
    }
}
