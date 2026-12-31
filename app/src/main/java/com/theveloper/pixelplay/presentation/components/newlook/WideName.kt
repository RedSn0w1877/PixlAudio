package com.theveloper.pixelplay.presentation.components.newlook

import android.content.Context
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.presentation.components.player.newlook.SetTitle
import com.theveloper.pixelplay.presentation.components.player.newlook.TitleEndFade
import com.theveloper.pixelplay.presentation.components.player.newlook.TitleSetter
import com.theveloper.pixelplay.presentation.components.player.newlook.WideTitleMath
import com.theveloper.pixelplay.presentation.components.player.newlook.fadingEnd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Keeps the last names that were set, so a page that comes back has its name in its first frame. */
private object WideNames {
    /** By the size of the letters: the user's, and smaller ones for names that would get too high. */
    private val setters = object : LinkedHashMap<Density, TitleSetter>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Density, TitleSetter>) = size > 4
    }

    @Synchronized
    private fun setter(context: Context, density: Density): TitleSetter =
        setters.getOrPut(density) { TitleSetter(context, density, createFontFamilyResolver(context)) }

    /** The name if it is set already. */
    fun peek(context: Context, density: Density, name: String, width: Int, room: Int): SetTitle? =
        fitted(context, density, room) { it.peek(name, width) }

    /** Takes a few milliseconds. */
    fun make(context: Context, density: Density, name: String, width: Int, room: Int): SetTitle =
        fitted(context, density, room) { it.title(name, width) }!!

    private fun fitted(context: Context, density: Density, room: Int, set: (TitleSetter) -> SetTitle?): SetTitle? {
        val whole = set(setter(context, density)) ?: return null
        if (whole.height <= room || room <= 0) return whole
        // The same height for every line: with smaller letters one that had to be narrow gets its full height back.
        val letters = (room / whole.lines.size).toFloat()
        return set(setter(context, Density(density.density, letters / density.density / WideTitleMath.SIZE_SP)))
    }
}

/**
 * The name of an album or a playlist, set like the title in the player: one height for all names, and as
 * wide as [widthPx]; two lines when it is long. Finding the letters' width takes a few milliseconds, so
 * it is done off the main thread: null until then.
 *
 * @param roomPx how high it may get. With large system text on a low window it gets smaller letters.
 */
@Composable
internal fun rememberWideName(name: String, widthPx: Int, roomPx: Int): SetTitle? {
    val context = LocalContext.current.applicationContext
    val density = LocalDensity.current
    var made by remember(context, density, name, widthPx, roomPx) { mutableStateOf(WideNames.peek(context, density, name, widthPx, roomPx)) }
    if (made == null && name.isNotBlank() && widthPx > 0) {
        LaunchedEffect(context, density, name, widthPx, roomPx) {
            made = withContext(Dispatchers.Default) { WideNames.make(context, density, name, widthPx, roomPx) }
        }
    }
    return made
}

/** Draws what [rememberWideName] made. It keeps the height of one line until that is there. */
@Composable
internal fun WideName(name: String, set: SetTitle?, color: ColorProducer, modifier: Modifier = Modifier) {
    val height = with(LocalDensity.current) { set?.height?.toDp() ?: WideTitleMath.SIZE_SP.sp.toDp() }
    Spacer(
        modifier
            .fillMaxWidth()
            .height(height)
            .clearAndSetSemantics {
                text = AnnotatedString(name)
                heading()
            }
            .drawBehind {
                val ink = color()
                var top = 0f
                for (line in set?.lines.orEmpty()) {
                    val at = Offset(line.left, top + line.top)
                    if (line.overflows) {
                        val edge = if (line.rightToLeft) -line.left else size.width - line.left
                        clipRect(top = top - line.height, bottom = top + 2 * line.height) {
                            drawText(line.whole, line.fadingEnd(ink, edge, TitleEndFade.toPx()), at)
                        }
                    } else {
                        drawText(line.whole, ink, at)
                    }
                    top += line.height
                }
            }
    )
}
