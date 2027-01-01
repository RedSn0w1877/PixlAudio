package com.theveloper.pixelplay.ui.theme

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The colours a page takes from a cover, "so it feels like one single thing" (owner, 30 December
 * 2026). Exactly the approved recipe, `mockups/vivid.py`:
 *
 *  - the ground: a tiny upside-down copy of the cover, blurred, brought to one brightness in OKLCH.
 *    Its hues stay as they are, so the page keeps all colours of the cover, and text reads anywhere.
 *  - the roles (text, buttons): from the cover's main hue, with fixed lightness.
 *
 * Only numbers in here: no Android, no Compose, tested in CoverColorMathTest. Any page can use it.
 * It takes a few milliseconds per cover, so never on the main thread; see [CoverColorsCache].
 */
internal object CoverColorMath {

    /** Texels of the ground. It is drawn over a whole page, so the enlarging blurs it further. */
    const val GROUND_WIDTH = 39
    const val GROUND_HEIGHT = 84

    /** The middle 46 % of the cover: what a tall phone shows of a square. */
    private const val CROP_LEFT = 0.27
    private const val CROP_WIDTH = 0.46
    private const val FIRST_BLUR = 7.0
    private const val LAST_BLUR = 3.0

    /** The lightness every spot of the ground stays within: what the contrast of the text rests on. */
    val DARK_GROUND = 0.215..0.335
    val LIGHT_GROUND = 0.845..0.925

    /** The light around the edge of the cover and all over it is measured in this many cells a side. */
    private const val LIGHT_CELLS = 12

    /** The main colour of a cover. [chroma] 0 = the cover is grey, and everything stays grey. */
    class MainColor(val hue: Double, val chroma: Double) {
        /** V of the recipe: how colourful the roles get. */
        val strength: Double = if (chroma <= 0.0) 0.0 else (1.6 * chroma).coerceIn(0.118, MAX_STRENGTH)

        fun turned(degrees: Double) = MainColor(hue + degrees * PI / 180.0, chroma)

        fun strongest() = MainColor(hue, if (chroma <= 0.0) 0.0 else MAX_STRENGTH)
    }

    private const val MAX_STRENGTH = 0.175

    /** One cover in light or dark. All colours ARGB. */
    class Roles(
        val text: Int,
        val quietText: Int,
        /** The play button and everything else that is filled or drawn as a shape. */
        val primary: Int,
        /** The same colour for words on any surface: in light [primary] itself is a shade too bright for that. */
        val primaryText: Int,
        val onPrimary: Int,
        val container: Int,
        val onContainer: Int,
    )

    class Palette(
        val main: MainColor,
        /** [GROUND_WIDTH] x [GROUND_HEIGHT], row by row. */
        val darkGround: IntArray,
        val lightGround: IntArray,
        /** How bright the cover is as a grey of 0..1: its top edge, its darkest and brightest part. */
        val topLight: Float,
        /** The brightest spot of the upper third. */
        val headLight: Float,
        val darkest: Float,
        val brightest: Float,
        val nameGround: NameGround,
    )

    /**
     * What a name lies on that stands near the lower end of a square photo: its darker and its brighter parts, 0 to 1
     * as the eye counts, and their mean colour (OKLab).
     */
    class NameGround(val low: Float, val high: Float, val a: Float, val b: Float)

    /** The part of an artist's photo behind their name, in cells: as measured for the approved picture. */
    private val NAME_ROWS = 8..10
    private val NAME_COLUMNS = 1..10

    private fun nameGround(pixels: IntArray, size: Int): NameGround {
        val labs = ArrayList<DoubleArray>()
        for (y in NAME_ROWS) for (x in NAME_COLUMNS) {
            fun channel(shift: Int) = mean(pixels, size, x, y, LIGHT_CELLS, shift).toInt().coerceIn(0, 255)
            labs += labOf(argb(channel(16), channel(8), channel(0)))
        }
        val light = labs.map { it[0] }.sorted()
        return NameGround(
            low = light[light.size / 4].toFloat(),
            high = light[light.size * 3 / 4].toFloat(),
            a = labs.sumOf { it[1] }.div(labs.size).toFloat(),
            b = labs.sumOf { it[2] }.div(labs.size).toFloat(),
        )
    }

    /** [pixels] is the cover, [size] x [size], opaque ARGB. 96 a side is plenty. */
    fun palette(pixels: IntArray, size: Int): Palette {
        require(size > 0 && pixels.size >= size * size)
        val main = mainColor(pixels, size)
        val small = smallCopy(pixels, size)
        val cells = lightCells(pixels, size)
        return Palette(
            main = main,
            darkGround = ground(small, main, dark = true),
            lightGround = ground(small, main, dark = false),
            topLight = (0 until LIGHT_CELLS).maxOf { cells[it] },
            headLight = (0 until LIGHT_CELLS * LIGHT_CELLS / 3).maxOf { cells[it] },
            darkest = cells.min(),
            brightest = cells.max(),
            nameGround = nameGround(pixels, size),
        )
    }

    fun roles(main: MainColor, dark: Boolean): Roles {
        val v = main.strength
        fun of(lightness: Double, chroma: Double) = color(lightness, if (v == 0.0) 0.0 else chroma, main.hue)
        return if (dark) {
            Roles(
                text = of(0.97, 0.018),
                quietText = of(0.87, 0.05),
                primary = of(0.82, v.coerceIn(0.09, 0.15)),
                primaryText = of(0.82, v.coerceIn(0.09, 0.15)),
                onPrimary = of(0.24, 0.07),
                container = of(0.435, (v * 0.8).coerceIn(0.07, 0.12)),
                onContainer = of(0.96, 0.03),
            )
        } else {
            Roles(
                text = of(0.21, 0.06),
                quietText = of(0.37, 0.085),
                primary = of(0.47, (v * 1.25).coerceIn(0.11, 0.19)),
                primaryText = of(0.42, (v * 1.25).coerceIn(0.11, 0.19)),
                onPrimary = WHITE,
                container = of(0.815, (v * 0.84).coerceIn(0.09, 0.12)),
                onContainer = of(0.25, 0.085),
            )
        }
    }

    // ---- The main colour

    private const val HUES = 18
    private const val VOTERS = 48

    /** The hue with the most colour in it, all 20 degree wide slices compared. */
    fun mainColor(pixels: IntArray, size: Int): MainColor {
        val chroma = DoubleArray(HUES)
        val a = DoubleArray(HUES)
        val b = DoubleArray(HUES)
        val count = IntArray(HUES)
        val lab = DoubleArray(3)
        for (y in 0 until VOTERS) for (x in 0 until VOTERS) {
            val red = mean(pixels, size, x, y, VOTERS, 16)
            val green = mean(pixels, size, x, y, VOTERS, 8)
            val blue = mean(pixels, size, x, y, VOTERS, 0)
            toLab(red, green, blue, lab)
            val c = hypot(lab[1], lab[2])
            if (c <= 0.03 || lab[0] <= 0.18 || lab[0] >= 0.95) continue
            val slice = Math.floorMod((atan2(lab[2], lab[1]) / (2 * PI / HUES)).roundToInt(), HUES)
            chroma[slice] += c
            a[slice] += lab[1]
            b[slice] += lab[2]
            count[slice]++
        }
        if (count.sum() < VOTERS * VOTERS * 0.03) return MainColor(0.0, 0.0)
        val best = chroma.indices.maxBy { chroma[it] }
        return MainColor(atan2(b[best], a[best]), chroma[best] / count[best])
    }

    /** The mean of one colour channel in cell [x], [y] of [cells] x [cells], 0..255. */
    private fun mean(pixels: IntArray, size: Int, x: Int, y: Int, cells: Int, shift: Int): Double {
        val left = x * size / cells
        val top = y * size / cells
        val right = max(left + 1, (x + 1) * size / cells)
        val bottom = max(top + 1, (y + 1) * size / cells)
        var sum = 0
        for (row in top until bottom) for (column in left until right) {
            sum += (pixels[row * size + column] shr shift) and 0xFF
        }
        return sum.toDouble() / ((right - left) * (bottom - top))
    }

    private fun lightCells(pixels: IntArray, size: Int) = FloatArray(LIGHT_CELLS * LIGHT_CELLS) { i ->
        val x = i % LIGHT_CELLS
        val y = i / LIGHT_CELLS
        greyOf(
            luminance(
                mean(pixels, size, x, y, LIGHT_CELLS, 16),
                mean(pixels, size, x, y, LIGHT_CELLS, 8),
                mean(pixels, size, x, y, LIGHT_CELLS, 0),
            )
        ).toFloat()
    }

    // ---- The ground

    /** Red, green and blue of the blurred, upside-down copy, 0..255. */
    private fun smallCopy(pixels: IntArray, size: Int): Array<FloatArray> {
        val out = Array(3) { FloatArray(GROUND_WIDTH * GROUND_HEIGHT) }
        for (y in 0 until GROUND_HEIGHT) {
            val row = (GROUND_HEIGHT - y - 0.5) / GROUND_HEIGHT * size - 0.5
            for (x in 0 until GROUND_WIDTH) {
                val column = (CROP_LEFT + CROP_WIDTH * (x + 0.5) / GROUND_WIDTH) * size - 0.5
                for (channel in 0..2) {
                    out[channel][y * GROUND_WIDTH + x] = sample(pixels, size, column, row, 16 - 8 * channel)
                }
            }
        }
        return Array(3) { blur(out[it], FIRST_BLUR) }
    }

    private fun sample(pixels: IntArray, size: Int, x: Double, y: Double, shift: Int): Float {
        val left = x.coerceIn(0.0, size - 1.0)
        val top = y.coerceIn(0.0, size - 1.0)
        val x0 = left.toInt()
        val y0 = top.toInt()
        val x1 = min(x0 + 1, size - 1)
        val y1 = min(y0 + 1, size - 1)
        fun at(column: Int, row: Int) = ((pixels[row * size + column] shr shift) and 0xFF).toDouble()
        val upper = at(x0, y0) + (at(x1, y0) - at(x0, y0)) * (left - x0)
        val lower = at(x0, y1) + (at(x1, y1) - at(x0, y1)) * (left - x0)
        return (upper + (lower - upper) * (top - y0)).toFloat()
    }

    private fun ground(small: Array<FloatArray>, main: MainColor, dark: Boolean): IntArray {
        val count = GROUND_WIDTH * GROUND_HEIGHT
        val labs = DoubleArray(count * 3)
        val lab = DoubleArray(3)
        var middle = 0.0
        for (i in 0 until count) {
            toLab(small[0][i].toDouble(), small[1][i].toDouble(), small[2][i].toDouble(), lab)
            lab.copyInto(labs, i * 3)
            middle += lab[0] / count
        }
        val range = if (dark) DARK_GROUND else LIGHT_GROUND
        val centre = if (dark) 0.275 else 0.885
        // The light and dark parts of the cover stay just visible.
        val relief = if (dark) 0.16 else 0.12
        val out = Array(3) { FloatArray(count) }
        val mainA = cos(main.hue)
        val mainB = sin(main.hue)
        for (i in 0 until count) {
            val lightness = (centre + (labs[i * 3] - middle) * relief).coerceIn(range)
            val argb = if (main.chroma <= 0.0) {
                color(lightness, 0.0, 0.0)
            } else {
                val a = labs[i * 3 + 1]
                val b = labs[i * 3 + 2]
                val chroma = hypot(a, b)
                val wanted = if (dark) (1.6 * chroma).coerceIn(0.062, 0.11) else (1.75 * chroma).coerceIn(0.055, 0.098)
                // Grey parts lean to the main hue instead of taking any chance one.
                val lean = (1 - chroma / 0.07).coerceIn(0.0, 1.0) * 0.75
                val towardsA = a / (chroma + TINY) * (1 - lean) + mainA * lean
                val towardsB = b / (chroma + TINY) * (1 - lean) + mainB * lean
                color(lightness, wanted, atan2(towardsB, towardsA))
            }
            for (channel in 0..2) out[channel][i] = ((argb shr (16 - 8 * channel)) and 0xFF).toFloat()
        }
        val soft = Array(3) { blur(out[it], LAST_BLUR) }
        return IntArray(count) { argb(soft[0][it].roundToInt(), soft[1][it].roundToInt(), soft[2][it].roundToInt()) }
    }

    /** The mean colour of the lower third of a [ground]: for pages and sheets that need one flat colour. */
    fun flatColor(ground: IntArray): Int {
        val from = GROUND_HEIGHT * 2 / 3 * GROUND_WIDTH
        fun channel(shift: Int): Int {
            var sum = 0
            for (i in from until ground.size) sum += (ground[i] shr shift) and 0xFF
            return (sum.toDouble() / (ground.size - from)).roundToInt()
        }
        return argb(channel(16), channel(8), channel(0))
    }

    /** A Gaussian over a picture as big as the ground, its edge pixels carried on outside. */
    private fun blur(picture: FloatArray, sigma: Double): FloatArray {
        val reach = ceil(sigma * 3).toInt()
        val weights = FloatArray(reach + 1) { exp(-it * it / (2 * sigma * sigma)).toFloat() }
        val total = weights[0] + 2 * weights.drop(1).sum()
        fun pass(from: FloatArray, length: Int, step: Int, lines: Int, lineStep: Int): FloatArray {
            val to = FloatArray(from.size)
            for (line in 0 until lines) for (i in 0 until length) {
                var sum = from[line * lineStep + i * step] * weights[0]
                for (k in 1..reach) {
                    val before = from[line * lineStep + max(0, i - k) * step]
                    val after = from[line * lineStep + min(length - 1, i + k) * step]
                    sum += (before + after) * weights[k]
                }
                to[line * lineStep + i * step] = sum / total
            }
            return to
        }
        val across = pass(picture, GROUND_WIDTH, 1, GROUND_HEIGHT, GROUND_WIDTH)
        return pass(across, GROUND_HEIGHT, GROUND_WIDTH, GROUND_WIDTH, 1)
    }

    // ---- OKLCH (Björn Ottosson's OKLab in polar form)

    /**
     * The colour as ARGB. A hue that cannot be that colourful at this lightness gives up colour,
     * never lightness: the contrast stays.
     */
    fun color(lightness: Double, chroma: Double, hue: Double): Int {
        val towardsA = cos(hue)
        val towardsB = sin(hue)
        var c = chroma
        while (true) {
            val a = c * towardsA
            val b = c * towardsB
            val l = cube(lightness + 0.3963377774 * a + 0.2158037573 * b)
            val m = cube(lightness - 0.1055613458 * a - 0.0638541728 * b)
            val s = cube(lightness - 0.0894841775 * a - 1.2914855480 * b)
            val red = 4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s
            val green = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s
            val blue = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
            if (c < 0.005 || (red in SHOWABLE && green in SHOWABLE && blue in SHOWABLE)) {
                return argb((encoded(red) * 255).roundToInt(), (encoded(green) * 255).roundToInt(), (encoded(blue) * 255).roundToInt())
            }
            c -= 0.004
        }
    }

    private fun cube(v: Double) = v * v * v

    private val SHOWABLE = -0.002..1.002
    private const val TINY = 1e-6
    private const val WHITE = -1

    /** Lightness, a and b. */
    fun labOf(argb: Int): DoubleArray = DoubleArray(3).also {
        toLab(((argb shr 16) and 0xFF).toDouble(), ((argb shr 8) and 0xFF).toDouble(), (argb and 0xFF).toDouble(), it)
    }

    /** The same for a colour given as 0..255. */
    private fun toLab(red: Double, green: Double, blue: Double, out: DoubleArray) {
        val r = linear(red / 255)
        val g = linear(green / 255)
        val b = linear(blue / 255)
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        out[0] = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
        out[1] = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
        out[2] = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
    }

    private fun linear(v: Double): Double = if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)

    private fun encoded(v: Double): Double {
        val c = v.coerceIn(0.0, 1.0)
        return if (c <= 0.0031308) 12.92 * c else 1.055 * c.pow(1 / 2.4) - 0.055
    }

    private fun argb(red: Int, green: Int, blue: Int): Int = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue

    // ---- Contrast

    /** Relative luminance (WCAG) of a colour given as 0..255. */
    private fun luminance(red: Double, green: Double, blue: Double): Double =
        0.2126 * linear(red / 255) + 0.7152 * linear(green / 255) + 0.0722 * linear(blue / 255)

    fun luminance(argb: Int): Double =
        luminance(((argb shr 16) and 0xFF).toDouble(), ((argb shr 8) and 0xFF).toDouble(), (argb and 0xFF).toDouble())

    fun contrast(a: Int, b: Int): Double = contrast(luminance(a), luminance(b))

    fun contrast(luminance: Double, other: Double): Double =
        (max(luminance, other) + 0.05) / (min(luminance, other) + 0.05)

    /** The grey, 0..1 as the screen counts, that is as bright as [luminance]. */
    fun greyOf(luminance: Double): Double = encoded(luminance)

    /** The grey of an OKLCH lightness. */
    fun greyOfLightness(lightness: Double): Double = greyOf(cube(lightness))

    /** The luminance of a grey, 0..1 as the screen counts. */
    fun luminanceOfGrey(grey: Double): Double = linear(grey)
}
