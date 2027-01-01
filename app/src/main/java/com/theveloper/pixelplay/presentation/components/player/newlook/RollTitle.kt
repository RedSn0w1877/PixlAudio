package com.theveloper.pixelplay.presentation.components.player.newlook

import android.content.Context
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotateRad
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.presentation.lyrics.EmphasisMath
import com.theveloper.pixelplay.presentation.lyrics.LyricsBlurMath
import com.theveloper.pixelplay.presentation.lyrics.LyricsRenderStyle
import com.theveloper.pixelplay.ui.theme.FlexFonts
import com.theveloper.pixelplay.ui.theme.FlexSpec
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import com.theveloper.pixelplay.ui.theme.flexTextStyle
import com.theveloper.pixelplay.ui.theme.readReduceMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/*
 * The Roll: on a song change the title turns like the drum of a counter, letter by letter, and the
 * artist and both times turn with it.
 *
 *  - One [RollState] per player moves everything. Its frame loop runs only while something moves.
 *  - The motion is read while drawing. Nothing recomposes or is measured per frame.
 *  - At rest every text is one normally drawn line: no letters, no layers.
 *  - Letters stand where the laid out line has them, so kerning is kept.
 */

/**
 * The texts of one song. [key] tells songs apart, so use the queue entry rather than the song id:
 * the same song can be in the queue twice.
 */
@Immutable
internal data class RollSong(
    val key: String,
    val title: String,
    val artist: String = "",
    val length: String = "",
)

/** What the title, artist and times of one player roll with. See [rememberRollState]. */
@Stable
internal class RollState(
    song: RollSong,
    internal val setter: TitleSetter,
    private val reduceMotion: () -> Boolean,
) {
    internal val rope = RollPhysics()
    internal val fade = RollFade()
    private val songs = HashMap<Int, RollSong>().apply { put(0, song) }
    private var frame by mutableIntStateOf(0)
    private val started = Channel<Unit>(Channel.CONFLATED)
    private var startedAt = 0L

    /** The song the player shows, or is rolling to. Changes once per song. */
    var current: RollSong by mutableStateOf(song)
        private set

    /** Where [current] sits on the drum. */
    var position by mutableIntStateOf(0)
        private set

    var moving by mutableStateOf(false)
        private set

    /** On screen and not covered: only then it rolls, and TalkBack is told about a new song. */
    var awake by mutableStateOf(false)
        private set

    /** The song at [position] while it can still be seen. */
    fun songAt(position: Int): RollSong? = if (position == this.position) current else songs[position]

    /**
     * Shows [song]: rolls up when [direction] is positive (next), down when it is negative
     * (previous), and swaps it without motion when it is 0. Safe to call for every tap, also for a
     * song the player only predicts: if the skip fails, show the old song with the other direction.
     */
    fun show(song: RollSong, direction: Int) {
        if (song == current) return
        val sameSong = song.key == current.key
        current = song
        when {
            sameSong -> Unit
            direction == 0 || !awake -> stop()
            reduceMotion() -> {
                rope.turn(direction)
                rope.stop()
                fade.start(rope.target)
            }
            else -> {
                rope.turn(direction)
                fade.stop(rope.target)
            }
        }
        position = rope.target
        val moves = rope.moving || fade.moving
        if (!moves) songs.clear()
        songs[position] = song
        if (moves && !moving) {
            startedAt = System.nanoTime()
            started.trySend(Unit)
        }
        moving = moves
        frame++
    }

    /** Height of the current title in a line [width] px wide. For layout: a new title asks again. */
    fun titleHeight(width: Int): Int = setter.title(current.title, width).height

    fun titleLines(width: Int): Int = setter.title(current.title, width).lines.size

    /** Hidden or covered: whatever still moves arrives at once. */
    internal fun wake(on: Boolean) {
        awake = on
        if (!on && moving) {
            stop()
            frame++
        }
    }

    private fun stop() {
        rope.stop()
        fade.stop(rope.target)
        moving = false
    }

    /** The one frame loop. Asleep while nothing moves. */
    internal suspend fun run() {
        for (start in started) {
            // The first frame already moves by the time since the tap: no frame is lost.
            var before = 0L
            while (moving) {
                withFrameNanos { now ->
                    val step = if (before == 0L) (now - startedAt).coerceIn(0L, FIRST_STEP_NANOS) else now - before
                    before = now
                    advance(step / 1e9f)
                }
            }
        }
    }

    internal fun advance(seconds: Float) {
        if (fade.moving) fade.advance(seconds)
        rope.advance(seconds)
        moving = rope.moving || fade.moving
        if (!moving) {
            songs.clear()
            songs[position] = current
        }
        frame++
    }

    /** Draw code calls this to be drawn again on the next frame. */
    internal fun observeFrame() {
        frame
    }

    private companion object {
        const val FIRST_STEP_NANOS = 16_000_000L
    }
}

/**
 * The roll of one player. Keep it above everything that comes and goes (placeholders), so the title
 * is already fitted when it comes back.
 *
 * [awake] is false while the player is closed, covered by lyrics or queue, or only being prewarmed:
 * song changes are then shown without motion. [direction] is asked once per song change, see
 * [RollState.show] and [rollDirection]. [titleScale] makes the title's letters smaller for a low window.
 */
@Composable
internal fun rememberRollState(
    song: RollSong,
    awake: Boolean,
    titleScale: Float = 1f,
    direction: () -> Int,
): RollState {
    val context = LocalContext.current.applicationContext
    val density = LocalDensity.current
    val resolver = LocalFontFamilyResolver.current
    val layoutDirection = LocalLayoutDirection.current
    val state = remember(context, density.density, density.fontScale, resolver, titleScale, layoutDirection) {
        val titleDensity = if (titleScale == 1f) density else Density(density.density, density.fontScale * titleScale)
        RollState(song, TitleSetter(context, titleDensity, resolver, layoutDirection)) { readReduceMotion(context) }
    }
    val way by rememberUpdatedState(direction)
    // Not a coroutine: it has to happen before this frame is measured and drawn.
    DisposableEffect(state, song, awake) {
        // A song that changed while the player was away is simply there when it comes back.
        val wasAwake = state.awake
        state.wake(awake)
        if (song != state.current) state.show(song, if (awake && wasAwake) way() else 0)
        onDispose { }
    }
    LaunchedEffect(state, awake) { if (awake) state.run() }
    return state
}

internal object RollDefaults {
    /** Height of one title line. A title has one or two. */
    val TitleLineHeight = WideTitleMath.SIZE_SP.sp

    val ArtistStyle = smallStyle(sizeSp = 18f, lineSp = 26f, FontWeight.Normal)
    val TimeStyle = smallStyle(sizeSp = 12f, lineSp = 16f, FontWeight.Medium).copy(fontFeatureSettings = "tnum")

    val ArtistRadius = 17.dp
    val TimeRadius = 10.dp

    /** Where the small texts hang on the rope, 0 = left end of the title, 1 = right end. */
    const val ARTIST_AT = 0.15f
    const val ELAPSED_AT = 0.03f
    const val LENGTH_AT = 0.97f

    /** 0:59, 12:05, 1:02:05. */
    fun clock(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        val two = (s % 60).toString().padStart(2, '0')
        return if (s < 3600) "${s / 60}:$two" else "${s / 3600}:${(s / 60 % 60).toString().padStart(2, '0')}:$two"
    }

    private fun smallStyle(sizeSp: Float, lineSp: Float, weight: FontWeight) = TextStyle(
        fontFamily = GoogleSansRounded,
        fontWeight = weight,
        fontSize = sizeSp.sp,
        lineHeight = lineSp.sp,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
}

// ---------------------------------------------------------------------------------------------
// Title
// ---------------------------------------------------------------------------------------------

/**
 * The song title across the whole width it is given (24 dp of screen padding belong outside).
 *
 * It is as high as the title of the current song, one or two lines, and stands on its bottom edge.
 * While it rolls, letters are drawn above and below that box, so no parent may clip it.
 *
 * [color] is read while drawing. [neighbours] are the titles of the next and previous song: their
 * fonts and letters are prepared in the background, so the first frame of a roll has nothing to do.
 */
@Composable
internal fun RollTitle(
    state: RollState,
    color: ColorProducer,
    modifier: Modifier = Modifier,
    neighbours: List<String> = emptyList(),
) {
    val painter = rememberDrumPainter()
    val title = state.current.title
    var width by remember { mutableIntStateOf(0) }
    LaunchedEffect(state, title, neighbours, width) {
        if (width > 0) state.setter.prepare(listOf(title) + neighbours, width)
    }
    val announce = state.awake
    val policy = remember(state) {
        MeasurePolicy { _, constraints ->
            val w = if (constraints.hasBoundedWidth) constraints.maxWidth else FallbackWidth.roundToPx()
            width = w
            layout(w, constraints.constrainHeight(state.setter.title(state.current.title, w).height)) {}
        }
    }
    Layout(
        modifier = modifier
            .clearAndSetSemantics {
                text = AnnotatedString(title)
                heading()
                if (announce) liveRegion = LiveRegionMode.Polite
            }
            .drawBehind { with(painter) { drawTitle(state, color()) } },
        measurePolicy = policy,
    )
}

private val FallbackWidth = 342.dp

// ---------------------------------------------------------------------------------------------
// Artist and times
// ---------------------------------------------------------------------------------------------

/**
 * A small text that rolls with the title as one piece: the artist, the length.
 *
 * One that is too long fades out at its end. While [scrolls] is true and nothing rolls it runs by
 * slowly, so it can be read to the end; read outside of composition. Null = it never does.
 */
@Composable
internal fun RollText(
    state: RollState,
    text: (RollSong) -> String,
    color: ColorProducer,
    modifier: Modifier = Modifier,
    style: TextStyle = RollDefaults.ArtistStyle,
    radius: Dp = RollDefaults.ArtistRadius,
    ropeAt: Float = RollDefaults.ARTIST_AT,
    alignEnd: Boolean = false,
    scrolls: (() -> Boolean)? = null,
) {
    val read by rememberUpdatedState(text)
    val textAt = remember(state) { { position: Int -> state.songAt(position)?.let { read(it) }.orEmpty() } }
    RollLine(state, textAt, spoken = { read(state.current) }, color, modifier, style, radius, ropeAt, alignEnd, scrolls)
}

/** The length of the song at the right end of the progress line. */
@Composable
internal fun RollLength(state: RollState, color: ColorProducer, modifier: Modifier = Modifier) = RollText(
    state = state,
    text = { it.length },
    color = color,
    modifier = modifier,
    style = RollDefaults.TimeStyle,
    radius = RollDefaults.TimeRadius,
    ropeAt = RollDefaults.LENGTH_AT,
    alignEnd = true,
)

/**
 * The time played. The song that leaves keeps the time it had, the new one starts at 0:00.
 * [seconds] may read a clock that runs every frame: the text changes once per second.
 */
@Composable
internal fun RollElapsed(state: RollState, seconds: () -> Int, color: ColorProducer, modifier: Modifier = Modifier) {
    val read by rememberUpdatedState(seconds)
    val whole = remember { derivedStateOf { read() } }
    val faces = remember(state) { ElapsedFaces(state, whole) }
    RollLine(
        state = state,
        textAt = faces::textAt,
        spoken = { RollDefaults.clock(whole.value) },
        color = color,
        modifier = modifier,
        style = RollDefaults.TimeStyle,
        radius = RollDefaults.TimeRadius,
        ropeAt = RollDefaults.ELAPSED_AT,
        alignEnd = false,
    )
}

/** The times on the drum. For layout and drawing only: what was drawn last stays on the old song. */
private class ElapsedFaces(private val state: RollState, private val seconds: State<Int>) {
    private val left = HashMap<Int, String>()
    private var position = state.position
    private var shown = 0
    private var shownText = RollDefaults.clock(0)

    /** The old song's time at the change, until the player's clock has moved to the new song. */
    private var stale = Int.MAX_VALUE

    fun textAt(position: Int): String {
        if (position != state.position) return left[position] ?: RollDefaults.clock(0)
        val now = seconds.value
        if (position != this.position) {
            left[this.position] = shownText
            stale = shown
            this.position = position
        }
        if (!state.moving) {
            left.clear()
            stale = Int.MAX_VALUE
        }
        val value = if (now >= stale) 0 else now
        if (value != shown) {
            shown = value
            shownText = RollDefaults.clock(value)
        }
        return shownText
    }
}

@Composable
private fun RollLine(
    state: RollState,
    textAt: (Int) -> String,
    spoken: () -> String,
    color: ColorProducer,
    modifier: Modifier,
    style: TextStyle,
    radius: Dp,
    ropeAt: Float,
    alignEnd: Boolean,
    scrolls: (() -> Boolean)? = null,
) {
    val painter = rememberDrumPainter()
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val lines = remember(measurer, style) { SmallLines(measurer, style.copy(textMotion = TextMotion.Animated)) }
    val run = remember(state) { LongLineRun() }
    if (scrolls != null) {
        val mayRun by rememberUpdatedState(scrolls)
        val density = LocalDensity.current
        LaunchedEffect(state, run, density) { run.keepRunning(state, density) { mayRun() } }
    }
    val policy = remember(state, textAt, lines, run) {
        MeasurePolicy { _, constraints ->
            val line = lines[textAt(state.position)]
            run.layOut(line.size.width, constraints.maxWidth)
            layout(constraints.constrainWidth(line.size.width), constraints.constrainHeight(line.size.height)) {}
        }
    }
    Layout(
        modifier = modifier
            .semantics { text = AnnotatedString(spoken()) }
            .drawBehind {
                with(painter) { drawSmall(state, textAt, lines, run, color(), radius.value, ropeAt, alignEnd) }
            },
        measurePolicy = policy,
    )
}

/** Where a line that is too long stands on its way past. */
@Stable
private class LongLineRun {
    /** Width of the current text in px when it does not fit, else 0. Set by the layout. */
    var overWidth by mutableIntStateOf(0)
        private set

    /** The most a text can be wide here. The line itself is only as wide as the current text. */
    var room by mutableIntStateOf(0)
        private set

    fun layOut(width: Int, room: Int) {
        this.room = room
        overWidth = if (width > room) width else 0
    }

    private var shift by mutableFloatStateOf(0f)
    private var position = 0
    private var way = 0f

    /** How far the text at [position] has moved, in px. One that rolls away keeps its place. */
    fun shiftOf(position: Int): Float = if (position == this.position) shift else 0f

    /** The soft edge at the start of the line comes and goes with the motion. */
    fun startFade(full: Float): Float = minOf(shift, way - shift, full).coerceAtLeast(0f)

    suspend fun keepRunning(state: RollState, density: Density, mayRun: () -> Boolean) {
        snapshotFlow { if (overWidth > 0 && !state.moving && mayRun()) state.position else NOWHERE }.collectLatest { at ->
            if (at == NOWHERE) {
                if (!state.moving) shift = 0f
                return@collectLatest
            }
            position = at
            shift = 0f
            way = overWidth + with(density) { GAP.toPx() }
            val seconds = way / with(density) { SPEED.toPx() }
            while (true) {
                delay(WAIT_MS)
                animate(0f, way, animationSpec = tween((seconds * 1000).roundToInt(), easing = LinearEasing)) { value, _ ->
                    shift = value
                }
                shift = 0f
            }
        }
    }

    companion object {
        private const val NOWHERE = Int.MIN_VALUE

        /** The same pace as every other text of the app that runs by (AutoScrollingText). */
        private const val WAIT_MS = 2_000L
        private val SPEED = 25.dp

        /** Between the end of the text and its next start. */
        val GAP = 30.dp
    }
}

/** The last few laid out texts of one small line, each as wide as it needs. */
private class SmallLines(private val measurer: TextMeasurer, private val style: TextStyle) {
    private val laidOut = object : LinkedHashMap<String, TextLayoutResult>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TextLayoutResult>) = size > 8
    }

    operator fun get(text: String): TextLayoutResult = laidOut.getOrPut(text) {
        measurer.measure(
            text = text,
            style = style,
            softWrap = false,
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Setting the title
// ---------------------------------------------------------------------------------------------

/** How long the end of a title takes to fade out when even its smallest letters are too long. */
internal val TitleEndFade = 32.dp

/** The letters of a line and their places in it. Joined scripts and right-to-left text: its words. */
internal class LinePieces(val layouts: List<TextLayoutResult>, val x: FloatArray, val top: FloatArray) {
    val count: Int get() = layouts.size
}

/** One fitted title line: laid out as a whole for the rest, cut into [pieces] for the roll. */
internal class SetLine(
    val whole: TextLayoutResult,
    /** Exactly the size of the letters. Compose would never make a line lower than its font. */
    val height: Int,
    /** Where [whole] goes in that box: the letters stand on the same height for every song. */
    val top: Float,
    /** Left edge of the text in the title. Only a right-to-left line that is too long starts left of 0, only a short one after it. */
    val left: Float,
    val overflows: Boolean,
    val rightToLeft: Boolean,
    cut: () -> LinePieces,
) {
    val pieces: LinePieces by lazy(LazyThreadSafetyMode.PUBLICATION, cut)
}

/** The colour of a line that is too long: it fades out over the last [soft] px before the [edge] of its title. */
internal fun SetLine.fadingEnd(ink: Color, edge: Float, soft: Float): Brush {
    val clear = ink.copy(alpha = 0f)
    return if (rightToLeft) Brush.horizontalGradient(listOf(clear, ink), startX = edge, endX = edge + soft)
    else Brush.horizontalGradient(listOf(ink, clear), startX = edge - soft, endX = edge)
}

internal class SetTitle(val width: Int, val lines: List<SetLine>) {
    val height: Int = lines.sumOf { it.height }
}

/**
 * Fits titles to a width ([WideTitleMath]) and keeps the last ones. [title] may be called from
 * layout; [prepare] does the same work ahead of time on a background thread.
 *
 * @param layoutDirection which edge a title stands at that is too short to fill its line: the artist's.
 */
internal class TitleSetter(
    private val context: Context,
    private val density: Density,
    resolver: FontFamily.Resolver,
    private val layoutDirection: LayoutDirection,
) {
    // Without a cache the measurer holds no state, so both threads can use it.
    private val measurer = TextMeasurer(resolver, density, LayoutDirection.Ltr, cacheSize = 0)
    private val titles = object : LinkedHashMap<String, SetTitle>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SetTitle>) = size > KEPT
    }

    /** The title if it is set already. */
    fun peek(text: String, width: Int): SetTitle? = synchronized(titles) { titles[text] }?.takeIf { it.width == width }

    fun title(text: String, width: Int): SetTitle {
        peek(text, width)?.let { return it }
        return set(text, width).also { synchronized(titles) { titles[text] = it } }
    }

    suspend fun prepare(texts: List<String>, width: Int) = withContext(Dispatchers.Default) {
        for (text in texts) {
            ensureActive()
            title(text, width).lines.forEach { it.pieces }
        }
    }

    private fun set(text: String, width: Int): SetTitle {
        val fitted = WideTitleMath.fit(text, width.toFloat()) { line, size, axis, weight ->
            measure(line, style(size, axis, weight, stretch = 1f)).naturalWidth()
        }
        return SetTitle(width, fitted.map { setLine(it, width) })
    }

    private fun setLine(line: WideLine, width: Int): SetLine {
        var style = style(line.sizeSp, line.axis, line.weight, line.stretch)
        var whole = measure(line.text, style)
        val off = width / whole.naturalWidth()
        if (!line.overflows && !line.short && abs(off - 1f) * width > 1.5f) {
            // Widths come in whole pixels. In a word of few letters this shows.
            style = style(line.sizeSp, line.axis, line.weight, line.stretch * off)
            whole = measure(line.text, style)
        }
        val sizePx = with(density) { line.sizeSp.sp.toPx() }
        val baseline = (sizePx * BASELINE).roundToInt()
        val rightToLeft = whole.getParagraphDirection(0) == ResolvedTextDirection.Rtl
        return SetLine(
            whole = whole,
            height = sizePx.roundToInt(),
            top = baseline - whole.firstBaseline,
            left = if (if (line.short) layoutDirection == LayoutDirection.Rtl else rightToLeft) width - whole.naturalWidth() else 0f,
            overflows = line.overflows,
            rightToLeft = rightToLeft,
            cut = { cut(line.text, whole, style, baseline) },
        )
    }

    private fun cut(text: String, whole: TextLayoutResult, style: TextStyle, baseline: Int): LinePieces {
        val ends = if (rollsAsWords(text)) wordEnds(text) else EmphasisMath.graphemeBoundaries(text)
        val same = HashMap<String, TextLayoutResult>()
        val layouts = ArrayList<TextLayoutResult>(ends.size)
        val starts = ArrayList<Int>(ends.size)
        for (i in 1 until ends.size) {
            val piece = text.substring(ends[i - 1], ends[i])
            if (piece.isBlank()) continue
            layouts += same.getOrPut(piece) { measure(piece, style) }
            starts += ends[i - 1]
        }
        val x = FloatArray(layouts.size) { i ->
            val last = (starts[i] + layouts[i].layoutInput.text.length - 1).coerceAtLeast(starts[i])
            // A right-to-left word begins at its last letter.
            minOf(whole.getBoundingBox(starts[i]).left, whole.getBoundingBox(last).left)
        }
        // Emoji and other fonts sit higher or lower in their own box, but share the baseline.
        val top = FloatArray(layouts.size) { i -> baseline - layouts[i].firstBaseline }
        return LinePieces(layouts, x, top)
    }

    /** Letters that join or change with their neighbours cannot be taken apart. */
    private fun rollsAsWords(text: String): Boolean =
        LyricsRenderStyle.needsShapedPieces(text) || text.any {
            val direction = Character.getDirectionality(it)
            direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT || direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
        }

    /** The boundaries of words and of the gaps between them. */
    private fun wordEnds(text: String): IntArray {
        val out = ArrayList<Int>()
        out += 0
        for (i in 1 until text.length) if ((text[i] == ' ') != (text[i - 1] == ' ')) out += i
        out += text.length
        return out.toIntArray()
    }

    private fun measure(text: String, style: TextStyle): TextLayoutResult =
        measurer.measure(text = text, style = style, softWrap = false, maxLines = 1)

    private fun TextLayoutResult.naturalWidth(): Float = getLineRight(0) - getLineLeft(0)

    private fun style(sizeSp: Float, axis: Float, weight: Float, stretch: Float): TextStyle {
        // The optical size stays at the font's default: the approved picture is drawn that way.
        val spec = FlexSpec(weight = weight, width = axis)
        return flexTextStyle(
            base = TextStyle(
                fontSize = sizeSp.sp,
                // A letter alone must look like the same letter in the line: no ligatures (ff, fi).
                fontFeatureSettings = "\"liga\" 0, \"calt\" 0",
                textGeometricTransform = if (stretch == 1f) null else TextGeometricTransform(scaleX = stretch),
                textDirection = TextDirection.Content,
                textMotion = TextMotion.Animated,
            ),
            family = FlexFonts.family(context, spec),
            spec = spec,
        )
    }

    private companion object {
        const val KEPT = 12

        /** The font (.966 above, .286 below the baseline) centred in a box as high as its size. */
        const val BASELINE = 0.84f
    }
}

// ---------------------------------------------------------------------------------------------
// Drawing
// ---------------------------------------------------------------------------------------------

@Composable
private fun rememberDrumPainter(): DrumPainter {
    val graphics = LocalGraphicsContext.current
    val painter = remember(graphics) { DrumPainter(graphics) }
    DisposableEffect(painter) { onDispose { painter.release() } }
    return painter
}

/**
 * Draws the texts of one place on the drum. All letters with about the same speed share one blurred
 * layer, whichever line or song they are from: four at most for a title, one for a small text,
 * however many songs are skipped at once (RollLayersTest). The layers live only while it rolls.
 */
private class DrumPainter(private val graphics: GraphicsContext) {
    private val layers = ArrayList<GraphicsLayer>()
    private var used = 0
    private val blurs = arrayOfNulls<RenderEffect>(RollDrum.blurStepCount)
    private var blurDensity = 0f

    private val pose = DrumPose()
    private var y = FloatArray(0)
    private var scaleY = FloatArray(0)
    private var tilt = FloatArray(0)
    private var alpha = FloatArray(0)
    private var blurStep = IntArray(0)

    /** Whose letter it is, for a title: its line, its place in it, and the top of the line. */
    private var lines = arrayOfNulls<SetLine>(0)
    private var piece = IntArray(0)
    private var lineTop = FloatArray(0)

    private val plain = Paint()
    private var shade: Brush? = null
    private var shadeHeight = -1f
    private var endFade: Brush? = null
    private var endFadeColor = Color.Unspecified
    private var endFadeAt = 0f
    private var lineEnd: Brush? = null
    private var lineEndAt = -1f
    private var lineStart: Brush? = null

    fun release() {
        for (layer in layers) graphics.releaseGraphicsLayer(layer)
        layers.clear()
        lines.fill(null)
    }

    private fun DrawScope.begin() {
        used = 0
        if (blurDensity != density) {
            blurs.fill(null)
            blurDensity = density
        }
    }

    // --- Title ------------------------------------------------------------------------------

    fun DrawScope.drawTitle(state: RollState, ink: Color) {
        state.observeFrame()
        val width = size.width.roundToInt()
        if (state.rope.moving) {
            drawRollingTitle(state, width, ink)
            return
        }
        release()
        val fade = state.fade
        if (fade.moving) {
            state.songAt(fade.from)?.let { drawStill(state.setter.title(it.title, width), ink, 1f - fade.progress) }
            state.songAt(fade.to)?.let { drawStill(state.setter.title(it.title, width), ink, fade.progress) }
        } else {
            drawStill(state.setter.title(state.current.title, width), ink, 1f)
        }
    }

    private fun DrawScope.drawStill(title: SetTitle, ink: Color, alpha: Float) {
        var top = size.height - title.height
        for (line in title.lines) {
            if (line.overflows) {
                clipRect(left = 0f, top = top - line.height, right = size.width, bottom = top + 2 * line.height) {
                    drawText(line.whole, endFade(line, ink), Offset(line.left, top + line.top), alpha)
                }
            } else {
                drawText(line.whole, ink, Offset(line.left, top + line.top), alpha)
            }
            top += line.height
        }
    }

    private fun DrawScope.drawRollingTitle(state: RollState, width: Int, ink: Color) {
        begin()
        val rope = state.rope
        var tallest = 0
        for (position in rope.first..rope.last) {
            state.songAt(position)?.let { tallest = maxOf(tallest, state.setter.title(it.title, width).height) }
        }
        val side = SIDE.toPx()
        val top = size.height - tallest - RollDefaults.TitleLineHeight.toPx()
        val bottom = size.height + SHADE_END.toPx()

        // One layer for the soft edge that hides letters where the artist stands.
        val canvas = drawContext.canvas
        canvas.saveLayer(Rect(-side, top, size.width + side, bottom), plain)
        var letters = 0
        for (position in rope.first..rope.last) {
            val title = state.setter.title((state.songAt(position) ?: continue).title, width)
            var top = size.height - title.height
            for (i in title.lines.indices) {
                val line = title.lines[i]
                letters = place(line, rope, position, late = i < title.lines.lastIndex, top, title.lines.size, letters)
                top += line.height
            }
        }
        // The sharp ones last: they are the ones that face the reader.
        for (step in RollDrum.blurStepCount - 1 downTo 0) drawStep(step, letters, ink)
        drawRect(
            brush = shade(),
            topLeft = Offset(-side, top),
            size = Size(size.width + 2 * side, bottom - top),
            blendMode = BlendMode.DstIn,
        )
        canvas.restore()
    }

    /** Puts the letters of [line] that can be seen behind the first [count] ones; the new count. */
    private fun DrawScope.place(
        line: SetLine,
        rope: RollPhysics,
        position: Int,
        late: Boolean,
        top: Float,
        lineCount: Int,
        count: Int,
    ): Int {
        val pieces = line.pieces
        ensureRoom(count + pieces.count)
        val radius = line.height / density * if (lineCount > 1) RollDrum.RADIUS_TWO_LINES else RollDrum.RADIUS
        val reach = RollDrum.SLOPE_REACH.dp.toPx() / size.width
        var next = count
        for (i in 0 until pieces.count) {
            val middle = line.left + pieces.x[i] + pieces.layouts[i].size.width / 2f
            val seen = if (line.overflows) endAlpha(line, middle) else 1f
            if (seen <= 0f) continue
            val at = middle / size.width
            val slope = rope.offset(position, at + reach, late) - rope.offset(position, at - reach, late)
            val inFront = RollDrum.place(
                rope.offset(position, at, late), rope.speed(at, late), slope, radius, RollDrum.TITLE_BLUR, pose,
            )
            if (!inFront) continue
            keepPose(next, seen)
            lines[next] = line
            piece[next] = i
            lineTop[next] = top
            next++
        }
        return next
    }

    /** All letters of one blur step, in one layer. */
    private fun DrawScope.drawStep(step: Int, count: Int, ink: Color) {
        var left = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var high = Float.MAX_VALUE
        var low = -Float.MAX_VALUE
        for (i in 0 until count) {
            if (blurStep[i] != step) continue
            val line = lines[i]!!
            // Room for letters that reach out of their box, tilted or stretched.
            val room = line.height * 0.4f
            val x = line.left + line.pieces.x[piece[i]]
            val y = lineTop[i] + y[i]
            left = minOf(left, x - room)
            right = maxOf(right, x + line.pieces.layouts[piece[i]].size.width + room)
            high = minOf(high, y - room)
            low = maxOf(low, y + line.height + room)
        }
        if (left > right) return
        blurred(step, left, high, right, low) {
            for (i in 0 until count) if (blurStep[i] == step) drawPiece(i, ink)
        }
    }

    private fun DrawScope.drawPiece(i: Int, ink: Color) {
        val line = lines[i]!!
        val pieces = line.pieces
        val at = piece[i]
        drawPosed(pieces.layouts[at], line.left + pieces.x[at], lineTop[i], pieces.top[at], line.height, i, ink)
    }

    // --- Artist and times -------------------------------------------------------------------

    fun DrawScope.drawSmall(
        state: RollState,
        textAt: (Int) -> String,
        lines: SmallLines,
        run: LongLineRun,
        ink: Color,
        radius: Float,
        at: Float,
        alignEnd: Boolean,
    ) {
        state.observeFrame()
        val atRight = alignEnd == (layoutDirection == LayoutDirection.Ltr)
        fun tooLong(line: TextLayoutResult) = line.size.width > run.room
        // A text that runs moves towards its start: to the left, in Arabic to the right.
        fun left(line: TextLayoutResult, position: Int): Float =
            if (atRight) size.width - line.size.width + run.shiftOf(position) else -run.shiftOf(position)

        val rope = state.rope
        val fade = state.fade
        if (rope.moving) {
            begin()
            ensureRoom(rope.last - rope.first + 1)
            val fades = (rope.first..rope.last).any { tooLong(lines[textAt(it)]) }
            withSoftEnds(fades, atRight, run, above = radius * density + size.height * 0.4f) {
                // The text that goes and the one that comes share one layer, blurred as the faster one.
                var step = HIDDEN
                var start = Float.MAX_VALUE
                var end = -Float.MAX_VALUE
                var high = Float.MAX_VALUE
                var low = -Float.MAX_VALUE
                for (position in rope.first..rope.last) {
                    val i = position - rope.first
                    val line = lines[textAt(position)]
                    val inFront = RollDrum.place(rope.offset(position, at), rope.speed(at), 0f, radius, RollDrum.SMALL_BLUR, pose)
                    if (inFront) keepPose(i, 1f) else blurStep[i] = HIDDEN
                    if (!inFront) continue
                    step = maxOf(step, blurStep[i])
                    val room = line.size.height * 0.4f
                    val x = left(line, position)
                    start = minOf(start, x - room)
                    end = maxOf(end, x + line.size.width + room)
                    high = minOf(high, y[i] - room)
                    low = maxOf(low, y[i] + line.size.height + room)
                }
                if (step != HIDDEN) blurred(step, start, high, end, low) {
                    for (position in rope.first..rope.last) {
                        val i = position - rope.first
                        if (blurStep[i] == HIDDEN) continue
                        val line = lines[textAt(position)]
                        drawPosed(line, left(line, position), 0f, 0f, line.size.height, i, ink)
                    }
                }
            }
            return
        }
        release()
        if (fade.moving) {
            for (position in intArrayOf(fade.from, fade.to)) {
                val line = lines[textAt(position)]
                withSoftEnds(tooLong(line), atRight, run, above = 0f) {
                    drawText(line, ink, Offset(left(line, position), 0f), fade.alpha(position))
                }
            }
        } else {
            val line = lines[textAt(state.position)]
            withSoftEnds(tooLong(line), atRight, run, above = 0f) {
                val x = left(line, state.position)
                drawText(line, ink, Offset(x, 0f))
                if (run.shiftOf(state.position) > 0f) {
                    val next = line.size.width + LongLineRun.GAP.toPx()
                    drawText(line, ink, Offset(if (atRight) x - next else x + next, 0f))
                }
            }
        }
    }

    /** Keeps [content] inside the line and lets it fade at the ends; [above] is room for letters that roll. */
    private inline fun DrawScope.withSoftEnds(
        needed: Boolean,
        atRight: Boolean,
        run: LongLineRun,
        above: Float,
        content: DrawScope.() -> Unit,
    ) {
        if (!needed) {
            content()
            return
        }
        val canvas = drawContext.canvas
        val room = run.room.toFloat()
        val left = if (atRight) size.width - room else 0f
        canvas.saveLayer(Rect(left, -above, left + room, size.height + above), plain)
        content()
        val soft = LINE_FADE.toPx()
        val whole = Size(room, size.height + 2 * above)
        withTransform({ if (atRight) scale(-1f, 1f) }) {
            drawRect(lineEnd(room, soft), Offset(0f, -above), whole, blendMode = BlendMode.DstIn)
            val start = run.startFade(soft)
            if (start > 0f) {
                // The gradient slides in from outside, so the edge is never suddenly there.
                translate(start - soft, 0f) {
                    drawRect(lineStart(soft), Offset(soft - start, -above), whole, blendMode = BlendMode.DstIn)
                }
            }
        }
        canvas.restore()
    }

    private fun lineEnd(end: Float, soft: Float): Brush {
        lineEnd?.let { if (lineEndAt == end) return it }
        return Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = end - soft, endX = end).also {
            lineEnd = it
            lineEndAt = end
        }
    }

    private fun lineStart(soft: Float): Brush =
        lineStart ?: Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = soft).also { lineStart = it }

    // --- Shared -----------------------------------------------------------------------------

    /** Keeps what is there: a title puts its lines behind one another. */
    private fun ensureRoom(count: Int) {
        if (y.size >= count) return
        val size = maxOf(count, 2 * y.size)
        y = y.copyOf(size)
        scaleY = scaleY.copyOf(size)
        tilt = tilt.copyOf(size)
        alpha = alpha.copyOf(size)
        blurStep = blurStep.copyOf(size)
        lines = lines.copyOf(size)
        piece = piece.copyOf(size)
        lineTop = lineTop.copyOf(size)
    }

    private fun DrawScope.keepPose(i: Int, seen: Float) {
        y[i] = pose.y * density
        scaleY[i] = pose.scaleY
        tilt[i] = pose.tilt
        alpha[i] = pose.alpha * seen * if (CanBlur) 1f else RollDrum.fadeInsteadOfBlur(pose.blur)
        blurStep[i] = if (CanBlur) RollDrum.blurStep(pose.blur) else 0
    }

    private fun DrawScope.drawPosed(
        text: TextLayoutResult,
        x: Float,
        top: Float,
        textTop: Float,
        height: Int,
        i: Int,
        ink: Color,
    ) {
        val middle = Offset(text.size.width / 2f, height / 2f)
        withTransform({
            translate(x, top + y[i])
            if (tilt[i] != 0f) rotateRad(tilt[i], middle)
            scale(1f, scaleY[i], middle)
        }) {
            drawText(text, ink, Offset(0f, textTop), alpha[i])
        }
    }

    /** Draws [content] inside the given edges through one blurred layer. */
    private inline fun DrawScope.blurred(
        step: Int,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        crossinline content: DrawScope.() -> Unit,
    ) {
        if (step <= 0) {
            content()
            return
        }
        if (used == layers.size) layers += graphics.createGraphicsLayer()
        val layer = layers[used++]
        val x = floor(left).toInt()
        val y = floor(top).toInt()
        layer.topLeft = IntOffset(x, y)
        layer.renderEffect = blur(step)
        layer.record(IntSize(ceil(right).toInt() - x, ceil(bottom).toInt() - y)) {
            translate(-x.toFloat(), -y.toFloat()) { content() }
        }
        drawLayer(layer)
    }

    private fun blur(step: Int): RenderEffect = blurs[step] ?: run {
        val sigma = RollDrum.blurOfStep(step)
        BlurEffect(
            LyricsBlurMath.sigmaDpToRadiusPx(sigma * RollDrum.BLUR_SIDEWAYS, blurDensity),
            LyricsBlurMath.sigmaDpToRadiusPx(sigma, blurDensity),
            TileMode.Decal,
        )
    }.also { blurs[step] = it }

    private fun DrawScope.shade(): Brush {
        shade?.let { if (shadeHeight == size.height) return it }
        return Brush.verticalGradient(
            listOf(Color.Black, Color.Transparent),
            startY = size.height + SHADE_START.toPx(),
            endY = size.height + SHADE_END.toPx(),
        ).also {
            shade = it
            shadeHeight = size.height
        }
    }

    /** The colour of a line that is too long, fading out at the end of the title. */
    private fun DrawScope.endFade(line: SetLine, ink: Color): Brush {
        val edge = if (line.rightToLeft) -line.left else size.width - line.left
        endFade?.let { if (endFadeColor == ink && endFadeAt == edge) return it }
        val brush = line.fadingEnd(ink, edge, END_FADE.toPx())
        endFade = brush
        endFadeColor = ink
        endFadeAt = edge
        return brush
    }

    /** The same fade for a letter with its middle at [x]. */
    private fun DrawScope.endAlpha(line: SetLine, x: Float): Float =
        ((if (line.rightToLeft) x else size.width - x) / END_FADE.toPx()).coerceIn(0f, 1f)

    private companion object {
        const val HIDDEN = -1

        /** Blur needs Android 12. */
        val CanBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

        /** The soft edge begins just under the descenders (g, y), so they do not change at the end. */
        val SHADE_START = 3.dp
        val SHADE_END = 19.dp
        val END_FADE = TitleEndFade
        val LINE_FADE = 24.dp

        /** Tilted and blurred letters at the ends of the title. */
        val SIDE = 24.dp
    }
}
