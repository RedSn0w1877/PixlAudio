package com.theveloper.pixelplay.presentation.components.player.newlook

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.request.SuccessResult
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.data.preferences.AlbumArtQuality
import com.theveloper.pixelplay.data.preferences.CarouselStyle
import com.theveloper.pixelplay.data.preferences.PlayerAmbientStyle
import com.theveloper.pixelplay.presentation.components.AlbumCarouselSection
import com.theveloper.pixelplay.presentation.components.OptimizedAlbumArt
import com.theveloper.pixelplay.presentation.components.player.PlayerAmbientBackground
import com.theveloper.pixelplay.presentation.components.player.PlayerCoverBlurBaker
import com.theveloper.pixelplay.presentation.components.player.PlayerFullBleed
import com.theveloper.pixelplay.presentation.components.scoped.SheetSchemes
import com.theveloper.pixelplay.presentation.lyrics.LongSource
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemePair
import com.theveloper.pixelplay.ui.theme.CoverColorsCache
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import com.theveloper.pixelplay.ui.theme.extractSeedColor
import com.theveloper.pixelplay.ui.theme.generateColorSchemeFromSeed
import java.io.File
import kotlinx.collections.immutable.toImmutableList

/** What FullPlayerContent does around the page, with plain values in place of the ViewModel. */
internal class PlayerPageStage(index: Int, private val songs: List<Song> = Songs) {
    var index by mutableIntStateOf(index)
    var playing by mutableStateOf(true)
    var loading = false
    var waiting by mutableStateOf(false)
    var liked by mutableStateOf(true)
    var landscape = false

    /** Off for pictures in the middle of a skip: with the clock stopped, a carousel on the move never comes to rest. */
    var carousel = true
    var badge: String? = null
    var highContrastText = false
    var background = PlayerAmbientStyle.OFF
    var actions = PlayerPageActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {})
    var onTool: (String) -> Unit = {}
    val places = PlayerPagePlaces()

    @Composable
    fun Page(dark: Boolean, schemesOf: (Song) -> ColorSchemePair) {
        PixelPlayTheme(darkTheme = dark, colorSchemePairOverride = schemesOf(songs[index])) {
            val song = songs[index]
            val songChange = { PlayerGroundMath.Change.ROLL }
            val pageScheme = rememberPageScheme(
                key = song.id to dark,
                target = { SheetSchemes.of(schemesOf(song), dark, highContrastText).player },
                change = songChange,
            )
            val scheme = pageScheme.now
            val look = remember(scheme, dark) { GroundLook(colorful = !highContrastText, darkTheme = dark, surface = { scheme().surface }) }
            val turn = remember { PlayerTurn<Song> { it.id } }
            turn.moveTo(songs, index, song.id)
            val sizes = PlayerPageSizes.of(LocalConfiguration.current.screenHeightDp.toFloat(), landscape)
            val roll = rememberRollState(
                RollSong(turn.key, song.title, song.artist, RollDefaults.clock((song.duration / 1000L).toInt())),
                awake = true,
                titleScale = sizes.title,
                direction = { turn.direction },
            )
            val progress = rememberPlayerProgressState(
                songId = song.id,
                positionSource = remember { LongSource { (songs[this.index].duration * 0.39).toLong() } },
                reportedDurationMs = song.duration,
                songDurationMs = song.duration,
                isPlaying = { playing && !loading },
                isVisible = { true },
                isLive = { true },
                reduceMotion = false,
            )
            val page = PlayerPageSong(
                roll = roll,
                progress = progress,
                neighbours = listOfNotNull(songs.getOrNull(index + 1)?.title, songs.getOrNull(index - 1)?.title),
                badge = badge,
                isFavorite = { liked },
                isPlaying = { playing },
                isLoading = { loading },
            )
            val tools: @Composable () -> Unit = {
                ConnectedButtons(
                    { onTool("sound") }, { onTool("output") }, { onTool("queue") }, scheme,
                    soundName = "Sound", outputName = "Playing on this phone",
                )
            }
            val gate: PlayerGate = { _, placeholder, content -> if (waiting) placeholder() else content() }
            Box(Modifier.fillMaxSize().testTag("player")) {
                if (landscape) {
                    PlayerPageLandscape(
                        song = page, actions = actions, scheme = scheme, darkTheme = dark, reduceMotion = false,
                        sizes = sizes, insets = PaddingValues(top = 24.dp, bottom = 24.dp),
                        ground = {
                            PlayerSideGround(song.albumArtUriString, look, pageScheme, songChange, background) { modifier ->
                                PlayerAmbientBackground(background, song.albumArtUriString, scheme, { 0 }, { playing }, modifier)
                            }
                        },
                        cover = {
                            if (!carousel) OptimizedAlbumArt(song.albumArtUriString, song.title, Modifier.aspectRatio(1f).clip(RoundedCornerShape(18.dp)))
                            else AlbumCarouselSection(
                                currentSong = song,
                                queue = remember { songs.toImmutableList() },
                                expansionFraction = 1f,
                                currentMediaItemIndex = index,
                                onSongSelected = { _, _ -> },
                                carouselStyle = CarouselStyle.NO_PEEK,
                                modifier = Modifier.fillMaxHeight(),
                            )
                        },
                        tools = tools, gate = gate,
                    )
                } else {
                    val drag = remember { mutableFloatStateOf(0f) }
                    PlayerPagePortrait(
                        song = page, actions = actions, scheme = scheme, darkTheme = dark, reduceMotion = false,
                        sizes = sizes, insets = PaddingValues(top = 46.dp, bottom = 24.dp), places = places,
                        ground = {
                            PlayerGround(
                                song = song,
                                albumArtQuality = AlbumArtQuality.DEFAULT,
                                animatedCover = null,
                                videoActive = false,
                                look = look,
                                titleTopPx = { places.titleTop },
                                direction = { turn.direction },
                                change = songChange,
                                dragOffsetPx = { drag.floatValue },
                                artistTopPx = { places.artistTop },
                            )
                        },
                        coverGestures = { }, tools = tools, gate = gate,
                    )
                }
                Text("9:41", color = if (landscape) scheme().onSurface else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.offset(32.dp, 17.dp))
                Box(Modifier.align(Alignment.BottomCenter).offset(y = (-8).dp).size(108.dp, 4.dp).background(scheme().onSurface, RoundedCornerShape(2.dp)))
            }
        }
    }
}

internal const val KILL_BILL = 0
internal const val BORDERLINE = 1
internal const val EARFQUAKE = 2
internal const val FEELS_LIKE = 3
internal const val MY_EYES = 4
internal const val WHITE_COVER = 5
internal const val NO_COVER = 6
internal const val FIVE_O_FIVE = 7
internal const val IVY = 8

internal val Songs = listOf(
    song("s1", "Kill Bill", "SZA", 153),
    song("s2", "Borderline", "Tame Impala", 237),
    song("s3", "EARFQUAKE", "Tyler, The Creator", 190),
    song("s4", "Feels Like We Only Go Backwards", "Tame Impala", 192),
    song("s5", "MY EYES", "Travis Scott", 251),
    // The worst cover for a white clock, and more names than the line can hold.
    song("s6", "Feels", "Calvin Harris, Pharrell Williams, Katy Perry, Big Sean", 223),
    song("s7", "Voice Memo", "Unknown artist", 61).copy(albumArtUriString = null),
    // Too short to be pulled over the whole line.
    song("s8", "505", "Arctic Monkeys", 253),
    song("s9", "Ivy", "Frank Ocean", 249),
)

private fun song(id: String, title: String, artist: String, seconds: Long) = Song(
    id = id, title = title, artist = artist, artistId = 1L, album = "", albumId = 1L, path = "",
    contentUriString = "", albumArtUriString = "https://covers.test/$id", duration = seconds * 1000L,
    mimeType = null, bitrate = null, sampleRate = null,
)

// ---- Covers

/** The covers of [Songs] and the colours the app would take from them. */
internal class PlayerPageCovers {
    private lateinit var schemes: MutableMap<String, ColorSchemePair>
    private val others = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()

    /** Those of [Songs] are there from the start, any other song's are made when it is asked for. */
    fun schemes(song: Song): ColorSchemePair = schemes.getOrPut(song.id) { schemesOf(song.albumArtUriString!!, cover(song.id)) }

    private fun schemesOf(uri: String, picture: Bitmap): ColorSchemePair {
        val pixels = IntArray(COVER_TEXELS * COVER_TEXELS)
        Bitmap.createScaledBitmap(picture, COVER_TEXELS, COVER_TEXELS, true).getPixels(pixels, 0, COVER_TEXELS, 0, 0, COVER_TEXELS, COVER_TEXELS)
        val calm = generateColorSchemeFromSeed(extractSeedColor(picture))
        val colors = CoverColorsCache.put(uri, pixels, COVER_TEXELS)
        return calm.copy(vivid = colors.schemes(calm, AlbumArtPaletteStyle.TONAL_SPOT))
    }

    /** Hands them to Coil and bakes their blurred copies, so a test never waits for either. */
    fun install() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val covered = Songs.filter { it.albumArtUriString != null }
        val covers = covered.associate { it.albumArtUriString!! to cover(it.id) }
        val n = PlayerFullBleed.BLUR_TEXELS
        covers.forEach { (uri, picture) ->
            val pixels = IntArray(n * n)
            Bitmap.createScaledBitmap(picture, n, n, true).getPixels(pixels, 0, n, 0, 0, n, n)
            PlayerCoverBlurBaker.bakePixels(uri, pixels, n)
        }
        // Without a cover the player wears the app's own colours.
        val app = generateColorSchemeFromSeed(Color(0xFF6750A4))
        schemes = Songs.filter { it.albumArtUriString == null }.associateTo(HashMap()) { it.id to app }
        for (song in covered) schemes[song.id] = schemesOf(song.albumArtUriString!!, covers.getValue(song.albumArtUriString!!))
        Coil.setImageLoader(
            ImageLoader.Builder(context).components {
                add(coil.intercept.Interceptor { chain ->
                    val uri = chain.request.data.toString()
                    // The queue's songs only need a picture, no colours.
                    val picture = covers[uri] ?: others.getOrPut(uri) { cover(uri.substringAfterLast('/')) }
                    SuccessResult(BitmapDrawable(context.resources, picture), chain.request, DataSource.MEMORY_CACHE)
                })
            }.build()
        )
    }
}

private const val SIDE = 900
private const val COVER_TEXELS = 96

private fun cover(id: String): Bitmap =
    BitmapFactory.decodeFile(File("build/shot-covers/$id.jpg").path)?.let { Bitmap.createScaledBitmap(it, SIDE, SIDE, true) }
        ?: painted(id)

/** A sea, a red desert room, a face on pink, a park behind bars, a figure in the dark, a little orange on white. */
private fun painted(id: String): Bitmap {
    val bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val s = SIDE.toFloat()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun fill(vararg colors: Long) {
        paint.shader = LinearGradient(0f, 0f, 0f, s, colors.map { it.toInt() }.toIntArray(), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, s, s, paint)
        paint.shader = null
    }
    when (id) {
        "s1" -> {
            fill(0xFF0E3A63, 0xFF0A2C50, 0xFF061A33)
            paint.color = 0x22FFFFFF
            for (i in 0 until 60) canvas.drawOval((i * 137 % 900).toFloat(), i * 15f, (i * 137 % 900) + 90f, i * 15f + 5f, paint)
            paint.color = 0xFFEFEFEF.toInt()
            canvas.drawRect(s * 0.55f, s * 0.60f, s, s * 0.615f, paint)
            paint.color = 0xFF2A1A16.toInt()
            canvas.drawCircle(s * 0.52f, s * 0.53f, 24f, paint)
        }
        "s2" -> {
            fill(0xFFB5210F, 0xFFC63A1C, 0xFFB65A32, 0xFF7E3518)
            paint.color = 0xFF9FC4C2.toInt()
            canvas.drawRoundRect(s * 0.1f, s * 0.2f, s * 0.4f, s * 0.52f, 120f, 120f, paint)
            paint.color = 0xFF6E1408.toInt()
            canvas.drawRect(s * 0.7f, s * 0.3f, s * 0.95f, s * 0.6f, paint)
        }
        "s3" -> {
            fill(0xFFF0A9C4, 0xFFEFA2BF)
            paint.color = 0xFF2B2B2D.toInt()
            canvas.drawOval(s * 0.2f, s * 0.08f, s * 0.8f, s * 0.86f, paint)
            canvas.drawRect(0f, s * 0.84f, s, s, paint)
        }
        "s4" -> {
            fill(0xFF6FA8C4, 0xFF3B6B45, 0xFFA8A46A, 0xFFCDBB8E)
            paint.color = 0xFF14223F.toInt()
            for (i in 0 until 5) canvas.drawRect(s * (0.08f + i * 0.21f), 0f, s * (0.11f + i * 0.21f), s, paint)
        }
        "s6" -> {
            fill(0xFFFFFFFF, 0xFFFFFFFF)
            paint.color = 0xFFF0602A.toInt()
            canvas.drawCircle(s * 0.5f, s * 0.55f, s * 0.17f, paint)
        }
        "s5" -> {
            fill(0xFF050505, 0xFF050505)
            paint.shader = RadialGradient(s * 0.7f, s * 0.7f, s * 0.34f, 0xFF6E4B3C.toInt(), 0xFF050505.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, s, s, paint)
        }
        else -> {
            val hue = Math.floorMod(id.hashCode() * 37, 360).toFloat()
            fill(hsv(hue, 0.55f, 0.75f), hsv(hue + 40f, 0.6f, 0.45f))
            paint.color = hsv(hue + 180f, 0.3f, 0.95f).toInt()
            canvas.drawCircle(s * 0.5f, s * 0.42f, s * 0.2f, paint)
        }
    }
    return bitmap
}

private fun hsv(hue: Float, saturation: Float, value: Float): Long =
    android.graphics.Color.HSVToColor(floatArrayOf(hue % 360f, saturation, value)).toLong() and 0xFFFFFFFF
