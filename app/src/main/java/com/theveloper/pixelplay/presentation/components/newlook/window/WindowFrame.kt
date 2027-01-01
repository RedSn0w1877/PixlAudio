package com.theveloper.pixelplay.presentation.components.newlook.window

import android.os.Build
import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMath.mix
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.min
import kotlin.math.roundToInt

/** Lays out the page of a window in the area it moves in, and says where that is: [ButtonWindow.page]. */
internal fun interface WindowPlace {
    fun MeasureScope.measure(page: Measurable, area: Constraints): MeasureResult
}

/** All of the area. */
private fun wholeArea(window: ButtonWindow) = WindowPlace { page, area ->
    val placeable = page.measure(Constraints.fixed(area.maxWidth, area.maxHeight))
    layout(area.maxWidth, area.maxHeight) {
        window.page = Rect(0f, 0f, area.maxWidth.toFloat(), area.maxHeight.toFloat())
        placeable.place(0, 0)
    }
}

/**
 * The window itself. The page in it is composed and laid out once, at its full size, and stands still; what
 * moves is the outline that lets it be seen, and that is a property of one layer. Over the page lies the
 * button's colour, which gets thinner, and what was written on the button.
 *
 * @param name what TalkBack calls a menu or a sheet. A page inside the player has none: the player is one big
 *   button for TalkBack, and a name in there would be read with it.
 * @param onDismiss back, or a tap beside it or while it opens. It has to lead to [ButtonWindow.close].
 * @param place how the page is laid out. Null = it fills the area.
 * @param container fills the window under a page that does not do so itself.
 * @param shiftedBy how far a finger has pulled the whole window down, in px. Its button does not move with it.
 * @param scrim lies over everything beside the window.
 * @param takesBack whether the back gesture is for this window right now.
 */
@Composable
internal fun WindowFrame(
    window: ButtonWindow,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    name: String? = null,
    place: WindowPlace? = null,
    container: (() -> Color)? = null,
    shiftedBy: (() -> Float)? = null,
    scrim: Color = Color.Transparent,
    closeName: String? = null,
    takesBack: Boolean = true,
    page: @Composable () -> Unit,
) {
    val dismiss by rememberUpdatedState(onDismiss)
    WindowBack(window, takesBack, onBack = { dismiss() })
    WindowTalkBack(window)
    DisposableEffect(window) { onDispose { window.area = null } }
    val policy = remember(window, place) {
        val laidOut = place ?: wholeArea(window)
        MeasurePolicy { (only), constraints -> with(laidOut) { measure(only, constraints) } }
    }
    Box(modifier.fillMaxSize().onPlaced { window.area = it }) {
        if (scrim.alpha > 0f) Spacer(Modifier.fillMaxSize().graphicsLayer { alpha = if (window.isSeen) window.motion.share else 0f }.drawBehind { drawRect(scrim) })
        if (window.isOpen) Beside(closeName) { dismiss() }
        Box(
            Modifier
                .fillMaxSize()
                .then(if (shiftedBy == null) Modifier else Modifier.offset { IntOffset(0, shiftedBy().roundToInt().coerceAtLeast(0)) })
                .graphicsLayer {
                    clip = true
                    if (!window.isSeen) {
                        // Cut down to nothing, so that it takes no touches either.
                        alpha = 0f
                        shape = Nothing
                        return@graphicsLayer
                    }
                    val motion = window.motion
                    alpha = motion.alpha
                    shape = CutOut(window.outline(density))
                    if (!window.fills) {
                        shadowElevation = Shadow.toPx() * min(1f, motion.part * 2f)
                        spotShadowColor = ShadowColor
                        ambientShadowColor = ShadowColor
                    }
                }
                .turnsRound(window) { dismiss() }
                .drawBehind { if (container != null) drawRect(container()) }
        ) {
            Layout(
                content = { Box(Modifier.semantics { this[PageOfWindow] = window; isTraversalGroup = true; if (name != null) paneTitle = name }) { page() } },
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val motion = window.motion
                    if (motion.page <= 0f) {
                        alpha = 0f
                        return@graphicsLayer
                    }
                    val rise = if (window.kind == WindowKind.PAGE) WindowMath.PAGE_RISE else WindowMath.CARD_RISE
                    translationY = rise * density * (1f - motion.high).coerceAtLeast(0f) + motion.pulled
                    translationX = WindowMath.BACK_SHIFT * density * motion.side * motion.back
                    val gets = 1f - WindowMath.BACK_SHRINK * motion.backOfPage
                    scaleX = gets
                    scaleY = gets
                    val at = window.page
                    if (!size.isEmpty()) {
                        val y = if (window.kind == WindowKind.SHEET) size.height else at.center.y
                        transformOrigin = TransformOrigin(at.center.x / size.width, y / size.height)
                    }
                },
                measurePolicy = policy,
            )
            // In a layer of its own: it changes with every frame, and the page under it does not.
            Spacer(Modifier.fillMaxSize().graphicsLayer { }.drawBehind { drawButton(window) })
        }
    }
}

private val Shadow = 12.dp
private val ShadowColor = Color.Black.copy(alpha = 0.6f)

/** The button's colour, over the page until that is seen, and its icon and word where they are on the button. */
private fun DrawScope.drawButton(window: ButtonWindow) {
    val motion = window.motion
    val page = motion.page
    val face = motion.face
    if (page >= 1f && face <= 0f) return
    val button = window.button
    val color = button?.container ?: window.color
    window.color = color
    val strength = if (page > 0f) 1f - page else mix(color.alpha, 1f, motion.solid)
    if (strength > 0f) drawRect(color.copy(alpha = strength.coerceIn(0f, 1f)))
    val picture = button?.face
    if (picture == null || picture.isReleased || face <= 0f) return
    val at = window.from
    drawIntoCanvas { canvas ->
        canvas.saveLayer(Rect(at.left, at.top, at.right, at.bottom), Paint().apply { alpha = face.coerceIn(0f, 1f) })
        translate(at.left, at.top) { drawLayer(picture) }
        canvas.restore()
    }
}

/** One frame's outline. A new object with every frame, or the layer would not know that it has changed. */
private class CutOut(private val edge: RoundRect) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        if (edge.topLeftCornerRadius.x < 0.5f && edge.bottomRightCornerRadius.x < 0.5f) Outline.Rectangle(Rect(edge.left, edge.top, edge.right, edge.bottom))
        else Outline.Rounded(edge)
}

private val Nothing: Shape = CutOut(RoundRect(Rect.Zero))

/**
 * Everything beside the window: a tap there closes it, and nothing of it reaches what is behind. Only while it
 * is open: a window on its way back leaves the app to the finger at once.
 */
@Composable
private fun Beside(closeName: String?, onDismiss: () -> Unit) {
    val dismiss by rememberUpdatedState(onDismiss)
    Spacer(
        Modifier
            .fillMaxSize()
            .then(
                if (closeName == null) Modifier else Modifier.semantics {
                    contentDescription = closeName
                    onClick {
                        dismiss()
                        true
                    }
                }
            )
            .pointerInput(Unit) { detectTapGestures { dismiss() } }
    )
}

/** Until it has arrived a tap on the window turns it round, and its page hears nothing of it. */
private fun Modifier.turnsRound(window: ButtonWindow, onDismiss: () -> Unit): Modifier = pointerInput(window) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (window.isReady) return@awaitEachGesture
        down.consume()
        val up = waitForUpOrCancellation(PointerEventPass.Initial) ?: return@awaitEachGesture
        up.consume()
        if (window.isOpen) onDismiss() else window.open()
    }
}

/** The page follows a back gesture and then falls into its button. Before Android 14 there is only the press. */
@Composable
private fun WindowBack(window: ButtonWindow, enabled: Boolean, onBack: () -> Unit) {
    val takes = enabled && window.isOpen
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        BackHandler(takes, onBack)
        return
    }
    PredictiveBackHandler(takes) { events ->
        try {
            events.collect { window.follow(it.progress, if (it.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f) }
            onBack()
        } catch (_: CancellationException) {
            window.letGo()
        }
    }
}
