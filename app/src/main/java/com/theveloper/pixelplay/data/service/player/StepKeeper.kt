package com.theveloper.pixelplay.data.service.player

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.delay
import timber.log.Timber

/**
 * Keeps a second player in step with the song: Sing's instrumental, or a Spatial audio render. Where the two cross,
 * both are heard for a moment, and a few tens of milliseconds between them already sound wrong.
 *
 * A jump (a seek) of the second player takes time until it is heard, on some phones half a second, and the song goes
 * on meanwhile. Jumping to where the song is now therefore always lands behind it. A check that answers every lag
 * with one more jump never ends: that was a dropout every four seconds. So:
 *
 * - A jump aims ahead by what the last ones took ([ahead]). It is measured after each and kept, so the next switch
 *   lands right at once.
 * - What is left is walked off: the second player runs a little faster or slower for a moment, at the same pitch.
 * - While it is heard it only walks, slowly enough that nobody notices. It jumps when it is far off alone, in
 *   silence, and not again soon.
 */
internal class StepKeeper(private val clock: () -> Long) {
    /** How long a jump takes until it is heard. */
    var jumpMs: Long = FIRST_JUMP_MS
        private set

    /** The player that was sent somewhere [ahead] of the song and not measured since. */
    private var jumped: Player? = null
    private var heardJumpAt: Long? = null

    /** How far ahead of the song a jump has to aim now. */
    fun ahead(main: Player): Long = if (main.isPlaying) jumpMs else 0L

    /** [second] was made or sent to a place [ahead] of the song. */
    fun hasJumped(second: Player) {
        jumped = second
    }

    /**
     * Brings [second], which nobody hears, in step with the playing song, and says how far off it still is in ms
     * (before the song is negative). Null when the song does not play or the switch is off ([valid]).
     *
     * @param at where the second player belongs when the song is at a position.
     */
    suspend fun lineUp(main: Player, second: Player, at: (Long) -> Long, valid: () -> Boolean, budgetMs: Long): Long? {
        val giveUpAt = clock() + budgetMs
        var off = measured(main, second, at, valid) ?: return null
        while (abs(off) > IN_STEP_MS && clock() < giveUpAt) {
            if (abs(off) > WALK_UNHEARD_MS) jump(main, second, at)
            else {
                walk(main, second, off, UNHEARD_SHARE, valid)
                // What is in the phone's buffer still plays at the old pace.
                delay(BUFFER_MS)
            }
            off = measured(main, second, at, valid) ?: return null
        }
        Timber.tag(TAG).d("In step within %d ms, a jump takes %d ms", off, jumpMs)
        return off
    }

    /**
     * One look at [second] while it is heard and the song is silent. What it is off it walks; only far off it jumps,
     * with its sound down, and then back to [level].
     */
    suspend fun catchUp(main: Player, second: Player, at: (Long) -> Long, valid: () -> Boolean, level: () -> Float) {
        val off = measured(main, second, at, valid) ?: return
        when {
            abs(off) <= CLOSE_MS -> return
            abs(off) <= WALK_HEARD_MS -> walk(main, second, off, HEARD_SHARE, valid)
            (heardJumpAt?.let { clock() - it } ?: Long.MAX_VALUE) < HEARD_JUMP_REST_MS -> return
            else -> {
                heardJumpAt = clock()
                try {
                    fade(second, level(), 0f)
                    jump(main, second, at)
                    measured(main, second, at, valid)
                } finally {
                    if (valid()) fade(second, 0f, level())
                }
            }
        }
        Timber.tag(TAG).d("Was %d ms off while heard", off)
    }

    /** Whether the two would be heard as two if both were heard now. */
    fun areApart(main: Player, second: Player, at: (Long) -> Long): Boolean =
        main.isPlaying && second.isPlaying && abs(second.currentPosition - at(main.currentPosition)) > APART_MS

    private fun jump(main: Player, second: Player, at: (Long) -> Long) {
        second.seekTo(at(main.currentPosition + ahead(main)))
        hasJumped(second)
    }

    /** How far off [second] is once it really runs, and what that says about the jump before. */
    private suspend fun measured(main: Player, second: Player, at: (Long) -> Long, valid: () -> Boolean): Long? {
        val off = settled(main, second, at, valid) ?: return null
        if (jumped === second) {
            jumped = null
            jumpMs = (jumpMs - off).coerceIn(0L, MOST_JUMP_MS)
        }
        return off
    }

    /**
     * The distance between the two, once it stands still: after a jump the second player stays where it is until its
     * sound comes, and the distance grows with every look.
     */
    private suspend fun settled(main: Player, second: Player, at: (Long) -> Long, valid: () -> Boolean): Long? {
        val giveUpAt = clock() + SETTLE_MS
        val seen = LongArray(LOOKS)
        var count = 0
        while (true) {
            if (!valid() || !main.isPlaying) return null
            val off = second.currentPosition - at(main.currentPosition)
            if (second.isPlaying) seen[count++ % LOOKS] = off else count = 0
            if (count >= LOOKS && seen.max() - seen.min() <= STILL_MS) return seen.sorted()[LOOKS / 2]
            if (clock() >= giveUpAt) return off
            delay(LOOK_EVERY_MS)
        }
    }

    /** Runs faster when it is behind, slower when it is ahead, until that is made up for (or for [MOST_WALK_MS]). */
    private suspend fun walk(main: Player, second: Player, off: Long, share: Float, valid: () -> Boolean) {
        val until = clock() + (abs(off) / share).roundToLong().coerceAtMost(MOST_WALK_MS)
        try {
            second.pace(main, if (off < 0) 1f + share else 1f - share)
            while (clock() < until && valid() && main.isPlaying) delay(minOf(WALK_LOOK_MS, until - clock()).coerceAtLeast(1L))
        } finally {
            second.pace(main, 1f)
        }
    }

    private fun Player.pace(main: Player, factor: Float) {
        try {
            val own = main.playbackParameters
            playbackParameters = PlaybackParameters(own.speed * factor, own.pitch)
        } catch (e: IllegalStateException) {
            Timber.tag(TAG).d(e, "One of the two players was released")
        }
    }

    private suspend fun fade(player: Player, from: Float, to: Float) {
        for (step in 1..FADE_STEPS) {
            player.volume = from + (to - from) * step / FADE_STEPS
            delay(FADE_STEP_MS)
        }
    }

    internal companion object {
        private const val TAG = "StepKeeper"

        /** Until a phone has shown what a jump takes on it. A Pixel 10 Pro takes about this long. */
        const val FIRST_JUMP_MS = 400L
        const val MOST_JUMP_MS = 1_500L

        /** So close the two sound like one where they cross. */
        const val IN_STEP_MS = 10L

        /** Further apart than this the two are heard as two: then they may not overlap ([InstrumentalCrossfadeController]). */
        const val APART_MS = 45L

        /** Further off than this a jump is quicker, while nobody hears it. */
        const val WALK_UNHEARD_MS = 90L
        const val UNHEARD_SHARE = 0.1f

        /** So close nobody misses anything while only one of the two is heard. */
        const val CLOSE_MS = 30L
        const val WALK_HEARD_MS = 2_000L
        const val HEARD_SHARE = 0.03f
        const val HEARD_JUMP_REST_MS = 30_000L

        /** A walk at a time: the song may pause or jump meanwhile. */
        const val MOST_WALK_MS = 5_000L
        private const val WALK_LOOK_MS = 100L

        /** What the phone has taken already when the pace changes. */
        const val BUFFER_MS = 600L

        private const val LOOKS = 5
        private const val LOOK_EVERY_MS = 20L
        private const val STILL_MS = 6L
        const val SETTLE_MS = 1_500L

        private const val FADE_STEPS = 5
        private const val FADE_STEP_MS = 16L
    }
}
