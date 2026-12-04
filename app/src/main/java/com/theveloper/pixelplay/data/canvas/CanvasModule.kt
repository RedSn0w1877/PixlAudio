package com.theveloper.pixelplay.data.canvas

import android.content.Context
import com.theveloper.pixelplay.BuildConfig
import com.theveloper.pixelplay.data.database.PixelPlayDatabase
import com.theveloper.pixelplay.data.database.SpotifyDao
import com.theveloper.pixelplay.data.network.lyrics.SongIsrcResolver
import com.theveloper.pixelplay.di.YouTubeOkHttpClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import okhttp3.OkHttpClient

/**
 * Wiring for animated covers. The HTTP client is the plain one (no app User-Agent override, no
 * cookies) shared with the stream code's connection pool; nothing about the listener is sent.
 * To add a source, implement [CanvasSource] and append it to the list in [provideResolver].
 */
@Module
@InstallIn(SingletonComponent::class)
object CanvasModule {

    @Provides
    @Singleton
    fun provideCanvasHttp(@YouTubeOkHttpClient client: OkHttpClient): CanvasHttp =
        OkHttpCanvasHttp(client.newBuilder().followRedirects(true).build())

    @Provides
    @Singleton
    fun provideTokenProvider(
        @ApplicationContext context: Context,
        http: CanvasHttp,
    ): CatalogTokenProvider = CatalogTokenProvider(
        http = http,
        store = PrefsCanvasTokenStore(context),
        configuredToken = BuildConfig.APPLE_MUSIC_DEVELOPER_TOKEN,
    )

    @Provides
    @Singleton
    fun provideResolver(
        database: PixelPlayDatabase,
        http: CanvasHttp,
        tokens: CatalogTokenProvider,
    ): CanvasResolver = CanvasResolver(
        sources = listOf(CatalogCanvasSource(http, tokens)),
        cache = RoomCanvasCacheStore(database.animatedCoverDao()),
    )

    @Provides
    @Singleton
    fun provideVideoCache(
        @ApplicationContext context: Context,
        http: CanvasHttp,
    ): CanvasVideoCache = CanvasVideoCache(context, http)

    @Provides
    @Singleton
    fun provideIsrcFinder(
        http: CanvasHttp,
        tokens: CatalogTokenProvider,
        isrcResolver: SongIsrcResolver,
        spotifyDao: SpotifyDao,
    ): CanvasIsrcFinder = CanvasIsrcFinder(
        fromLibrary = { song -> isrcResolver.isrcFor(song) },
        search = CatalogIsrcSearch(http, tokens),
        remember = { song, isrc ->
            // Songs with a Spotify row (real or synthetic YouTube Music id) get it stored; files keep the in-memory answer.
            song.spotifyId?.takeIf { it.isNotBlank() }?.let { spotifyDao.setIsrcWhereMissing(it, isrc) }
        },
    )
}
