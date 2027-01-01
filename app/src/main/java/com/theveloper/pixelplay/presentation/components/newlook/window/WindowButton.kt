package com.theveloper.pixelplay.presentation.components.newlook.window

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.unit.toSize
import com.theveloper.pixelplay.presentation.components.newlook.icons.IconMotion
import kotlin.math.min

/** Which window a button leads to, so that TalkBack finds its way back to it. */
internal val WindowOfButton = SemanticsPropertyKey<ButtonWindow>("WindowOfButton")

/**
 * The button of [window]: the window starts with its place, its [shape] and its [color], and with a picture
 * of its content, and the button is empty until it is back. Put it last, so that the content alone is in the
 * picture; whoever draws the button's own fill leaves it out while [ButtonWindow.isAway], or uses [emptyWhileAway].
 *
 * Nothing in here is measured or drawn for a window that does not move.
 *
 * @param color read while drawing. One that shines through does so again when the window is back.
 * @param icon moves once more when the window has fallen back.
 */
internal fun Modifier.opensWindow(window: ButtonWindow?, color: () -> Color, shape: () -> Shape, icon: IconMotion? = null): Modifier =
    if (window == null) this else this then WindowButtonElement(window, color, shape, icon)

/**
 * Nothing of the button is seen while its window is away: neither its fill nor the ripple of the tap that
 * opened it, which would stand out past the window's rounder corner. Put it outside of both. What is in the
 * button goes on being drawn into the picture the window carries.
 */
internal fun Modifier.emptyWhileAway(window: ButtonWindow?): Modifier =
    if (window == null) this else drawWithContent {
        if (window.isAway) clipRect(right = 0f, bottom = 0f) { this@drawWithContent.drawContent() } else drawContent()
    }

private data class WindowButtonElement(
    val window: ButtonWindow,
    val color: () -> Color,
    val shape: () -> Shape,
    val icon: IconMotion?,
) : ModifierNodeElement<WindowButton>() {
    override fun create() = WindowButton(window, color, shape, icon)

    override fun update(node: WindowButton) = node.update(window, color, shape, icon)

    override fun InspectorInfo.inspectableProperties() {
        name = "opensWindow"
    }
}

internal class WindowButton(
    private var window: ButtonWindow,
    private var color: () -> Color,
    private var shape: () -> Shape,
    private var icon: IconMotion?,
) : Modifier.Node(), LayoutAwareModifierNode, DrawModifierNode, SemanticsModifierNode {
    private var place: LayoutCoordinates? = null

    /** What is on the button: icon and word. */
    var face: GraphicsLayer? = null
        private set

    val container: Color get() = color()

    fun update(window: ButtonWindow, color: () -> Color, shape: () -> Shape, icon: IconMotion?) {
        if (this.window !== window) {
            this.window.buttonLeft(this)
            this.window = window
            window.button = this
        }
        this.color = color
        this.shape = shape
        this.icon = icon
    }

    override fun onAttach() {
        window.button = this
    }

    override fun onDetach() {
        window.buttonLeft(this)
        face?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        face = null
        place = null
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        place = coordinates
        // Two of them can lead to the same window, one page after the other: the last one on screen counts.
        if (window.button == null) window.button = this
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        this[WindowOfButton] = window
    }

    override fun ContentDrawScope.draw() {
        val layer = face ?: requireGraphicsContext().createGraphicsLayer().also { face = it }
        layer.record { this@draw.drawContent() }
        if (!window.isAway) drawLayer(layer)
    }

    fun land() {
        icon?.again()
    }

    /**
     * Where it is and which shape it has, in px of [area]; null when it is not on the screen. A button in
     * [behind] is looked for in there, because that gets smaller while the page is open, and is back at full
     * size when the page is back.
     */
    fun shapeIn(area: LayoutCoordinates, behind: LayoutCoordinates?): RoundRect? {
        val own = place?.takeIf { it.isAttached && area.isAttached } ?: return null
        val seen = own.boundsInWindow()
        val size = own.size.toSize()
        if (seen.width * seen.height < size.width * size.height * MOSTLY_SEEN || size.isEmpty()) return null
        val stands = behind?.takeIf { it.isAttached }
        val at = if (stands == null) {
            area.localBoundingBoxOf(own, clipBounds = false).topLeft
        } else {
            val around = stands.parentLayoutCoordinates
            stands.localBoundingBoxOf(own, clipBounds = false).topLeft +
                if (around == null) Offset.Zero else area.localPositionOf(around, Offset.Zero)
        }
        val rect = size.toRect().translate(at)
        return when (val outline = shape().createOutline(size, requireLayoutDirection(), requireDensity())) {
            is Outline.Rounded -> outline.roundRect.run {
                RoundRect(rect, topLeftCornerRadius, topRightCornerRadius, bottomRightCornerRadius, bottomLeftCornerRadius)
            }
            is Outline.Rectangle -> RoundRect(rect)
            is Outline.Generic -> RoundRect(rect, CornerRadius(min(size.width, size.height) / 2f))
        }
    }

    private companion object {
        /** Less of it on the screen, and the window would run to somewhere outside. */
        const val MOSTLY_SEEN = 0.5f
    }
}
