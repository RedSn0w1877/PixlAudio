package com.theveloper.pixelplay.presentation.components.redesign

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.ui.theme.FlexFonts
import com.theveloper.pixelplay.ui.theme.FlexSpec
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded

/** Wide and narrow cuts of the wordplay, ROND 0 (the house default). */
private val WideSpec = FlexSpec(weight = 800f, width = 125f)
private val NarrowSpec = FlexSpec(weight = 800f, width = 75f)

/** Section titles: 22/26 sp w650, still two-tone. */
private const val SECTION_TITLE_SIZE = 22f
private const val SECTION_TITLE_LINE = 26f
private const val SECTION_TITLE_TRACKING = -0.3f
private const val SECTION_TITLE_WEIGHT = 650f

/**
 * A section title in two cuts: [wide] at wdth 125, [accent] at wdth 75 in [accentColor], both at [weight]. One AnnotatedString,
 * built once per text.
 */
@Composable
fun TwoToneTitle(
    wide: String,
    accent: String,
    modifier: Modifier = Modifier,
    fontSize: Float = 30f,
    lineHeight: Float = 32f,
    letterSpacing: Float = -0.6f,
    color: Color = MaterialTheme.colorScheme.onSurface,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    maxLines: Int = 2,
    weight: Float = 800f,
) {
    val context = LocalContext.current.applicationContext
    val families = remember(fontSize, weight) {
        FlexFonts.family(context, WideSpec.copy(weight = weight).atSize(fontSize)) to
            FlexFonts.family(context, NarrowSpec.copy(weight = weight).atSize(fontSize))
    }
    val text = remember(wide, accent, families, accentColor) {
        buildAnnotatedString {
            withStyle(SpanStyle(fontFamily = families.first)) { append(wide) }
            withStyle(SpanStyle(fontFamily = families.second, color = accentColor)) { append(accent) }
        }
    }
    val style = remember(families, lineHeight, letterSpacing, weight) {
        TextStyle(
            fontFamily = families.first,
            fontWeight = FontWeight(weight.toInt().coerceIn(1, 1000)),
            fontSize = fontSize.sp,
            lineHeight = lineHeight.sp,
            letterSpacing = letterSpacing.sp,
        )
    }
    Text(
        text = text,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.semantics { heading() },
    )
}

/** A section header: two-tone title, optional "See all" (or "Show less") on the right, optional line under it. */
@Composable
fun HomeSectionHeader(
    wide: String,
    accent: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(horizontal = Redesign.Gutter), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TwoToneTitle(
                wide = wide,
                accent = accent,
                fontSize = SECTION_TITLE_SIZE,
                lineHeight = SECTION_TITLE_LINE,
                letterSpacing = SECTION_TITLE_TRACKING,
                weight = SECTION_TITLE_WEIGHT,
                modifier = Modifier.weight(1f),
            )
            if (actionLabel != null && onAction != null) {
                Text(
                    text = actionLabel,
                    style = RedesignType.Label,
                    color = scheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClick = onAction)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                )
            }
        }
        if (!subtitle.isNullOrBlank()) Text(subtitle, style = SubText, color = scheme.onSurfaceVariant)
    }
}

private val SubText = TextStyle(fontFamily = GoogleSansRounded, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)
