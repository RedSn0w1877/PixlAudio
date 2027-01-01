package com.theveloper.pixelplay.presentation.components.newlook.icons

import androidx.annotation.DrawableRes
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath.ease
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath.mix
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath.spring
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath.wobble
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sin

/**
 * How one kind of icon moves. [icons] are all its pictures: the plain and the filled heart, "Play" and
 * "Pause".
 *
 * The movements are those of the approved film `icons-that-move.mp4` (`mockups/icons.js`), on the lines of
 * the app's own icons. A dp of the drawing is [DP] here.
 */
internal abstract class IconMove(@DrawableRes vararg val icons: Int) {
    /** After this long it looks as it did before, to less than a fiftieth of a dp. */
    abstract val seconds: Float

    /** Whether a tap alone moves it. Else it only moves when it turns into another picture. */
    open val movesByTap: Boolean get() = true

    /** Whether turning [from] one picture [to] another ends what a tap began, however long ago that was. */
    open fun isEnd(from: Int, to: Int): Boolean = false

    abstract fun IconPen.draw()

    protected companion object {
        /** One dp of the usual size, 24. */
        const val DP = IconGlyph.FIELD / 24f
    }
}

/** The one set of icons that move. The same icon moves the same way wherever it stands. */
internal object IconMoves {
    private val all: List<IconMove> = listOf(
        ShuffleMove, RepeatMove, MoonMove, HeartMove, PlayPauseMove,
        SkipMove(R.drawable.player_skip_next_24, forward = true),
        SkipMove(R.drawable.player_skip_previous_24, forward = false),
        LyricsMove, QueueMove, TuneMove, SpeakerMove, DownloadMove, PlaylistAddMove, PlusMove,
        HomeMove, LibraryMove, SearchMove, GearMove, DotsMove, DownMove, MicMove, TranslateMove,
    )
    private val byIcon = all.flatMap { move -> move.icons.map { it to move } }.toMap()

    /** Every picture that moves. */
    val icons: Set<Int> get() = byIcon.keys

    fun of(@DrawableRes icon: Int): IconMove? = byIcon[icon]
}

// ---- Modes

/** The tail of each arrow catches up with its head, then a new one is drawn from the start. */
private object ShuffleMove : IconMove(R.drawable.symbol_shuffle_24) {
    override val seconds = 0.95f
    private const val WIDTH = 87.4f
    private const val START = 195.5f
    private const val END = 764.5f

    /** How long the two lines of a head are. */
    private const val HEAD = 162.3f

    /** The falling arrow passes under the rising one: nothing of it is seen between these shares. */
    private const val GAP_FROM = 0.295f
    private const val GAP_TO = 0.7078f

    override fun IconPen.draw() {
        path.rewind()
        everyPass { came, left ->
            arrow(path, START, END, END, START, came, left, gap = false)
            arrow(path, START, START, END, END, came - LATER, left - LATER, gap = true)
        }
        line(path, WIDTH)
    }

    private const val LATER = 0.07f

    private fun arrow(path: Path, x1: Float, y1: Float, x2: Float, y2: Float, came: Float, left: Float, gap: Boolean) {
        val gone = ease(left / 0.2f)
        if (gone >= 1f || came <= LATER) return
        val head = max(0.02f, spring(came - LATER, 0.62f, 230f))
        val tail = head * gone
        val wayX = sign(x2 - x1)
        val wayY = sign(y2 - y1)
        val push = 1.6f * DP * gone
        fun x(at: Float) = x1 + (x2 - x1) * at + wayX * push
        fun y(at: Float) = y1 + (y2 - y1) * at + wayY * push
        fun piece(from: Float, to: Float) {
            if (to - from > 0.01f) path.stroke(x(from), y(from), x(to), y(to))
        }
        if (gap) {
            piece(tail, min(head, GAP_FROM))
            piece(max(tail, GAP_TO), head)
        } else {
            piece(tail, head)
        }
        val size = HEAD * (1f - gone) * ((came - LATER) / 0.12f).coerceIn(0f, 1f)
        if (size < 0.03f * HEAD) return
        path.moveTo(x(head) - wayX * size, y(head))
        path.lineTo(x(head), y(head))
        path.lineTo(x(head), y(head) - wayY * size)
    }
}

/** Both arrows walk once around the loop, their heads turning with it. The 1 pops in the middle. */
private object RepeatMove : IconMove(R.drawable.symbol_repeat_24, R.drawable.symbol_repeat_one_24) {
    override val seconds = 1.45f
    private const val WIDTH = 88.6f

    /** The loop: its four sides, how round its corners are, and where the upper arrow begins on the left one. */
    private const val LEFT = 236.2f
    private const val TOP = 240f
    private const val RIGHT = 723.8f
    private const val BOTTOM = 722.4f
    private const val ROUND = 45.5f
    private const val BEGIN = 400f
    private const val CORNER = ROUND * PI.toFloat() / 2f
    private const val ACROSS = RIGHT - LEFT - 2f * ROUND
    private const val UPWARDS = BOTTOM - TOP - 2f * ROUND
    private const val LAP = 2f * (ACROSS + UPWARDS) + 4f * CORNER

    /** An arrow follows the loop for this long .. */
    private const val BODY = BEGIN - TOP - ROUND + CORNER + ACROSS

    /** .. and at rest its head stands this much further out, past the corner. */
    private const val LEAD = 784.9f - (RIGHT - ROUND)

    private const val HELD = 14f

    /** The two lines of a head. */
    private const val HEAD = 144.7f

    override fun IconPen.draw() {
        val laps = everyTap { spring(it, 0.86f, 42f) }
        val off = laps - round(laps)
        // The spring runs a hair past the end: that goes straight on, or the heads would nod.
        val held = (off * LAP).coerceIn(0f, HELD)
        // On its way the arrow is on the loop with all of its length.
        val lead = (LEAD + held) * (1f - ease(abs(off) / 0.1f))
        path.rewind()
        arrow(path, laps * LAP, BODY - held, lead)
        arrow(path, (laps + 0.5f) * LAP, BODY - held, lead)
        line(path, WIDTH)

        val one = share(R.drawable.symbol_repeat_one_24, { u, _ -> spring(u - 0.18f, 0.5f, 380f) }, { ease(it / 0.12f) })
        if (one <= 0.01f) return
        path.rewind()
        glyph(R.drawable.symbol_repeat_one_24).parts[0].addTo(path)
        moved(scale = one) { fill(path) }
    }

    private fun arrow(path: Path, tail: Float, length: Float, lead: Float) {
        val end = tail + length
        walk(tail) { x, y, _ -> path.moveTo(x, y) }
        // Every corner on the way is walked in small steps, the straight lines in one.
        var at = tail
        while (at < end) {
            at = min(end, nextStep(at))
            walk(at) { x, y, _ -> path.lineTo(x, y) }
        }
        walk(end) { x, y, angle ->
            val tipX = x + lead * cos(angle)
            val tipY = y + lead * sin(angle)
            path.moveTo(x, y)
            path.lineTo(tipX, tipY)
            path.moveTo(tipX + HEAD * cos(angle + BACK), tipY + HEAD * sin(angle + BACK))
            path.lineTo(tipX, tipY)
            path.lineTo(tipX + HEAD * cos(angle - BACK), tipY + HEAD * sin(angle - BACK))
        }
    }

    private const val BACK = 0.75f * PI.toFloat()
    private const val CORNER_STEPS = 6

    /** Clockwise from [BEGIN] on: up the left side, across the top, down, back below, and up again. */
    private val sides = floatArrayOf(BEGIN - TOP - ROUND, CORNER, ACROSS, CORNER, UPWARDS, CORNER, ACROSS, CORNER, BOTTOM - ROUND - BEGIN)

    /** The next place where the way bends: the end of a side, or a sixth of a corner further. */
    private fun nextStep(from: Float): Float {
        val laps = floor(from / LAP)
        var start = laps * LAP
        for (i in sides.indices) {
            val end = start + sides[i]
            // A hair more, or it would stand still at the end of a side.
            if (from < end - 0.05f) {
                if (i % 2 == 0) return end
                val step = CORNER / CORNER_STEPS
                return min(end, start + (floor((from - start + 0.05f) / step) + 1f) * step)
            }
            start = end
        }
        return start + 0.06f
    }

    /** The point [way] along the loop, and which way it goes on there. */
    private inline fun walk(way: Float, point: (Float, Float, Float) -> Unit) {
        var rest = way - floor(way / LAP) * LAP
        var side = 0
        while (side < sides.lastIndex && rest > sides[side]) rest -= sides[side++]
        // 0 = up the left side, 1 = across the top, and so on. Odd [side]s are corners between them.
        val turn = side / 2
        val angle = (turn - 1) * PI.toFloat() / 2f
        if (side % 2 == 0) {
            when (turn) {
                0 -> point(LEFT, BEGIN - rest, angle)
                1 -> point(LEFT + ROUND + rest, TOP, angle)
                2 -> point(RIGHT, TOP + ROUND + rest, angle)
                3 -> point(RIGHT - ROUND - rest, BOTTOM, angle)
                else -> point(LEFT, BOTTOM - ROUND - rest, angle)
            }
        } else {
            val turned = angle + rest / ROUND
            val x = if (turn == 0 || turn == 3) LEFT + ROUND else RIGHT - ROUND
            val y = if (turn < 2) TOP + ROUND else BOTTOM - ROUND
            point(x + ROUND * sin(turned), y - ROUND * cos(turned), turned)
        }
    }
}

/** The moon rocks, two small stars twinkle and go. */
private object MoonMove : IconMove(R.drawable.symbol_bedtime_24, R.drawable.symbol_bedtime_filled_24) {
    override val seconds = 1.6f

    override fun IconPen.draw() {
        moved(degrees = everyTap { wobble(it, -30f, 4.2f, 10f) }, pivotX = 11f * DP, pivotY = 13f * DP) { whole() }
        star(17.2f * DP, 5.4f * DP, 2.7f * DP, late = 0.12f)
        star(20.7f * DP, 9.2f * DP, 1.7f * DP, late = 0.24f)
    }

    private fun IconPen.star(x: Float, y: Float, radius: Float, late: Float) {
        var share = 0f
        // Not the sum: the star of a second tap goes on shining, it does not grow.
        for (i in 0 until taps.count) {
            val since = now - taps[i] - late
            share = max(share, spring(since, 0.55f, 300f) * (1f - ease((since - 1f) / 0.35f)))
        }
        if (share <= 0.02f) return
        path.rewind()
        path.moveTo(0f, -1f)
        path.cubicTo(0.15f, -0.25f, 0.25f, -0.15f, 1f, 0f)
        path.cubicTo(0.25f, 0.15f, 0.15f, 0.25f, 0f, 1f)
        path.cubicTo(-0.15f, 0.25f, -0.25f, 0.15f, -1f, 0f)
        path.cubicTo(-0.25f, -0.15f, -0.15f, -0.25f, 0f, -1f)
        moved(dx = x, dy = y, degrees = 60f * share, scale = radius * share, pivotX = 0f, pivotY = 0f) { fill(path) }
    }
}

/** It dips, fills from the bottom, and pops. */
private object HeartMove : IconMove(R.drawable.player_favorite_24, R.drawable.player_favorite_filled_24) {
    override val seconds = 0.95f

    override fun IconPen.draw() {
        val size = max(0.5f, 1f + everyTap { u -> if (u <= 0f) 0f else if (u < 0.09f) -0.22f * u / 0.09f else pop(u - 0.09f) })
        val full = share(R.drawable.player_favorite_filled_24, { u, _ -> ease(u / 0.26f) }, { ease(it / 0.2f) })
        moved(scale = size, pivotY = 12.4f * DP) {
            val heart = glyph(R.drawable.player_favorite_filled_24).parts
            path.rewind()
            heart[0].addTo(path)
            heart[1].addTo(path)
            fill(path)
            if (full > 0.01f) {
                // The whole heart and not only its inner side, or a seam would be seen between the two.
                path.rewind()
                heart[0].addTo(path)
                other.rewind()
                other.circle(12f * DP, 17.5f * DP, 15f * DP * full)
                within(other) { fill(path) }
            }
        }
    }

    private fun pop(since: Float): Float = -0.22f * exp(-7.5f * since) * cos(17f * since)
}

// ---- Playing

/** The two halves of "Play" flow into the bars of "Pause", and back. */
private object PlayPauseMove : IconMove(R.drawable.player_play_24, R.drawable.player_pause_24) {
    override val seconds = 0.65f
    override val movesByTap get() = false
    private var halves: IconHalves? = null

    override fun IconPen.draw() {
        val flow: (Float) -> Float = { spring(it, 0.72f, 420f) }
        val paused = share(R.drawable.player_pause_24, { u, _ -> flow(u) }, flow)
        val both = halves ?: IconHalves(
            play = glyph(R.drawable.player_play_24).parts[0],
            left = glyph(R.drawable.player_pause_24).parts[1],
            right = glyph(R.drawable.player_pause_24).parts[0],
        ).also { halves = it }
        path.rewind()
        both.addTo(path, paused)
        fill(path)
    }
}

/** The triangle runs through the bar, the next one follows. */
private class SkipMove(@DrawableRes icon: Int, forward: Boolean) : IconMove(icon) {
    override val seconds = 0.75f
    private val way = if (forward) 1f else -1f
    private val from = if (forward) 2f * DP else BAR_END
    private val to = if (forward) IconGlyph.FIELD - BAR_END else IconGlyph.FIELD - 2f * DP

    override fun IconPen.draw() {
        val (bar, triangle) = glyph(icon).parts
        val songs = everyTap { spring(it, 0.7f, 260f) }
        val part = songs - floor(songs)
        within(from, to) {
            path.rewind()
            triangle.addTo(path, dx = way * FAR * part)
            triangle.addTo(path, dx = way * FAR * (part - 1f))
            fill(path)
        }
        path.rewind()
        bar.addTo(path, dx = way * DP * everyTap { wobble(it - 0.05f, 2f, 8f, 20f) })
        fill(path)
    }

    private companion object {
        /** From one triangle to the next. */
        const val FAR = 13f * DP

        /** The inner side of the bar, from the edge it stands at. */
        const val BAR_END = 295.9f
    }
}

// ---- The tools of the player

/** The lines write themselves one after the other, the note hops. */
private object LyricsMove : IconMove(R.drawable.player_lyrics_24) {
    override val seconds = 1.2f

    /** The lines from the top, by their places in the drawable. */
    private val lines = intArrayOf(3, 2, 0)
    private val tops = floatArrayOf(232.8f, 356.9f, 481f)
    private val lengths = floatArrayOf(289.6f, 289.6f, 169.6f)
    private const val START = 231.4f
    private const val THICK = 86.2f

    override fun IconPen.draw() {
        path.rewind()
        part(4).addTo(path)
        part(1).addTo(path, dy = -abs(everyTap { wobble(it - 0.1f, 2.6f, 4.6f, 10f) }) * DP)
        for (i in lines.indices) {
            everyPass { came, left ->
                val written = ease((came - 0.05f - 0.13f * i) / 0.26f)
                // The old line runs out at its end, as the arrows of "Shuffle" do.
                val gone = ease(left / 0.12f)
                if (written > gone) piece(path, START + lengths[i] * gone, START + lengths[i] * written, tops[i])
            }
        }
        fill(path)
    }

    /** A line shorter than it is thick is a dot that grows. */
    private fun piece(path: Path, from: Float, to: Float, top: Float) {
        val thick = min(THICK, to - from)
        val inset = (THICK - thick) / 2f
        path.addRoundRect(RoundRect(Rect(from, top + inset, to, top + inset + thick), CornerRadius(thick / 2f)))
    }
}

/** The lines move up by one, the note hops. */
private object QueueMove : IconMove(R.drawable.player_queue_music_24) {
    override val seconds = 1.3f
    private const val START = 111.9f
    private const val LONG = 594f
    private const val SHORT = 436.4f
    private const val FIRST = 277.5f
    private const val APART = 170.75f
    private const val THICK = 90.8f

    override fun IconPen.draw() {
        val moved = everyTap { spring(it, 0.72f, 190f) }
        val part = moved - floor(moved)
        for (i in 0..3) {
            val alpha = when (i) {
                0 -> 1f - part * 1.6f
                3 -> part * 1.6f - 0.5f
                else -> 1f
            }.coerceIn(0f, 1f)
            // The last one is the short one, whichever that is by then.
            val end = when (i) {
                2 -> mix(SHORT, LONG, part)
                3 -> mix(LONG, SHORT, part)
                else -> LONG
            }
            val middle = FIRST + APART * (i - part)
            path.rewind()
            path.addRoundRect(RoundRect(Rect(START, middle - THICK / 2f, end, middle + THICK / 2f), CornerRadius(THICK / 2f)))
            fill(path, alpha)
        }
        path.rewind()
        part(0).addTo(path, dy = -abs(everyTap { wobble(it - 0.06f, 4f, 4.4f, 9f) }) * DP)
        fill(path)
    }
}

/** The three knobs slide out and settle. */
private object TuneMove : IconMove(R.drawable.player_tune_24) {
    override val seconds = 1.35f
    private const val WIDTH = 87.4f
    private const val START = 158.1f
    private const val END = 801.9f

    /** Half of a knob's height, and from the knob to the line on its free side. */
    private const val KNOB = 80.1f
    private const val FREE = 163.5f

    override fun IconPen.draw() {
        path.rewind()
        row(236.2f, 641.9f, everyTap { wobble(it, -9f, 4.6f, 9.5f) }, heldAtEnd = true)
        row(480f, 318.3f, everyTap { wobble(it - 0.06f, 9f, 4.6f, 9.5f) }, heldAtEnd = false)
        row(723.6f, 481.9f, everyTap { wobble(it - 0.12f, -7.5f, 4.6f, 9.5f) }, heldAtEnd = true)
        line(path, WIDTH)
    }

    private fun IconPen.row(y: Float, rest: Float, slid: Float, heldAtEnd: Boolean) {
        val knob = (rest + slid * DP).coerceIn(if (heldAtEnd) START + FREE else START, if (heldAtEnd) END else END - FREE)
        path.stroke(knob, y - KNOB, knob, y + KNOB)
        path.stroke(START, y, if (heldAtEnd) knob - FREE else knob, y)
        path.stroke(if (heldAtEnd) knob else knob + FREE, y, END, y)
    }
}

/** The speaker beats twice. */
private object SpeakerMove : IconMove(R.drawable.player_speaker_24) {
    override val seconds = 1.3f

    override fun IconPen.draw() {
        val beat = min(1.2f, everyTap { u -> if (u <= 0f) 0f else exp(-3.6f * u) * abs(sin(10.5f * u)) }) * DP
        path.rewind()
        path.addRoundRect(
            RoundRect(Rect(237.4f - 0.5f * beat, 117.4f - 0.4f * beat, 722.6f + 0.5f * beat, 842.6f + 0.4f * beat), CornerRadius(45.5f))
        )
        line(path, 91f)
        path.rewind()
        path.circle(480f, 600f, 120f + 1.5f * beat)
        line(path, 80f)
        path.rewind()
        path.circle(480f, 282.9f, 80f + 0.8f * beat)
        fill(path)
    }
}

// ---- Lists

/** The arrow drops into the tray. When the songs are really there, a tick is drawn. */
private object DownloadMove : IconMove(R.drawable.symbol_download_24, R.drawable.symbol_downloading_24, R.drawable.symbol_download_done_24) {
    override val seconds = 0.95f

    override fun isEnd(from: Int, to: Int): Boolean = from == R.drawable.symbol_downloading_24 && to == R.drawable.symbol_download_done_24

    override fun IconPen.draw() {
        // The arrow lands first, whatever comes of it.
        val open = share(R.drawable.symbol_download_24, { u, _ -> ease(u / 0.2f) }, { ease((it - 0.26f) / 0.16f) })
        if (open > 0f) {
            val (arrow, tray) = glyph(R.drawable.symbol_download_24).parts
            path.rewind()
            tray.addTo(path, dy = everyTap { wobble(it - 0.28f, 1.3f, 8f, 22f) } * DP)
            fill(path, open)
            everyPass { came, left ->
                val comes = ease((came - 0.45f) / 0.2f)
                path.rewind()
                arrow.addTo(path, dy = (3.2f * ease(left / 0.3f) - 2.5f * (1f - comes)) * DP)
                fill(path, open * comes * (1f - (left - 0.26f) / 0.14f).coerceIn(0f, 1f))
            }
        }
        whole(
            R.drawable.symbol_downloading_24,
            share(R.drawable.symbol_downloading_24, { u, _ -> ease((u - 0.3f) / 0.2f) }, { ease(it / 0.15f) }),
        )
        // Straight after a tap it waits for the arrow.
        val drawn = share(
            R.drawable.symbol_download_done_24,
            { u, from -> ease((u - if (from == R.drawable.symbol_download_24) 0.4f else 0.1f) / 0.3f) },
            { ease(it / 0.15f) },
        )
        if (drawn <= 0f) return
        path.rewind()
        glyph(R.drawable.symbol_download_done_24).parts[1].addTo(path)
        fill(path, drawn)
        tick(path, drawn)
        line(path, 91f)
    }

    private const val SHORT_LEG = 0.316f

    /** The first [share] of the tick, from its short leg on. */
    private fun tick(path: Path, share: Float) {
        path.rewind()
        path.moveTo(212.4f, 404.9f)
        val first = min(1f, share / SHORT_LEG)
        path.lineTo(mix(212.4f, 382f, first), mix(404.9f, 575.9f, first))
        if (share <= SHORT_LEG) return
        val second = (share - SHORT_LEG) / (1f - SHORT_LEG)
        path.lineTo(mix(382f, 748.4f, second), mix(575.9f, 209.2f, second))
    }
}

private const val PLUS_WIDTH = 91f

/** Half a round, and a little larger on the way. */
private fun IconPen.plus(x: Float, y: Float, arm: Float) {
    path.rewind()
    path.stroke(x - arm, y, x + arm, y)
    path.stroke(x, y - arm, x, y + arm)
    moved(
        degrees = 180f * everyTap { spring(it, 0.62f, 170f) },
        scale = 1f + everyTap { wobble(it, 0.35f, 6f, 15f) },
        pivotX = x,
        pivotY = y,
    ) { line(path, PLUS_WIDTH) }
}

/** The plus turns half a round, the lines ripple. */
private object PlaylistAddMove : IconMove(R.drawable.symbol_playlist_add_24) {
    override val seconds = 1.05f
    private const val START = 160f
    private val ends = floatArrayOf(520f, 520f, 363.6f)

    override fun IconPen.draw() {
        path.rewind()
        for (i in ends.indices) {
            val short = everyTap { u -> abs(wobble(u - 0.0875f * i, 0.55f, 6f, 8f)) }
            val y = 268.5f + 167.4f * i
            path.stroke(START, y, mix(START, ends[i], max(0.1f, 1f - short)), y)
        }
        line(path, PLUS_WIDTH)
        plus(687.4f, 603.3f, 156.2f)
    }
}

/** The plus alone. */
private object PlusMove : IconMove(R.drawable.symbol_add_24) {
    override val seconds = 0.95f
    override fun IconPen.draw() = plus(480f, 480f, 242.6f)
}

// ---- Pages

/** The roof hops and the door opens. */
private object HomeMove : IconMove(R.drawable.symbol_home_24, R.drawable.symbol_home_filled_24) {
    override val seconds = 1.05f

    /** Down to here it is roof: the walls below it stretch. */
    private const val EAVES = 402f

    /** The door frame: below [LINTEL], this far to both sides. Its lines stand [DOOR] from the middle. */
    private const val LINTEL = 510f
    private const val FRAME = 130f
    private const val DOOR = 81.8f
    private const val MIDDLE = 480f

    override fun IconPen.draw() {
        val hop = everyTap { wobble(it, -2.2f, 6f, 14f) } * DP
        val open = everyTap { ease(it / 0.18f) - spring(it - 0.42f, 0.6f, 300f) }
        val narrower = DOOR * (0.88f * open).coerceIn(-0.1f, 0.95f)
        val parts = glyph(icon).parts
        path.rewind()
        // The filled one is a solid house with an open door, the plain one has an inner side too.
        for (i in if (icon == R.drawable.symbol_home_filled_24) 1..1 else 0..1) {
            parts[i].bendInto(
                path,
                toX = { x, y ->
                    val side = x - MIDDLE
                    if (y < LINTEL || abs(side) > FRAME) x else MIDDLE + sign(side) * max(0f, abs(side) - narrower)
                },
                toY = { _, y -> if (y < EAVES) y + hop else y },
            )
        }
        fill(path)
    }
}

/** The front card slides in, the note on it hops. */
private object LibraryMove : IconMove(R.drawable.symbol_library_music_24, R.drawable.symbol_library_music_filled_24) {
    override val seconds = 1.1f

    override fun IconPen.draw() {
        val away = everyTap { ease(it / 0.08f) - spring(it - 0.08f, 0.6f, 260f) } * 3.4f * DP
        val hop = -abs(everyTap { wobble(it - 0.12f, 2.2f, 4.8f, 11f) }) * DP
        val parts = glyph(icon).parts
        path.rewind()
        parts[3].addTo(path)
        fill(path)
        // On the filled card the note is a hole, so the two are one picture.
        path.rewind()
        parts[1].addTo(path, -away, away)
        if (icon == R.drawable.symbol_library_music_24) parts[2].addTo(path, -away, away)
        parts[0].addTo(path, -away, away + hop)
        fill(path)
    }
}

/** The glass makes a small circle. */
private object SearchMove : IconMove(R.drawable.symbol_search_24) {
    override val seconds = 1.8f

    override fun IconPen.draw() {
        moved(dx = everyTap { reach(it) * cos(angle(it)) }, dy = everyTap { reach(it) * sin(angle(it)) }) { whole() }
    }

    private fun angle(since: Float) = -2f * PI.toFloat() * spring(since, 0.8f, 60f)
    private fun reach(since: Float) = if (since <= 0f) 0f else 1.9f * DP * exp(-2.6f * since) * min(1f, since / 0.1f)
}

/** The gear turns. */
private object GearMove : IconMove(R.drawable.symbol_settings_24) {
    override val seconds = 1.1f

    /** By two of its six teeth, so that it ends as it began. */
    override fun IconPen.draw() = moved(degrees = 120f * everyTap { spring(it, 0.62f, 95f) }) { whole() }
}

// ---- Lyrics

/** The microphone sways on its foot, and the line through it comes and goes. */
private object MicMove : IconMove(R.drawable.symbol_mic_24, R.drawable.symbol_mic_off_24) {
    override val seconds = 1.35f

    override fun IconPen.draw() {
        val off = share(R.drawable.symbol_mic_off_24, { u, _ -> ease(u / 0.2f) }, { ease(it / 0.2f) })
        moved(degrees = everyTap { wobble(it, 11f, 4.2f, 11f) }, pivotY = 854f) {
            if (off < 1f) whole(R.drawable.symbol_mic_24, 1f - off)
            if (off > 0f) whole(R.drawable.symbol_mic_off_24, off)
        }
    }
}

/** The two letters hop one after the other. */
private object TranslateMove : IconMove(R.drawable.symbol_translate_24) {
    override val seconds = 0.95f

    override fun IconPen.draw() {
        // The second letter comes first in the drawing, and last is the hole in it.
        val (second, first, hole) = glyph(icon).parts
        val hop = -DP * everyTap { wobble(it - 0.09f, 2.4f, 6f, 15f) }
        path.rewind()
        first.addTo(path, dy = -DP * everyTap { wobble(it, 2.4f, 6f, 15f) })
        second.addTo(path, dy = hop)
        hole.addTo(path, dy = hop)
        fill(path)
    }
}

// ---- What opens and closes a page. These two move in the film `buttons-become-pages.mp4`.

/** The three dots hop one after the other. */
private object DotsMove : IconMove(R.drawable.player_more_vert_24, R.drawable.symbol_more_horiz_24) {
    override val seconds = 0.95f

    override fun IconPen.draw() {
        val dots = glyph(icon).parts
        path.rewind()
        // From the upper one down, and from the first one on.
        for (i in dots.indices) {
            val late = 0.05f * if (icon == R.drawable.player_more_vert_24) dots.lastIndex - i else i
            dots[i].addTo(path, dy = -DP * everyTap { wobble(it - late, 3f, 6f, 15f) })
        }
        fill(path)
    }
}

/** The arrow's tip dips and springs back. */
private object DownMove : IconMove(R.drawable.player_arrow_down_24) {
    override val seconds = 0.75f

    override fun IconPen.draw() {
        val dip = DP * everyTap { wobble(it, 3f, 7f, 16f) }
        path.rewind()
        // The tip goes down by more than the two ends come up.
        for (part in glyph(icon).parts) part.bendInto(path, { x, _ -> x }, { x, y -> y + dip * (0.6f - 0.15f * abs(x / DP - 12f)) })
        fill(path)
    }
}
