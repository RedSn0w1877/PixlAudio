package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.player.newlook.PushRowMath
import kotlin.math.roundToInt

/** Where a button stands in a connected group. */
internal enum class ConnectedPlace {
    FIRST, MIDDLE, LAST, ALONE;

    companion object {
        fun of(index: Int, count: Int): ConnectedPlace = when {
            count <= 1 -> ALONE
            index == 0 -> FIRST
            index == count - 1 -> LAST
            else -> MIDDLE
        }
    }
}

/**
 * The shape of one button of a connected group: round outside, 8 inside, a full pill when it is on;
 * under the finger 8 outside and 4 inside. Start and end, not left and right, so the round ends stay
 * outside when the row is mirrored.
 *
 * @param full half the height of the button in dp: its round end.
 */
internal class ConnectedShapes(private val place: ConnectedPlace, private val full: Float) {
    private var step = -1
    private var shape: Shape = RoundedCornerShape(full.dp)

    /** [on] and [pressed] go from 0 to 1. Half a dp per step and the last one kept, so standing still makes nothing new. */
    fun at(on: Float, pressed: Float): Shape {
        val press = pressed.coerceIn(0f, 1f)
        val outer = PushRowMath.mix(full, PRESSED_OUTER, press)
        val inner = PushRowMath.mix(PushRowMath.mix(INNER, full, on.coerceIn(0f, 1f)), PRESSED_INNER, press)
        val o = (outer * 2f).roundToInt()
        val i = (inner * 2f).roundToInt()
        val next = o * 1000 + i
        if (next != step) {
            step = next
            val start = (if (place == ConnectedPlace.FIRST || place == ConnectedPlace.ALONE) o else i) / 2f
            val end = (if (place == ConnectedPlace.LAST || place == ConnectedPlace.ALONE) o else i) / 2f
            shape = RoundedCornerShape(topStart = start.dp, topEnd = end.dp, bottomEnd = end.dp, bottomStart = start.dp)
        }
        return shape
    }

    private companion object {
        const val INNER = 8f
        const val PRESSED_INNER = 4f
        const val PRESSED_OUTER = 8f
    }
}
