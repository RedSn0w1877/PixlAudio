package com.theveloper.pixelplay.presentation.lyrics.render

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.presentation.lyrics.KaraokeAlignment
import com.theveloper.pixelplay.presentation.lyrics.KaraokeLyricsAppearance
import com.theveloper.pixelplay.presentation.lyrics.KaraokeLyricsView
import com.theveloper.pixelplay.presentation.lyrics.LongSource
import com.theveloper.pixelplay.presentation.lyrics.LyricsClock
import com.theveloper.pixelplay.presentation.lyrics.LyricsEngine
import com.theveloper.pixelplay.presentation.lyrics.LyricsFontCoverage
import com.theveloper.pixelplay.presentation.lyrics.model.PreparedLyricsBuilder
import com.theveloper.pixelplay.ui.theme.LyricsDisplayFamily
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the karaoke lyrics (the real [KaraokeLyricsView]: fonts, alignment, word fill, emphasis,
 * blur, edge fade) on the JVM with Robolectric's native graphics and writes one PNG per case to
 * `app/build/outputs/roborazzi/lyrics/` (uploaded by CI as the `lyrics-render-shots` artifact).
 * Nothing is compared: the pictures are for looking at (the lyrics look audit, handoff
 * 2026-12-03-lyrics-look.md). The songs and frozen times are the iOS screenshot tests' own
 * (`LyricsScreenshotTests`, `LyricsDemoContent.swift`), so both apps can be put side by side.
 *
 * The view sits under stand-ins for the lyrics screen's chrome at the sheet's real insets
 * (status bar + header 24 + 78 dp, 48 dp top fade; controls 190 dp, 96 dp bottom fade), over a
 * dark gradient in place of the artwork.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h1000dp-xhdpi")
class LyricsRenderShotsTest(private val shot: Shot) {

    class Shot(
        val name: String,
        val lyrics: () -> Lyrics,
        val atMs: Long,
        val widthDp: Int = 411,
        val heightDp: Int = 891,
        val alignment: KaraokeAlignment = KaraokeAlignment.START,
        val textScale: Float = 1f,
    ) {
        override fun toString() = name
    }

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun render() {
        val lyrics = shot.lyrics()
        val prepared = PreparedLyricsBuilder.build(lyrics)!!
        // LyricsSheet's per-song decision: the lyrics face only when it covers the whole song.
        val family = if (LyricsFontCoverage.isCovered(lyrics)) LyricsDisplayFamily else null
        val clock = LyricsClock(positionProvider = LongSource { shot.atMs })
        val engine = LyricsEngine(clock)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val density = LocalDensity.current
            val bottomChromePx = remember(density) { with(density) { BOTTOM_CHROME.toPx() } }
            Box(
                Modifier
                    .requiredSize(shot.widthDp.dp, shot.heightDp.dp)
                    .background(Brush.verticalGradient(listOf(Color(0xFF2B1A3D), Color(0xFF0E1B2E), Color(0xFF101010))))
                    .testTag("shot"),
            ) {
                KaraokeLyricsView(
                    prepared = prepared,
                    clock = clock,
                    engine = engine,
                    isPlaying = false,
                    onSeekLine = {},
                    songKey = shot.name,
                    appearance = KaraokeLyricsAppearance(
                        fontFamily = family,
                        textScale = shot.textScale,
                        alignment = shot.alignment,
                    ),
                    topInset = TOP_CHROME,
                    topFadeLength = 48.dp,
                    bottomInsetPx = { bottomChromePx },
                    bottomFadeLength = 96.dp,
                    modifier = Modifier.fillMaxSize(),
                )
                // Chrome stand-ins: the header and the control cluster (translucent, so text under them shows).
                Box(Modifier.fillMaxWidth().height(TOP_CHROME).background(Color.White.copy(alpha = 0.08f)))
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(BOTTOM_CHROME)
                        .background(Color.White.copy(alpha = 0.08f)),
                )
            }
        }
        // The first-show cascade and every spring settle well within this.
        repeat(5) { compose.mainClock.advanceTimeBy(1_000) }
        compose.onNodeWithTag("shot").captureRoboImage("build/outputs/roborazzi/lyrics/${shot.name}.png")
    }

    companion object {
        private val TOP_CHROME = 24.dp + 78.dp
        private val BOTTOM_CHROME = 190.dp

        private const val SMALL = 360
        private const val LARGE = 440

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun shots(): List<Array<Any>> = listOf(
            // The iOS demo songs, at the iOS screenshot times.
            Shot("words-mid", { LyricsDemoContent.words }, LyricsDemoContent.MID_LINE_MS),
            Shot("words-mid-small", { LyricsDemoContent.words }, LyricsDemoContent.MID_LINE_MS, widthDp = SMALL, heightDp = 780),
            Shot("words-emphasis", { LyricsDemoContent.words }, LyricsDemoContent.EMPHASIS_PEAK_MS),
            Shot("words-interlude", { LyricsDemoContent.words }, LyricsDemoContent.INTERLUDE_MS),
            Shot("words-mid-center", { LyricsDemoContent.words }, LyricsDemoContent.MID_LINE_MS, alignment = KaraokeAlignment.CENTER),
            Shot("words-mid-end", { LyricsDemoContent.words }, LyricsDemoContent.MID_LINE_MS, alignment = KaraokeAlignment.END),
            Shot("lines-mid", { LyricsDemoContent.lines }, LyricsDemoContent.MID_LINE_MS),
            Shot("duet-mid", { LyricsDemoContent.duet }, LyricsDemoContent.MID_LINE_MS),
            Shot("duet-mid-small", { LyricsDemoContent.duet }, LyricsDemoContent.MID_LINE_MS, widthDp = SMALL, heightDp = 780),
            Shot("duet-echo", { LyricsDemoContent.duet }, 39_000L),
            Shot("duet-emphasis", { LyricsDemoContent.duet }, LyricsDemoContent.EMPHASIS_PEAK_MS),
            Shot("duet-emphasis-small", { LyricsDemoContent.duet }, LyricsDemoContent.EMPHASIS_PEAK_MS, widthDp = SMALL, heightDp = 780),
            Shot("duet-interlude", { LyricsDemoContent.duet }, LyricsDemoContent.INTERLUDE_MS),
            // Long lines and words, accents (the lyrics face).
            Shot("stress-long-line", { LyricsDemoContent.stress }, LyricsDemoContent.STRESS_LONG_LINE_MS),
            Shot("stress-long-line-small", { LyricsDemoContent.stress }, LyricsDemoContent.STRESS_LONG_LINE_MS, widthDp = SMALL, heightDp = 780),
            Shot("stress-long-line-large", { LyricsDemoContent.stress }, LyricsDemoContent.STRESS_LONG_LINE_MS, widthDp = LARGE, heightDp = 956),
            Shot("stress-long-line-center", { LyricsDemoContent.stress }, LyricsDemoContent.STRESS_LONG_LINE_MS, alignment = KaraokeAlignment.CENTER),
            Shot("stress-long-word", { LyricsDemoContent.stress }, LyricsDemoContent.STRESS_LONG_WORD_MS),
            Shot("stress-long-word-small", { LyricsDemoContent.stress }, LyricsDemoContent.STRESS_LONG_WORD_MS, widthDp = SMALL, heightDp = 780),
            Shot("stress-place-name", { LyricsDemoContent.stress }, LyricsDemoContent.STRESS_PLACE_NAME_MS),
            Shot("stress-vietnamese", { LyricsDemoContent.stress }, LyricsDemoContent.STRESS_VIETNAMESE_MS),
            Shot("stress-caps", { LyricsDemoContent.stress }, LyricsDemoContent.STRESS_CAPS_MS),
            Shot("stress-emphasis", { LyricsDemoContent.stress }, LyricsDemoContent.STRESS_EMPHASIS_MS),
            Shot("stress-emphasis-end", { LyricsDemoContent.stress }, LyricsDemoContent.STRESS_EMPHASIS_MS, alignment = KaraokeAlignment.END),
            Shot("stress-long-line-big-text", { LyricsDemoContent.stress }, LyricsDemoContent.STRESS_LONG_LINE_MS, textScale = 1.3f),
            // CJK, Arabic, Cyrillic (system font for the whole song).
            Shot("scripts-japanese", { LyricsDemoContent.scripts }, LyricsDemoContent.SCRIPTS_JAPANESE_MS),
            Shot("scripts-korean", { LyricsDemoContent.scripts }, LyricsDemoContent.SCRIPTS_KOREAN_MS),
            Shot("scripts-arabic", { LyricsDemoContent.scripts }, LyricsDemoContent.SCRIPTS_ARABIC_MS),
            Shot("scripts-chinese", { LyricsDemoContent.scripts }, LyricsDemoContent.SCRIPTS_CHINESE_MS),
            Shot("scripts-chinese-small", { LyricsDemoContent.scripts }, LyricsDemoContent.SCRIPTS_CHINESE_MS, widthDp = SMALL, heightDp = 780),
            Shot("scripts-emphasis", { LyricsDemoContent.scripts }, LyricsDemoContent.SCRIPTS_EMPHASIS_MS),
        ).map { arrayOf<Any>(it) }
    }
}
