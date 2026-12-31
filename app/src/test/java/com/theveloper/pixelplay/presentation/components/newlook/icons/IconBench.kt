package com.theveloper.pixelplay.presentation.components.newlook.icons

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

/** Draws icons into bitmaps, at any moment of their movement. */
internal class IconBench(private val resources: android.content.res.Resources, private val stills: Map<Int, Painter>) {

    /** One icon on the bench, its clock turned by hand. */
    inner class Moving(icon: Int, reduceMotion: Boolean = false) {
        val motion = IconMotion(CoroutineScope(Job().apply { cancel() })) { reduceMotion }
        private val move = IconMoves.of(icon)!!
        val painter = MovingIconPainter(move, motion, resources, icon, stills.getValue(icon))
        val seconds = move.seconds

        fun tap() = motion.play()
        fun show(icon: Int) = painter.show(icon, stills.getValue(icon))
        fun wait(seconds: Float) {
            var left = seconds
            while (left > 1e-5f && motion.isMoving) {
                val step = minOf(left, 0.004f)
                motion.advance(step)
                left -= step
            }
        }

        fun picture(side: Int = SIDE, direction: LayoutDirection = LayoutDirection.Ltr) = draw(painter, side, direction)
    }

    fun still(icon: Int, side: Int = SIDE, direction: LayoutDirection = LayoutDirection.Ltr) = draw(stills.getValue(icon), side, direction)

    private fun draw(painter: Painter, side: Int, direction: LayoutDirection): Bitmap {
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
        CanvasDrawScope().draw(Density(side / 24f), direction, Canvas(bitmap), Size(side.toFloat(), side.toFloat())) {
            with(painter) { draw(size, 1f, ColorFilter.tint(Color.Black)) }
        }
        return bitmap.asAndroidBitmap()
    }

    companion object {
        /** Ten pixels are one dp of the usual size. */
        const val SIDE = 240

        /**
         * How far two pictures of an icon are apart, in dp of the usual size: the width of the widest place
         * where one of them has ink and the other has none.
         */
        fun apart(a: Bitmap, b: Bitmap): Float {
            val n = a.width
            val one = IntArray(n * n).also { a.getPixels(it, 0, n, 0, 0, n, n) }
            val two = IntArray(n * n).also { b.getPixels(it, 0, n, 0, 0, n, n) }
            val differs = BooleanArray(n * n) { abs((one[it] ushr 24) - (two[it] ushr 24)) > 128 }
            // The largest square of pixels that differ.
            val square = IntArray(n * n)
            var widest = 0
            for (i in differs.indices) if (differs[i]) {
                square[i] = if (i < n || i % n == 0) 1 else 1 + minOf(square[i - 1], square[i - n], square[i - n - 1])
                widest = max(widest, square[i])
            }
            return widest * 24f / n
        }

        /** How much of the field is covered, 0 to 1. */
        fun ink(a: Bitmap): Float {
            val pixels = IntArray(a.width * a.height).also { a.getPixels(it, 0, a.width, 0, 0, a.width, a.height) }
            return pixels.sumOf { it ushr 24 } / 255f / pixels.size
        }
    }
}
