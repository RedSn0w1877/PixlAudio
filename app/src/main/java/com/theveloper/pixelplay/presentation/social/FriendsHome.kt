@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.theveloper.pixelplay.presentation.social

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.theveloper.pixelplay.data.social.FriendRow
import com.theveloper.pixelplay.data.social.LeaderboardEntry
import com.theveloper.pixelplay.data.social.web.FriendFeedState
import com.theveloper.pixelplay.presentation.components.SmartImage
import com.theveloper.pixelplay.presentation.components.redesign.HomeSectionHeader
import com.theveloper.pixelplay.presentation.components.redesign.Redesign
import com.theveloper.pixelplay.presentation.components.redesign.RedesignType
import com.theveloper.pixelplay.presentation.components.subcomps.PlayingEqIcon
import com.theveloper.pixelplay.ui.theme.FlexSpec
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import com.theveloper.pixelplay.ui.theme.flexStyle
import kotlinx.coroutines.delay

/*
 * Friends, drawn in Home's language (components/redesign/HomeRedesign.kt): two-tone section titles, 28 dp cards, the album art as
 * the picture, MaterialShapes as decoration, container colours of the theme (so it follows the album-art palette like the rest).
 *
 *   now card    136 dp wide. Art 136 dp square, 28 dp corners (the mix squares' radius). Live: a 24 dp primary pill at 8/8 with the
 *               playing-bars icon and "Live". The friend's 40 dp avatar overlaps the art's bottom-left by 14 dp, inside a 3 dp ring of
 *               the surface. Under it, 10 dp: name 14/20 medium, song 13/18 onSurfaceVariant, the time for a song that is not live.
 *   tiles       Same footprint: "See friends' Spotify" (tertiaryContainer, Clover4 decoration) when the feed is not connected, and
 *               "Invite a friend" (secondaryContainer, Cookie9) at the end of the row. An outlined note tile says why nobody from
 *               Spotify is there: still looking, nobody sharing, or no connection; each opens Friends, which says what to do.
 *   race card   28 dp corners, surfaceContainer, 16 dp padding. Alone: the week's total as a 40 sp wide-cut number in primary and the
 *               invite pill. With friends: up to [maxRows] rows; rank in the narrow cut (1st in primary), 36 dp avatar, name, minutes,
 *               then an 8 dp bar; bars grow from 0 with a soft spring, 60 ms apart.
 */

private val CardShape = RoundedCornerShape(28.dp)
private val PillShape = RoundedCornerShape(12.dp)
private val RaceShape = RoundedCornerShape(28.dp)
private val BarShape = RoundedCornerShape(4.dp)

private val NameText = TextStyle(fontFamily = GoogleSansRounded, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp)
private val SongText = TextStyle(fontFamily = GoogleSansRounded, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp)
private val PillText = TextStyle(fontFamily = GoogleSansRounded, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp)
private val TileTitleBase = TextStyle(fontSize = 19.sp, lineHeight = 22.sp, letterSpacing = (-0.2).sp)
private val TileTitleSpec = FlexSpec(weight = 750f, width = 110f)
private val BigNumberBase = TextStyle(fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-1).sp)
private val BigNumberSpec = FlexSpec(weight = 800f, width = 125f)
private val RankBase = TextStyle(fontSize = 24.sp, lineHeight = 28.sp)
private val RankSpec = FlexSpec(weight = 800f, width = 75f)

val FriendCardWidth: Dp = 136.dp

/**
 * Home's Friends block: the row of what friends play, then the week's race. [onSeeAll] opens the full Friends screen (settings,
 * everyone). Nothing is drawn for a listener without any Spotify sign-in; with only the friend feed's, friends show and
 * what needs the library's sign-in (the race, inviting) is replaced by one line.
 */
@Composable
fun FriendsHomeSection(
    state: FriendsUiState,
    nowMs: Long,
    onOpenRow: (FriendRow) -> Unit,
    onOpenInSpotify: (FriendRow) -> Unit,
    onSeeAll: () -> Unit,
    onConnectFeed: () -> Unit,
    onInvite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.loaded || !state.hasFriends) return
    val anyLive = state.friends.any { it.isLive }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HomeSectionHeader(
            wide = "Friends ",
            accent = if (anyLive) "on air" else "this week",
            actionLabel = "See all",
            onAction = onSeeAll,
        )
        FriendsNowRow(
            friends = state.friends,
            feed = state.feed,
            nowMs = nowMs,
            onOpenRow = onOpenRow,
            onOpenInSpotify = onOpenInSpotify,
            onConnectFeed = onConnectFeed,
            onInvite = onInvite.takeIf { state.signedIn },
            onSeeAll = onSeeAll,
        )
        if (!state.signedIn) SignInForRaceLine() else WeekRaceCard(
            entries = state.leaderboard,
            hasFriends = state.hasPixlFriends,
            maxRows = 3,
            onInvite = onInvite,
            onSeeAll = onSeeAll,
            modifier = Modifier.padding(horizontal = Redesign.Gutter),
        )
    }
}

/** In the race's place while only the friend feed is signed in. */
@Composable
fun SignInForRaceLine(modifier: Modifier = Modifier) {
    Text(
        "Sign in to Spotify on the Spotify page to race your week and share what you play.",
        style = RedesignType.Label,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = Redesign.Gutter),
    )
}

/** Friends sideways, live ones first (the merge already orders them), then the connect and invite tiles. */
@Composable
fun FriendsNowRow(
    friends: List<FriendRow>,
    feed: FriendFeedState,
    nowMs: Long,
    onOpenRow: (FriendRow) -> Unit,
    onOpenInSpotify: (FriendRow) -> Unit,
    onConnectFeed: () -> Unit,
    /** Null: inviting isn't possible right now. */
    onInvite: (() -> Unit)?,
    onSeeAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = Redesign.Gutter),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(friends, key = { "f-" + it.key }, contentType = { "friend_now" }) { row ->
            FriendNowCard(
                row = row,
                nowMs = nowMs,
                onOpen = { onOpenRow(row) },
                onOpenInSpotify = { onOpenInSpotify(row) },
                modifier = Modifier.animateItem(),
            )
        }
        when (feed) {
            FriendFeedState.NOT_CONNECTED, FriendFeedState.EXPIRED -> item(key = "connect", contentType = "friend_tile") {
                FriendsActionTile(
                    title = if (feed == FriendFeedState.EXPIRED) "Sign in again" else "See friends' Spotify",
                    line = if (feed == FriendFeedState.EXPIRED) "to see new songs" else "what they play, live",
                    icon = Icons.Rounded.GroupAdd,
                    tertiary = true,
                    onClick = onConnectFeed,
                )
            }
            FriendFeedState.LOADING -> item(key = "note", contentType = "friend_tile") {
                NoteTile("One moment", "Finding your friends.", onSeeAll)
            }
            FriendFeedState.NOBODY -> item(key = "note", contentType = "friend_tile") {
                NoteTile("No Spotify friends yet", "Tap to see why.", onSeeAll)
            }
            FriendFeedState.UNREACHABLE -> item(key = "note", contentType = "friend_tile") {
                NoteTile("Can't reach Spotify", "Trying again.", onSeeAll)
            }
            FriendFeedState.CONNECTED -> if (friends.isEmpty()) item(key = "note", contentType = "friend_tile") {
                NoteTile("All quiet", "Friends show up here as they listen.", onSeeAll)
            }
        }
        if (onInvite != null) item(key = "invite", contentType = "friend_tile") {
            FriendsActionTile(
                title = "Invite a friend",
                line = "race your minutes",
                icon = Icons.Rounded.Share,
                tertiary = false,
                onClick = onInvite,
            )
        }
    }
}

/** One friend: what they play, as album art with their face on it. Long press: open in Spotify. */
@Composable
fun FriendNowCard(
    row: FriendRow,
    nowMs: Long,
    onOpen: () -> Unit,
    onOpenInSpotify: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = FriendCardWidth,
    onRemove: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val song = FriendsFormat.song(row.title, row.artist, row.isLive)
    val description = buildString {
        append(row.name)
        if (row.title == null) append(", ") else append(if (row.isLive) " is listening to " else " listened to ")
        append(song)
    }
    Box(modifier.width(width)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // Small corners at the bottom: the last line of text reaches both edges, and a bigger radius cuts its first letter.
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                .combinedClickable(
                    role = Role.Button,
                    onClick = onOpen,
                    onLongClick = { menu = true },
                    onLongClickLabel = "More",
                )
                .semantics(mergeDescendants = true) { contentDescription = description },
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                ArtOrShape(row.artUrl, Modifier.fillMaxSize())
                if (row.isLive) LivePill(Modifier.align(Alignment.TopStart).padding(8.dp))
                // The avatar overlaps the art's corner: who is listening, on what they listen to.
                FriendAvatar(
                    name = row.name,
                    imageUrl = row.imageUrl,
                    size = 40.dp,
                    ring = scheme.surface,
                    modifier = Modifier.align(Alignment.BottomStart).offset(x = 8.dp, y = 14.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(row.name, style = NameText, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song, style = SongText, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!row.isLive) {
                val ago = FriendsFormat.ago(nowMs, row.activeAtMs)
                if (ago.isNotEmpty()) Text(ago, style = SongText, color = scheme.outline, maxLines = 1)
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (row.trackId != null) DropdownMenuItem(text = { Text("Open in Spotify") }, onClick = { menu = false; onOpenInSpotify() })
            if (onRemove != null) DropdownMenuItem(text = { Text("Remove friend") }, onClick = { menu = false; onRemove() })
        }
    }
}

@Composable
private fun ArtOrShape(url: String?, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    if (url != null) {
        SmartImage(url, null, modifier, shape = CardShape)
    } else {
        val flower = MaterialShapes.Flower.toShape()
        Box(modifier.clip(CardShape).background(scheme.secondaryContainer)) {
            Box(Modifier.align(Alignment.TopEnd).offset(x = 30.dp, y = (-26).dp).size(110.dp).clip(flower).background(scheme.secondary))
            Icon(Icons.Rounded.MusicNote, null, tint = scheme.onSecondaryContainer, modifier = Modifier.align(Alignment.Center).size(36.dp))
        }
    }
}

/** "Live": the playing bars and the word, on primary. */
@Composable
private fun LivePill(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .height(24.dp)
            .clip(PillShape)
            .background(scheme.primary)
            .padding(start = 8.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PlayingEqIcon(color = scheme.onPrimary, isPlaying = true, modifier = Modifier.size(width = 12.dp, height = 11.dp))
        Text("Live", style = PillText, color = scheme.onPrimary)
    }
}

/** A round face (or the initial on secondaryContainer), with an optional [ring] cut out of what lies under it. */
@Composable
fun FriendAvatar(name: String, imageUrl: String?, size: Dp, modifier: Modifier = Modifier, ring: Color? = null) {
    val scheme = MaterialTheme.colorScheme
    val ringWidth = if (ring != null) 3.dp else 0.dp
    Box(
        modifier
            .size(size + ringWidth * 2)
            .then(if (ring != null) Modifier.clip(CircleShape).background(ring) else Modifier)
            .padding(ringWidth)
            .clip(CircleShape)
            .background(scheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            FriendsFormat.initial(name),
            style = TextStyle(fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp),
            color = scheme.onSecondaryContainer,
        )
        if (imageUrl != null) {
            AsyncImage(model = imageUrl, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** A tile of the row that does something instead of showing a friend; same footprint as a card. */
@Composable
private fun FriendsActionTile(
    title: String,
    line: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tertiary: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val container = if (tertiary) scheme.tertiaryContainer else scheme.secondaryContainer
    val content = if (tertiary) scheme.onTertiaryContainer else scheme.onSecondaryContainer
    val deco = if (tertiary) scheme.tertiary else scheme.secondary
    val shape = (if (tertiary) MaterialShapes.Clover4Leaf else MaterialShapes.Cookie9Sided).toShape()
    val titleStyle = flexStyle(TileTitleBase, TileTitleSpec)
    Box(
        Modifier
            .width(FriendCardWidth)
            .aspectRatio(1f)
            .clip(CardShape)
            .background(container)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        // Ends above the title (two lines of it start 58 dp down), which has the same dark colour.
        Box(Modifier.align(Alignment.TopEnd).offset(x = 30.dp, y = (-36).dp).size(92.dp).clip(shape).background(deco))
        Box(
            Modifier.align(Alignment.TopStart).padding(12.dp).size(40.dp).clip(CircleShape).background(content),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = container, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 12.dp, bottom = 12.dp)) {
            Text(title, style = titleStyle, color = content, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(line, style = SongText, color = content.copy(alpha = 0.86f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Says in a few words why nobody from Spotify is in the row; a tap opens Friends, where there is room for the rest. */
@Composable
private fun NoteTile(title: String, line: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val sunny = MaterialShapes.Sunny.toShape()
    Column(
        Modifier
            .width(FriendCardWidth)
            .aspectRatio(1f)
            .clip(CardShape)
            .border(1.dp, scheme.outlineVariant, CardShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(Modifier.size(28.dp).clip(sunny).background(scheme.surfaceContainerHighest))
        Column {
            Text(title, style = NameText, color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(line, style = SongText, color = scheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ─── This week ────────────────────────────────────────────────────────────────────────────

/**
 * The week's race. Alone, it is the listener's own total, big, and an invitation; with friends, the top [maxRows] as growing
 * bars (null = everyone), and "+N more" opens the rest.
 */
@Composable
fun WeekRaceCard(
    entries: List<LeaderboardEntry>,
    hasFriends: Boolean,
    maxRows: Int?,
    onInvite: () -> Unit,
    onSeeAll: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .clip(RaceShape)
            .background(scheme.surfaceContainer)
            .padding(16.dp)
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("This week", style = RedesignType.RowTitle, color = scheme.onSurface, modifier = Modifier.weight(1f))
            Text(
                "Resets Monday",
                style = PillText,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.clip(PillShape).background(scheme.surfaceContainerHighest).padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
        val me = entries.firstOrNull { it.isMe }
        if (!hasFriends || entries.size <= 1) {
            SoloWeek(minutes = me?.minutes, onInvite = onInvite)
            return@Column
        }
        val shown = if (maxRows != null) entries.take(maxRows) else entries
        val top = entries.maxOf { it.minutes }.coerceAtLeast(1)
        shown.forEachIndexed { index, entry ->
            RaceRow(rank = index + 1, entry = entry, fraction = entry.minutes.toFloat() / top, order = index)
        }
        val more = entries.size - shown.size
        if (more > 0 && onSeeAll != null) {
            Text(
                "+$more more",
                style = RedesignType.Label,
                color = scheme.primary,
                modifier = Modifier.clip(PillShape).clickable(role = Role.Button, onClick = onSeeAll).padding(horizontal = 4.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun SoloWeek(minutes: Int?, onInvite: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val numberStyle = flexStyle(BigNumberBase, BigNumberSpec)
    Row(verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(
                if (minutes == null) "…" else FriendsFormat.minutes(minutes),
                style = numberStyle,
                color = scheme.primary,
                maxLines = 1,
            )
            Text("of music so far. Invite friends to race.", style = SongText, color = scheme.onSurfaceVariant)
        }
    }
    Row(
        modifier = Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(scheme.primary)
            .clickable(role = Role.Button, onClick = onInvite)
            .padding(start = 14.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.Share, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(18.dp))
        Text("Invite friends", style = RedesignType.Label, color = scheme.onPrimary)
    }
}

@Composable
private fun RaceRow(rank: Int, entry: LeaderboardEntry, fraction: Float, order: Int) {
    val scheme = MaterialTheme.colorScheme
    val rankStyle = flexStyle(RankBase, RankSpec)
    val progress = remember { Animatable(0f) }
    val target = fraction.coerceIn(0.03f, 1f)
    LaunchedEffect(target) {
        if (progress.value == 0f) delay(order * 60L)
        progress.animateTo(target, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessVeryLow))
    }
    val barColor = if (entry.isMe) scheme.primary else if (rank == 1) scheme.tertiary else scheme.secondary
    val barBrush = remember(barColor, scheme.primary, rank, entry.isMe) {
        if (rank == 1 && !entry.isMe) Brush.horizontalGradient(listOf(scheme.tertiary, scheme.primary))
        else Brush.horizontalGradient(listOf(barColor, barColor))
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "$rank",
            style = rankStyle,
            color = if (rank == 1) scheme.primary else scheme.onSurfaceVariant,
            modifier = Modifier.width(20.dp),
        )
        FriendAvatar(entry.name, entry.imageUrl, 36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    entry.name,
                    style = NameText.copy(fontWeight = if (entry.isMe) FontWeight.Bold else FontWeight.Medium),
                    color = if (entry.isMe) scheme.primary else scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(FriendsFormat.minutes(entry.minutes), style = SongText, color = scheme.onSurfaceVariant, maxLines = 1)
            }
            Box(Modifier.fillMaxWidth().height(8.dp).clip(BarShape).background(scheme.surfaceContainerHighest)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progress.value).clip(BarShape).background(barBrush))
            }
        }
    }
}
