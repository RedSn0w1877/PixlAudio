package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.size.Size
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.SmartImage
import kotlin.math.max

/** Height of a row with two lines, and of the gap to the next one: 66 from row to row. */
internal val SongRowHeight = 64.dp
internal val SongRowGap = 2.dp

private val RowShape = RoundedCornerShape(22.dp)
private val CoverSize = 52.dp
private val CoverShape = RoundedCornerShape(14.dp)
private val NotLifted: () -> Float = { 0f }

/**
 * One song in a list: cover, title, artist, and at the [end] whatever the list needs there (a handle
 * to drag, three dots, a length). It stands on the ground without a box of its own.
 *
 * It takes plain values and one [PageColors], so a list only composes the rows that really changed.
 * Keep [onClick] and the other lambdas the same objects between compositions.
 *
 * @param lift 1 while the row is carried by a finger: it gets a box and a shadow and grows a little.
 *   Read while drawing.
 * @param chosen null while nobody is choosing songs; else the cover shows whether this one is.
 * @param dimmed for a song that would not play just like that (a blocked artist).
 * @param under a third line below the artist.
 */
@Composable
internal fun PageSongRow(
    title: String,
    artist: String,
    coverUri: String?,
    colors: PageColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    lift: () -> Float = NotLifted,
    chosen: Boolean? = null,
    dimmed: Boolean = false,
    under: (@Composable () -> Unit)? = null,
    end: (@Composable () -> Unit)? = null,
) {
    val boxed = animateFloatAsState(if (chosen == true) 1f else 0f, spring(stiffness = 700f), label = "chosen")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val up = lift()
                scaleX = 1f + 0.03f * up
                scaleY = scaleX
                shadowElevation = 10.dp.toPx() * up
                shape = RowShape
                clip = true
                alpha = if (dimmed) 0.5f else 1f
            }
            .drawBehind {
                // Opaque early on the way up, or the shadow would shine through.
                val fill = max((lift() * 4f).coerceIn(0f, 1f), boxed.value)
                if (fill > 0f) drawRect(colors.box(), alpha = fill)
            }
            .combinedClickable(
                interactionSource = null,
                indication = remember(colors) { ripple(color = colors.title) },
                role = Role.Button,
                onLongClickLabel = onLongClickLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .then(if (chosen != null) Modifier.semantics { selected = chosen } else Modifier)
            .heightIn(min = SongRowHeight)
            .padding(start = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SongCover(coverUri, CoverSize, CoverShape, chosen, colors)
        Column(
            modifier = Modifier.weight(1f).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            BasicText(title, style = PageText.RowTitle, color = colors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(artist, style = PageText.RowSecond, color = colors.quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
            under?.invoke()
        }
        end?.invoke()
    }
}

/** The cover of a row or card. While songs are being chosen it turns into the tick of its song. */
@Composable
internal fun SongCover(uri: String?, side: Dp, shape: RoundedCornerShape, chosen: Boolean?, colors: PageColors) {
    val sidePx = with(LocalDensity.current) { side.roundToPx() }
    Box(Modifier.size(side)) {
        SmartImage(
            model = uri,
            // The title beside it says it all.
            contentDescription = null,
            shape = shape,
            modifier = Modifier.fillMaxSize(),
            targetSize = remember(sidePx) { Size(sidePx, sidePx) },
            placeHolderBackgroundColor = if (uri == null) colors.target.surfaceContainerHighest else Color.Transparent,
        )
        if (chosen != null) {
            val on = animateFloatAsState(if (chosen) 1f else 0f, spring(stiffness = 700f), label = "tick")
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = on.value
                        this.shape = shape
                        clip = true
                    }
                    .drawBehind { drawRect(colors.accent()) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.symbol_check_24), tint = colors.onAccent, contentDescription = null, modifier = Modifier.size(28.dp))
            }
        }
    }
}
