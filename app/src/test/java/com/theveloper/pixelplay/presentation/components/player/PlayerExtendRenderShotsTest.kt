package com.theveloper.pixelplay.presentation.components.player

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the portrait player's extended cover (handoff/2026-12-09-player-extend.md) on the JVM with
 * Robolectric's native graphics: the real [PlayerExtendedCover] / [PlayerCoverContinuation] /
 * [PlayerFullBleedScrim] and the real blur bake ([PlayerCoverBlurBaker.bakePixels]), under a stand-in
 * song block laid out like FullPlayerHeroPortraitContent (block at the bottom, scrims from it).
 * Three painted covers that look like real ones (a sea at sunset, a figure in a white suit on black,
 * a bright graphic one) and a tall 3:4 "video" frame. PNGs go to
 * `app/build/outputs/roborazzi/player-extend/` (uploaded by CI with the other render shots). Nothing
 * is compared: the pictures are for putting next to the owner's reference screenshots.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h914dp-xxhdpi")
class PlayerExtendRenderShotsTest(private val shot: Shot) {

    class Shot(val name: String, val cover: () -> Bitmap, val aspect: Float, val darkTheme: Boolean) {
        override fun toString() = name
    }

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun render() {
        val picture = shot.cover()
        val n = PlayerFullBleed.BLUR_TEXELS
        // What the app does: the cover decoded centre-cropped to n² (a video frame squashed to n²).
        val small = Bitmap.createScaledBitmap(picture, n, n, true)
        val pixels = IntArray(n * n).also { small.getPixels(it, 0, n, 0, 0, n, n) }
        val blur = PlayerCoverBlurBaker.bakePixels("test:${shot.name}", pixels, n)
        compose.setContent { Stage(picture, blur, shot.aspect, shot.darkTheme) }
        compose.waitForIdle()
        compose.onNodeWithTag("player").captureRoboImage("build/outputs/roborazzi/player-extend/${shot.name}.png")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun shots(): List<Array<Any>> = listOf(
            Shot("sea-dark", ::seaCover, 1f, darkTheme = true),
            Shot("suit-dark", ::suitCover, 1f, darkTheme = true),
            Shot("graphic-dark", ::graphicCover, 1f, darkTheme = true),
            Shot("sea-light", ::seaCover, 1f, darkTheme = false),
            Shot("video-tall-sea", ::seaVideoFrame, 3f / 4f, darkTheme = true),
        ).map { arrayOf<Any>(it) }
    }
}

private val TextColor = Color(0xFFE8EEF0)

@Composable
private fun Stage(picture: Bitmap, blur: PlayerCoverBlur, aspect: Float, darkTheme: Boolean) {
    val fade = remember(blur) { PlayerCoverBlurFade().also { it.shown = blur } }
    val image = remember(picture) { picture.asImageBitmap() }
    Layout(
        modifier = Modifier
            .requiredSize(411.dp, 914.dp)
            .background(Color(0xFF1B1B1F))
            .testTag("player"),
        content = {
            PlayerExtendedCover(fade = fade, areaAspect = aspect, ramps = if (aspect == 1f) PlayerFullBleed.STILL else PlayerFullBleed.VIDEO) { m ->
                Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = m)
            }
            PlayerFullBleedScrim(top = true, darkTheme = darkTheme)
            PlayerFullBleedScrim(top = false, darkTheme = darkTheme)
            SongBlock()
        }
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val block = measurables[3].measure(Constraints(minWidth = width, maxWidth = width, maxHeight = height))
        val contentTop = height - block.height
        val topPx = 24.dp.roundToPx()
        val hero = measurables[0].measure(Constraints.fixed(width, height))
        val topScrim = measurables[1].measure(Constraints.fixed(width, topPx + PlayerFullBleed.TOP_SCRIM_EXTRA_DP.dp.roundToPx() + 64.dp.roundToPx()))
        val bottomScrimTop = (contentTop - PlayerFullBleed.BOTTOM_SCRIM_LEAD_DP.dp.roundToPx()).coerceAtLeast(0)
        val bottomScrim = measurables[2].measure(Constraints.fixed(width, height - bottomScrimTop))
        layout(width, height) {
            hero.place(0, 0)
            topScrim.place(0, 0)
            bottomScrim.place(0, bottomScrimTop)
            block.place(0, contentTop)
        }
    }
}

/** Stand-in for the song block: title row, progress, transport, pills (the real sizes, roughly). */
@Composable
private fun SongBlock() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 24.dp + 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(Modifier.padding(horizontal = 8.dp)) {
            Text("These walls", color = TextColor, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Some artist", color = TextColor.copy(alpha = 0.8f), fontSize = 18.sp)
        }
        Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(TextColor.copy(alpha = 0.25f))) {
                Box(Modifier.fillMaxWidth(0.55f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(TextColor))
            }
            Spacer(Modifier.height(6.dp))
            Row {
                Text("2:00", color = TextColor.copy(alpha = 0.7f), fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text("3:37", color = TextColor.copy(alpha = 0.7f), fontSize = 12.sp)
            }
        }
        Row(
            Modifier.fillMaxWidth().height(88.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0xFF9ECFD4)))
            Box(Modifier.size(width = 120.dp, height = 80.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFFCDE8EB)))
            Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0xFF9ECFD4)))
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) { Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(24.dp)).background(TextColor.copy(alpha = 0.16f))) }
        }
    }
}

// --- Painted covers -------------------------------------------------------------------------

private const val SIDE = 900

/** A sea at sunset seen from the water line, a fin on the right (the "these walls" kind of cover). */
private fun seaCover(): Bitmap = paintSea(SIDE, SIDE)

/** The same scene as a tall 3:4 video frame. */
private fun seaVideoFrame(): Bitmap = paintSea(SIDE * 3 / 4, SIDE)

private fun paintSea(w: Int, h: Int): Bitmap {
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val horizon = h * 0.36f
    p.shader = LinearGradient(0f, 0f, 0f, horizon, intArrayOf(0xFF6F8FB0.toInt(), 0xFFB9A7B8.toInt(), 0xFFE8B9AE.toInt()), null, Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, w.toFloat(), horizon, p)
    // Clouds.
    p.shader = null
    p.color = 0x66FFF1EA
    for (i in 0 until 7) c.drawOval(w * (0.05f + i * 0.14f), h * (0.15f + (i % 3) * 0.04f), w * (0.30f + i * 0.14f), h * (0.19f + (i % 3) * 0.04f), p)
    // Water: light teal at the surface, deep teal-black at the bottom.
    p.shader = LinearGradient(0f, horizon, 0f, h.toFloat(), intArrayOf(0xFF4A9AA2.toInt(), 0xFF2A7F89.toInt(), 0xFF155A64.toInt(), 0xFF0C4650.toInt()), floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
    c.drawRect(0f, horizon, w.toFloat(), h.toFloat(), p)
    // Waves.
    p.shader = null
    p.color = 0x334FD0DA
    for (i in 0 until 14) c.drawOval(-w * 0.1f + i * w * 0.09f, horizon + h * 0.02f + (i % 4) * h * 0.035f, i * w * 0.09f + w * 0.25f, horizon + h * 0.05f + (i % 4) * h * 0.035f, p)
    // A swimmer on the left, a fin on the right.
    p.color = 0xFFB98A6E.toInt()
    c.drawCircle(w * 0.18f, horizon - h * 0.03f, h * 0.035f, p)
    p.color = 0xFFCFC2A8.toInt()
    c.drawRect(w * 0.12f, horizon - h * 0.01f, w * 0.25f, horizon + h * 0.01f, p)
    p.color = 0xFF2B2E31.toInt()
    val fin = Path().apply {
        moveTo(w * 0.62f, horizon + h * 0.01f)
        cubicTo(w * 0.78f, horizon - h * 0.06f, w * 0.86f, horizon - h * 0.20f, w * 0.88f, horizon - h * 0.22f)
        lineTo(w * 0.93f, horizon + h * 0.01f)
        close()
    }
    c.drawPath(fin, p)
    return bmp
}

/** A figure in a white suit, reclining on black, a pink neon streak (the "beat it" kind of cover). */
private fun suitCover(): Bitmap {
    val bmp = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    c.drawColor(0xFF0B0B0E.toInt())
    p.shader = RadialGradient(SIDE * 0.5f, SIDE * 0.45f, SIDE * 0.6f, 0xFF2A2A33.toInt(), 0xFF0B0B0E.toInt(), Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, SIDE.toFloat(), SIDE.toFloat(), p)
    p.shader = null
    // White suit: a big soft shape across the lower half.
    p.color = 0xFFEDEDEA.toInt()
    val suit = Path().apply {
        moveTo(0f, SIDE * 0.55f)
        cubicTo(SIDE * 0.25f, SIDE * 0.35f, SIDE * 0.55f, SIDE * 0.30f, SIDE * 0.80f, SIDE * 0.35f)
        lineTo(SIDE * 0.95f, SIDE * 0.75f)
        cubicTo(SIDE * 0.7f, SIDE * 0.95f, SIDE * 0.3f, SIDE * 1.0f, 0f, SIDE * 0.95f)
        close()
    }
    c.drawPath(suit, p)
    // Dark shirt, head and hair.
    p.color = 0xFF1C1C20.toInt()
    c.drawOval(SIDE * 0.40f, SIDE * 0.38f, SIDE * 0.66f, SIDE * 0.80f, p)
    p.color = 0xFF8A5A40.toInt()
    c.drawCircle(SIDE * 0.66f, SIDE * 0.22f, SIDE * 0.08f, p)
    p.color = 0xFF151010.toInt()
    c.drawCircle(SIDE * 0.66f, SIDE * 0.16f, SIDE * 0.09f, p)
    p.color = 0xFF8A5A40.toInt()
    c.drawOval(SIDE * 0.60f, SIDE * 0.17f, SIDE * 0.72f, SIDE * 0.31f, p)
    // Neon streak.
    p.color = 0xFFFF3FC8.toInt()
    p.strokeWidth = SIDE * 0.012f
    p.style = Paint.Style.STROKE
    c.drawLine(SIDE * 0.86f, SIDE * 0.62f, SIDE * 0.98f, SIDE * 0.92f, p)
    p.color = 0xFFE0E6FF.toInt()
    c.drawLine(SIDE * 0.04f, SIDE * 0.14f, SIDE * 0.24f, SIDE * 0.10f, p)
    return bmp
}

/** A bright graphic cover: a sun disc over coloured bands. */
private fun graphicCover(): Bitmap {
    val bmp = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(0f, 0f, SIDE.toFloat(), SIDE.toFloat(), intArrayOf(0xFF3A1C71.toInt(), 0xFFD76D77.toInt(), 0xFFFFAF7B.toInt()), null, Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, SIDE.toFloat(), SIDE.toFloat(), p)
    p.shader = null
    p.color = 0xFFFFE29A.toInt()
    c.drawCircle(SIDE * 0.5f, SIDE * 0.42f, SIDE * 0.2f, p)
    val bands = intArrayOf(0xFF2C1A4D.toInt(), 0xFF46236E.toInt(), 0xFF6A2C80.toInt(), 0xFF8F3A86.toInt())
    for (i in bands.indices) {
        p.color = bands[i]
        c.drawRect(0f, SIDE * (0.62f + i * 0.095f), SIDE.toFloat(), SIDE * (0.62f + (i + 1) * 0.095f), p)
    }
    return bmp
}
