package com.theveloper.pixelplay.presentation.components.scoped

import android.app.Application
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.data.preferences.FullPlayerLoadingTweaks
import com.theveloper.pixelplay.presentation.components.MiniPlayerBottomSpacer
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.components.NavPillSideMargin
import com.theveloper.pixelplay.presentation.components.UnifiedPlayerMiniAndFullLayers
import com.theveloper.pixelplay.presentation.components.newlook.BarsPage
import com.theveloper.pixelplay.presentation.components.newlook.BarsStage
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.player.newlook.BORDERLINE
import com.theveloper.pixelplay.presentation.components.player.newlook.PageScheme
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageStage
import com.theveloper.pixelplay.presentation.components.player.newlook.Songs
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberPlayerWindows
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.components.resolveNavBarOccupiedHeight
import com.theveloper.pixelplay.presentation.viewmodel.PlayerSheetState
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.StablePlayerState
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The way from the mini player to the player, step by step: the card with the real measures and layers of
 * the sheet, over a page whose colours are not the song's. The player's page is the one of
 * [PlayerPageStage], faded in as the sheet does it.
 *
 * The PNGs land in `app/build/outputs/roborazzi/new-bars/`; they are looked at, not compared.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class MiniToPlayerRenderShotsTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()
    private val song = Songs[BORDERLINE]
    private val player = mockk<PlayerViewModel>(relaxed = true)
    private val expansion = Animatable(0f)
    private val y = Animatable(0f)
    private var collapsedY = 0f
    private var card = IntSize.Zero to 0f

    @Before
    fun prepare() {
        covers.install()
        every { player.spotifyConnect.playingOnName } returns MutableStateFlow(null)
        every { player.currentPositionForLyrics() } returns (song.duration * 0.39).toLong()
    }

    @Test fun `it opens, dark`() = opens("open-dark", dark = true)
    @Test fun `it opens, light`() = opens("open-light", dark = false)

    private fun opens(name: String, dark: Boolean) {
        compose.mainClock.autoAdvance = false
        compose.setContent { Stage(dark) }
        repeat(8) { compose.mainClock.advanceTimeBy(200) }
        assertEquals("The pill", IntSize((390 - 32) * 2, 68 * 2) to 676f * 2, card)
        for ((i, share) in listOf(0f, 0.06f, 0.15f, 0.3f, 0.5f, 0.75f, 1f).withIndex()) {
            runBlocking {
                expansion.snapTo(share)
                y.snapTo(collapsedY * (1f - share))
            }
            repeat(3) { compose.mainClock.advanceTimeByFrame() }
            compose.waitForIdle()
            compose.onNodeWithTag("sheet").captureRoboImage("build/outputs/roborazzi/new-bars/$name-${i + 1}.png")
        }
        assertEquals("Open, the whole screen", IntSize(390 * 2, 844 * 2) to 0f, card)
    }

    @Composable
    private fun Stage(dark: Boolean) = BoxWithConstraints(Modifier.fillMaxSize().testTag("sheet")) {
        BarsPage(remember { BarsStage().apply { song = null } }, dark, "https://covers.test/l-g2", covers)
        val density = LocalDensity.current
        val height = maxHeight
        collapsedY = with(density) { (height - resolveNavBarOccupiedHeight(24.dp, false) - MiniPlayerBottomSpacer - MiniPlayerHeight).toPx() }
        remember { runBlocking { y.snapTo(collapsedY) } }
        val none = remember { mutableFloatStateOf(0f) }
        val sheet = rememberSheetVisualState(
            showPlayerContentArea = true,
            collapsedStateHorizontalPadding = NavPillSideMargin,
            predictiveBackCollapseProgressState = none,
            predictiveBackSwipeEdge = null,
            currentSheetContentState = PlayerSheetState.COLLAPSED,
            playerContentExpansionFraction = expansion,
            containerHeight = height,
            currentSheetTranslationY = y,
            sheetCollapsedTargetYProvider = { collapsedY },
        )
        val shape = remember { shapeOf(sheet.overallSheetTopCornerRadiusProvider) }
        fun vivid(id: String): ColorScheme = covers.schemes(queueSong(id)).vivid!!.let { if (dark) it.dark else it.light }
        val pageColors = remember { PageColors(PageScheme(vivid("l-g2")), dark) }
        val songScheme = remember { mutableStateOf(vivid(song.id)) }
        val fields = remember { PlayerSheetFieldStates(mutableStateOf(StablePlayerState(currentSong = song, isPlaying = true, totalDuration = song.duration))) }
        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { translationY = sheet.visualSheetTranslationYProvider() }
                .playerCard(sheet.playerContentAreaHeightPxProvider, sheet.currentHorizontalPaddingStartPxProvider, sheet.currentHorizontalPaddingEndPxProvider)
                .onGloballyPositioned { card = it.size to it.positionInRoot().y }
                .clip(shape)
                .drawBehind { drawRect(playerCardColor(expansion.value, pageColors.box(), songScheme.value.primaryContainer)) }
                .playerCardPage(with(density) { height.roundToPx() }, { expansion.value }, sheet.currentHorizontalPaddingStartPxProvider, sheet.currentHorizontalPaddingEndPxProvider)
        ) {
            UnifiedPlayerMiniAndFullLayers(
                fieldStates = fields,
                barColors = pageColors,
                albumSchemeState = songScheme, targetSchemeState = songScheme, lyricsSchemeState = songScheme, lyricsTargetSchemeState = songScheme,
                coverGround = true, isCastConnecting = false, isPreparingPlayback = false,
                playerContentExpansionFraction = expansion,
                bottomSheetOpenFractionState = none,
                queuePullFractionState = none,
                fullPlayerVisualState = rememberFullPlayerVisualState(expansion, 48f),
                containerHeight = height,
                currentQueueSourceName = "", currentSheetContentState = PlayerSheetState.COLLAPSED, carouselStyle = "",
                fullPlayerLoadingTweaks = FullPlayerLoadingTweaks(),
                playerViewModel = player, currentPositionProvider = { 0L }, isFavoriteProvider = { false },
                shouldRenderFullPlayer = false,
                currentHorizontalPaddingStartPxProvider = sheet.currentHorizontalPaddingStartPxProvider,
                currentHorizontalPaddingEndPxProvider = sheet.currentHorizontalPaddingEndPxProvider,
                onShowQueueClicked = {}, onQueueDragStart = {}, onQueueDrag = {}, onQueueRelease = { _, _ -> }, onShowCastClicked = {}, onOpenEqualizer = {},
                windows = rememberPlayerWindows(),
            )
            val full = rememberFullPlayerVisualState(expansion, 48f)
            val shown = remember { derivedStateOf { expansion.value > 0.01f } }
            if (shown.value) {
                Box(Modifier.align(Alignment.TopCenter).fillMaxSize().graphicsLayer { alpha = full.contentAlpha; translationY = full.translationY }) {
                    remember { PlayerPageStage(BORDERLINE) }.Page(dark, covers::schemes)
                }
            }
        }
    }

    private fun shapeOf(radius: () -> Dp) = GenericShape { size, _ ->
        val corner = CornerRadius(radius().value * 2f)
        addRoundRect(RoundRect(Rect(0f, 0f, size.width, size.height), corner))
    }
}
