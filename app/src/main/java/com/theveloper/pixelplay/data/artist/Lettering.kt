package com.theveloper.pixelplay.data.artist

import androidx.compose.runtime.Immutable
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import java.io.File
import kotlinx.serialization.Serializable

/** How a lettering looks as a whole: its mean colour, in OKLab. */
@Immutable
@Serializable
data class Ink(
    /** 0 black to 1 white, as the eye counts. */
    val lightness: Float,
    val a: Float,
    val b: Float,
)

/** An artist's name as a picture, cut out and measured, in a file of its own. */
@Immutable
data class Lettering(val file: File, val width: Int, val height: Int, val ink: Ink) {
    /** For the cache of pictures: another lettering of the same artist is another picture. */
    val key: String get() = "${file.path}:${file.lastModified()}"
}

/** Opaque and half transparent pixels, ARGB, row by row. */
class Pixels(val argb: IntArray, val width: Int, val height: Int)

/** Cuts a lettering out of its picture and says whether it can be used. Pure. */
internal object LetteringMath {
    private const val SEEN = 24
    private const val SOLID = 200

    /** Smaller than this it would be blurred on the page. */
    const val LEAST_SIDE = 240

    data class Cut(val left: Int, val top: Int, val width: Int, val height: Int)

    /** The part with letters. Null when there is nothing in it. */
    fun cut(picture: Pixels): Cut? {
        var left = picture.width
        var right = -1
        var top = -1
        var bottom = -1
        for (y in 0 until picture.height) for (x in 0 until picture.width) {
            if (picture.argb[y * picture.width + x] ushr 24 < SEEN) continue
            if (x < left) left = x
            if (x > right) right = x
            if (top < 0) top = y
            bottom = y
        }
        return if (right < 0) null else Cut(left, top, right - left + 1, bottom - top + 1)
    }

    /**
     * Null for a picture that is no lettering: one without anything clear between the letters, a hairline that
     * nobody could read on a photo, or a tiny one.
     */
    fun ink(picture: Pixels, cut: Cut): Ink? {
        if (maxOf(cut.width, cut.height) < LEAST_SIDE) return null
        var solid = 0
        var lightness = 0.0
        var a = 0.0
        var b = 0.0
        // Every pixel of a large one would take long and say the same.
        val step = maxOf(1, maxOf(cut.width, cut.height) / 400)
        var looked = 0
        for (y in cut.top until cut.top + cut.height step step) for (x in cut.left until cut.left + cut.width step step) {
            looked++
            val argb = picture.argb[y * picture.width + x]
            if (argb ushr 24 < SOLID) continue
            solid++
            val lab = CoverColorMath.labOf(argb)
            lightness += lab[0]
            a += lab[1]
            b += lab[2]
        }
        val share = solid.toFloat() / looked
        if (share < 0.03f || share > 0.92f) return null
        return Ink((lightness / solid).toFloat(), (a / solid).toFloat(), (b / solid).toFloat())
    }
}
