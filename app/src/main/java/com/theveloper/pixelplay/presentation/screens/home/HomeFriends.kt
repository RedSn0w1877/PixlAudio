package com.theveloper.pixelplay.presentation.screens.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.social.FriendRow
import com.theveloper.pixelplay.data.social.web.FriendFeedState
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageMenu
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.SongCover
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverBox
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowKind
import com.theveloper.pixelplay.presentation.components.newlook.window.opensWindow
import com.theveloper.pixelplay.presentation.components.newlook.window.rememberButtonWindow
import com.theveloper.pixelplay.presentation.social.FriendsFormat
import com.theveloper.pixelplay.presentation.social.rememberFriendsClock
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle

/** As approved: a face of 72 in a place of 78, the cover of their song over its lower corner. */
private val FriendWidth = 78.dp
private val FaceSize = 72.dp
private val FaceSide = 3.dp
private val CoverAt = Offset(43f, 44f)
private const val COVER_SIDE = 32f
private const val COVER_CORNER = 10f
private const val COVER_EDGE = 3f

/**
 * Who of the listener's friends listens to what: a wavy face while they do, a round one afterwards, in the
 * colours of the song. Then what is missing: a sign-in, a word about why nobody is there, an invitation.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FriendsRow(
    friends: HomeFriendsContent,
    widths: HomeWidths,
    style: AlbumArtPaletteStyle,
    colors: PageColors,
    ask: (HomeAsk) -> Unit,
    modifier: Modifier = Modifier,
) {
    val now = rememberFriendsClock()
    val wavy = MaterialShapes.Cookie9Sided.toShape()
    LazyRow(modifier.fillMaxWidth(), contentPadding = widths.sides, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(friends.rows, key = { "f-" + it.key }, contentType = { "friend" }) { row ->
            Friend(row, now, if (row.isLive) wavy else RoundFace, style, colors, ask, Modifier.animateItem())
        }
        feedTile(friends, colors, ask)
        if (friends.signedIn) item(key = "invite", contentType = "tile") {
            FriendsTile(R.drawable.symbol_person_add_24, stringResource(R.string.home_friends_invite), stringResource(R.string.home_friends_invite_line), { ask(HomeAsk.Invite) }, colors)
        }
    }
}

/** What there is to do or to know about where friends come from. */
private fun LazyListScope.feedTile(friends: HomeFriendsContent, colors: PageColors, ask: (HomeAsk) -> Unit) {
    val (icon, name, line) = when (friends.feed) {
        FriendFeedState.NOT_CONNECTED -> Triple(R.drawable.symbol_group_add_24, R.string.home_friends_connect, R.string.home_friends_connect_line)
        FriendFeedState.EXPIRED -> Triple(R.drawable.symbol_group_add_24, R.string.home_friends_again, R.string.home_friends_again_line)
        FriendFeedState.LOADING -> Triple(R.drawable.symbol_hourglass_top_24, R.string.home_friends_loading, R.string.home_friends_loading_line)
        FriendFeedState.NOBODY -> Triple(R.drawable.symbol_info_24, R.string.home_friends_nobody, R.string.home_friends_nobody_line)
        FriendFeedState.UNREACHABLE -> Triple(R.drawable.symbol_cloud_off_24, R.string.home_friends_offline, R.string.home_friends_offline_line)
        FriendFeedState.CONNECTED ->
            if (friends.rows.isNotEmpty()) return
            else Triple(R.drawable.symbol_bedtime_24, R.string.home_friends_quiet, R.string.home_friends_quiet_line)
    }
    val signsIn = friends.feed == FriendFeedState.NOT_CONNECTED || friends.feed == FriendFeedState.EXPIRED
    item(key = "feed", contentType = "tile") {
        FriendsTile(icon, stringResource(name), stringResource(line), { ask(if (signsIn) HomeAsk.ConnectFriends else HomeAsk.AllFriends) }, colors)
    }
}

/** One friend. A tap plays their song, holding them offers the rest. */
@Composable
private fun Friend(
    row: FriendRow,
    now: Long,
    face: Shape,
    style: AlbumArtPaletteStyle,
    colors: PageColors,
    ask: (HomeAsk) -> Unit,
    modifier: Modifier = Modifier,
) {
    val box = rememberCoverBox(row.artUrl, style, colors.dark, strong = true)
    val fill = remember(box, colors) { ColorProducer { box?.fill ?: colors.accent() } }
    val ink = remember(box, colors) { ColorProducer { box?.ink ?: colors.onAccent() } }
    val song = FriendsFormat.song(row.title, row.artist, row.isLive)
    val ago = agoText(now, row.activeAtMs)
    val does = when {
        row.title == null -> "${row.name}, $song"
        row.isLive -> stringResource(R.string.home_friend_listens, row.name, song)
        else -> stringResource(R.string.home_friend_listened, row.name, song)
    }
    val spoken = if (row.isLive || ago.isEmpty()) does else "$does, $ago"
    val menu = rememberButtonWindow(WindowKind.CARD)
    val more = stringResource(R.string.library_selection_more_options)
    val touch = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .width(FriendWidth)
            .combinedClickable(
                interactionSource = touch,
                indication = null,
                role = Role.Button,
                onLongClick = if (row.trackId == null) null else ({ menu.open() }),
                onLongClickLabel = more,
                onClick = { ask(HomeAsk.PlayFriend(row)) },
            )
            .semantics { contentDescription = spoken },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(FriendWidth, 76.dp).clearAndSetSemantics { }) {
            val shape = remember(face, row.artUrl == null) { if (row.artUrl == null) face else WithoutCorner(face) }
            Face(shape, { if (!menu.isAway) fill() else null }, Modifier.opensWindow(menu, { fill() }, { CircleShape })) {
                BasicText(FriendsFormat.initial(row.name), style = PageText.PlayingTitle.copy(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold), color = ink)
                if (row.imageUrl != null) AsyncImage(row.imageUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().indication(touch, remember(ink) { ripple(color = ink) }))
            }
            if (row.artUrl != null) Box(Modifier.offset(FaceSide + (CoverAt.x + COVER_EDGE).dp, (CoverAt.y + COVER_EDGE).dp)) {
                SongCover(row.artUrl, (COVER_SIDE - 2 * COVER_EDGE).dp, SmallCover, chosen = null, colors = colors)
            }
        }
        Words(row.name, if (row.isLive) row.title ?: song else ago, colors)
    }
    PageMenu(menu, more, colors) {
        Item(R.drawable.symbol_open_in_new_24, stringResource(R.string.home_friend_in_spotify), { ask(HomeAsk.FriendInSpotify(row)) })
    }
}

private val SmallCover = RoundedCornerShape((COVER_CORNER - COVER_EDGE).dp)

/** @param shrinks these are the app's own words, which must be read to the end in every language. */
@Composable
private fun Words(name: String, line: String, colors: PageColors, shrinks: Boolean = false) {
    BasicText(
        text = name,
        style = PageText.SmallTitle.copy(textAlign = TextAlign.Center),
        color = colors.title,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = if (shrinks) TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp, stepSize = 0.5.sp) else null,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clearAndSetSemantics { },
    )
    BasicText(
        text = line,
        style = PageText.SmallSecond.copy(textAlign = TextAlign.Center),
        color = colors.quiet,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = if (shrinks) TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 12.sp, stepSize = 0.5.sp) else null,
        // A little wider than the face, as approved.
        modifier = Modifier.requiredWidth(FriendWidth + 8.dp).clearAndSetSemantics { },
    )
}

/** Something to do, or to know, in the place of a friend. */
@Composable
private fun FriendsTile(@DrawableRes icon: Int, name: String, line: String, onClick: () -> Unit, colors: PageColors) {
    val touch = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .width(FriendWidth)
            .combinedClickable(interactionSource = touch, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "$name, $line" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(FriendWidth, 76.dp)) {
            Face(RoundFace, { colors.topButton() }) {
                Icon(painterResource(icon), tint = colors.onBox, contentDescription = null, modifier = Modifier.size(28.dp))
                Box(Modifier.fillMaxSize().indication(touch, remember(colors) { ripple(color = colors.onBox) }))
            }
        }
        Words(name, line, colors, shrinks = true)
    }
}

/** A hair smaller than the wavy one, whose dents make it look small. */
private object RoundFace : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(size.toRect().deflate(density.density), CornerRadius(size.minDimension / 2f)))
}

/** @param fill read while drawing; null draws none. */
@Composable
private fun Face(shape: Shape, fill: () -> Color?, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = Modifier
            .offset(FaceSide)
            .size(FaceSize)
            .drawWithCache {
                val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
                onDrawWithContent {
                    fill()?.let { drawPath(path, it) }
                    clipPath(path) { this@onDrawWithContent.drawContent() }
                }
            }
            .then(modifier),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/**
 * [whole] without the corner that the cover of the song lies in, and a narrow edge around that: the page's
 * ground is seen there, whatever colour it has.
 */
private class WithoutCorner(private val whole: Shape) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val face = Path().apply { addOutline(whole.createOutline(size, layoutDirection, density)) }
        val corner = Path().apply {
            val side = COVER_SIDE * density.density
            val x = CoverAt.x * density.density
            val left = if (layoutDirection == LayoutDirection.Rtl) size.width - x - side else x
            addRoundRect(RoundRect(Rect(Offset(left, CoverAt.y * density.density), Size(side, side)), CornerRadius(COVER_CORNER * density.density)))
        }
        return Outline.Generic(Path.combine(PathOperation.Difference, face, corner))
    }
}

/** "20 min ago", short enough for the place under a face. */
@Composable
private fun agoText(now: Long, at: Long?): String {
    if (at == null || at <= 0L) return ""
    val minutes = ((now - at).coerceAtLeast(0L) / 60_000L).toInt()
    return when {
        minutes < 1 -> stringResource(R.string.home_ago_now)
        minutes < 60 -> stringResource(R.string.home_ago_minutes, minutes)
        minutes < 24 * 60 -> stringResource(R.string.home_ago_hours, minutes / 60)
        else -> stringResource(R.string.home_ago_days, minutes / (24 * 60))
    }
}
