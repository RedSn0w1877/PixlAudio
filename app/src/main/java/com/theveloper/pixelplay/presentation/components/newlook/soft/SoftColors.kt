package com.theveloper.pixelplay.presentation.components.newlook.soft

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.lerp
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The colour beside this one on the colour wheel, [turn] degrees on, as light: [lightness] bright and at most
 * [strength] strong. A grey stays grey.
 */
internal fun Color.neighbour(turn: Float, lightness: Float = 0.8f, strength: Float = 0.13f): Color {
    val lab = convert(ColorSpaces.Oklab)
    val own = hypot(lab.green, lab.blue)
    val chroma = if (own < 0.02f) own else strength
    val hue = atan2(lab.blue, lab.green) + turn * PI.toFloat() / 180f
    return Color(lightness, chroma * cos(hue), chroma * sin(hue), 1f, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
}

/** Glass in the colours of a page. */
internal fun PageColors.glass(fill: Float): GlassColors {
    val main = accent()
    return GlassColors(
        base = if (dark) Color(0xFF0B0708) else Color.White,
        fill = fill,
        light = if (dark) lerp(main, main.neighbour(0f), 0.3f) else main,
        second = main.neighbour(-35f),
        third = main.neighbour(42f, lightness = 0.84f, strength = 0.1f),
    )
}
