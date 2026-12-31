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
    private var density: Density? = null
    private var setter: TitleSetter? = null

    @Synchronized
    fun setter(context: Context, density: Density): TitleSetter {
        setter?.let { if (this.density == density) return it }
        return TitleSetter(context, density, createFontFamilyResolver(context)).also {
            this.density = density
            setter = it
        }
    }
}

/**
 * The name of an album or a playlist, set like the title in the player: one height for all names, and as
 * wide as [widthPx]; two lines when it is long. Finding the letters' width takes a few milliseconds, so
 * it is done off the main thread: null until then.
 */
@Composable
internal fun rememberWideName(name: String, widthPx: Int): SetTitle? {
    val context = LocalContext.current.applicationContext
    val density = LocalDensity.current
    val setter = remember(context, density) { WideNames.setter(context, density) }
    var made by remember(setter, name, widthPx) { mutableStateOf(setter.peek(name, widthPx)) }
    if (made == null && name.isNotBlank() && widthPx > 0) {
        LaunchedEffect(setter, name, widthPx) { made = withContext(Dispatchers.Default) { setter.title(name, widthPx) } }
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
