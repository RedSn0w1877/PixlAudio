package com.theveloper.pixelplay.presentation.screens.artist

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.artist.OnlineArtistRef
import com.theveloper.pixelplay.data.artist.ReleaseKind
import com.theveloper.pixelplay.presentation.components.newlook.CoverTile
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.RoundTile
import com.theveloper.pixelplay.presentation.components.newlook.SongCover
import com.theveloper.pixelplay.presentation.components.newlook.TileGap
import com.theveloper.pixelplay.presentation.components.newlook.emptyPlace
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.rememberSidewaysState
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.PushRowMath
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress
import com.theveloper.pixelplay.presentation.screens.home.CardWidth
import com.theveloper.pixelplay.presentation.screens.home.HomeWidths
import com.theveloper.pixelplay.presentation.viewmodel.ArtistRelease
import com.theveloper.pixelplay.ui.theme.QuantizedCornerShapeCache
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.collections.immutable.ImmutableList

internal val LatestHeight = 88.dp
private val LatestShape = RoundedCornerShape(28.dp)
private val LatestCoverShape = RoundedCornerShape(16.dp)
private val AlbumShape = RoundedCornerShape(20.dp)
private val AboutShape = RoundedCornerShape(28.dp)
private val AboutText = 112.dp
internal val FaceWidth = 78.dp
private val FaceGap = 10.dp

/** Newer than this it is "New". */
private const val NEW_DAYS = 60L

/** When a release came out, in words: "New single · Nov 19", and with its year when that is another one. */
internal object ReleaseWords {
    fun day(date: String, today: LocalDate, locale: Locale): String {
        val day = runCatching { LocalDate.parse(date.take(10)) }.getOrNull() ?: return date.take(4)
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, if (day.year == today.year || ChronoUnit.DAYS.between(day, today) < NEW_DAYS) "MMMd" else "yMMMd")
        return DateTimeFormatter.ofPattern(pattern, locale).format(day)
    }

    fun isNew(date: String, today: LocalDate): Boolean =
        runCatching { ChronoUnit.DAYS.between(LocalDate.parse(date.take(10)), today) in 0 until NEW_DAYS }.getOrDefault(false)

    fun kind(kind: ReleaseKind, isNew: Boolean): Int = when (kind) {
        ReleaseKind.ALBUM -> if (isNew) R.string.artist_new_album else R.string.artist_latest_album
        ReleaseKind.EP -> if (isNew) R.string.artist_new_ep else R.string.artist_latest_ep
        ReleaseKind.SINGLE -> if (isNew) R.string.artist_new_single else R.string.artist_latest_single
    }
}

/** What came out last, with a button that plays it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LatestCard(release: ArtistRelease, today: LocalDate, busy: Boolean, colors: PageColors, ask: (ArtistAsk) -> Unit, modifier: Modifier = Modifier) {
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val kind = stringResource(ReleaseWords.kind(release.kind, ReleaseWords.isNew(release.date, today)))
    val day = remember(release.date, today, locale) { ReleaseWords.day(release.date, today, locale) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = LatestHeight)
            .clip(LatestShape)
            .drawBehind { drawRect(colors.topButton()) }
            .clickable(interactionSource = null, indication = remember(colors) { ripple(color = colors.onBox) }, role = Role.Button) { ask(ArtistAsk.Open(release)) }
            .padding(start = 12.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SongCover(release.cover, 64.dp, LatestCoverShape, chosen = null, colors = colors)
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            BasicText(
                text = if (day.isEmpty()) kind else "$kind · $day",
                style = PageText.ArtistName.copy(fontSize = PageText.RowSecond.fontSize),
                color = colors.accentText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // The day is what it is about: with large text it gets smaller before it is cut off.
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = PageText.RowSecond.fontSize, stepSize = 0.5.sp),
            )
            BasicText(release.title, style = PageText.RowTitle.copy(fontSize = PageText.Field.fontSize, lineHeight = PageText.Field.lineHeight), color = colors.onBox, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val press = rememberButtonPress()
        val corners = remember { QuantizedCornerShapeCache() }
        PressButton(
            press = press,
            onClick = { if (!busy) ask(ArtistAsk.PlayRelease(release)) },
            container = { colors.box() },
            contentColor = colors.onBox,
            shape = { corners.get(PushRowMath.mix(24f, PushRowMath.PRESSED_CORNER, press.amount).coerceAtLeast(0f).dp) },
            name = "${stringResource(R.string.common_play)}, ${release.title}",
            modifier = Modifier.size(48.dp),
        ) {
            if (busy) LoadingIndicator(color = colors.target.onSecondaryContainer, modifier = Modifier.size(32.dp))
            else Icon(movingIcon(R.drawable.player_play_24), tint = colors.onBox, contentDescription = null, modifier = Modifier.size(26.dp))
        }
    }
}

/** One beside the other. All of them stand in rows when the arrow was tapped ([ReleaseGridRow]). */
@Composable
internal fun ReleaseRow(releases: ImmutableList<ArtistRelease>, widths: HomeWidths, colors: PageColors, ask: (ArtistAsk) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(state = rememberSidewaysState(), modifier = modifier.fillMaxWidth(), contentPadding = widths.sides, horizontalArrangement = Arrangement.spacedBy(TileGap)) {
        items(releases, key = { it.key }, contentType = { "release" }) { ReleaseTile(it, colors, ask, Modifier.width(CardWidth)) }
    }
}

@Composable
internal fun ReleaseGridRow(releases: List<ArtistRelease>, widths: HomeWidths, colors: PageColors, ask: (ArtistAsk) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(widths.sides), horizontalArrangement = Arrangement.spacedBy(TileGap)) {
        for (release in releases) ReleaseTile(release, colors, ask, Modifier.weight(1f))
        repeat(widths.columns - releases.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun ReleaseTile(release: ArtistRelease, colors: PageColors, ask: (ArtistAsk) -> Unit, modifier: Modifier) {
    val kind = when (release.kind) {
        ReleaseKind.ALBUM -> null
        ReleaseKind.EP -> stringResource(R.string.artist_kind_ep)
        ReleaseKind.SINGLE -> stringResource(R.string.artist_kind_single)
    }
    CoverTile(
        title = release.title,
        second = listOfNotNull(release.year.takeIf { it > 0 }?.toString(), kind).joinToString(" · "),
        coverUri = release.cover,
        colors = colors,
        onClick = { ask(ArtistAsk.Open(release)) },
        shape = AlbumShape,
        textSide = 0.dp,
        textTop = 10.dp,
        modifier = modifier,
    )
}

/** The first lines, and all of it after a tap. */
@Composable
internal fun AboutCard(text: String, isOpen: Boolean, onOpen: () -> Unit, colors: PageColors, modifier: Modifier = Modifier) {
    // A short text is all there from the start, and then there is nothing to open.
    var runsOut by remember(text) { mutableStateOf(false) }
    Box(
        modifier
            .fillMaxWidth()
            .clip(AboutShape)
            .drawBehind { drawRect(colors.topButton()) }
            .then(
                if (!runsOut && !isOpen) Modifier else Modifier.clickable(
                    interactionSource = null,
                    indication = remember(colors) { ripple(color = colors.onBox) },
                    onClickLabel = stringResource(if (isOpen) R.string.artist_read_less else R.string.artist_read_more),
                    role = Role.Button,
                    onClick = onOpen,
                )
            )
            .animateContentSize(spring(dampingRatio = 0.9f, stiffness = 400f))
            .padding(horizontal = 20.dp, vertical = 18.dp)
    ) {
        BasicText(
            text = text,
            style = PageText.NameLine,
            color = colors.onBox,
            onTextLayout = { if (!isOpen) runsOut = it.hasVisualOverflow },
            overflow = TextOverflow.Clip,
            modifier = if (isOpen) Modifier else Modifier
                .heightIn(max = AboutText)
                .then(
                    if (!runsOut) Modifier else Modifier
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(Brush.verticalGradient(0.62f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                        }
                ),
        )
    }
}

/** Round pictures of others, one beside the other. */
@Composable
internal fun FacesRow(artists: ImmutableList<OnlineArtistRef>, widths: HomeWidths, colors: PageColors, ask: (ArtistAsk) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(state = rememberSidewaysState(), modifier = modifier.fillMaxWidth(), contentPadding = widths.sides, horizontalArrangement = Arrangement.spacedBy(FaceGap)) {
        items(artists, key = { it.id }, contentType = { "artist" }) { Face(it, colors, ask, Modifier.width(FaceWidth)) }
    }
}

@Composable
internal fun FacesGridRow(artists: List<OnlineArtistRef>, columns: Int, widths: HomeWidths, colors: PageColors, ask: (ArtistAsk) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(widths.sides), horizontalArrangement = Arrangement.spacedBy(FaceGap)) {
        for (artist in artists) Face(artist, colors, ask, Modifier.weight(1f))
        repeat(columns - artists.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun Face(artist: OnlineArtistRef, colors: PageColors, ask: (ArtistAsk) -> Unit, modifier: Modifier) =
    RoundTile(artist.name, artist.picture, colors, { ask(ArtistAsk.OpenArtist(artist)) }, modifier)

// ---- While it is found out what there is

@Composable
internal fun EmptyLatest(colors: PageColors, modifier: Modifier) = Spacer(modifier.fillMaxWidth().height(LatestHeight).emptyPlace(LatestShape, colors))

@Composable
internal fun EmptyReleases(widths: HomeWidths, colors: PageColors, modifier: Modifier = Modifier) {
    Row(modifier.padding(start = widths.start), horizontalArrangement = Arrangement.spacedBy(TileGap)) {
        repeat(2) {
            Column(Modifier.width(CardWidth)) {
                Spacer(Modifier.size(CardWidth).emptyPlace(AlbumShape, colors))
                Spacer(Modifier.padding(top = 14.dp, bottom = 22.dp).size(96.dp, 12.dp).emptyPlace(CircleShape, colors))
            }
        }
    }
}

internal val EmptyReleaseHeight: Dp = CardWidth + 48.dp
