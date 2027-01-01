package com.theveloper.pixelplay.presentation.components.newlook.window

import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.flow.first

/** Marks the page of a window. */
internal val PageOfWindow = SemanticsPropertyKey<ButtonWindow>("PageOfWindow")

/**
 * TalkBack goes along: into the page when it has opened, and back to the button when it is gone. A dialog
 * of the system does this by itself, but a window here is drawn in the same view as everything else.
 */
@Composable
internal fun WindowTalkBack(window: ButtonWindow) {
    val view = LocalView.current
    SideEffect { window.onReturn = { view.post { view.talkBackTo { it.config.getOrNull(WindowOfButton) === window } } } }
    LaunchedEffect(window.isOpen) {
        if (!window.isOpen || !view.isReadOut()) return@LaunchedEffect
        snapshotFlow { window.isReady }.first { it }
        withFrameNanos { }
        view.talkBackTo { node ->
            node.isWords() && generateSequence(node) { it.parent }.any { it.config.getOrNull(PageOfWindow) === window }
        }
    }
}

private fun SemanticsNode.isWords(): Boolean =
    !config.getOrNull(SemanticsProperties.ContentDescription).isNullOrEmpty() || !config.getOrNull(SemanticsProperties.Text).isNullOrEmpty()

private fun View.isReadOut(): Boolean = context.isReadOut()

/** A screen reader is on that follows the finger. */
internal fun Context.isReadOut(): Boolean =
    getSystemService(AccessibilityManager::class.java)?.run { isEnabled && isTouchExplorationEnabled } == true

/** The first of the nodes [wanted], from the top of the screen down. */
private fun View.talkBackTo(wanted: (SemanticsNode) -> Boolean) {
    if (!isAttachedToWindow || !isReadOut()) return
    val root = (this as? RootForTest)?.semanticsOwner?.rootSemanticsNode ?: return
    var found: SemanticsNode? = null
    fun look(node: SemanticsNode) {
        if (wanted(node)) {
            val at = node.boundsInRoot
            val best = found?.boundsInRoot
            if (!at.isEmpty && (best == null || at.top < best.top || at.top == best.top && at.left < best.left)) found = node
        }
        node.children.forEach(::look)
    }
    look(root)
    found?.let { accessibilityNodeProvider?.performAction(it.id, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
}
