package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The numbers of the ground under the new player: where the sharp cover melts into it, how dark the
 * status bar's scrim is, and how the old cover makes room for the new one. No Android, tested in
 * PlayerGroundMathTest.
 */
internal object PlayerGroundMath {

    /**
     * How the sharp cover runs out, the same in the player and on every other page: down to these shares
     * of its height there is this much of it. It begins softly and ends softly, because an even slope that
     * simply stops is seen as a straight line across the page.
     */
    private val MELT_AT = floatArrayOf(0.58f, 0.64f, 0.70f, 0.76f, 0.82f, 0.88f, 0.93f, 0.97f, 1f)
    private val MELT_SHARE = floatArrayOf(1f, 0.965f, 0.87f, 0.71f, 0.5f, 0.28f, 0.11f, 0.03f, 0f)

    /**
     * How much of the cover may be left behind the top of the title and of the artist so that even
     * a pure white one (dark theme) or a pure black one (light theme) leaves the text 4.5:1. Every
     * other cover lies between.
     */
    class Most(val title: Float, val artist: Float)

    val DARK_MOST = Most(title = 0.27f, artist = 0.17f)
    val LIGHT_MOST = Most(title = 0.35f, artist = 0.145f)

    /** From the top of a one-line title to the artist: the line, 48, and the gap. */
    private const val ARTIST_BELOW_TITLE_DP = 56f

    /**
     * Where a cover [height] px high runs out when all of it is moved up by [lift] px. [length] is how long that
     * takes, as a share of the usual: a photo with a white name on it stays whole for longer.
     */
    data class Melt(val height: Float, val lift: Float, val length: Float = 1f) {
        private fun at(i: Int): Float = 1f - (1f - MELT_AT[i]) * length

        /** Whole down to here, and gone from [end] on. */
        val start: Float get() = at(0) * height - lift
        val end: Float get() = height - lift

        /** The places a gradient needs, in px from the top of the cover, and how much of it is there. */
        val stops: Int get() = MELT_AT.size
        fun stopAt(i: Int): Float = at(i) * height - lift
        fun shareAt(i: Int): Float = MELT_SHARE[i]

        /** How much of the cover is there at height [y]. */
        fun cover(y: Float): Float {
            val at = 1f - (1f - (y + lift) / height) / length
            if (at <= MELT_AT.first()) return 1f
            for (i in 1 until MELT_AT.size) if (at < MELT_AT[i]) {
                val part = (at - MELT_AT[i - 1]) / (MELT_AT[i] - MELT_AT[i - 1])
                return MELT_SHARE[i - 1] + (MELT_SHARE[i] - MELT_SHARE[i - 1]) * part
            }
            return 0f
        }
    }

    /**
     * The melt of a cover [coverHeight] px high. It moves up where the title at [titleTop] or the
     * artist at [artistTop] (0 = below a full-size title of one line) would stand on too much of the
     * cover: not at all in the approved picture, but with two lines on a short screen.
     */
    fun melt(coverHeight: Float, titleTop: Float, artistTop: Float, density: Float, dark: Boolean): Melt {
        val most = if (dark) DARK_MOST else LIGHT_MOST
        // 0 = not laid out yet.
        val lift = if (titleTop <= 0f) 0f else maxOf(
            0f,
            heightWith(most.title) * coverHeight - titleTop,
            heightWith(most.artist) * coverHeight - if (artistTop > 0f) artistTop else titleTop + ARTIST_BELOW_TITLE_DP * density,
        )
        return Melt(coverHeight, lift)
    }

    /** The melt that leaves no more than [most] of the cover at height [top], for a picture that stands there instead of a name. */
    fun meltUnder(coverHeight: Float, top: Float, most: Float): Melt =
        Melt(coverHeight, if (top <= 0f || most >= 1f) 0f else max(0f, heightWith(most) * coverHeight - top))

    /** The height, as a share of the cover's, where only [share] of it is left. */
    private fun heightWith(share: Float): Float {
        for (i in 1 until MELT_AT.size) if (share >= MELT_SHARE[i]) {
            val part = (MELT_SHARE[i - 1] - share) / (MELT_SHARE[i - 1] - MELT_SHARE[i])
            return MELT_AT[i - 1] + (MELT_AT[i] - MELT_AT[i - 1]) * part
        }
        return 1f
    }

    // ---- The status bar

    /** The soft dark scrim that carries the white status bar icons, in both themes. */
    const val STATUS_SCRIM_DP = 130f
    const val STATUS_SCRIM_ALPHA = 0.40f

    /** The lower edge of the clock on a phone with a camera hole. */
    const val CLOCK_BOTTOM_DP = 30f

    /** White on it has 4.5:1: a grey of this much, 0..1 as the screen counts. */
    private const val GREY_UNDER_WHITE = 0.465f

    /** The scrim at [part] of its height, 1 at the top. */
    fun statusScrimAt(part: Float): Float {
        val t = part.coerceIn(0f, 1f)
        return 1f - t * t * (3f - 2f * t)
    }

    /**
     * How dark the scrim is at its top. The approved [STATUS_SCRIM_ALPHA] does for most covers; one
     * that is bright up there ([topLight], a grey of 0..1) gets as much as the white clock needs.
     */
    fun statusScrimAlpha(topLight: Float): Float {
        if (topLight <= GREY_UNDER_WHITE) return STATUS_SCRIM_ALPHA
        val needed = (1f - GREY_UNDER_WHITE / topLight) / statusScrimAt(CLOCK_BOTTOM_DP / STATUS_SCRIM_DP)
        return max(STATUS_SCRIM_ALPHA, needed)
    }

    /**
     * How dark the shade is that lies behind white words on a cover, [down] dp under its upper edge: as much as
     * the scrim of [topLight] lacks there, so that the two together are one even shade. The words end at [bottom],
     * and the cover is as bright as [light] behind them. 0 everywhere on most covers.
     */
    fun wordsShade(down: Float, light: Float, topLight: Float, bottom: Float): Float {
        val left = light * (1f - statusScrimAlpha(topLight) * statusScrimAt(min(down, bottom) / STATUS_SCRIM_DP))
        val needed = if (left <= GREY_UNDER_WHITE) 0f else 1f - GREY_UNDER_WHITE / left
        return needed * statusScrimAt((down - bottom) / SHADE_UNDER_DP)
    }

    /**
     * How much of a shade that is [strongest] at most also lies over the rest of the cover's width. A weak one is
     * seen by nobody, and what is beside the words stays as bright as it was. A strong one on a white cover would
     * look like a stain, so that one goes all the way.
     */
    fun shadeBeside(strongest: Float): Float = 1f - statusScrimAt((strongest - 0.30f) / 0.12f)

    /** The shade runs out this far beside and under the words, in dp. */
    const val SHADE_BESIDE_DP = 88f
    const val SHADE_UNDER_DP = 110f

    // ---- The player on its side

    /**
     * How much of the plain surface has to lie between a player background and the text so that the
     * text keeps 4.5:1. [behind] are the greys the background can take, 0..1 as the screen counts,
     * [surface] and [text] the same for the surface and the weakest text. 0 = none at all.
     */
    fun calmingShare(behind: FloatArray, surface: Float, text: Float): Float {
        val letters = CoverColorMath.luminanceOfGrey(text.toDouble())
        fun reads(grey: Float, share: Float): Boolean {
            val under = CoverColorMath.luminanceOfGrey((grey + (surface - grey) * share).toDouble())
            return CoverColorMath.contrast(under, letters) >= 4.55
        }
        var most = 0f
        for (grey in behind) {
            if (reads(grey, most)) continue
            var low = most
            var high = 1f
            repeat(8) { ((low + high) / 2f).let { if (reads(grey, it)) high = it else low = it } }
            most = high
        }
        return most
    }

    // ---- The song change of the cover. "away" = position - step of a cover: 0 at its own place,
    // 1 when the next song is, -1 when the previous one is.

    /** Travel sideways and growth of a cover that is one whole song away. */
    const val COVER_TRAVEL_DP = 14f
    const val COVER_GROWTH = 0.09f

    /** The spring of the change, critically damped. Ground and buttons run on it too ([FadeTrack]). */
    const val COVER_STIFFNESS = 120f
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

    /** Where the title and the artist began while a cover was the playing one, in px. 0 = unknown. */
    data class TextPlace(val title: Int, val artist: Int)

    /**
     * A cover and its place in the row of songs passed by. Steps only count skips, never the queue.
     * [text] is set when the song leaves: its melt stays where it was.
     */
    data class Stop(val step: Int, val cover: Cover, val text: TextPlace? = null)

    enum class Change {
        /** Swap at once: the player is closed or covered. */
        CUT,

        /** "Remove animations": a plain fade. */
        FADE,

        /** Blur out, blur in, a little sideways. */
        ROLL,
    }

    /** [live] = the player is open and nothing covers it. Else (closed, prewarmed) the new song is just there. */
    fun changeOf(live: Boolean, reduceMotion: Boolean): Change = when {
        !live -> Change.CUT
        reduceMotion -> Change.FADE
        else -> Change.ROLL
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

        private var videoStep by mutableIntStateOf(0)

        /**
         * The song the one moving cover belongs to. While a video leaves the screen it stays with
         * the song it was playing for, and moves on to the new one when that stands still.
         */
        val videoStop: Stop get() = if (videoStep == current.step) current else passing.firstOrNull { it.step == videoStep } ?: current

        private val spring = Spring(COVER_STIFFNESS, damping = 1f)
        private val positionState = mutableFloatStateOf(0f)

        /** Changes every frame of a change: read it while drawing only. */
        val position: Float get() = positionState.floatValue

        /** Songs per second of a [plain] fade. */
        private var plainSpeed = 0f

        /**
         * The playing cover changed. [direction] below 0 = back, else on. [text] is where the old
         * song's text stands; [videoShows] = the moving cover of [videoStop] is on screen.
         */
        fun show(cover: Cover, direction: Int, change: Change, text: TextPlace? = null, videoShows: Boolean = false) {
            val old = current
            val leaving = old.copy(text = text)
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
                    // A tap during a fade goes on from what is on screen.
                    val from = if (plain) position else old.step.toFloat()
                    plain = true
                    passing = (passing + leaving).filter { it.step >= floor(from) }
                    current = Stop(old.step + 1, cover)
                    moveTo(from)
                    plainSpeed = (current.step - from) / FADE_SECONDS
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
                        passing = (passing + leaving)
                            .filter { it.step != step && it.step in low..high }
                            .sortedBy { it.step }
                        current = Stop(step, cover)
                    }
                }
            }
            if (!videoShows) videoStep = current.step
            run++
        }

        /** One frame of [seconds]. False once everything stands still. */
        fun advance(seconds: Float): Boolean {
            val target = current.step.toFloat()
            if (passing.isEmpty() && position == target) return false
            if (plain) {
                positionState.floatValue = min(target, position + max(0f, seconds) * plainSpeed)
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
            videoStep = current.step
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
