package com.theveloper.pixelplay.presentation.screens.home

import androidx.compose.runtime.Immutable
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.recommendation.HomeMusicSection
import com.theveloper.pixelplay.data.social.FriendRow
import com.theveloper.pixelplay.data.social.LeaderboardEntry
import com.theveloper.pixelplay.data.social.web.FriendFeedState
import com.theveloper.pixelplay.presentation.viewmodel.HeroUi
import com.theveloper.pixelplay.presentation.viewmodel.HomeShelfUi
import com.theveloper.pixelplay.presentation.viewmodel.StationCardUi
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/** All that Home shows, as plain values: a part that did not change is not composed again. */
@Immutable
internal data class HomeContent(
    val greeting: String,
    /** The first letter of the listener's name. Empty without an account, null while nobody knows yet. */
    val initial: String?,
    val mix: HomeMix,
    /** A thin library: three artists would give the mixes something to start from. */
    val wantsArtists: Boolean = false,
    /** What was played from last. Null until it is read. */
    val places: ImmutableList<HomePlace>? = null,
    /** There is a page with all that was played. */
    val hasPlays: Boolean = false,
    val mixes: ImmutableList<HomeMixTile> = persistentListOf(),
    val friends: HomeFriendsContent = HomeFriendsContent(),
    val fresh: HomeMusicSection? = null,
    /** Everything else that is new, behind the arrow of [fresh]. */
    val moreFresh: ImmutableList<HomeShelfUi> = persistentListOf(),
    val more: HomeMore = HomeMore(),
    /** The song that plays. */
    val playing: String? = null,
)

/** Today's mix. */
@Immutable
internal data class HomeMix(
    val name: String,
    val coverUri: String? = null,
    /** Who is in it. */
    val line: String = "",
    val state: State = State.READING,
    /** It has a page of its own. */
    val opens: Boolean = false,
    /** Another one is being mixed. */
    val mixing: Boolean = false,
    /** Where there is nothing, a sign-in would bring the music. */
    val canConnect: Boolean = false,
) {
    /** There is something at the top of the page that the greeting lies on: the cover, or a sign for it. */
    val hasPicture: Boolean get() = coverUri != null || state == State.READY

    enum class State {
        READING,
        READY,

        /** There is no music to mix. */
        NOTHING,
    }
}

/** A place that was played from: an album, a playlist, a mix, or just a song. */
@Immutable
internal data class HomePlace(val key: String, val title: String, val coverUri: String?)

/** A mix among those that are made for the listener. [busy]: it was tapped, and its songs are being fetched. */
@Immutable
internal data class HomeMixTile(val key: String, val title: String, val coverUri: String?, val busy: Boolean = false)

@Immutable
internal data class HomeFriendsContent(
    /** There is a sign-in that friends can come from. */
    val areThere: Boolean = false,
    val rows: ImmutableList<FriendRow> = persistentListOf(),
    val feed: FriendFeedState = FriendFeedState.NOT_CONNECTED,
    /** Inviting and the week's race need the library's own sign-in. */
    val signedIn: Boolean = false,
    /** This week's minutes, the longest first. */
    val race: ImmutableList<LeaderboardEntry> = persistentListOf(),
)

/** The quiet list at the end: all that Home can do and that has no place of its own further up. */
@Immutable
internal data class HomeMore(
    /** Something picked for today: a list, or a release. */
    val pick: HeroUi? = null,
    val shelves: ImmutableList<HomeMusicSection> = persistentListOf(),
    val stations: ImmutableList<HomeShelfUi.Stations> = persistentListOf(),
    val added: ImmutableList<Song> = persistentListOf(),
    /** The shelf whose songs are being fetched to play them. */
    val preparing: String? = null,
    val stats: HomeStats? = null,
    /** A song to name in the assistant's example. */
    val example: String? = null,
    /** How far the app is with getting to know the music: [known] of [toKnow]. */
    val known: Int = 0,
    val toKnow: Int = 0,
    /** How many things run in the background. */
    val jobs: Int = 0,
    /** The listener has never brought their Spotify history along. */
    val offersHistory: Boolean = false,
    /** Mixes and shelves can be looked for anew: whether that is being done. Null where the app plans them itself. */
    val looksAgain: Boolean? = null,
)

/**
 * The week so far.
 *
 * @param line a friendly word about it.
 * @param length how long the listener listened, and [aDay] what that makes for a day.
 */
@Immutable
internal data class HomeStats(val line: String?, val length: String, val aDay: String, val topSong: TopSong? = null) {
    @Immutable
    data class TopSong(val title: String, val artist: String, val plays: Int)
}

/** What the listener asks for with a tap on Home. */
internal sealed interface HomeAsk {
    data object OpenMix : HomeAsk
    data object PlayMix : HomeAsk
    data object ShuffleMix : HomeAsk
    data object NewMix : HomeAsk
    data object Connect : HomeAsk

    /** Nothing was there: look through the library once more. */
    data object LookAgain : HomeAsk
    data object Party : HomeAsk
    data object Settings : HomeAsk
    data object PickArtists : HomeAsk

    data object AllPlays : HomeAsk
    data class OpenPlace(val key: String) : HomeAsk
    data class OpenTile(val tile: HomeMixTile) : HomeAsk

    data object AllFriends : HomeAsk
    data object ConnectFriends : HomeAsk
    data object Invite : HomeAsk
    data class PlayFriend(val row: FriendRow) : HomeAsk
    data class FriendInSpotify(val row: FriendRow) : HomeAsk

    data class PlaySong(val shelf: HomeMusicSection, val song: Song) : HomeAsk
    data class PlayAdded(val song: Song) : HomeAsk

    /** The songs of a shelf were on the screen for a moment. */
    data class Saw(val shelf: String) : HomeAsk
    data class Station(val card: StationCardUi) : HomeAsk

    data object Pick : HomeAsk
    data object Endless : HomeAsk
    data object EndlessExplained : HomeAsk
    data object Assistant : HomeAsk
    data object Stats : HomeAsk
    data object Spatial : HomeAsk
    data object ShuffleAll : HomeAsk
    data object NewPicks : HomeAsk
    data object Jobs : HomeAsk
    data object ImportHistory : HomeAsk
    data object NoHistory : HomeAsk
    data object WhatsNew : HomeAsk
    data object AboutBeta : HomeAsk
}
