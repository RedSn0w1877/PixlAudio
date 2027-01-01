package com.theveloper.pixelplay.presentation.components.newlook.icons

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.theveloper.pixelplay.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every icon that moves, as a picture: at rest it is the app's own, and it leaves it and returns to it without a jump. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class IconMovesTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var bench: IconBench
    private val resources get() = ApplicationProvider.getApplicationContext<Application>().resources
    private fun name(icon: Int) = resources.getResourceEntryName(icon)

    @Before
    fun load() {
        val stills = HashMap<Int, Painter>()
        compose.setContent { for (icon in IconMoves.icons) stills[icon] = painterResource(icon) }
        compose.waitForIdle()
        bench = IconBench(resources, stills)
    }

    @Test
    fun `at rest it is the app's own icon, to the pixel`() {
        for (icon in IconMoves.icons) {
            val moving = bench.Moving(icon)
            assertTrue(name(icon), moving.picture().sameAs(bench.still(icon)))
            moving.tap()
            moving.wait(moving.seconds + 0.01f)
            assertTrue("${name(icon)} stands still again", !moving.motion.isMoving)
            assertTrue("${name(icon)} after its movement", moving.picture().sameAs(bench.still(icon)))
        }
    }

    @Test
    fun `nothing jumps when it starts or ends`() {
        val jumps = ArrayList<String>()
        for (icon in IconMoves.icons) for (direction in LayoutDirection.entries) {
            // Moves with a change only: see below.
            if (!IconMoves.of(icon)!!.movesByTap) continue
            val rest = bench.still(icon, direction = direction)
            val moving = bench.Moving(icon)
            moving.tap()
            val start = IconBench.apart(rest, moving.picture(direction = direction))
            moving.wait(moving.seconds - 0.012f)
            assertTrue(name(icon), moving.motion.isMoving)
            val end = IconBench.apart(rest, moving.picture(direction = direction))
            // Seen from this near: a fifth of a dp is half a pixel on a phone.
            if (start > 0.2f || end > 0.2f) jumps += "${name(icon)} $direction: $start at the start, $end at the end"
        }
        assertTrue(jumps.joinToString("\n"), jumps.isEmpty())
    }

    @Test
    fun `half way it looks different, and is still seen`() {
        for (icon in IconMoves.icons) {
            if (!IconMoves.of(icon)!!.movesByTap) continue
            // Its own movement needs the songs to arrive.
            if (icon == R.drawable.symbol_downloading_24 || icon == R.drawable.symbol_download_done_24) continue
            val rest = bench.still(icon)
            val moving = bench.Moving(icon)
            moving.tap()
            var most = 0f
            while (moving.motion.isMoving) {
                val now = moving.picture()
                most = maxOf(most, IconBench.apart(rest, now))
                assertTrue("${name(icon)} is gone at ${moving.motion.now}", IconBench.ink(now) > 0.03f)
                moving.wait(0.05f)
            }
            // The tip of the arrow goes down by less than one, as drawn.
            assertTrue("${name(icon)} moves by $most dp", most > if (icon == R.drawable.player_arrow_down_24) 0.7f else 0.8f)
        }
    }

    /** From one frame to the next, also when it is tapped again in the middle. */
    @Test
    fun `a second tap goes on from where it is`() {
        for (icon in IconMoves.icons) for (second in listOf(0.06f, 0.15f, 0.31f)) {
            val moving = bench.Moving(icon)
            moving.tap()
            moving.wait(second)
            val before = moving.picture()
            moving.tap()
            assertEquals("${name(icon)}, tapped again after $second s", 0f, IconBench.apart(before, moving.picture()), 0.11f)
        }
    }

    @Test
    fun `"Play" on a list has nothing to turn into and asks for no frame`() {
        val moving = bench.Moving(R.drawable.player_play_24)
        moving.tap()
        assertTrue(!moving.motion.isMoving)
    }

    // ---- Icons that become another one

    private val changes = listOf(
        R.drawable.player_favorite_24 to R.drawable.player_favorite_filled_24,
        R.drawable.player_play_24 to R.drawable.player_pause_24,
        R.drawable.symbol_repeat_24 to R.drawable.symbol_repeat_one_24,
        R.drawable.symbol_download_24 to R.drawable.symbol_downloading_24,
        R.drawable.symbol_download_24 to R.drawable.symbol_download_done_24,
    ).flatMap { listOf(it, it.second to it.first) }

    @Test
    fun `asked for by a tap it turns into the other one on its way`() {
        for ((from, to) in changes) {
            val moving = bench.Moving(from)
            moving.tap()
            moving.wait(0.03f)
            val before = moving.picture()
            moving.show(to)
            assertEquals("${name(from)} to ${name(to)} begins", 0f, IconBench.apart(before, moving.picture()), 0.11f)
            moving.wait(moving.seconds - 0.012f)
            val end = IconBench.apart(bench.still(to), moving.picture())
            assertTrue("${name(from)} to ${name(to)} ends $end dp off", end <= 0.2f)
            moving.wait(1f)
            assertTrue(moving.picture().sameAs(bench.still(to)))
        }
    }

    @Test
    fun `changed by someone else it is simply there`() {
        for ((from, to) in changes) {
            val moving = bench.Moving(from)
            moving.show(to)
            assertTrue(!moving.motion.isMoving)
            assertTrue(name(to), moving.picture().sameAs(bench.still(to)))
        }
    }

    @Test
    fun `with animations removed it only changes`() {
        for ((from, to) in changes) {
            val moving = bench.Moving(from, reduceMotion = true)
            moving.tap()
            assertTrue(!moving.motion.isMoving)
            moving.show(to)
            assertTrue(moving.picture().sameAs(bench.still(to)))
        }
    }

    @Test
    fun `the tick is drawn when the songs are there, if the download was started here`() {
        val here = bench.Moving(R.drawable.symbol_download_24)
        here.tap()
        here.show(R.drawable.symbol_downloading_24)
        here.wait(2f)
        assertTrue(here.picture().sameAs(bench.still(R.drawable.symbol_downloading_24)))
        here.show(R.drawable.symbol_download_done_24)
        assertTrue("it is drawn", here.motion.isMoving)
        here.wait(2f)
        assertTrue(here.picture().sameAs(bench.still(R.drawable.symbol_download_done_24)))

        val elsewhere = bench.Moving(R.drawable.symbol_downloading_24)
        elsewhere.show(R.drawable.symbol_download_done_24)
        assertTrue(!elsewhere.motion.isMoving)
    }

    /**
     * All of them next to each other in time, to be looked at beside the film: `build/outputs/roborazzi/icons/`.
     */
    @Test
    fun `a sheet of all movements`() {
        val times = listOf(0f, 0.04f, 0.08f, 0.12f, 0.16f, 0.2f, 0.26f, 0.32f, 0.4f, 0.5f, 0.6f, 0.75f, 0.9f, 1.2f)
        val rows: List<Pair<Int, Int>> = listOf(
            R.drawable.symbol_shuffle_24, R.drawable.symbol_repeat_24, R.drawable.symbol_bedtime_24,
        ).map { it to it } + listOf(
            R.drawable.symbol_repeat_24 to R.drawable.symbol_repeat_one_24,
            R.drawable.player_favorite_24 to R.drawable.player_favorite_filled_24,
            R.drawable.player_play_24 to R.drawable.player_pause_24,
        ) + listOf(
            R.drawable.player_skip_next_24, R.drawable.player_skip_previous_24, R.drawable.player_lyrics_24, R.drawable.player_queue_music_24,
            R.drawable.player_tune_24, R.drawable.player_speaker_24,
        ).map { it to it } + listOf(
            R.drawable.symbol_download_24 to R.drawable.symbol_downloading_24,
            R.drawable.symbol_download_24 to R.drawable.symbol_download_done_24,
        ) + listOf(
            R.drawable.symbol_playlist_add_24, R.drawable.symbol_add_24, R.drawable.symbol_home_24, R.drawable.symbol_home_filled_24,
            R.drawable.symbol_library_music_24, R.drawable.symbol_library_music_filled_24, R.drawable.symbol_search_24, R.drawable.symbol_settings_24,
        ).map { it to it }
        val side = 96
        val cell = 112
        val sheet = Bitmap.createBitmap(cell * times.size, cell * rows.size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply { drawColor(0xFFFFFFFF.toInt()) }
        rows.forEachIndexed { row, (from, to) ->
            times.forEachIndexed { column, time ->
                val moving = bench.Moving(from)
                moving.tap()
                if (to != from) moving.show(to)
                moving.wait(time)
                canvas.drawBitmap(moving.picture(side), cell * column + 8f, cell * row + 8f, Paint())
            }
        }
        val file = File("build/outputs/roborazzi/icons/all-icons.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
