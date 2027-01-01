package com.theveloper.pixelplay.data.listenparty

import com.theveloper.pixelplay.listenparty.AnchorTracker
import com.theveloper.pixelplay.listenparty.GuestStage
import com.theveloper.pixelplay.listenparty.GuestStatus
import com.theveloper.pixelplay.listenparty.LocalLine
import com.theveloper.pixelplay.listenparty.PartyEnd
import com.theveloper.pixelplay.listenparty.PartyGuest
import com.theveloper.pixelplay.listenparty.PartyHost
import com.theveloper.pixelplay.listenparty.PartyInvite
import com.theveloper.pixelplay.listenparty.PartyMember
import com.theveloper.pixelplay.listenparty.PartyRules
import com.theveloper.pixelplay.listenparty.PartyText
import com.theveloper.pixelplay.listenparty.PartyTimeline
import com.theveloper.pixelplay.listenparty.PartyTrack
import com.theveloper.pixelplay.listenparty.SyncController
import com.theveloper.pixelplay.listenparty.SyncDetails
import com.theveloper.pixelplay.listenparty.net.PartyClient
import com.theveloper.pixelplay.listenparty.net.PartyServer
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.SecureRandom
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Listen Party (docs/listen-party-spec.md): two to four phones in one room play one song together. One phone is the host and
 * plays as always; the others hear the same bytes, sent over the Wi-Fi they share, at the same moment.
 *
 * This is the one place that knows a party's state on this phone; everything here runs on [main]. The rules are `:listenparty`'s
 * ([PartyHost], [PartyGuest], [SyncController]); the sockets are [PartyServer] and [PartyClient]; a guest's sound is
 * [PartySound]. Nothing runs unless the screen is open or a party is on.
 *
 * @param clockUs a monotonic clock that goes on while the phone sleeps, the one [PartySound]'s positions are stamped with
 */
class ListenPartyController(
    private val deck: PartyDeck,
    private val newSongs: () -> PartySongs,
    private val radio: PartyRadio,
    private val newSound: (onHeld: () -> Unit) -> PartySound,
    private val foreground: PartyForeground,
    private val prefs: PartyPrefs,
    private val clockUs: () -> Long,
    private val presence: ListenPartyPresence,
    main: CoroutineDispatcher,
    /** "Android 1.0", for the sync details. */
    private val appName: String = "Android",
) {
    private val scope = CoroutineScope(SupervisorJob() + main)

    private val _ui = MutableStateFlow(ListenPartyUiState())
    val ui: StateFlow<ListenPartyUiState> = _ui.asStateFlow()

    private val _position = MutableStateFlow<PartyPosition?>(null)

    /** A guest's place in the party's song, for the lock screen; null when there is nothing to show. */
    val position: StateFlow<PartyPosition?> = _position.asStateFlow()

    private val mode get() = _ui.value.mode
    private var loop: Job? = null
    private var looking: Job? = null

    // Host
    private var server: PartyServer? = null
    private var songs: PartySongs? = null
    private var anchor = AnchorTracker()
    private var told: PartyTrack? = null
    private var toldNext: PartyTrack? = null
    private var lastPosUs = 0L
    private var emptySinceUs: Long? = null
    private var code = ""
    private var addressAtUs = 0L

    // Guest
    private var client: PartyClient? = null
    private var sound: PartySound? = null
    private val sync = SyncController()
    private var ownMusicWasQuiet = false
    private var link = GuestLink("")

    /** What the party's thread and the main thread tell each other. One per party: an old party's last words stay in its own. */
    private class GuestLink(hostName: String) {
        @Volatile var view = GuestView(hostName = hostName)
        @Volatile var report: Pair<GuestStatus, Long?> = GuestStatus.LOADING to null

        /** The last known difference to the host's clock: right after coming back it is measured afresh, and the music goes on. */
        @Volatile var offsetUs: Long? = null

        /** How well that is known, for the sync details: the most it can be wrong by, the best and the last round trip. */
        @Volatile var clock: Triple<Long, Long, Long>? = null
    }

    private data class GuestView(
        val stage: GuestStage = GuestStage.CONNECTING,
        val end: PartyEnd? = null,
        val hostName: String = "",
        val members: List<PartyMember> = emptyList(),
        val track: PartyTrack? = null,
        val next: PartyTrack? = null,
        val timeline: PartyTimeline? = null,
        val trackUrl: String? = null,
        val nextUrl: String? = null,
    ) {
        fun urlOf(key: String): String? = if (track?.key == key) trackUrl else if (next?.key == key) nextUrl else null
    }

    init {
        scope.launch { _ui.collect { presence.now.value = ListenPartyPresence.Now(it.mode, it.members.size, it.requests.firstOrNull()) } }
        scope.launch { prefs.nudgeMs().let { saved -> _ui.update { it.copy(nudgeMs = saved) } } }
    }

    fun clearNotice() = _ui.update { it.copy(notice = null) }

    fun setNudgeMs(ms: Int) {
        val clean = ms.coerceIn(-PartyRules.MAX_NUDGE_MS, PartyRules.MAX_NUDGE_MS)
        _ui.update { it.copy(nudgeMs = clean) }
    }

    /** The slider was let go of. */
    fun saveNudge() {
        val ms = _ui.value.nudgeMs
        scope.launch { prefs.setNudgeMs(ms) }
    }

    // Looking around

    /** While the Listen Party screen is up. Finds nothing during a party of its own. */
    fun look(on: Boolean) {
        if (!on || mode != PartyMode.IDLE) {
            looking?.cancel()
            looking = null
            if (_ui.value.nearby.isNotEmpty()) _ui.update { it.copy(nearby = persistentListOf()) }
            return
        }
        if (looking != null) return
        looking = scope.launch {
            radio.nearby().collect { found ->
                if (mode == PartyMode.IDLE) _ui.update { it.copy(nearby = found.toImmutableList()) }
            }
        }
    }

    // Hosting

    fun startHosting() {
        if (mode != PartyMode.IDLE) return
        if (deck.isRemote) return refuse(PartyNotice.Kind.REMOTE_FIRST)
        look(false)
        anchor = AnchorTracker()
        told = null
        toldNext = null
        lastPosUs = 0
        emptySinceUs = null
        addressAtUs = 0
        _ui.update { ListenPartyUiState(mode = PartyMode.HOSTING, nudgeMs = it.nudgeMs) }
        foreground.start()
        // Guests follow one song at a time: a crossfade would be two.
        deck.setHosting(true)
        loop = scope.launch {
            val name = PartyText.clean(prefs.name(), PartyRules.MAX_NAME).ifEmpty { "Phone" }
            val fresh = withContext(Dispatchers.IO) { newSongs() }
            code = secret(10)
            val host = PartyHost(secret(12), name, PLATFORM, code, newToken = { secret(32) })
            val opened = PartyServer(host, clockUs, audio = fresh::fileOf, onChanged = { changed ->
                val members = changed.members().toImmutableList()
                val requests = changed.requests().toImmutableList()
                scope.launch {
                    if (mode == PartyMode.HOSTING) _ui.update { it.copy(members = members, requests = requests) }
                }
            })
            songs = fresh
            server = opened
            _ui.update { it.copy(members = persistentListOf(host.members().first())) }
            val started = withContext(Dispatchers.IO) {
                try {
                    opened.start()
                    true
                } catch (e: IOException) {
                    Timber.w(e, "listen party: the port could not be opened")
                    false
                }
            }
            if (!started) return@launch endParty(PartyNotice(PartyNotice.Kind.COULD_NOT_START))
            radio.announce(name, host.partyId, opened.port)
            while (isActive) {
                hostTick(opened, fresh)
                delay(TICK_MS)
            }
        }
    }

    fun letIn(conn: Int) {
        server?.run { it.approve(conn) }
    }

    fun notNow(conn: Int) {
        server?.run { it.deny(conn, clockUs()) }
    }

    fun remove(member: PartyMember) {
        server?.run { it.remove(member.id, clockUs()) }
    }

    /** Ten times a second: what is heard here, and where in it. */
    private fun hostTick(server: PartyServer, songs: PartySongs) {
        if (deck.isRemote) return endParty(PartyNotice(PartyNotice.Kind.REMOTE_FIRST))
        val before = clockUs()
        val now = deck.read()
        val after = clockUs()
        showAddress(server, after)
        val song = now.current
        showSong(song)
        val id = song?.id
        if (song == null || id == null || !PartyText.isKey(id)) {
            tell(server, null, null)
            return closeWhenEmpty(playing = false, nowUs = after)
        }
        // Nobody to send it to yet: the next song is not fetched on their account. The same song again needs no second name.
        val following = now.next?.takeIf { it.id != null && it.id != id && _ui.value.members.size > 1 }
        songs.want(listOfNotNull(id, following?.id))
        val mime = songs.mimeOf(id)
        if (mime != null) {
            val nextMime = following?.id?.let(songs::mimeOf)
            tell(server, trackOf(song, id, mime), if (following?.id != null && nextMime != null) trackOf(following, following.id, nextMime) else null)
        }
        val key = told?.key
        // Interrupted between the two readings of the clock: the position belongs to neither.
        if (key != null && after - before < 4_000) {
            // Until the guests can have the new song they wait on the old one.
            val isTold = key == id
            val playing = isTold && now.playing
            if (isTold) lastPosUs = now.positionMs * 1_000
            val rate = if (playing) (now.speed.toDouble() * PartyTimeline.NORMAL_PPM).toLong() else PartyTimeline.NORMAL_PPM
            val line = anchor.sample(key, playing, lastPosUs, before + (after - before) / 2, rate)
            if (line != null) server.run { it.setTimeline(line) }
        }
        closeWhenEmpty(now.playing, after)
    }

    private fun trackOf(song: DeckSong, id: String, mime: String) = PartyTrack(
        key = id,
        title = PartyText.clean(song.title, PartyRules.MAX_TEXT),
        artist = PartyText.clean(song.artist, PartyRules.MAX_TEXT),
        album = PartyText.clean(song.album, PartyRules.MAX_TEXT),
        artUrl = PartyText.artUrl(song.artUrl),
        durationMs = maxOf(song.durationMs, 0L),
        mime = mime,
    )

    private fun tell(server: PartyServer, track: PartyTrack?, next: PartyTrack?) {
        // A length that is only known later is not another song.
        if (track == told && next == toldNext) return
        told = track
        toldNext = next
        if (track == null) {
            anchor.clear()
            server.run { it.setTimeline(null) }
        }
        server.run { it.setTracks(track, next) }
    }

    private fun showAddress(server: PartyServer, nowUs: Long) {
        if (addressAtUs != 0L && nowUs - addressAtUs < ADDRESS_EVERY_US) return
        addressAtUs = nowUs
        val invite = radio.address()?.let { PartyInvite(it, server.port, code).encode() }
        if (invite != _ui.value.invite) _ui.update { it.copy(invite = invite) }
    }

    private fun showSong(song: DeckSong?) {
        val shown = song?.let { PartySongUi(it.id.orEmpty(), it.title, it.artist, it.album, it.artUrl, it.durationMs) }
        if (shown != _ui.value.song) _ui.update { it.copy(song = shown) }
    }

    /** A party nobody joined, with nothing playing, closes by itself. */
    private fun closeWhenEmpty(playing: Boolean, nowUs: Long) {
        val state = _ui.value
        if (playing || state.members.size > 1 || state.requests.isNotEmpty()) {
            emptySinceUs = null
            return
        }
        val since = emptySinceUs
        if (since == null) emptySinceUs = nowUs
        else if (nowUs - since > EMPTY_FOR_US) endParty(PartyNotice(PartyNotice.Kind.CLOSED_EMPTY))
    }

    // Joining

    fun join(party: NearbyParty) = join(party.address, code = "", hostName = party.name)

    /** What the camera read. False when it is not a Listen Party code. */
    fun joinScanned(text: String): Boolean {
        val invite = PartyInvite.parse(text) ?: return false
        if (mode != PartyMode.IDLE) return true
        // Only digits and dots got through: this looks nothing up.
        join(InetSocketAddress(InetAddress.getByName(invite.host), invite.port), invite.code, hostName = "")
        return true
    }

    private fun join(address: InetSocketAddress, code: String, hostName: String) {
        if (mode != PartyMode.IDLE) return
        if (deck.isRemote) return refuse(PartyNotice.Kind.REMOTE_FIRST)
        look(false)
        deck.pause()
        ownMusicWasQuiet = false
        val link = GuestLink(hostName)
        this.link = link
        sync.newParty()
        _position.value = null
        _ui.update { ListenPartyUiState(mode = PartyMode.GUEST, hostName = hostName, nudgeMs = it.nudgeMs) }
        foreground.start()
        val sound = newSound { setHeld(true) }
        this.sound = sound
        loop = scope.launch {
            val name = PartyText.clean(prefs.name(), PartyRules.MAX_NAME).ifEmpty { "Phone" }
            val rules = PartyGuest(secret(16), name, PLATFORM, code)
            lateinit var made: PartyClient
            made = PartyClient(
                address, rules, clockUs,
                report = {
                    // Twenty times a second on the party's thread: also where the measured clock is picked up.
                    val clock = rules.clock
                    clock.offsetUs()?.let { link.offsetUs = it }
                    link.clock = clock.boundUs()?.let { Triple(it, clock.bestRttUs() ?: 0, clock.lastRttUs() ?: 0) }
                    link.report
                },
                onChanged = { guest ->
                    link.view = GuestView(
                        guest.stage, guest.end, guest.hostName, guest.members, guest.track, guest.next, guest.playable(),
                        guest.track?.let(made::url), guest.next?.let(made::url),
                    )
                    scope.launch { if (client === made) guestChanged() }
                },
            )
            client = made
            made.start()
            while (isActive) {
                guestTick(sound)
                delay(TICK_MS)
            }
        }
    }

    private fun guestChanged() {
        if (mode != PartyMode.GUEST) return
        val now = link.view
        if (now.stage == GuestStage.ENDED) return endParty(PartyNotice.of(now.end, _ui.value.hostName))
        _ui.update { old ->
            old.copy(
                stage = now.stage,
                hostName = now.hostName.ifEmpty { old.hostName },
                members = now.members.toImmutableList(),
                song = now.track?.let { PartySongUi(it.key, it.title, it.artist, it.album, it.artUrl.ifEmpty { null }, it.durationMs) },
                playing = now.timeline?.playing == true,
            )
        }
        showPosition(now)
    }

    /** Ten times a second: is this phone where the host is? */
    private fun guestTick(sound: PartySound) {
        val own = deck.read()
        if (own.playing) {
            // The listener started music of their own: that is leaving. (Its last moments right after joining are not.)
            if (ownMusicWasQuiet) return leave(PartyNotice(PartyNotice.Kind.LEFT_FOR_OWN_MUSIC))
        } else {
            ownMusicWasQuiet = true
        }
        val now = link.view
        val inside = now.stage == GuestStage.IN || now.stage == GuestStage.RECONNECTING
        if (!inside || _ui.value.held) return show(GuestStatus.PAUSED, null)
        val (player, nowUs) = sound.snapshot()
        val commands = sync.tick(nowUs, link.offsetUs, now.timeline, now.track?.durationMs ?: 0L, _ui.value.nudgeMs * 1_000L, player)
        for (command in commands) sound.carryOut(command, now::urlOf)
        if (player.key != null && player.key == now.track?.key && (player.ready || player.playing)) sound.setNext(now.next?.key, now::urlOf)
        show(sync.status, sync.driftUs)
        if (_position.value == null) showPosition(now)
    }

    /** How this phone keeps time as a guest, for the listener to read and to send; null in no party. */
    fun syncDetails(): SyncDetails? {
        val facts = sound?.facts ?: return null
        val clock = link.clock
        return SyncDetails(
            nowUs = clockUs(), app = appName, status = sync.status, driftUs = sync.driftUs, startCompensationUs = sync.startCompensationUs,
            starts = sync.starts, gaps = sync.gaps, clockBoundUs = clock?.first, bestRttUs = clock?.second, lastRttUs = clock?.third,
            player = facts.kind, fetchedPercent = facts.fetchedPercent, aheadMs = facts.aheadMs, latencyUs = null,
            nudgeMs = _ui.value.nudgeMs, notes = sync.notes,
        )
    }

    private fun show(status: GuestStatus, driftUs: Long?) {
        link.report = status to driftUs
        if (_ui.value.status != status) _ui.update { it.copy(status = status) }
    }

    private fun showPosition(now: GuestView) {
        val line = now.timeline
        val offset = link.offsetUs
        _position.value = if (line == null || offset == null) null
        else PartyPosition(LocalLine(line.posUs, line.atUs - offset, line.ratePpm), line.playing)
    }

    /** Pauses or resumes the party's music on this phone only. */
    fun setHeld(held: Boolean) {
        if (mode != PartyMode.GUEST || _ui.value.held == held) return
        _ui.update { it.copy(held = held) }
        if (held) sound?.hold() else sync.reset()
    }

    fun leave() = leave(null)

    private fun leave(notice: PartyNotice?) {
        if (mode != PartyMode.GUEST) return
        client?.close()
        endParty(notice)
    }

    // Ending

    /** The host ends the party for everyone. */
    fun end() {
        if (mode == PartyMode.HOSTING) endParty(null)
    }

    private fun endParty(notice: PartyNotice?) {
        val was = mode
        if (was == PartyMode.IDLE) return
        loop?.cancel()
        loop = null
        if (was == PartyMode.HOSTING) {
            radio.stopAnnouncing()
            server?.close()
            server = null
            songs?.close()
            songs = null
            deck.setHosting(false)
        } else {
            client = null
            sound?.release()
            sound = null
            _position.value = null
        }
        // Last: the notification goes by this.
        _ui.update { ListenPartyUiState(nudgeMs = it.nudgeMs, notice = notice) }
    }

    private fun refuse(kind: PartyNotice.Kind) = _ui.update { it.copy(notice = PartyNotice(kind)) }

    companion object {
        private const val PLATFORM = "android"
        private const val TICK_MS = 100L
        private const val ADDRESS_EVERY_US = 3_000_000L
        internal const val EMPTY_FOR_US = 20L * 60 * 1_000_000
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        private val random = SecureRandom()

        internal fun secret(length: Int): String = buildString(length) { repeat(length) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }
    }
}
