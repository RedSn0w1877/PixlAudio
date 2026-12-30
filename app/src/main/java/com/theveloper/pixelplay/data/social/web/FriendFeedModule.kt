package com.theveloper.pixelplay.data.social.web

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import com.theveloper.pixelplay.di.SpotifyWebOkHttpClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import okhttp3.OkHttpClient
import timber.log.Timber

/** Puts the friend feed together: its parts take plain interfaces, so tests build the same thing without a phone. */
@Module
@InstallIn(SingletonComponent::class)
object FriendFeedModule {

    @Provides
    @Singleton
    fun provideWebTransport(@SpotifyWebOkHttpClient client: OkHttpClient): OkHttpWebTransport = OkHttpWebTransport(client)

    @Provides
    fun provideFriendFeedDiagnostics(session: SpotifyWebSession, transport: OkHttpWebTransport): FriendFeedDiagnostics =
        FriendFeedDiagnostics(session, transport, transport)

    @Provides
    @Singleton
    fun provideSpotifyFriendFeed(
        @ApplicationContext context: Context,
        session: SpotifyWebSession,
        transport: OkHttpWebTransport,
    ): SpotifyFriendFeed {
        val onError = CoroutineExceptionHandler { _, e -> Timber.tag("FriendFeed").e(e, "friend feed task failed") }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + onError)
        val tokens = WebPlayerTokenProvider(session, transport)
        val api = SpclientApi(tokens, transport)
        return SpotifyFriendFeed(
            session = session,
            tokens = tokens,
            api = api,
            directory = FriendDirectory(api, FileTextStore(File(context.filesDir, "friends_feed_details.json")), scope),
            push = FriendPushChannel(tokens, api, transport),
            store = FileTextStore(File(context.filesDir, "friends_feed.json")),
            networkBack = networkBack(context),
            scope = scope,
            io = Dispatchers.IO,
        )
    }

    private fun networkBack(context: Context): Flow<Unit> = callbackFlow {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(Unit)
            }
        }
        // Without it the feed still comes back on its own, only a little later.
        val registered = runCatching { connectivity?.registerDefaultNetworkCallback(callback) }.isSuccess
        awaitClose { if (registered) runCatching { connectivity?.unregisterNetworkCallback(callback) } }
    }.conflate()
}
