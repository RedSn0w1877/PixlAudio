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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.presentation.components.player.newlook.SetTitle
import com.theveloper.pixelplay.presentation.components.player.newlook.TitleEndFade
import com.theveloper.pixelplay.presentation.components.player.newlook.TitleSetter
import com.theveloper.pixelplay.presentation.components.player.newlook.WideTitleMath
import com.theveloper.pixelplay.presentation.components.player.newlook.fadingEnd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a name on a small tile may give up of its height to stay on one line. */
private val Smaller = floatArrayOf(0.875f, 0.75f)

/** Keeps the last names that were set, so a page that comes back has its name in its first frame. */
private object WideNames {
    /** The size of the letters: the user's, or smaller ones for a name that would get too high. */
    private data class Kind(val density: Density, val direction: LayoutDirection)

    private val setters = object : LinkedHashMap<Kind, TitleSetter>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Kind, TitleSetter>) = size > 8
    }

    @Synchronized
    private fun setter(context: Context, kind: Kind): TitleSetter =
        setters.getOrPut(kind) { TitleSetter(context, kind.density, createFontFamilyResolver(context), kind.direction) }

    /** The name if it is set already. */
    fun peek(context: Context, density: Density, direction: LayoutDirection, name: String, width: Int, room: Int, oneLine: Boolean): SetTitle? =
        fitted(context, Kind(density, direction), room, oneLine) { it.peek(name, width) }

    /** Takes a few milliseconds. */
    fun make(context: Context, density: Density, direction: LayoutDirection, name: String, width: Int, room: Int, oneLine: Boolean): SetTitle =
        fitted(context, Kind(density, direction), room, oneLine) { it.title(name, width) }!!

    private fun fitted(context: Context, kind: Kind, room: Int, oneLine: Boolean, set: (TitleSetter) -> SetTitle?): SetTitle? {
        val whole = set(setter(context, kind)) ?: return null
        if (oneLine && whole.lines.size > 1) for (share in Smaller) {
            val line = set(setter(context, kind.copy(density = Density(kind.density.density, kind.density.fontScale * share)))) ?: return null
            if (line.lines.size == 1) return line
        }
        if (whole.height <= room || room <= 0) return whole
        // The same height for every line: with smaller letters one that had to be narrow gets its full height back.
        val density = kind.density.density
        val letters = (room / whole.lines.size).toFloat()
        return set(setter(context, kind.copy(density = Density(density, letters / density / WideTitleMath.SIZE_SP))))
    }
}

/**
 * The name of an album or a playlist, set like the title in the player: one height for all names, and as
 * wide as [widthPx], unless it is very short; two lines when it is long. Finding the letters' width takes a few milliseconds, so
 * it is done off the main thread: null until then.
 *
 * @param roomPx how high it may get. With large system text on a low window it gets smaller letters.
 * @param sizeSp the height of the letters, for a name that is not the page's own.
 * @param oneLine a long name gets somewhat smaller letters before it is broken into two lines.
 */
@Composable
internal fun rememberWideName(name: String, widthPx: Int, roomPx: Int, sizeSp: Float = WideTitleMath.SIZE_SP, oneLine: Boolean = false): SetTitle? {
    val context = LocalContext.current.applicationContext
    val own = LocalDensity.current
    // The maths only know one size: another one is the same letters under another text size.
    val density = remember(own, sizeSp) { if (sizeSp == WideTitleMath.SIZE_SP) own else Density(own.density, own.fontScale * sizeSp / WideTitleMath.SIZE_SP) }
    val direction = LocalLayoutDirection.current
    var made by remember(context, density, direction, name, widthPx, roomPx, oneLine) {
        mutableStateOf(WideNames.peek(context, density, direction, name, widthPx, roomPx, oneLine))
    }
    if (made == null && name.isNotBlank() && widthPx > 0) {
        LaunchedEffect(context, density, direction, name, widthPx, roomPx, oneLine) {
            made = withContext(Dispatchers.Default) { WideNames.make(context, density, direction, name, widthPx, roomPx, oneLine) }
        }
    }
    return made
}

/** Draws what [rememberWideName] made. It keeps the height of one line until that is there. */
@Composable
internal fun WideName(name: String, set: SetTitle?, color: ColorProducer, modifier: Modifier = Modifier, sizeSp: Float = WideTitleMath.SIZE_SP) {
    val height = with(LocalDensity.current) { set?.height?.toDp() ?: sizeSp.sp.toDp() }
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
