package com.theveloper.pixelplay.presentation.components.newlook.soft

import android.icu.text.BreakIterator
import android.os.Build
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import java.util.Locale
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * How letters come out of a cloud of light. Nobody puts them down: each is picked up as the light goes by,
 * drifts along with it, and finds its place ever more slowly, without a moment at which it stops. Neighbours
 * move alike, so a word stays one piece of cloth.
 *
 * All lengths in dp, times in seconds since the light set out.
 */
internal object CloudMath {
    /** The light needs this long from one side to the other. */
    private const val CROSSES = 1.3f

    /** From here on nothing moves that an eye could see. */
    const val ENDS = 3.4f

    /** All of it runs by this much faster than it was first drawn. */
    private const val PACE = 1.35f

    /** Where a letter is at one moment, compared to its place. */
    class Pose(val alpha: Float, val x: Float, val y: Float, val turn: Float, val scale: Float, val blur: Float)

    /** Where the head of the light is, between [from] and [to]. */
    fun head(time: Float, from: Float, to: Float): Float =
        from + (to - from) * (0.5f - 0.5f * cos(PI.toFloat() * (time / CROSSES).coerceIn(0f, 1f)))

    /** When the head of the light passes [x]. */
    private fun passes(x: Float, from: Float, to: Float): Float =
        CROSSES * acos(1f - 2f * ((x - from) / (to - from)).coerceIn(0f, 1f)) / PI.toFloat()

    /** How much of the cloud is there. */
    fun cloud(time: Float): Float = smooth(0f, 0.26f, time) * (1f - smooth(0.78f, 1.95f, time))

    /** 1 at first, then ever slower to 0: it sets out softly, and never lands. */
    private fun settle(t: Float, pace: Float): Float = (1f + pace * t) * exp(-pace * t)

    /** The letter whose middle belongs at [middle]; null before the light was there. */
    fun letter(time: Float, middle: Float, from: Float, to: Float): Pose? {
        val t = (time - passes(middle + 4f, from, to)) * PACE
        if (t <= 0f) return null
        val far = settle(t, 3.1f)
        val lift = settle(t, 2.5f)
        val wave = exp(-1.15f * t)
        return Pose(
            alpha = 1f - exp(-(t * 2.9f).pow(1.7f)),
            x = 46f * far + 1.5f * wave * sin(t * 2.1f + middle * 0.02f),
            y = -15f * lift * sin(middle * 0.0175f + 0.9f) - 5f * far + 2.4f * wave * (1f - far) * sin(t * 2.4f - middle * 0.028f),
            turn = 5f * lift * cos(middle * 0.0175f + 0.9f),
            scale = 1f + 0.1f * far,
            blur = 10f * settle(t, 4.2f),
        )
    }

    /**
     * The pieces a text comes in: letters, or whole words where letters are joined to one another.
     * Spaces are left out.
     */
    fun pieces(text: String): List<IntRange> {
        val joined = text.any { Character.UnicodeScript.of(it.code) in JOINED }
        val cuts = if (joined) BreakIterator.getWordInstance(Locale.ROOT) else BreakIterator.getCharacterInstance(Locale.ROOT)
        cuts.setText(text)
        val pieces = ArrayList<IntRange>()
        var start = cuts.first()
        var end = cuts.next()
        while (end != BreakIterator.DONE) {
            if (text.substring(start, end).isNotBlank()) pieces += start until end
            start = end
            end = cuts.next()
        }
        return pieces
    }

    private val JOINED = setOf(
        Character.UnicodeScript.ARABIC, Character.UnicodeScript.SYRIAC, Character.UnicodeScript.DEVANAGARI, Character.UnicodeScript.BENGALI,
        Character.UnicodeScript.TAMIL, Character.UnicodeScript.TELUGU, Character.UnicodeScript.THAI, Character.UnicodeScript.KHMER,
    )
}

/**
 * One line of words that a cloud of light brings along. Only for the one thing that was waited for.
 *
 * @param time seconds since the light set out, read while drawing. At [CloudMath.ENDS] everything is in its place.
 * @param cloudTime what the cloud itself moves by.
 */
@Composable
internal fun CloudWords(text: String, style: TextStyle, colors: PageColors, time: () -> Float, cloudTime: () -> Float, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val cloud = remember { if (canPaintSoftly) CloudPaint() else null }
    Spacer(
        modifier
            .fillMaxWidth()
            .height(CloudHeight)
            .semantics {
                contentDescription = text
                liveRegion = LiveRegionMode.Polite
            }
            .drawWithCache {
                val mirrored = layoutDirection == LayoutDirection.Rtl
                val pad = BlurRoom.roundToPx()
                val letters = lettersOf(text, style, measurer, size.width, pad.toFloat()) { layout, place ->
                    obtainGraphicsLayer().apply {
                        record(this@drawWithCache, layoutDirection, IntSize(layout.size.width + 2 * pad, layout.size.height + 2 * pad)) {
                            translate(pad.toFloat(), pad.toFloat()) { drawText(layout, colors.title()) }
                        }
                        topLeft = IntOffset((place.x - pad).roundToInt(), (size.height / 2f - layout.size.height / 2f - pad).roundToInt())
                    }
                }
                val blurs = HashMap<Int, BlurEffect>()
                // As if it always came from the left.
                fun along(x: Float) = (if (mirrored) size.width - x else x) / density
                val from = (letters.minOfOrNull { along(it.middle) - it.width / density / 2f } ?: 0f) - 64f
                val to = (letters.maxOfOrNull { along(it.middle) + it.width / density / 2f } ?: 1f) + 210f
                onDrawBehind {
                    val now = time()
                    val shine = CloudMath.cloud(now)
                    if (cloud != null && canPaintSoftly && shine > 0f) {
                        val main = colors.accent()
                        with(cloud) {
                            paint(CloudMath.head(now, from, to), cloudTime(), shine, main, main.neighbour(-35f), if (colors.dark) main.neighbour(0f, 0.95f, 0.04f) else Color.White, mirrored)
                        }
                    }
                    for (letter in letters) {
                        val pose = CloudMath.letter(now, along(letter.middle), from, to) ?: continue
                        val side = if (mirrored) -1f else 1f
                        letter.layer.run {
                            alpha = pose.alpha
                            translationX = pose.x * side * density
                            translationY = pose.y * density
                            rotationZ = pose.turn * side
                            scaleX = pose.scale
                            scaleY = pose.scale
                            // In steps, or every frame would make a new one for each letter.
                            val step = (pose.blur * 4f).roundToInt()
                            renderEffect = if (step == 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) null
                            else blurs.getOrPut(step) { (step / 4f * density).let { BlurEffect(it, it, TileMode.Decal) } }
                        }
                        drawLayer(letter.layer)
                    }
                }
            }
    )
}

private val CloudHeight = 240.dp
private val BlurRoom = 26.dp
private val LeastSide = 22.dp

private class Letter(val layer: GraphicsLayer, val middle: Float, val width: Float)

/** Each letter stands exactly where it would in the whole line. */
private inline fun Density.lettersOf(
    text: String,
    style: TextStyle,
    measurer: TextMeasurer,
    room: Float,
    pad: Float,
    layerOf: (androidx.compose.ui.text.TextLayoutResult, Offset) -> GraphicsLayer,
): List<Letter> {
    var fits = style
    var whole = measurer.measure(text, fits, maxLines = 1, softWrap = false)
    val most = room - 2 * LeastSide.toPx()
    if (whole.size.width > most) {
        fits = style.copy(fontSize = style.fontSize * (most / whole.size.width * 0.985f))
        whole = measurer.measure(text, fits, maxLines = 1, softWrap = false)
    }
    val start = (room - whole.size.width) / 2f
    return CloudMath.pieces(text).map { piece ->
        val boxes = piece.map { whole.getBoundingBox(it) }
        val left = start + boxes.minOf { it.left }
        val right = start + boxes.maxOf { it.right }
        val own = measurer.measure(text.substring(piece), fits, maxLines = 1, softWrap = false)
        Letter(layerOf(own, Offset(left, 0f)), (left + right) / 2f, right - left)
    }
}
