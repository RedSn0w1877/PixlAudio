package com.theveloper.pixelplay.data.listenparty

import com.theveloper.pixelplay.listenparty.GuestStage
import com.theveloper.pixelplay.listenparty.GuestStatus
import com.theveloper.pixelplay.listenparty.JoinRequest
import com.theveloper.pixelplay.listenparty.LocalLine
import com.theveloper.pixelplay.listenparty.PartyEnd
import com.theveloper.pixelplay.listenparty.PartyMember
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.MutableStateFlow

enum class PartyMode { IDLE, HOSTING, GUEST }

/** The song a party plays, as its screen and the lock screen show it. */
data class PartySongUi(val key: String, val title: String, val artist: String, val album: String, val artUrl: String?, val durationMs: Long)

/** Why a party ended or could not start; [name] is the host's, empty when it is not known. The words are in `strings_listenparty.xml`. */
data class PartyNotice(val kind: Kind, val name: String = "") {
    enum class Kind {
        REMOTE_FIRST, COULD_NOT_START, CLOSED_EMPTY, LEFT_FOR_OWN_MUSIC,
        OVER, REMOVED, FULL, DENIED, TIMEOUT, BUSY, VERSION, UNREACHABLE, LOST, BAD,
    }

    companion object {
        /** Null when the listener left by choice. */
        fun of(end: PartyEnd?, host: String): PartyNotice? {
            val kind = when (end) {
                null, PartyEnd.LEFT -> return null
                PartyEnd.OVER -> Kind.OVER
                PartyEnd.REMOVED -> Kind.REMOVED
                PartyEnd.FULL -> Kind.FULL
                PartyEnd.DENIED -> Kind.DENIED
                PartyEnd.TIMEOUT -> Kind.TIMEOUT
                PartyEnd.BUSY -> Kind.BUSY
                PartyEnd.VERSION -> Kind.VERSION
                PartyEnd.UNREACHABLE -> Kind.UNREACHABLE
                PartyEnd.LOST -> Kind.LOST
                PartyEnd.BAD -> Kind.BAD
            }
            return PartyNotice(kind, host)
        }
    }
}

data class ListenPartyUiState(
    val mode: PartyMode = PartyMode.IDLE,
    val nearby: ImmutableList<NearbyParty> = persistentListOf(),
    val members: ImmutableList<PartyMember> = persistentListOf(),
    val song: PartySongUi? = null,
    // Hosting
    val requests: ImmutableList<JoinRequest> = persistentListOf(),
    /** What the code on the screen says; null without a Wi-Fi address. */
    val invite: String? = null,
    // Guest
    val stage: GuestStage = GuestStage.CONNECTING,
    val hostName: String = "",
    val status: GuestStatus = GuestStatus.LOADING,
    /** The host's music is moving. */
    val playing: Boolean = false,
    /** Paused on this phone only (its own button, the lock screen, headphones pulled out). */
    val held: Boolean = false,
    /** The timing slider, positive plays earlier. */
    val nudgeMs: Int = 0,
    val notice: PartyNotice? = null,
)

/**
 * Whether this phone is in a party, for the parts of the app that are there from the first second (the pill over the shell): asking
 * it builds nothing of the party itself.
 */
@Singleton
class ListenPartyPresence @Inject constructor() {
    /** @param asking who waits at the door the longest. */
    data class Now(val mode: PartyMode = PartyMode.IDLE, val phones: Int = 0, val asking: JoinRequest? = null)

    val now = MutableStateFlow(Now())
}

/** Where the party's song is, on this phone's clock (µs): what the lock screen's position is drawn from. */
data class PartyPosition(val line: LocalLine, val playing: Boolean)
