package com.theveloper.pixelplay.presentation.components.newlook.window

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalContext
import com.theveloper.pixelplay.ui.theme.readReduceMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * A button that becomes its page, menu or sheet, and the page that falls back into its button.
 *
 * Give it to the button ([opensWindow], or the `opens` of a button that knows it) and to what it shows
 * ([WindowFrame], [ButtonCard], [ButtonSheet]). It can be turned round at any time: what moves goes on from
 * where it is, at the speed it has. Without a button on the screen, and without animations, it fades.
 *
 * One frame loop runs while it moves, and none at rest. What it changes is read while drawing only.
 * The page is composed when the finger comes down ([prepare]) and not only when it leaves, so that a tap finds
 * it finished and the window moves with the next frame.
 */
@Stable
internal class ButtonWindow(
    val kind: WindowKind,
    private val scope: CoroutineScope,
    private val reduceMotion: () -> Boolean = { false },
) {
    val motion = WindowMotion(kind)

    /** Its page has to be there: it is open, on its way back, or about to be opened. */
    var isMade by mutableStateOf(false)
        private set

    /** Where it is heading. */
    var isOpen by mutableStateOf(false)
        private set

    /** There is something to see: not while its page is only being made. */
    var isSeen by mutableStateOf(false)
        private set

    /** It has left its button, which is empty until it is back. */
    var isAway by mutableStateOf(false)
        private set

    /** The page fills the screen: what is behind it need not be drawn. */
    val fills: Boolean by derivedStateOf { kind == WindowKind.PAGE && motion.fills }

    /** It has come so far that its page takes the touches. Before, a tap turns it round. */
    val isReady: Boolean by derivedStateOf { isOpen && motion.share >= READY }

    /** A finger has pulled the open page aside, so that what is behind it is seen again. */
    var isPulledAside: () -> Boolean = { false }

    /** Called when it is back in its button and nothing is left of it. */
    var onGone: () -> Unit = {}

    /** The same, for TalkBack: its focus goes back to the button. */
    internal var onReturn: () -> Unit = {}

    /** The button on screen right now that leads here. */
    internal var button: WindowButton? = null

    /** Its colour when it was last seen. */
    internal var color = Color.Transparent

    /** The area it moves in: the one its page is laid out in. */
    internal var area by mutableStateOf<LayoutCoordinates?>(null)

    /** Of what gets smaller behind it, if its button is in there: the button's place is asked for in here. */
    internal var behind: LayoutCoordinates? = null

    /** The button as it was when the window last left it or turned back to it, in px of [area]. */
    internal var from by mutableStateOf(RoundRect(Rect.Zero))
        private set

    /** Where the page lies in [area], and the corners it has there. */
    internal var page by mutableStateOf(Rect.Zero)
    internal var corner = 0f

    /** The outline of this frame, in px of [area]. */
    internal fun outline(density: Float): RoundRect = with(motion) {
        WindowMath.window(kind, from, this@ButtonWindow.page, corner, wide, high, square, back, side, pulled, density)
    }

    private var job: Job? = null
    private var preparing: Job? = null
    private var hasLanded = false

    fun open() {
        if (isOpen) return
        preparing?.cancel()
        isMade = true
        isOpen = true
        turn(fades = false)
    }

    /** @param fades it does not go back into its button, because the listener goes somewhere else. */
    fun close(fades: Boolean = false) {
        if (!isOpen) return
        isOpen = false
        turn(fades)
    }

    /** The finger is on the button: the page is made now, unseen, so that the tap finds it finished. */
    fun prepare() {
        if (isMade) return
        preparing?.cancel()
        preparing = scope.launch {
            // A finger that pulls the queue up from here is on its way by then, and must not wait for this.
            delay(RESTING_MS)
            isMade = true
            // Held for long, or slid off without a word: it must not go on in the dark.
            delay(PREPARED_MS)
            forget()
        }
    }

    /** It was no tap. */
    fun forget() {
        preparing?.cancel()
        if (!isOpen && job?.isActive != true) isMade = false
    }

    /** It is simply there, at full size: a finger pulls the page itself. */
    fun stand() {
        job?.cancel()
        isMade = true
        isOpen = true
        isSeen = true
        motion.stand()
    }

    /** It is simply gone. */
    fun vanish() {
        if (!isMade) return
        job?.cancel()
        isOpen = false
        gone()
    }

    /** A back gesture, 0 to 1. */
    fun follow(back: Float, side: Float) {
        if (isOpen && !reduceMotion()) motion.follow(back, side)
    }

    /** A finger pulls a sheet, [by] px further. */
    fun pull(by: Float) {
        if (isOpen) motion.pull(by)
    }

    /** The finger let go, and the window stays. */
    fun letGo() {
        motion.letGo()
        run()
    }

    /** Its button is gone, with nowhere to go back to: the rest of the way it fades. */
    internal fun buttonLeft(which: WindowButton) {
        if (button !== which) return
        button = null
        if (!isOpen && job?.isActive == true) turn(fades = true)
    }

    private fun turn(fades: Boolean) {
        hasLanded = false
        if (area == null) {
            // Not laid out yet: the way begins with the first frame after that.
            if (isOpen) run() else vanish()
            return
        }
        start(fades)
        run()
    }

    private fun start(fades: Boolean) {
        val place = if (fades || reduceMotion()) null else area?.let { button?.shapeIn(it, behind) }
        if (place != null) from = place
        isSeen = true
        isAway = place != null || isAway
        motion.turn(isOpen, fades = place == null)
    }

    private fun run() {
        if (job?.isActive == true) return
        job = scope.launch {
            if (area == null) {
                // No frames until its page is there: that can take long, under a keyboard or the lyrics' editor.
                snapshotFlow { area }.first { it != null }
                start(fades = false)
            }
            var last = 0L
            do {
                val moving = withFrameNanos { now ->
                    // The first one moves already: the tap acts at once.
                    val seconds = if (last == 0L) FIRST_FRAME else (now - last) / 1e9f
                    last = now
                    motion.advance(seconds)
                }
                if (!hasLanded && motion.closingFor >= LANDS_S) {
                    hasLanded = true
                    button?.land()
                }
            } while (moving)
            job = null
            if (!isOpen) {
                gone()
                onReturn()
            }
        }
    }

    private fun gone() {
        motion.rest()
        isAway = false
        isSeen = false
        isMade = false
        onGone()
    }

    private companion object {
        const val READY = 0.85f
        const val FIRST_FRAME = 0.008f
        const val RESTING_MS = 40L
        const val PREPARED_MS = 1_500L

        /** This long after it has turned back, the button is there again and its icon moves. */
        const val LANDS_S = 0.35f
    }
}

@Composable
internal fun rememberButtonWindow(kind: WindowKind): ButtonWindow {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    return remember(scope, context, kind) { ButtonWindow(kind, scope) { readReduceMotion(context) } }
}
