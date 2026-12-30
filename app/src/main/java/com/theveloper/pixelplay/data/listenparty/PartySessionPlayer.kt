package com.theveloper.pixelplay.data.listenparty

import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.theveloper.pixelplay.listenparty.PartyTimeline

/**
 * What the lock screen and the headphones' buttons see on a guest: the party's song, and play / pause for this phone only.
 * Everything else belongs to the host.
 */
@OptIn(UnstableApi::class)
class PartySessionPlayer(private val setHeld: (Boolean) -> Unit) : SimpleBasePlayer(Looper.getMainLooper()) {
    private var ui = ListenPartyUiState()
    private var position: PartyPosition? = null

    fun show(ui: ListenPartyUiState, position: PartyPosition?) {
        this.ui = ui
        this.position = position
        invalidateState()
    }

    override fun getState(): State {
        val song = ui.song
        val builder = State.Builder().setAvailableCommands(COMMANDS)
        if (song == null) return builder.setPlaybackState(Player.STATE_IDLE).build()
        val about = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.artist)
            .setAlbumTitle(song.album)
            .setArtworkUri(song.artUrl?.toUri())
            .build()
        val moving = position?.playing == true && !ui.held
        val at = position
        val nowMs = at?.let { maxOf(0L, (if (it.playing) it.line.posAt(partyClockUs()) else it.line.posUs) / 1_000) } ?: 0L
        val speed = (at?.line?.ratePpm ?: PartyTimeline.NORMAL_PPM).toFloat() / PartyTimeline.NORMAL_PPM
        return builder
            .setPlaylist(
                listOf(
                    MediaItemData.Builder(song.key)
                        .setMediaItem(MediaItem.Builder().setMediaId(song.key).setMediaMetadata(about).build())
                        .setMediaMetadata(about)
                        .setDurationUs(if (song.durationMs > 0) song.durationMs * 1_000 else C.TIME_UNSET)
                        .build(),
                ),
            )
            .setCurrentMediaItemIndex(0)
            .setPlaybackState(Player.STATE_READY)
            .setPlayWhenReady(moving, Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
            .setContentPositionMs(if (moving) PositionSupplier.getExtrapolating(nowMs, speed) else PositionSupplier.getConstant(nowMs))
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        setHeld(!playWhenReady)
        ui = ui.copy(held = !playWhenReady)
        return Futures.immediateVoidFuture()
    }

    private companion object {
        val COMMANDS: Player.Commands = Player.Commands.Builder()
            .addAll(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA)
            .build()
    }
}
