package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowKind
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowsOver
import com.theveloper.pixelplay.presentation.components.newlook.window.rememberButtonWindow

/** What the player's buttons become. */
@Stable
internal class PlayerWindows(
    val lyrics: ButtonWindow,
    val queue: ButtonWindow,
    val sound: ButtonWindow,
    val output: ButtonWindow,
    val menu: ButtonWindow,
) {
    /** The two that cover the player. */
    val over = WindowsOver(lyrics, queue)
}

@Composable
internal fun rememberPlayerWindows(): PlayerWindows {
    val lyrics = rememberButtonWindow(WindowKind.PAGE)
    val queue = rememberButtonWindow(WindowKind.PAGE)
    val sound = rememberButtonWindow(WindowKind.SHEET)
    val output = rememberButtonWindow(WindowKind.SHEET)
    val menu = rememberButtonWindow(WindowKind.CARD)
    return remember(lyrics, queue, sound, output, menu) { PlayerWindows(lyrics, queue, sound, output, menu) }
}
