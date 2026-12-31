package com.theveloper.pixelplay.presentation.lyrics.render

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.presentation.lyrics.KaraokeLyricsAppearance
import com.theveloper.pixelplay.presentation.lyrics.KaraokeLyricsView
import com.theveloper.pixelplay.presentation.lyrics.LongSource
import com.theveloper.pixelplay.presentation.lyrics.LyricsClock
import com.theveloper.pixelplay.presentation.lyrics.LyricsEngine
import com.theveloper.pixelplay.presentation.lyrics.model.PreparedLyricsBuilder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The real [KaraokeLyricsView] at the moments of the two films about the light
 * (`app/build/outputs/roborazzi/lyrics-light/`). Nothing is compared here: the pictures are for looking at,
 * next to the films. The numbers are checked in `LineLightTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h1000dp-xhdpi")
class LyricsLightShotsTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun flow() = shoot("flow", LyricsLightSongs.flow, LyricsLightSongs.FLOW_MOMENTS)

    @Test
    fun pump() = shoot("pump", LyricsLightSongs.pump, LyricsLightSongs.PUMP_MOMENTS)

    @Test
    fun special() = shoot(
        "special", LyricsLightSongs.special, longArrayOf(1_300, 1_900, 2_600, 3_600, 5_400, 6_500, 9_400, 10_300, 11_500, 13_400, 14_400),
        appearance = KaraokeLyricsAppearance(fontFamily = null),
    )

    @Test
    fun highContrast() = shoot(
        "contrast", LyricsLightSongs.flow, longArrayOf(1_500, 3_800), appearance = KaraokeLyricsAppearance(highContrast = true),
    )

    /** Over a bright cover the lyrics are blended normally and stand on a lighter ground. */
    @Test
    fun brightCoverFlow() = shoot("bright-flow", LyricsLightSongs.flow, longArrayOf(1_500, 3_800), BrightArt, BrightGround)

    @Test
    fun brightCoverPump() = shoot("bright-pump", LyricsLightSongs.pump, longArrayOf(2_100, 4_500), BrightArt, BrightGround)

    private fun shoot(
        name: String,
        lyrics: Lyrics,
        momentsMs: LongArray,
        appearance: KaraokeLyricsAppearance = KaraokeLyricsAppearance(),
        ground: Color = Color(0xFF0F2038),
    ) {
        var position = momentsMs[0]
        val prepared = PreparedLyricsBuilder.build(lyrics)!!
        val clock = LyricsClock(positionProvider = LongSource { position })
        val engine = LyricsEngine(clock)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Box(Modifier.requiredSize(411.dp, 480.dp).background(ground).testTag("shot")) {
                KaraokeLyricsView(
                    prepared = prepared,
                    clock = clock,
                    engine = engine,
                    isPlaying = false,
                    onSeekLine = {},
                    songKey = name,
                    appearance = appearance,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        repeat(4) { compose.mainClock.advanceTimeBy(1_000) }
        for (ms in momentsMs) {
            position = ms
            repeat(3) { compose.mainClock.advanceTimeBy(1_000) }
            compose.onNodeWithTag("shot").captureRoboImage("build/outputs/roborazzi/lyrics-light/$name-$ms.png")
        }
    }

    private companion object {
        val BrightArt = KaraokeLyricsAppearance(brightArt = true)
        val BrightGround = Color(0xFF8A6A5A)
    }
}
