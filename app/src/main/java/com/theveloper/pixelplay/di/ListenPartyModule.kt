package com.theveloper.pixelplay.di

import android.content.Context
import com.theveloper.pixelplay.BuildConfig
import com.theveloper.pixelplay.data.listenparty.CatalogPartySongSource
import com.theveloper.pixelplay.data.listenparty.EnginePartyDeck
import com.theveloper.pixelplay.data.listenparty.ExoPartySound
import com.theveloper.pixelplay.data.listenparty.ListenPartyController
import com.theveloper.pixelplay.data.listenparty.ListenPartyPresence
import com.theveloper.pixelplay.data.listenparty.PartyDiscovery
import com.theveloper.pixelplay.data.listenparty.PartySongs
import com.theveloper.pixelplay.data.listenparty.ServicePartyForeground
import com.theveloper.pixelplay.data.listenparty.StoredPartyPrefs
import com.theveloper.pixelplay.data.listenparty.partyClockUs
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers

/** Listen Party's controller with the real phone behind it. */
@Module
@InstallIn(SingletonComponent::class)
object ListenPartyModule {
    @Provides
    @Singleton
    fun controller(
        @ApplicationContext context: Context,
        deck: EnginePartyDeck,
        source: CatalogPartySongSource,
        radio: PartyDiscovery,
        foreground: ServicePartyForeground,
        prefs: StoredPartyPrefs,
        presence: ListenPartyPresence,
    ): ListenPartyController = ListenPartyController(
        deck = deck,
        newSongs = { PartySongs(File(context.cacheDir, "listen-party"), source) { partyClockUs() / 1_000 } },
        radio = radio,
        newSound = { onHeld -> ExoPartySound(context, onHeld) },
        foreground = foreground,
        prefs = prefs,
        clockUs = ::partyClockUs,
        presence = presence,
        main = Dispatchers.Main.immediate,
        appName = "Android ${BuildConfig.VERSION_NAME}",
    )
}
