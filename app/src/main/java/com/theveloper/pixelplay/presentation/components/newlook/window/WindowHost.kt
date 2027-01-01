package com.theveloper.pixelplay.presentation.components.newlook.window

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * The layer over the whole app that menus and sheets are drawn in: over the menu bar, the mini player and the
 * open player, but in the same window of the system, so that a button and what it becomes never come apart.
 */
@Stable
internal class WindowLayer {
    internal class Entry(locals: CompositionLocalContext, content: @Composable () -> Unit) {
        var locals by mutableStateOf(locals)
        var content by mutableStateOf(content)
    }

    private val entries = mutableStateListOf<Entry>()

    internal fun add(entry: Entry) {
        entries += entry
    }

    internal fun remove(entry: Entry) {
        entries -= entry
    }

    @Composable
    internal fun Content() {
        for (entry in entries) key(entry) {
            CompositionLocalProvider(entry.locals) { entry.content() }
        }
    }
}

private val LocalWindowLayer = staticCompositionLocalOf<WindowLayer> { error("There is no WindowLayerHost around this") }

/** Around the whole app, once. */
@Composable
internal fun WindowLayerHost(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val layer = remember { WindowLayer() }
    Box(modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalWindowLayer provides layer, content = content)
        layer.Content()
    }
}

/** Draws [content] in the [WindowLayerHost], with everything the place it is called at provides. */
@Composable
internal fun OverTheApp(content: @Composable () -> Unit) {
    val layer = LocalWindowLayer.current
    val locals = currentCompositionLocalContext
    val entry = remember { WindowLayer.Entry(locals, content) }
    SideEffect {
        entry.locals = locals
        entry.content = content
    }
    DisposableEffect(layer, entry) {
        layer.add(entry)
        onDispose { layer.remove(entry) }
    }
}
