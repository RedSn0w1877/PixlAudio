package com.theveloper.pixelplay.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.listenparty.ListenPartyController
import com.theveloper.pixelplay.data.listenparty.NearbyParty
import com.theveloper.pixelplay.data.songtap.SongTapSettings
import com.theveloper.pixelplay.listenparty.PartyMember
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

/** Listen Party's screen, pill, menu row and settings: a handle on [ListenPartyController], which keeps the party across screens. */
@HiltViewModel
class ListenPartyViewModel @Inject constructor(
    private val party: ListenPartyController,
    songTap: SongTapSettings,
) : ViewModel() {

    val ui = party.ui

    /** The name the other phones see: the one from Song Tap's settings. */
    val name = songTap.name.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), songTap.defaultName())

    fun look(on: Boolean) = party.look(on)
    fun start() = party.startHosting()
    fun end() = party.end()
    fun letIn(conn: Int) = party.letIn(conn)
    fun notNow(conn: Int) = party.notNow(conn)
    fun remove(member: PartyMember) = party.remove(member)
    fun join(open: NearbyParty) = party.join(open)
    fun joinScanned(text: String): Boolean = party.joinScanned(text)
    fun leave() = party.leave()
    fun setHeld(held: Boolean) = party.setHeld(held)
    fun nudge(ms: Int) = party.setNudgeMs(ms)
    fun saveNudge() = party.saveNudge()
    fun syncDetails() = party.syncDetails()
    fun clearNotice() = party.clearNotice()
}
