package com.theveloper.pixelplay.presentation.components.player.newlook

import android.graphics.Bitmap
import android.util.LruCache
import android.view.ViewGroup
import androidx.activity.BackEventCompat
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.theveloper.pixelplay.presentation.lyrics.background.ArtworkSpriteBaker
import com.theveloper.pixelplay.presentation.lyrics.background.LyricsBackgroundShader
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.File
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Moments of the approved film `buttons-become-pages.mp4`, drawn by the app's own player with its own
 * lyrics, queue and menu. The names say how long after the tap they are, in ms.
 *
 * The PNGs land in `app/build/outputs/roborazzi/windows/`; they are looked at, not compared.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = SheetStageApp::class, qualifiers = "w390dp-h844dp-xxhdpi")
class PlayerWindowsRenderShotsTest {

    @get:Rule
    val compose = createAndroidComposeRule<SheetStageActivity>()

    private val covers = PlayerPageCovers()
    private lateinit var stage: PlayerSheetStage

    @Before
    fun setUp() {
        // These pictures are drawn without a graphics chip: the lyrics' background takes its way for older phones.
        mockkObject(LyricsBackgroundShader)
        every { LyricsBackgroundShader.create(any()) } throws IllegalStateException("no shaders here")
        // Whatever ran before this has left backgrounds with shaders in the cache of the process.
        val made = ArtworkSpriteBaker::class.java.getDeclaredField("cache").apply { isAccessible = true }.get(ArtworkSpriteBaker)
        (made as LruCache<*, *>).evictAll()
        covers.install()
        PlayerSheetStage.prepare(compose.activity)
        stage = PlayerSheetStage(covers)
        compose.mainClock.autoAdvance = false
    }

    @After
    fun giveShadersBack() = unmockkObject(LyricsBackgroundShader)

    private fun show(dark: Boolean) {
        compose.setContent { stage.Player(dark) }
        // The bars of the phone in the film.
        compose.runOnUiThread {
            val density = compose.activity.resources.displayMetrics.density
            val bars = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, (46 * density).toInt(), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (24 * density).toInt()))
                .build()
            ViewCompat.dispatchApplyWindowInsets(compose.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0), bars)
        }
        rest()
    }

    private fun rest() = repeat(15) { compose.mainClock.advanceTimeBy(100) }

    /** As long as a finger's: the page is made while it is down. */
    private fun tap(x: Int, y: Int) {
        val player = compose.onNodeWithTag("player")
        player.performTouchInput { down(Offset(x.dp.toPx(), y.dp.toPx())) }
        repeat(5) { compose.mainClock.advanceTimeByFrame() }
        player.performTouchInput { up() }
    }

    /** The moments after [act], which takes a frame. */
    private fun moments(name: String, vararg ms: Int, act: () -> Unit) {
        act()
        var at = 0
        for (moment in ms) {
            while (at < moment) {
                compose.mainClock.advanceTimeByFrame()
                at += 16
            }
            capture("$name-$moment")
        }
    }

    private fun capture(name: String) {
        compose.runOnUiThread {
            stage.hasDarkClock = with(compose.activity.window) { WindowCompat.getInsetsController(this, decorView) }.isAppearanceLightStatusBars
            Snapshot.sendApplyNotifications()
        }
        val file = File("build/outputs/roborazzi/windows/$name.png").apply { parentFile?.mkdirs() }
        val picture = compose.onNodeWithTag("player").captureToImage().asAndroidBitmap()
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun follow(progress: Float) = compose.runOnUiThread {
        with(compose.activity.onBackPressedDispatcher) {
            if (progress <= 0.25f) dispatchOnBackStarted(BackEventCompat(0f, 1_200f, 0f, BackEventCompat.EDGE_LEFT))
            dispatchOnBackProgressed(BackEventCompat(progress * 400f, 1_200f, progress, BackEventCompat.EDGE_LEFT))
        }
    }

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun lyrics(name: String, dark: Boolean) {
        show(dark)
        moments("$name-opens", 48, 96, 192, 352, 800) { tap(85, 780) }
        rest()
        for (progress in listOf(0.25f, 0.5f, 1f)) {
            follow(progress)
            compose.mainClock.advanceTimeByFrame()
        }
        capture("$name-back-gesture")
        moments("$name-closes", 64, 128, 208, 320, 480) { back() }
        rest()
        capture("$name-closed")
    }

    @Test fun `the lyrics, light`() = lyrics("lyrics-light", false)
    @Test fun `the lyrics, dark`() = lyrics("lyrics-dark", true)

    private fun queue(name: String, dark: Boolean) {
        show(dark)
        moments("$name-opens", 48, 144, 304, 800) { tap(335, 780) }
        rest()
        moments("$name-closes", 48, 144, 240, 400) { tap(40, 78) }
        rest()
    }

    @Test fun `the queue, light`() = queue("queue-light", false)
    @Test fun `the queue, dark`() = queue("queue-dark", true)

    private fun menu(name: String, dark: Boolean) {
        show(dark)
        moments("$name-opens", 48, 144, 240, 800) { tap(350, 78) }
        tap(300, 86)
        rest()
        tap(300, 86)
        rest()
        capture("$name-this-song")
        compose.onNodeWithTag("player").performTouchInput {
            down(Offset(200.dp.toPx(), 700.dp.toPx()))
            repeat(20) { moveBy(Offset(0f, -60.dp.toPx())) }
            up()
        }
        rest()
        capture("$name-end")
        moments("$name-closes", 48, 96, 160) { tap(20, 600) }
    }

    @Test fun `the menu, light`() = menu("menu-light", false)
    @Test fun `the menu, dark`() = menu("menu-dark", true)

    private fun sheets(name: String, dark: Boolean) {
        show(dark)
        moments("$name-sound", 48, 144, 800) { tap(210, 780) }
        moments("$name-sound-closes", 64, 160) { tap(200, 60) }
        rest()
        moments("$name-output", 48, 144, 800) { tap(272, 780) }
    }

    @Test fun `sound and output, light`() = sheets("sheets-light", false)
    @Test fun `sound and output, dark`() = sheets("sheets-dark", true)

    @Test
    @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side`() {
        show(dark = true)
        capture("landscape-player")
        compose.onNodeWithText("Lyrics").performTouchInput { click() }
        moments("landscape-lyrics-opens", 128, 800) { }
        moments("landscape-lyrics-closes", 128) { back() }
        rest()
        compose.onNodeWithContentDescription("More options").performTouchInput { click() }
        moments("landscape-menu-opens", 128, 800) { }
        back()
        rest()
        compose.onNodeWithContentDescription("Sound").performTouchInput { click() }
        moments("landscape-sound-opens", 128, 800) { }
    }
}
