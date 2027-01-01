package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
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

    /** Beside the songs of an album: the number, and the length with figures that stand under one another. */
    val RowNumber = style(15, 20, FontWeight.SemiBold)
    val RowLength = style(13, 20, FontWeight.Normal).copy(fontFeatureSettings = "tnum", textAlign = TextAlign.End)

    /** In a large field: what is typed, and the words that say what it is for. */
    val Field = style(17, 24, FontWeight.SemiBold)
    val FieldHint = style(17, 24, FontWeight.Normal)

    /** A word at the end of the line that names a part: "Clear". */
    val PartAction = style(14, 22, FontWeight.SemiBold)

    /** The line under a name in stretched letters: the artist in bold, then the rest. */
    val NameLine = style(15, 22, FontWeight.Normal)

    /** The line under a page's name. */
    val Subtitle = style(14, 20, FontWeight.Normal)

    val PlayingTitle = style(18, 24, FontWeight.Bold)
    val PlayingSecond = style(14, 20, FontWeight.Normal)

    /** Under a cover in a grid. */
    val CoverTitle = style(15, 20, FontWeight.SemiBold)
    val CoverSecond = style(13, 18, FontWeight.Normal)
    val ArtistName = style(14, 18, FontWeight.SemiBold)

    /** On a small tile that is a button, and under a friend: the name, and what they listen to. */
    val SmallTitle = ArtistName
    val SmallSecond = style(12, 16, FontWeight.Normal)

    /** The greeting on the cover of Home. */
    val Greeting = style(20, 24, FontWeight.Bold).copy(lineHeight = 1.2.em, letterSpacing = (-0.01).em)

    private val Name = style(32, 36, FontWeight.Bold)
    private val TabName = style(15, 20, FontWeight.SemiBold)
    private val BigTile = style(26, 31, FontWeight.Bold)
    private val SmallTile = style(18, 22, FontWeight.Bold)
    private val Section = style(24, 30, FontWeight.Bold)
    private val Part = style(20, 28, FontWeight.Bold)
    private val Stage = style(28, 36, FontWeight.Bold)
    private val Cloud = style(34, 44, FontWeight.Bold)
    private val LowTile = style(19, 24, FontWeight.Bold).copy(lineHeight = 1.26.em)

    /** The name of a page: 32, bold, normal width. Stretched letters are for songs, albums and artists. */
    @Composable
    fun name(): TextStyle = flexStyle(Name, FlexSpec(weight = 700f, width = 100f))

    /** What the next part of a page is called. A little wider than the rest, as approved. */
    @Composable
    fun section(): TextStyle = flexStyle(Section, FlexSpec(weight = 720f, width = 128f))

    /** The same on a page that is a list: in plain letters. */
    @Composable
    fun part(): TextStyle = flexStyle(Part, FlexSpec(weight = 700f, width = 100f))

    /** The name on a low tile with its picture at the end: a genre to browse. */
    @Composable
    fun lowTile(): TextStyle = flexStyle(LowTile, FlexSpec(weight = 700f, width = 100f))

    /** The name of a tab in a slider. */
    @Composable
    fun tab(): TextStyle = flexStyle(TabName, FlexSpec(weight = 650f, width = 100f))

    /** What a tile with a picture is called: the big one, and the small ones. */
    @Composable
    fun tile(big: Boolean): TextStyle = flexStyle(if (big) BigTile else SmallTile, FlexSpec(weight = 700f, width = 100f))

    /** One line alone on the screen: what is being done. */
    @Composable
    fun stage(): TextStyle = flexStyle(Stage, FlexSpec(weight = 700f, width = 112f))

    /** The words that come out of a cloud of light. */
    @Composable
    fun cloud(): TextStyle = flexStyle(Cloud, FlexSpec(weight = 700f, width = 116f))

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
