package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.ui.theme.FlexSpec
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import com.theveloper.pixelplay.ui.theme.flexStyle

/** The letters of the new look's lists. Without a colour: it is given apart, to be read while drawing. */
internal object PageText {
    val RowTitle = style(16, 22, FontWeight.SemiBold)
    val RowSecond = style(13, 20, FontWeight.Normal)

    /** The reason under a suggestion, the note over a row. */
    val RowSmall = style(12, 16, FontWeight.Medium)

    /** The line under a page's name. */
    val Subtitle = style(14, 20, FontWeight.Normal)

    val PlayingTitle = style(18, 24, FontWeight.Bold)
    val PlayingSecond = style(14, 20, FontWeight.Normal)

    private val Name = style(32, 36, FontWeight.Bold)

    /** The name of a page: 32, bold, normal width. Stretched letters are for songs, albums and artists. */
    @Composable
    fun name(): TextStyle = flexStyle(Name, FlexSpec(weight = 700f, width = 100f))

    private fun style(size: Int, line: Int, weight: FontWeight) = TextStyle(
        fontFamily = GoogleSansRounded,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        // A single line is as high as said, or rows and cards would be a little lower than drawn.
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
}
