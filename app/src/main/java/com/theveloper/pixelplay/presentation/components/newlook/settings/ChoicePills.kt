package com.theveloper.pixelplay.presentation.components.newlook.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.ui.theme.rememberReduceMotion
import kotlinx.coroutines.launch

/**
 * A few short answers side by side, as in the library's slider: a pill lies on the chosen one and glides to the next.
 * Every answer gets the room its words need, and what is left is shared out evenly.
 */
@Composable
internal fun ChoicePills(names: List<String>, chosen: Int, onChoose: (Int) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val reduceMotion = rememberReduceMotion()
    val left = remember { Animatable(0f) }
    val right = remember { Animatable(0f) }
    var places by remember { mutableStateOf<List<IntRange>>(emptyList()) }
    val place = places.getOrNull(chosen)
    LaunchedEffect(place, reduceMotion) {
        if (place == null) return@LaunchedEffect
        val from = place.first.toFloat()
        val to = place.last.toFloat()
        if (right.value == 0f || reduceMotion) {
            left.snapTo(from)
            right.snapTo(to)
        } else {
            // The leading edge runs ahead and the other follows.
            val ahead = spring<Float>(dampingRatio = 0.8f, stiffness = 760f)
            val behind = spring<Float>(dampingRatio = 0.8f, stiffness = 260f)
            val goesRight = from > left.value
            launch { left.animateTo(from, if (goesRight) behind else ahead) }
            launch { right.animateTo(to, if (goesRight) ahead else behind) }
        }
    }
    Layout(
        modifier = modifier
            .fillMaxWidth()
            .height(TrackHeight)
            .selectableGroup()
            .drawBehind {
                drawRoundRect(scheme.surfaceContainerLowest, cornerRadius = CornerRadius(size.height / 2f))
                val gap = Inset.toPx()
                if (right.value > left.value) drawRoundRect(
                    color = scheme.primary,
                    topLeft = Offset(left.value, gap),
                    size = Size(right.value - left.value, size.height - 2 * gap),
                    cornerRadius = CornerRadius((size.height - 2 * gap) / 2f),
                )
            },
        content = {
            names.forEachIndexed { i, name ->
                Box(
                    modifier = Modifier.selectable(
                        selected = i == chosen,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.RadioButton,
                        onClick = { onChoose(i) },
                    ).padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = name,
                        style = SettingsText.Label.copy(fontSize = 14.sp),
                        color = if (i == chosen) scheme.onPrimary else scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
    ) { parts, constraints ->
        val gap = Inset.roundToPx()
        val room = constraints.maxWidth - 2 * gap
        val height = constraints.maxHeight
        val wanted = parts.map { it.maxIntrinsicWidth(height) }
        val spare = (room - wanted.sum()) / parts.size.coerceAtLeast(1)
        val placed = parts.mapIndexed { i, part ->
            // Too many words for one line: everyone gives up the same share.
            val width = if (spare >= 0) wanted[i] + spare else (wanted[i].toLong() * room / wanted.sum().coerceAtLeast(1)).toInt()
            part.measure(Constraints.fixed(width.coerceAtLeast(0), height))
        }
        var x = gap
        val found = placed.map { it.run { (x..x + width).also { x += width } } }
        if (found != places) places = found
        layout(constraints.maxWidth, height) { placed.forEachIndexed { i, part -> part.placeRelative(found[i].first, 0) } }
    }
}

private val TrackHeight = 52.dp
private val Inset = 4.dp
