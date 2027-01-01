package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Whether the page something stands on can be seen: not while the open player covers it, and not while
 * it only waits beside the one that is shown. What moves without end rests until then.
 */
internal val LocalPageSeen = staticCompositionLocalOf<State<Boolean>> {
    object : State<Boolean> {
        override val value = true
    }
}
