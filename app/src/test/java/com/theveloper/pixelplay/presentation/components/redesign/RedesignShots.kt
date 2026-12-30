package com.theveloper.pixelplay.presentation.components.redesign

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.request.SuccessResult
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import com.theveloper.pixelplay.ui.theme.generateAccentColorSchemePair

/**
 * What the render shots of the redesigned screens share: the app's real theme in the owner's lavender, light or dark,
 * and painted covers for every image address (no network in a test). Robolectric needs
 * `@GraphicsMode(NATIVE)` and `@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h2200dp-xxhdpi")`.
 * The pictures land in `app/build/outputs/roborazzi/redesign/`; they are looked at, not compared.
 */
object RedesignShots {
    private val schemes = generateAccentColorSchemePair(0xFF7E78C8.toInt())

    /** Every address gets its own two-colour cover, the same one each time. */
    fun installCovers(context: Context) {
        Coil.setImageLoader(
            ImageLoader.Builder(context)
                .components {
                    add(coil.intercept.Interceptor { chain ->
                        SuccessResult(BitmapDrawable(context.resources, cover(chain.request.data.toString())), chain.request, DataSource.MEMORY)
                    })
                }
                .build()
        )
    }

    fun shoot(rule: ComposeContentTestRule, name: String, dark: Boolean, width: Dp = 411.dp, fontScale: Float = 1f, content: @Composable () -> Unit) {
        rule.setContent {
            PixelPlayTheme(darkTheme = dark, accentSchemePair = schemes) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    Box(Modifier.requiredWidth(width).background(MaterialTheme.colorScheme.surface).testTag("shot")) {
                        Box(Modifier.fillMaxWidth()) { content() }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("shot").captureRoboImage("build/outputs/roborazzi/redesign/$name.png")
    }

    private fun cover(seed: String): Bitmap {
        val hue = (seed.hashCode().toLong() and 0xFFFFFFFFL) % 360L
        val from = android.graphics.Color.HSVToColor(floatArrayOf(hue.toFloat(), 0.65f, 0.85f))
        val to = android.graphics.Color.HSVToColor(floatArrayOf((hue + 50) % 360f, 0.8f, 0.35f))
        return Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 240f, 240f, from, to, Shader.TileMode.CLAMP) })
            canvas.drawCircle(170f, 80f, 46f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF })
        }
    }
}
