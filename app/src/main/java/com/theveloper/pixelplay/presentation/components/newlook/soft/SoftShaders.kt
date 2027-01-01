package com.theveloper.pixelplay.presentation.components.newlook.soft

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import org.intellij.lang.annotations.Language

/** Soft edges are painted by shaders of our own. Older phones get the same things with plain edges. */
@get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
internal val canPaintSoftly: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

private const val BOX = """
float box(float2 p, float2 half_, float r) {
    float2 q = abs(p) - half_ + r;
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}
"""

/** A lattice of fine points, turned by 45 degrees. 0 in the middle of one. */
private const val LATTICE = """
float lattice(float2 p, float pitch, float2 off) {
    float2 g = float2(p.x + p.y, p.x - p.y) * 0.7071 / pitch + off;
    return length(fract(g) - 0.5);
}
"""

/**
 * A filled box whose edge is sharp, except where it lets go: there it is soft a long way out, with fine points
 * in it. Everything in dp from the middle.
 */
@Language("AGSL")
private const val EDGE = """
uniform float2 mid;
uniform float dp;
uniform float2 body;
uniform float corner;
uniform float top;
uniform float3 finger;
uniform float span;
uniform float reach;
uniform float grow;
uniform float dots;
uniform float pitch;
uniform float phase;
layout(color) uniform half4 core;
layout(color) uniform half4 rim;
layout(color) uniform half4 point;
$BOX
$LATTICE
half4 main(float2 at) {
    float2 p = at / dp - mid;
    float2 half_ = body * 0.5;
    float2 n = p / half_;
    float e = box(p, half_, corner);
    float loose = top * smoothstep(0.3, 1.0, -n.y) * (1.0 - smoothstep(0.7, 1.0, abs(n.x)));
    loose = max(loose, finger.z * (1.0 - smoothstep(18.0 * span, 104.0 * span, distance(p, finger.xy))));
    e -= loose * grow;
    float s = 0.5 / dp + reach * loose;
    float a = clamp(0.5 - e / (2.0 * s), 0.0, 1.0);
    a = mix(a, a * a * (3.0 - 2.0 * a), step(0.001, loose));
    float3 rgb = mix(float3(core.rgb), float3(rim.rgb), smoothstep(-s * 2.6, s * 0.2, e) * loose);
    float where_ = smoothstep(0.25, 0.8, 0.5 + 0.5 * sin(n.x * 2.3 + n.y * 1.7 + phase)) * loose;
    float band = (1.0 - smoothstep(s * 0.05, s * 1.15, e)) * smoothstep(-s * 2.4, -s * 0.35, e) * where_;
    if (band > 0.01) {
        float q = lattice(p, pitch, float2(0.0));
        float r = 0.5 * sqrt(band);
        float z = 1.0 - smoothstep(r - 0.1, r + 0.16, q);
        rgb = mix(rgb, float3(point.rgb), z * 0.85);
        a = max(a, z * dots);
    }
    return half4(half3(rgb * a), half(a));
}
"""

/**
 * Hollow glass, as a box or as one of the [SoftShapes]: nearly nothing in the middle, light caught along the
 * edge, most of it low. While it works there are fine points in the light, and a second and a third colour.
 */
@Language("AGSL")
private const val GLASS = """
uniform float2 mid;
uniform float dp;
uniform float2 body;
uniform float corner;
uniform float radius;
uniform float morph;
uniform float time;
uniform float work;
uniform float spread;
uniform float fill;
uniform float shadow;
uniform float waveA[8];
uniform float waveB[8];
uniform float2 folds;
uniform float share;
uniform float turn;
layout(color) uniform half4 base;
layout(color) uniform half4 one;
layout(color) uniform half4 two;
layout(color) uniform half4 three;
$BOX
$LATTICE
float2 blob(float2 p) {
    float th = atan(p.y, p.x + 0.0001) - turn;
    float ca = cos(th * folds.x), sa = sin(th * folds.x);
    float cb = cos(th * folds.y), sb = sin(th * folds.y);
    float x = 1.0, y = 0.0, v = 1.0, w = 0.0, c = 0.0;
    float ra = waveA[0], da = 0.0, rb = waveB[0], db = 0.0;
    for (int k = 1; k < 8; k++) {
        c = x * ca - y * sa; y = y * ca + x * sa; x = c;
        c = v * cb - w * sb; w = w * cb + v * sb; v = c;
        ra += waveA[k] * x; da -= float(k) * folds.x * waveA[k] * y;
        rb += waveB[k] * v; db -= float(k) * folds.y * waveB[k] * w;
    }
    float r = mix(ra, rb, share), d = mix(da, db, share);
    float far = length(p) - radius * r;
    return float2(far / sqrt(1.0 + (d / r) * (d / r)), far);
}
half4 main(float2 at) {
    float2 p = at / dp - mid;
    float2 half_ = body * 0.5;
    float e = 0.0, deep = 0.0;
    if (morph < 1.0) { e = box(p, half_, corner); deep = max(0.0, -e); }
    if (morph > 0.0) {
        float2 b = blob(p);
        e = mix(e, b.x, morph);
        deep = mix(deep, max(0.0, -b.y), morph);
    }
    float in_ = clamp(0.5 - e * dp, 0.0, 1.0);
    half4 under = half4(0.0, 0.0, 0.0, 0.0);
    if (shadow > 0.0 && in_ < 1.0) {
        under.a = half(shadow * exp(-max(0.0, box(p - float2(0.0, 4.0), half_, corner)) / 7.0));
    }
    if (in_ <= 0.0) return under;
    float2 n = p / mix(half_, float2(radius), morph);
    float low = smoothstep(-0.9, 1.0, n.y + 0.25 * sin(time * 1.1) * n.x);
    float lam = mix(7.0, 13.0, low) * (1.0 + 0.35 * work) * spread;
    float light = exp(-deep / lam) * (0.16 + 0.84 * low);
    float rim = exp(-deep / 1.1) * (0.35 + 0.4 * low);
    float q = clamp(0.5 + 0.5 * n.x + 0.16 * sin(time * 1.4), 0.0, 1.0);
    float3 rgb = mix(float3(one.rgb), float3(two.rgb), smoothstep(0.45, 0.8, q) * work);
    rgb = mix(rgb, float3(three.rgb), smoothstep(0.8, 1.02, q) * work);
    float pt = 0.0;
    if (work > 0.01) {
        float wob = 0.9 * sin(p.x * 0.035 + time * 1.9) + 0.7 * sin(p.y * 0.06 - time * 1.3);
        float g = lattice(p, 2.9, float2(wob, -wob));
        float band = exp(-deep / (lam * 1.9)) * low * (0.55 + 0.45 * sin(p.x * 0.045 - time * 2.1 + p.y * 0.05));
        float r = 0.46 * sqrt(clamp(band * 1.25, 0.0, 1.0));
        pt = (1.0 - smoothstep(r - 0.1, r + 0.15, g)) * work * clamp(band * 2.2, 0.0, 1.0);
    }
    float lit = clamp(light * (0.78 - 0.2 * work) + pt * 0.62 + rim, 0.0, 1.0);
    float a = lit + fill * (1.0 - lit);
    rgb = mix(rgb, float3(1.0), clamp(rim * 0.45 + pt * 0.18, 0.0, 1.0)) * lit + float3(base.rgb) * fill * (1.0 - lit);
    half4 over = half4(half3(rgb), half(a)) * half(in_);
    return over + under * half(1.0 - over.a);
}
"""

/** A cloud of light: a bright head that runs ahead, its light trailing behind it and breaking up into points. */
@Language("AGSL")
private const val CLOUD = """
uniform float2 area;
uniform float dp;
uniform float head;
uniform float time;
uniform float side;
layout(color) uniform half4 one;
layout(color) uniform half4 two;
layout(color) uniform half4 hot;
$LATTICE
half4 main(float2 at) {
    float2 p = at / dp;
    if (side < 0.0) p.x = area.x - p.x;
    float y = p.y - area.y * 0.5;
    float d = head - p.x;
    float ph = time * 3.0;
    float back = max(d, 0.0);
    float sway = 11.0 * sin(time * 2.4) + step(0.0, d) * (-0.0005 * d * d + 9.0 * (sin(d * 0.022 + ph) - sin(ph)));
    float wide = 14.0 + 0.17 * back;
    float v = (y - sway) / wide;
    float along = d > 0.0 ? exp(-d / 88.0) : exp(-(d / 34.0) * (d / 34.0));
    along *= smoothstep(0.0, 46.0, p.y) * smoothstep(0.0, 46.0, area.y - p.y) * smoothstep(-10.0, 60.0, p.x);
    float u = (y - sway + 26.0) / (wide * 1.9);
    float i = along * exp(-v * v) + 0.33 * along * exp(-u * u);
    if (i < 0.01) return half4(0.0);
    float c = (d - 8.0) / 26.0;
    float core = exp(-c * c - v * v * 1.5625);
    float band = smoothstep(0.02, 0.16, i) * (1.0 - smoothstep(0.22, 0.62, i)) * (0.55 + 0.45 * sin(p.x * 0.05 + time * 4.0) * cos(y * 0.06));
    float r = 0.48 * sqrt(clamp(band, 0.0, 1.0));
    float pt = (1.0 - smoothstep(r - 0.1, r + 0.15, lattice(float2(p.x, y), 3.1, float2(0.0)))) * clamp(band * 1.6, 0.0, 1.0);
    float3 rgb = mix(mix(float3(one.rgb), float3(two.rgb), clamp(i * 1.1, 0.0, 1.0)), float3(hot.rgb), core);
    rgb = mix(rgb, float3(hot.rgb), pt * 0.35);
    float a = clamp(i * 0.72 + core * 0.5 + pt * 0.55, 0.0, 1.0);
    return half4(half3(rgb * a), half(a));
}
"""

/** A box with one soft side, or soft where a finger is. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class EdgePaint {
    private val shader = RuntimeShader(EDGE)
    private val brush = ShaderBrush(shader)

    /**
     * Paints a box of [size] at the origin; its soft parts reach out of it.
     *
     * @param top how far its upper edge has let go, 0 to 1.
     * @param finger where it was touched, in px from its middle, and [loose] how far its edge lets go there.
     */
    fun DrawScope.paint(
        size: Size,
        corner: Float,
        core: Color,
        rim: Color,
        point: Color,
        top: Float = 0f,
        finger: Offset = Offset.Zero,
        loose: Float = 0f,
        reach: Float = 5f,
        grow: Float = 0.4f,
        dots: Float = 0.34f,
        pitch: Float = 2.5f,
    ) {
        val out = OUTSIDE * density
        shader.setFloatUniform("mid", OUTSIDE + size.width / density / 2f, OUTSIDE + size.height / density / 2f)
        shader.setFloatUniform("dp", density)
        shader.setFloatUniform("body", size.width / density, size.height / density)
        shader.setFloatUniform("corner", corner / density)
        shader.setFloatUniform("top", top)
        shader.setFloatUniform("finger", finger.x / density, finger.y / density, loose)
        shader.setFloatUniform("span", (size.width / density / 184f).coerceIn(0.35f, 1f))
        shader.setFloatUniform("reach", reach)
        shader.setFloatUniform("grow", grow)
        shader.setFloatUniform("dots", dots)
        shader.setFloatUniform("pitch", pitch)
        shader.setFloatUniform("phase", 0.4f)
        shader.setColorUniform("core", core.toArgb())
        shader.setColorUniform("rim", rim.toArgb())
        shader.setColorUniform("point", point.toArgb())
        drawContext.transform.translate(-out, -out)
        drawRect(brush, Offset.Zero, Size(size.width + 2 * out, size.height + 2 * out))
        drawContext.transform.translate(out, out)
    }
}

/** The colours of glass: what it is filled with, its light, and the two that join in while it works. */
internal class GlassColors(val base: Color, val fill: Float, val light: Color, val second: Color, val third: Color)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class GlassPaint {
    private val shader = RuntimeShader(GLASS)
    private val brush = ShaderBrush(shader)

    /**
     * @param middle of the thing, and [body] its size as a box, all in px.
     * @param morph 0 for the box, 1 for [shape] with [radius].
     * @param work how much it works: points and colours.
     */
    fun DrawScope.paint(
        middle: Offset,
        body: Size,
        corner: Float,
        colors: GlassColors,
        time: Float,
        work: Float,
        alpha: Float = 1f,
        morph: Float = 0f,
        radius: Float = 0f,
        shape: SoftShapes.Moment? = null,
        spread: Float = 1f,
        shadow: Float = 0f,
    ) {
        val halfWide = maxOf(body.width / 2f, if (morph > 0f) radius * REACH else 0f) + OUTSIDE * density
        val halfHigh = maxOf(body.height / 2f, if (morph > 0f) radius * REACH else 0f) + OUTSIDE * density
        shader.setFloatUniform("mid", halfWide / density, halfHigh / density)
        shader.setFloatUniform("dp", density)
        shader.setFloatUniform("body", body.width / density, body.height / density)
        shader.setFloatUniform("corner", minOf(corner, body.height / 2f, body.width / 2f) / density)
        shader.setFloatUniform("radius", radius / density)
        shader.setFloatUniform("morph", if (shape == null) 0f else morph)
        shader.setFloatUniform("time", time)
        shader.setFloatUniform("work", work)
        shader.setFloatUniform("spread", spread)
        shader.setFloatUniform("fill", colors.fill)
        shader.setFloatUniform("shadow", shadow)
        val moment = shape ?: STILL
        shader.setFloatUniform("waveA", moment.from.parts)
        shader.setFloatUniform("waveB", moment.to.parts)
        shader.setFloatUniform("folds", moment.from.fold.toFloat(), moment.to.fold.toFloat())
        shader.setFloatUniform("share", moment.share)
        shader.setFloatUniform("turn", moment.turn)
        shader.setColorUniform("base", colors.base.toArgb())
        shader.setColorUniform("one", colors.light.toArgb())
        shader.setColorUniform("two", colors.second.toArgb())
        shader.setColorUniform("three", colors.third.toArgb())
        val left = middle.x - halfWide
        val above = middle.y - halfHigh
        drawContext.transform.translate(left, above)
        drawRect(brush, Offset.Zero, Size(halfWide * 2, halfHigh * 2), alpha = alpha)
        drawContext.transform.translate(-left, -above)
    }

    private companion object {
        /** The furthest any of the shapes reaches, in radii. */
        const val REACH = 1.45f
        val STILL = SoftShapes.Moment(SoftShapes.Wave(1, FloatArray(SoftShapes.PARTS)), SoftShapes.Wave(1, FloatArray(SoftShapes.PARTS)), 0f, 0f)
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class CloudPaint {
    private val shader = RuntimeShader(CLOUD)
    private val brush = ShaderBrush(shader)

    /** Over all of the room. [head] in dp from the side it comes from: the right one when [mirrored]. */
    fun DrawScope.paint(head: Float, time: Float, alpha: Float, light: Color, second: Color, hot: Color, mirrored: Boolean) {
        shader.setFloatUniform("area", size.width / density, size.height / density)
        shader.setFloatUniform("dp", density)
        shader.setFloatUniform("head", head)
        shader.setFloatUniform("time", time)
        shader.setFloatUniform("side", if (mirrored) -1f else 1f)
        shader.setColorUniform("one", light.toArgb())
        shader.setColorUniform("two", second.toArgb())
        shader.setColorUniform("hot", hot.toArgb())
        drawRect(brush, alpha = alpha)
    }
}

/** Soft parts and shadows reach this far out of the thing itself, in dp. */
private const val OUTSIDE = 26f
