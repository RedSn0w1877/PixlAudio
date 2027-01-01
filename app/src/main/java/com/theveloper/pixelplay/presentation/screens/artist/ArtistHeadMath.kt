package com.theveloper.pixelplay.presentation.screens.artist

import com.theveloper.pixelplay.data.artist.Ink
import com.theveloper.pixelplay.presentation.components.newlook.HeadShape
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** The places of the upper part of an artist's page, in dp. From the approved picture, 390 x 844. */
internal object ArtistHeadMath {
    /** The photo is higher than wide. */
    private const val PHOTO_SHAPE = 462f / 390f

    /** Of the window: on a low or wide one the songs need their room too. */
    private const val MAX_PHOTO = 0.56f

    /**
     * The name stands this far above the end of the photo. Where it lies white on a dark one it has to be clear of the
     * part that runs out: 54 on a photo of 462, and as much less as that part is lower on a lower photo.
     */
    const val NAME_ABOVE_END = 18f
    private const val CLEAR_OF_END = 54f / 462f

    /** An artist's lettering fits into this, and a written name has letters of this size. */
    const val LETTERING_WIDTH = 330f
    const val LETTERING_HEIGHT = 116f
    const val NAME_SP = 58f

    const val SIDE = 24f
    const val LINE = 22f
    private const val BUTTONS_HEIGHT = 64f
    private const val TOP_BUTTONS = 56f
    private const val APART = 8f
    private const val MAX_NAME = 420f
    private const val MIN_NAME_BESIDES = 240f
    private const val BUTTONS = 342f
    private const val LEAST_BUTTONS = 246f
    private const val GAP = 32f
    private const val PAST_BACK = 52f

    /** What has to be seen of the page below the buttons. */
    private const val NEXT = 88f

    /**
     * @param photo its height. It is as wide as the window.
     * @param name how wide the name may be, and [nameRoom] how high.
     * @param higher how much further up a white name stands.
     * @param pastBack how much further in it begins, to stand beside the arrow back.
     * @param besides the buttons stand to the right of the name instead of under it.
     */
    data class Sizes(
        val photo: Float,
        val name: Float,
        val nameRoom: Float,
        val higher: Float,
        val pastBack: Float,
        val buttons: Float,
        val besides: Boolean,
        val toButtons: Float,
    )

    /**
     * @param room the width that is left between the sides, without cutouts and [SIDE]s.
     * @param top the status bar.
     * @param bars what the menu bar and the mini player take from the lower edge.
     */
    fun sizes(shape: HeadShape, width: Float, height: Float, room: Float, top: Float, bars: Float): Sizes {
        if (width <= 0f || height <= 0f) return Sizes(0f, 0f, 0f, 0f, 0f, 0f, false, 0f)
        val line = shape == HeadShape.LINE
        val besides = line || room >= BUTTONS + GAP + MIN_NAME_BESIDES
        val pastBack = if (line) PAST_BACK else 0f
        val buttons = if (line) (room - pastBack - GAP - MIN_NAME_BESIDES).coerceIn(LEAST_BUTTONS, BUTTONS) else BUTTONS
        val name = min(MAX_NAME, if (besides) room - pastBack - GAP - buttons else room).coerceAtLeast(0f)
        val toButtons = if (shape == HeadShape.TALL) 12f else 8f
        val rest = LINE + if (besides) 0f else toButtons + BUTTONS_HEIGHT
        val most = min(min(width * PHOTO_SHAPE, height * MAX_PHOTO), height - bars - rest - NEXT)
        // A name of one line is never pushed into the buttons at the top, nor are those below.
        val free = top + if (line) 0f else TOP_BUTTONS
        val least = if (besides) top + TOP_BUTTONS + APART + BUTTONS_HEIGHT - LINE else free + APART / 2f + NAME_SP + NAME_ABOVE_END
        val photo = max(most, least)
        return Sizes(
            photo = photo,
            name = name,
            nameRoom = (photo - NAME_ABOVE_END - free).coerceAtLeast(0f),
            // Beside the buttons it stands on their line.
            higher = if (besides) 0f else (photo * CLEAR_OF_END - NAME_ABOVE_END).coerceAtLeast(0f),
            pastBack = pastBack,
            buttons = if (besides) buttons else name,
            besides = besides,
            toButtons = toButtons,
        )
    }

    /** How large a lettering of [width] x [height] is drawn, in the unit of [room] and [roomHigh]. */
    fun lettering(width: Int, height: Int, room: Float, roomHigh: Float, dp: Float): Pair<Float, Float> {
        val scale = min(min(LETTERING_WIDTH * dp, room) / width, min(LETTERING_HEIGHT * dp, roomHigh) / height)
        return width * scale to height * scale
    }
}

/**
 * What a name wears on its photo, so that it can be read on any. Colours are compared in OKLab, where the distance
 * of two is about how different they look.
 */
internal object ArtistNameMath {
    enum class Fill {
        /** The lettering as it was drawn. */
        OWN,

        /** In the colour of the page's text. */
        TEXT,
        WHITE,
    }

    /**
     * @param late the photo stays whole for longer, and the name lies on it.
     * @param most how much of the photo may be left behind the upper edge of a lettering.
     */
    data class Dress(val fill: Fill, val late: Boolean, val most: Float)

    /** A photo darker than this carries a white name in light mode, and lettering lighter than that is pale. */
    private const val DARK_PHOTO = 0.72f
    private const val PALE = 0.66f
    private const val DIM = 0.45f

    /** Closer than this two colours run into each other: white on [DARK_PHOTO] is just about as far. */
    const val APART = 0.25f

    /** The page's ground where it is closest to its text, and that text. */
    private const val DARK_GROUND = 0.335f
    private const val LIGHT_GROUND = 0.845f
    private const val GROUND_CHROMA = 0.08f
    private const val DARK_TEXT = 0.97f
    private const val LIGHT_TEXT = 0.21f
    private const val STEPS = 20

    /**
     * @param ink null for a written name.
     * @param behind null while the photo's colours are not known, or without one.
     */
    fun dress(ink: Ink?, behind: CoverColorMath.NameGround?, main: CoverColorMath.MainColor?, dark: Boolean): Dress {
        val isPale = ink == null || ink.lightness > PALE
        if (!dark && behind != null && behind.high < DARK_PHOTO && isPale) return Dress(if (ink == null) Fill.WHITE else Fill.OWN, late = true, most = 1f)
        val text = Ink(if (dark) DARK_TEXT else LIGHT_TEXT, 0f, 0f)
        val fits = ink != null && if (dark) ink.lightness >= DIM else !isPale
        val own = if (fits) ink?.let { shareBehind(it, behind, main, dark) } else null
        return if (own != null) Dress(Fill.OWN, late = false, most = own)
        else Dress(Fill.TEXT, late = false, most = shareBehind(text, behind, main, dark) ?: 0f)
    }

    /**
     * From the ground up to this much of the photo [ink] can be read on the two together. Null when it cannot
     * even be read on the ground.
     */
    private fun shareBehind(ink: Ink, behind: CoverColorMath.NameGround?, main: CoverColorMath.MainColor?, dark: Boolean): Float? {
        val strength = if (main == null || main.chroma <= 0.0) 0f else GROUND_CHROMA
        val ground = Ink(if (dark) DARK_GROUND else LIGHT_GROUND, strength * kotlin.math.cos(main?.hue ?: 0.0).toFloat(), strength * kotlin.math.sin(main?.hue ?: 0.0).toFloat())
        if (distance(ink, ground) < APART) return null
        if (behind == null) return 1f
        var most = 0f
        for (step in 1..STEPS) {
            val share = step / STEPS.toFloat()
            fun mixed(lightness: Float) = Ink(
                ground.lightness + (lightness - ground.lightness) * share,
                ground.a + (behind.a - ground.a) * share,
                ground.b + (behind.b - ground.b) * share,
            )
            if (distance(ink, mixed(behind.low)) < APART || distance(ink, mixed(behind.high)) < APART) break
            most = share
        }
        return most
    }

    fun distance(one: Ink, other: Ink): Float {
        val l = one.lightness - other.lightness
        val a = one.a - other.a
        val b = one.b - other.b
        return sqrt(l * l + a * a + b * b)
    }
}
