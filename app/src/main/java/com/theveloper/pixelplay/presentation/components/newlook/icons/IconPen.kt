package com.theveloper.pixelplay.presentation.components.newlook.icons

import androidx.annotation.DrawableRes
import androidx.collection.MutableIntObjectMap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform

/**
 * What an [IconMove] draws with, on the field of the app's icons ([IconGlyph.FIELD]). One per icon on
 * screen; its paths are filled anew for every frame, so a frame makes nothing.
 */
internal class IconPen(val taps: IconTaps, private val turns: IconTurns, private val read: (Int) -> IconGlyph) {
    private var scope: DrawScope? = null
    private var alpha = 1f
    private var tint: ColorFilter? = null
    private val glyphs = MutableIntObjectMap<IconGlyph>()
    private val lines = MutableIntObjectMap<Stroke>()

    /** Seconds on the clock of the icon's motion. */
    var now = 0f
        private set

    /** The picture it shows, or is on its way to. */
    val icon: Int get() = turns.current

    /** To put parts into before they are drawn. */
    val path = Path()
    val other = Path()

    fun begin(scope: DrawScope, now: Float, alpha: Float, tint: ColorFilter?) {
        this.scope = scope
        this.now = now
        this.alpha = alpha
        this.tint = tint
    }

    fun glyph(@DrawableRes icon: Int): IconGlyph = glyphs.getOrPut(icon) { read(icon) }

    /** A part of the picture it shows. */
    fun part(i: Int): IconPart = glyph(icon).parts[i]

    // ---- What has happened

    /** What all taps do together. [move] gets the seconds since each of them. */
    inline fun everyTap(move: (Float) -> Float): Float {
        var sum = 0f
        for (i in 0 until taps.count) sum += move(now - taps[i])
        return sum
    }

    /**
     * For what leaves with a tap while a new one of its kind comes. [draw] is called for the one that was
     * there before and for the one of each tap, with the seconds since it came and since it left. One that
     * is still here has left 0 seconds ago.
     */
    inline fun everyPass(draw: (came: Float, left: Float) -> Unit) {
        for (i in 0..taps.count) {
            draw(
                if (i == 0) Float.MAX_VALUE else now - taps[i - 1],
                if (i == taps.count) 0f else now - taps[i],
            )
        }
    }

    /** How much of a picture is there, see [IconTurns.share]. */
    fun share(@DrawableRes icon: Int, comes: (Float, Int) -> Float, goes: (Float) -> Float): Float = turns.share(icon, now, comes, goes)

    // ---- Drawing

    fun fill(path: Path, alpha: Float = 1f) {
        if (alpha > 0f) scope!!.drawPath(path, Color.White, (this.alpha * alpha).coerceAtMost(1f), colorFilter = tint)
    }

    /** Draws [path] as a line with round ends, [width] thick. */
    fun line(path: Path, width: Float, alpha: Float = 1f) {
        if (alpha <= 0f) return
        val style = lines.getOrPut((width * 10f).toInt()) { Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round) }
        scope!!.drawPath(path, Color.White, (this.alpha * alpha).coerceAtMost(1f), style, tint)
    }

    /** All of the picture [icon]. */
    fun whole(@DrawableRes icon: Int = this.icon, alpha: Float = 1f) {
        path.rewind()
        glyph(icon).addTo(path)
        fill(path, alpha)
    }

    inline fun moved(
        dx: Float = 0f,
        dy: Float = 0f,
        degrees: Float = 0f,
        scale: Float = 1f,
        pivotX: Float = IconGlyph.FIELD / 2f,
        pivotY: Float = IconGlyph.FIELD / 2f,
        draw: () -> Unit,
    ) = field().withTransform({
        translate(dx, dy)
        rotate(degrees, Offset(pivotX, pivotY))
        scale(scale, scale, Offset(pivotX, pivotY))
    }) { draw() }

    /** Only what lies inside of [area] is seen. */
    inline fun within(area: Path, draw: () -> Unit) = field().clipPath(area) { draw() }
    inline fun within(left: Float, right: Float, draw: () -> Unit) =
        field().clipRect(left, -IconGlyph.FIELD, right, 2f * IconGlyph.FIELD) { draw() }

    fun field(): DrawScope = scope!!
}

/** A circle, as a path's part. */
internal fun Path.circle(x: Float, y: Float, radius: Float) = addOval(Rect(x - radius, y - radius, x + radius, y + radius))

/** A line from one point to another. */
internal fun Path.stroke(x1: Float, y1: Float, x2: Float, y2: Float) {
    moveTo(x1, y1)
    lineTo(x2, y2)
}
