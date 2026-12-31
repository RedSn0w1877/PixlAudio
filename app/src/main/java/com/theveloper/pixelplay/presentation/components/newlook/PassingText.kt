package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Between the end of the words and their next start. */
private val Gap = 30.dp

/** The pace of every text of the app that passes by. */
private val Speed = 25.dp
private val SoftEnd = 16.dp
private const val WAIT_MS = 2_000L
private const val TIMES = 3

/**
 * One line of words. Too long for its place, it fades out at the end, and while [runs] it passes by a few
 * times and then rests. The motion is read while drawing: it composes and measures nothing.
 */
@Composable
internal fun PassingText(text: String, style: TextStyle, ink: ColorProducer, runs: Boolean, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val way = remember(text) { PassingWay() }
    LaunchedEffect(way, runs, density) { if (runs) way.run(density) else way.rest() }
    BasicText(
        text = text,
        style = style,
        color = ink,
        maxLines = 1,
        softWrap = false,
        modifier = modifier
            .drawWithCache {
                val soft = SoftEnd.toPx()
                val next = Gap.toPx()
                val whole = Rect(0f, 0f, size.width, size.height)
                val layer = Paint()
                val end = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - soft, endX = size.width)
                val start = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = soft)
                val mirrored = layoutDirection == LayoutDirection.Rtl
                onDrawWithContent {
                    val words = way.words
                    if (words == 0) {
                        drawContent()
                        return@onDrawWithContent
                    }
                    val shift = way.shift
                    val canvas = drawContext.canvas
                    canvas.saveLayer(whole, layer)
                    drawPassing(if (mirrored) shift else -shift)
                    if (shift > 0f) drawPassing(if (mirrored) shift - words - next else words + next - shift)
                    withTransform({ if (mirrored) scale(-1f, 1f) }) {
                        drawRect(end, blendMode = BlendMode.DstIn)
                        // It slides in from outside, so the first letters are never suddenly pale.
                        val pale = min(min(shift, words + next - shift), soft)
                        if (pale > 0f) translate(pale - soft, 0f) { drawRect(start, size = Size(size.width + soft, size.height), blendMode = BlendMode.DstIn) }
                    }
                    canvas.restore()
                }
            }
            // As long as the words are, in a place as long as there is.
            .layout { measurable, constraints ->
                val line = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
                val room = constraints.constrainWidth(line.width)
                way.words = if (line.width > room) line.width else 0
                layout(room, line.height) { line.placeRelative(0, 0) }
            },
    )
}

private fun ContentDrawScope.drawPassing(x: Float) = translate(x, 0f) { this@drawPassing.drawContent() }

/** Where the words are on their way past. */
@Stable
private class PassingWay {
    /** How long they are in px when they do not fit, else 0. */
    var words by mutableIntStateOf(0)

    /** Read while drawing. */
    var shift by mutableFloatStateOf(0f)
        private set

    fun rest() {
        shift = 0f
    }

    suspend fun run(density: Density) {
        val gap = with(density) { Gap.toPx() }
        val speed = max(1f, with(density) { Speed.toPx() })
        snapshotFlow { words }.collectLatest { long ->
            shift = 0f
            if (long == 0) return@collectLatest
            repeat(TIMES) {
                delay(WAIT_MS)
                val all = long + gap
                animate(0f, all, animationSpec = tween((all / speed * 1000).roundToInt(), easing = LinearEasing)) { value, _ -> shift = value }
                shift = 0f
            }
        }
    }
}
