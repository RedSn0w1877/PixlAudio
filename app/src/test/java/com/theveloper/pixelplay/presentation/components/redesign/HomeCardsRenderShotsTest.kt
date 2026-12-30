package com.theveloper.pixelplay.presentation.components.redesign

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Home's two entry cards: no shape may lie under a line of text, at any width or text size. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h700dp-xxhdpi")
class HomeCardsRenderShotsTest {

    @get:Rule
    val compose = createComposeRule()

    @Composable
    private fun Cards() {
        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            HomeYourMixHero(onOpen = {}, onPlay = {})
            HomeYourMixHero(onOpen = {}, onPlay = null)
            HomeEndlessEntry(onClick = {}, onLongClick = {})
        }
    }

    @Test
    fun dark() = RedesignShots.shoot(compose, "home-cards-dark", dark = true) { Cards() }

    @Test
    fun light() = RedesignShots.shoot(compose, "home-cards-light", dark = false) { Cards() }

    @Test
    fun smallPhoneBigText() = RedesignShots.shoot(compose, "home-cards-w320-font150-dark", dark = true, width = 320.dp, fontScale = 1.5f) { Cards() }
}
