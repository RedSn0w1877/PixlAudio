package com.theveloper.pixelplay.data.artist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.theveloper.pixelplay.data.canvas.CanvasHttp
import com.theveloper.pixelplay.data.canvas.CatalogCanvasSource
import com.theveloper.pixelplay.data.canvas.CatalogClient
import com.theveloper.pixelplay.data.canvas.CatalogTokenProvider
import com.theveloper.pixelplay.di.YouTubeOkHttpClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber

/** Over the client without the app's own User-Agent and without cookies, as the moving covers. */
@Module
@InstallIn(SingletonComponent::class)
object ArtistModule {
    @Provides
    @Singleton
    fun provideArtistPages(
        @ApplicationContext context: Context,
        http: CanvasHttp,
        tokens: CatalogTokenProvider,
        @YouTubeOkHttpClient client: OkHttpClient,
    ): ArtistPages = ArtistPages(
        catalog = CatalogClient(http, tokens),
        files = OkHttpSmallFiles(client.newBuilder().callTimeout(20, TimeUnit.SECONDS).build()),
        pictures = AndroidPictureWork,
        store = ArtistStore(File(context.cacheDir, "artists")),
        io = Dispatchers.IO.limitedParallelism(6),
    )
}

/** Only from the two places there are, and never more than was allowed. */
internal class OkHttpSmallFiles(private val client: OkHttpClient) : SmallFiles {
    override suspend fun get(url: String, atMost: Int): ByteArray? {
        if (!url.startsWith(OwnLooks.FOLDER) && !CatalogCanvasSource.isAllowedMediaUrl(url)) return null
        return try {
            runInterruptible {
                client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    val body = response.body
                    if (!response.isSuccessful || body.contentLength() > atMost) return@use null
                    val source = body.source()
                    // One byte more than allowed is asked for: when it is there, the file is too large.
                    if (source.request(atMost + 1L)) null else source.readByteArray()
                }
            }
        } catch (e: java.io.IOException) {
            Timber.d(e, "a picture of an artist could not be had")
            null
        }
    }
}

internal object AndroidPictureWork : PictureWork {
    private const val MOST_SIDE = 4096

    override fun read(bytes: ByteArray): Pixels? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val widest = maxOf(bounds.outWidth, bounds.outHeight)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || widest > MOST_SIDE) null
        else BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inSampleSize = if (widest > ArtistAnswers.LETTERING_PX * 2) 2 else 1
        })?.let { bitmap ->
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            Pixels(pixels, bitmap.width, bitmap.height).also { bitmap.recycle() }
        }
    } catch (e: OutOfMemoryError) {
        null
    }

    override fun png(pixels: IntArray, width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray().also { bitmap.recycle() }
    }
}
