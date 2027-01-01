package com.theveloper.pixelplay.presentation.screens.home

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.recommendation.HomeMusicSection
import com.theveloper.pixelplay.data.social.LeaderboardEntry
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageRow
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.RowButton
import com.theveloper.pixelplay.presentation.components.newlook.RowCoverShape
import com.theveloper.pixelplay.presentation.components.newlook.RowCoverSize
import com.theveloper.pixelplay.presentation.components.newlook.SongCover
import com.theveloper.pixelplay.presentation.components.newlook.SongRowGap
import com.theveloper.pixelplay.presentation.components.newlook.SongRowHeight
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.icons.rememberIconMotion
import com.theveloper.pixelplay.presentation.social.FriendsFormat
import kotlinx.collections.immutable.ImmutableList

/** The rows bring their own padding of 8 to the side. */
private val RowInset = 8.dp

/**
 * The quiet list. What is a shelf of songs opens right under its row; everything else leads somewhere.
 *
 * @param opened which shelves are open, and [onOpen] opens or closes one.
 */
internal fun LazyListScope.more(
    content: HomeContent,
    opened: List<String>,
    onOpen: (String) -> Unit,
    widths: HomeWidths,
    colors: PageColors,
    ask: (HomeAsk) -> Unit,
) {
    val more = content.more
    item(key = "more", contentType = "head") { PartHead(stringResource(R.string.home_more), colors, widths, Modifier.animateItem()) }

    // What the app is doing, or would like to have.
    if (more.toKnow > 0) row("knowing") { Said(R.drawable.symbol_hourglass_top_24, stringResource(R.string.home_getting_to_know, more.known, more.toKnow), colors, it) }
    if (more.jobs > 0) row("jobs") {
        Plain(R.drawable.symbol_hourglass_top_24, stringResource(R.string.topbar_cd_active_jobs), more.jobs.toString(), { ask(HomeAsk.Jobs) }, colors, it)
    }

    val pick = more.pick
    if (pick != null) row("pick") { Covered(pick.title, pick.subtitle, pick.art, R.drawable.symbol_auto_awesome_24, { ask(HomeAsk.Pick) }, colors, it) }
    for (shelf in more.shelves) {
        val id = "shelf ${shelf.id}"
        row(id) { Shelf(shelf, id in opened, more.preparing == shelf.id, { onOpen(id) }, { shelf.songs.firstOrNull()?.let { ask(HomeAsk.PlaySong(shelf, it)) } }, colors, it) }
        if (id in opened) cards(id) { ShelfSongs(shelf, content.playing, widths, colors, ask, it) }
    }
    for (stations in more.stations) {
        val id = "stations ${stations.id}"
        row(id) {
            Covered(stations.title, stations.subtitle, stations.cards.firstOrNull()?.covers?.firstOrNull(), R.drawable.symbol_radio_24, { onOpen(id) }, colors, it, opened = id in opened)
        }
        if (id in opened) cards(id) { StationCards(stations, widths, colors, ask, it) }
    }
    if (more.added.isNotEmpty()) {
        row(ADDED) {
            Covered(stringResource(R.string.home_recently_added_title), more.added.first().title, more.added.first().albumArtUriString, R.drawable.symbol_music_note_24, { onOpen(ADDED) }, colors, it, opened = ADDED in opened)
        }
        if (ADDED in opened) cards(ADDED) { SongCards(more.added, content.playing, widths, colors, { ask(HomeAsk.PlayAdded(it)) }, it) }
    }

    row("endless") {
        Plain(
            icon = R.drawable.symbol_all_inclusive_24,
            title = stringResource(R.string.endless_title),
            second = stringResource(R.string.home_endless_line),
            onClick = { ask(HomeAsk.Endless) },
            colors = colors,
            modifier = it,
            onLongClick = { ask(HomeAsk.EndlessExplained) },
            onLongClickLabel = stringResource(R.string.endless_how_it_works),
        )
    }
    if (content.friends.areThere) row("race") {
        Plain(R.drawable.symbol_trophy_24, stringResource(R.string.home_race), raceLine(content.friends.race, content.friends.signedIn), { ask(HomeAsk.AllFriends) }, colors, it)
    }
    row("assistant") {
        val example = more.example
        Plain(
            icon = R.drawable.symbol_auto_awesome_24,
            title = stringResource(R.string.home_taizo_card_title),
            second = if (example.isNullOrBlank()) stringResource(R.string.home_taizo_card_example_plain) else stringResource(R.string.home_taizo_card_example, example),
            onClick = { ask(HomeAsk.Assistant) },
            colors = colors,
            modifier = it,
        )
    }
    row("stats") { Stats(more.stats, { ask(HomeAsk.Stats) }, colors, it) }
    row("spatial") { Plain(R.drawable.symbol_spatial_audio_24, stringResource(R.string.home_spatial_entry), "", { ask(HomeAsk.Spatial) }, colors, it) }
    row("shuffle all") { Plain(R.drawable.symbol_shuffle_24, stringResource(R.string.home_shuffle_all_link), "", { ask(HomeAsk.ShuffleAll) }, colors, it) }
    val looksAgain = more.looksAgain
    if (looksAgain != null) row("new picks") { Plain(R.drawable.symbol_refresh_24, stringResource(R.string.home_new_picks), "", { ask(HomeAsk.NewPicks) }, colors, it, busy = looksAgain) }
    if (more.offersHistory) row("history") {
        Plain(
            icon = R.drawable.symbol_history_24,
            title = stringResource(R.string.listening_history_home_card_title),
            second = stringResource(R.string.listening_history_home_card_body),
            onClick = { ask(HomeAsk.ImportHistory) },
            colors = colors,
            modifier = it,
            end = { ink -> RowButton(R.drawable.symbol_close_24, stringResource(R.string.listening_history_home_card_dismiss), ink) { ask(HomeAsk.NoHistory) } },
        )
    }
    row("news") { Plain(R.drawable.symbol_campaign_24, stringResource(R.string.home_whats_new), "", { ask(HomeAsk.WhatsNew) }, colors, it) }
    row("beta") { Plain(R.drawable.symbol_science_24, stringResource(R.string.home_beta_info), "", { ask(HomeAsk.AboutBeta) }, colors, it) }
}

private const val ADDED = "just added"

private fun LazyListScope.row(key: String, content: @Composable (Modifier) -> Unit) =
    item(key = key, contentType = "row") { content(Modifier.animateItem().padding(bottom = SongRowGap)) }

private fun LazyListScope.cards(of: String, content: @Composable (Modifier) -> Unit) =
    item(key = "$of songs", contentType = "cards") { content(Modifier.animateItem().padding(top = 8.dp, bottom = 16.dp)) }

/** A row that only says something. */
@Composable
private fun Said(@DrawableRes icon: Int, text: String, colors: PageColors, modifier: Modifier) {
    Row(
        modifier = modifier.padding(horizontal = HomeHeadMath.SIDE.dp).heightIn(min = SongRowHeight),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(RowCoverSize), Alignment.Center) { Icon(painterResource(icon), tint = colors.quiet, contentDescription = null, modifier = Modifier.size(24.dp)) }
        BasicText(text, style = PageText.RowTitle, color = colors.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** A row with an icon. */
@Composable
private fun Plain(
    @DrawableRes icon: Int,
    title: String,
    second: String,
    onClick: () -> Unit,
    colors: PageColors,
    modifier: Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    busy: Boolean = false,
    under: (@Composable () -> Unit)? = null,
    end: (@Composable (ColorProducer) -> Unit)? = null,
) {
    val motion = rememberIconMotion()
    PageRow(
        title = title,
        second = second,
        colors = colors,
        onClick = {
            motion.play()
            onClick()
        },
        modifier = modifier.padding(horizontal = HomeHeadMath.SIDE.dp - RowInset),
        onLongClick = onLongClick,
        onLongClickLabel = onLongClickLabel,
        under = under,
        end = end,
        titleLines = 2,
        secondLines = 3,
    ) { ink ->
        Box(Modifier.size(RowCoverSize), Alignment.Center) {
            if (busy) Busy(colors) else Icon(movingIcon(icon, motion), tint = ink, contentDescription = null, modifier = Modifier.size(24.dp))
        }
    }
}

/** A row with a picture. [opened]: what it holds comes up under it, null when it leads to a page. */
@Composable
private fun Covered(
    title: String,
    second: String,
    coverUri: String?,
    @DrawableRes missing: Int,
    onClick: () -> Unit,
    colors: PageColors,
    modifier: Modifier,
    opened: Boolean? = null,
    end: (@Composable (ColorProducer) -> Unit)? = null,
) {
    val state = if (opened == null) null else stringResource(if (opened) R.string.home_shelf_open else R.string.home_shelf_closed)
    PageRow(
        title = title,
        second = second,
        colors = colors,
        onClick = onClick,
        modifier = modifier
            .padding(horizontal = HomeHeadMath.SIDE.dp - RowInset)
            .then(if (state == null) Modifier else Modifier.semantics { stateDescription = state }),
        end = {
            end?.invoke(it)
            if (opened != null) Turning(opened, it)
        },
        // "Because you listened to" says nothing without the name that follows.
        titleLines = 2,
    ) { ink ->
        if (coverUri.isNullOrBlank()) Box(Modifier.size(RowCoverSize), Alignment.Center) { Icon(movingIcon(missing), tint = ink, contentDescription = null, modifier = Modifier.size(24.dp)) }
        else SongCover(coverUri, RowCoverSize, RowCoverShape, chosen = null, colors = colors)
    }
}

@Composable
private fun Shelf(shelf: HomeMusicSection, opened: Boolean, busy: Boolean, onOpen: () -> Unit, onPlay: () -> Unit, colors: PageColors, modifier: Modifier) {
    val play = stringResource(R.string.common_play) + ", " + shelf.title
    Covered(
        title = shelf.title,
        second = shelf.subtitle,
        coverUri = shelf.songs.firstOrNull()?.albumArtUriString,
        missing = R.drawable.symbol_music_note_24,
        onClick = onOpen,
        colors = colors,
        modifier = modifier,
        opened = opened,
        end = { ink -> if (busy) Box(Modifier.size(48.dp), Alignment.Center) { Busy(colors) } else RowButton(R.drawable.player_play_24, play, ink, onPlay) },
    )
}

/** The arrow at the end of a row that opens: to the side, and down once it is open. */
@Composable
private fun Turning(opened: Boolean, ink: ColorProducer) {
    val turn = animateFloatAsState(if (opened) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "shelf")
    Box(Modifier.padding(horizontal = 12.dp)) {
        Icon(movingIcon(R.drawable.symbol_arrow_forward_24), tint = ink, contentDescription = null, modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = 90f * turn.value })
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Busy(colors: PageColors) = LoadingIndicator(color = colors.target.primary, modifier = Modifier.size(32.dp))

@Composable
private fun Stats(stats: HomeStats?, onClick: () -> Unit, colors: PageColors, modifier: Modifier) {
    val length = if (stats == null) "" else "${stats.length} · ${stringResource(R.string.home_stats_overview_avg_per_day)}: ${stats.aDay}"
    val line = stats?.line
    val top = stats?.topSong
    Plain(
        icon = R.drawable.symbol_bar_chart_24,
        title = stringResource(R.string.home_stats_overview_title),
        second = line ?: length,
        onClick = onClick,
        colors = colors,
        modifier = modifier,
        under = if (line == null && top == null) null else {
            {
                if (line != null) Figures(length, colors)
                if (top != null) Figures("${stringResource(R.string.home_stats_overview_top_track)}: ${top.title}, ${stringResource(R.string.home_stats_overview_top_track_line, top.artist, top.plays)}", colors)
            }
        },
    )
}

@Composable
private fun Figures(text: String, colors: PageColors) =
    BasicText(text, style = PageText.RowSecond, color = colors.quiet, maxLines = 2, overflow = TextOverflow.Ellipsis)

/** Where the listener stands this week, or what it takes to be in the race. */
@Composable
private fun raceLine(race: ImmutableList<LeaderboardEntry>, signedIn: Boolean): String {
    if (!signedIn) return stringResource(R.string.home_race_sign_in)
    val place = remember(race) { race.indexOfFirst { it.isMe } }
    if (place < 0) return ""
    val minutes = FriendsFormat.minutes(race[place].minutes)
    return if (race.size > 1) stringResource(R.string.home_race_place, place + 1, race.size, minutes) else stringResource(R.string.home_race_alone, minutes)
}
