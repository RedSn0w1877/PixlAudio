package com.theveloper.pixelplay.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.presentation.lyrics.background.ArtworkSpriteBaker
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemePair
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.atan2
import kotlin.math.hypot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import timber.log.Timber

/** What [CoverColorMath] makes of one cover, ready to use: the ground as pictures, the roles as schemes. */
@Immutable
internal class CoverColors(private val palette: CoverColorMath.Palette) {
    val main: CoverColorMath.MainColor get() = palette.main

    private val darkGround = pictureOf(palette.darkGround)
    private val lightGround = pictureOf(palette.lightGround)

    /** How bright the cover is as a grey of 0..1: its top edge, its darkest and brightest part. */
    val topLight: Float get() = palette.topLight
    val darkest: Float get() = palette.darkest

    /** The same for its upper third, where the greeting of Home stands. */
    val headLight: Float get() = palette.headLight
    val brightest: Float get() = palette.brightest

    /** What lies behind a name at the lower end of it. */
    val nameGround: CoverColorMath.NameGround get() = palette.nameGround

    /** The tiny picture to draw over a whole page. */
    fun ground(dark: Boolean): Bitmap = if (dark) darkGround else lightGround

    private class Built(val style: AlbumArtPaletteStyle, val base: ColorSchemePair, val schemes: ColorSchemePair)

    /** One per style that was asked for, the last one first. */
    @Volatile
    private var built: List<Built> = emptyList()

    /** The schemes in [style] if they are built already; fine on the main thread. */
    fun peekSchemes(style: AlbumArtPaletteStyle): ColorSchemePair? = built.firstOrNull { it.style == style }?.schemes

    /**
     * Light and dark scheme in the cover's colours; the few roles they do not decide come from
     * [base]. Built once and kept. Blocking: the first time not on the main thread.
     */
    fun schemes(base: ColorSchemePair, style: AlbumArtPaletteStyle): ColorSchemePair = synchronized(this) {
        built.firstOrNull { it.style == style && it.base.hasSameColorsAs(base) }?.schemes ?: ColorSchemePair(
            light = coverScheme(base.light, palette, style, dark = false),
            dark = coverScheme(base.dark, palette, style, dark = true),
        ).also { schemes ->
            // Without [base]'s own turned-up copy, which would only be kept alive by this.
            built = listOf(Built(style, base.copy(vivid = null), schemes)) + built.filter { it.style != style }
        }
    }

    private fun pictureOf(ground: IntArray): Bitmap = Bitmap.createBitmap(
        ground, CoverColorMath.GROUND_WIDTH, CoverColorMath.GROUND_HEIGHT, Bitmap.Config.ARGB_8888,
    )
}

/**
 * The palette style picked in the settings still counts: Expressive and Fruit Salad turn the main
 * hue as Material's schemes of that name do, Vibrant makes every cover as colourful as it gets.
 */
internal fun CoverColorMath.MainColor.styled(style: AlbumArtPaletteStyle): CoverColorMath.MainColor = when (style) {
    AlbumArtPaletteStyle.TONAL_SPOT -> this
    AlbumArtPaletteStyle.VIBRANT -> strongest()
    AlbumArtPaletteStyle.EXPRESSIVE -> turned(240.0)
    AlbumArtPaletteStyle.FRUIT_SALAD -> turned(-50.0)
}

/**
 * What a tile that is a picture wears: the second fill of that picture's own page, and what is written
 * on it. The main colour in place of it when it is to be strong.
 */
@Immutable
internal data class CoverBox(val fill: Color, val ink: Color)

internal fun coverBox(main: CoverColorMath.MainColor, style: AlbumArtPaletteStyle, dark: Boolean, strong: Boolean = false): CoverBox {
    val roles = CoverColorMath.roles(main.styled(style), dark)
    return if (strong) CoverBox(fill = Color(roles.primary), ink = Color(roles.onPrimary)) else CoverBox(fill = Color(roles.container), ink = Color(roles.onContainer))
}

/**
 * [base] in the colours of a cover. The approved recipe decides text, play button and the other
 * containers; the surfaces of sheets are steps around the ground's own mean colour, so the queue
 * and the menus belong to the same page. Errors and the "fixed" roles stay [base]'s.
 */
internal fun coverScheme(
    base: ColorScheme,
    palette: CoverColorMath.Palette,
    style: AlbumArtPaletteStyle,
    dark: Boolean,
): ColorScheme {
    val main = palette.main.styled(style)
    val roles = CoverColorMath.roles(main, dark)
    val flat = CoverColorMath.flatColor(if (dark) palette.darkGround else palette.lightGround)
    val flatLab = CoverColorMath.labOf(flat)
    val flatHue = atan2(flatLab[2], flatLab[1])
    val flatChroma = hypot(flatLab[1], flatLab[2])
    val v = main.strength

    fun surface(lightness: Double) = Color(CoverColorMath.color(lightness, flatChroma, flatHue))
    fun tone(lightness: Double, chroma: Double) = Color(CoverColorMath.color(lightness, if (v == 0.0) 0.0 else chroma, main.hue))

    val other = CoverColorMath.roles(main, !dark)
    return base.copy(
        // For words and for Material's own buttons. Filled shapes of the new look take [accentFill].
        primary = Color(roles.primaryText),
        onPrimary = Color(roles.onPrimary),
        primaryContainer = Color(roles.container),
        onPrimaryContainer = Color(roles.text),
        inversePrimary = Color(other.primary),
        secondary = if (dark) tone(0.80, v * 0.6) else tone(0.45, v * 0.8),
        onSecondary = if (dark) tone(0.24, 0.06) else Color.White,
        secondaryContainer = Color(roles.container),
        onSecondaryContainer = Color(roles.onContainer),
        tertiary = if (dark) tone(0.88, v * 0.6) else tone(0.40, v),
        onTertiary = if (dark) tone(0.24, 0.07) else Color.White,
        tertiaryContainer = if (dark) tone(0.48, v * 0.8) else tone(0.78, v * 0.8),
        onTertiaryContainer = if (dark) tone(0.98, 0.02) else tone(0.22, 0.07),
        background = Color(flat),
        onBackground = Color(roles.text),
        surface = Color(flat),
        onSurface = Color(roles.text),
        surfaceVariant = if (dark) surface(0.37) else surface(0.835),
        onSurfaceVariant = Color(roles.quietText),
        surfaceTint = Color(roles.primary), // [accentFill]
        inverseSurface = if (dark) surface(0.90) else surface(0.32),
        inverseOnSurface = Color(other.text),
        outline = if (dark) tone(0.72, 0.05) else tone(0.50, 0.08),
        outlineVariant = if (dark) tone(0.48, 0.06) else tone(0.74, 0.08),
        surfaceBright = if (dark) surface(0.40) else surface(0.935),
        surfaceDim = if (dark) surface(0.235) else surface(0.83),
        surfaceContainerLowest = if (dark) surface(0.225) else surface(0.94),
        surfaceContainerLow = if (dark) surface(0.265) else surface(0.905),
        surfaceContainer = if (dark) surface(0.30) else surface(0.88),
        surfaceContainerHigh = if (dark) surface(0.335) else surface(0.86),
        surfaceContainerHighest = if (dark) surface(0.37) else surface(0.84),
    )
}

/**
 * The approved main colour of the player as a fill: play, the played part of the line, the heart,
 * a switch that is on. [ColorScheme.primary] also has to read as text on every surface, so in light
 * it is a shade darker. It travels as `surfaceTint`, Material's own name for "the main colour that
 * is not text"; a scheme that is not made from a cover wears the same colour in both
 * ([withPlainAccent]).
 */
internal val ColorScheme.accentFill: Color get() = surfaceTint

/**
 * A switch that is off, and the track of a slider. In light the second fill would be louder than what
 * is switched on, so there it is a shade of the main colour: a fifth of it, as in the turned-up colours.
 */
internal fun ColorScheme.offFill(dark: Boolean): Color = if (dark) secondaryContainer else accentFill.copy(alpha = 0.20f)

internal fun ColorScheme.withPlainAccent(): ColorScheme = if (surfaceTint == primary) this else copy(surfaceTint = primary)

/**
 * The [CoverColors] of the last covers, by picture address. Each is made once, off the main thread,
 * however many places ask for it at the same time.
 */
internal object CoverColorsCache {
    /** The cover is read this small: the ground is blurred far beyond that anyway. */
    private const val COVER_TEXELS = 96
    private const val PLAIN = "colour:"

    // Two pictures of 13 KB each.
    private val made = LruCache<String, CoverColors>(48)

    /** Two numbers each, for a grid full of pictures: it must not push out the grounds above. */
    private val mains = LruCache<String, CoverColorMath.MainColor>(512)
    private val fewAtOnce = Dispatchers.Default.limitedParallelism(2)
    private val inWork = ConcurrentHashMap<String, Deferred<CoverColors?>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Stands for a picture that is one plain colour: some playlists have a colour in place of a cover. */
    fun plain(argb: Int): String = PLAIN + argb

    /** Whatever is there already; fine on the main thread. */
    fun peek(uri: String?): CoverColors? = if (uri.isNullOrBlank()) null else made.get(uri)

    /** Null when the picture cannot be had; asking again tries again. */
    suspend fun get(context: Context, uri: String): CoverColors? {
        if (uri.isBlank()) return null
        peek(uri)?.let { return it }
        val appContext = context.applicationContext
        var mine: Deferred<CoverColors?>? = null
        // In a scope of its own: a song that is skipped over must not take the others' work with it.
        val shared = inWork.computeIfAbsent(uri) {
            scope.async(start = CoroutineStart.LAZY) { make(appContext, uri) }.also { mine = it }
        }
        mine?.let { started -> started.invokeOnCompletion { inWork.remove(uri, started) } }
        return shared.await()
    }

    /** The main colour alone, if it is there already; fine on the main thread. */
    fun peekMain(uri: String?): CoverColorMath.MainColor? = if (uri.isNullOrBlank()) null else mains.get(uri)

    /** The main colour alone: a fraction of the work of [get], for [CoverBox]es. */
    suspend fun main(context: Context, uri: String): CoverColorMath.MainColor? {
        if (uri.isBlank()) return null
        peekMain(uri)?.let { return it }
        val appContext = context.applicationContext
        return withContext(fewAtOnce) {
            try {
                peekMain(uri) ?: ArtworkSpriteBaker.decodeArt(appContext, uri, COVER_TEXELS)?.let { pixels ->
                    CoverColorMath.mainColor(pixels, COVER_TEXELS).also { mains.put(uri, it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "No main colour from the cover")
                null
            }
        }
    }

    /** [pixels] is a cover that is in memory already, [size] x [size]. Blocking. */
    fun put(uri: String, pixels: IntArray, size: Int): CoverColors =
        CoverColors(CoverColorMath.palette(pixels, size)).also {
            made.put(uri, it)
            mains.put(uri, it.main)
        }

    /** The picture behind [uri] was changed. */
    fun forget(uri: String) {
        made.remove(uri)
        mains.remove(uri)
    }

    fun clear() = made.evictAll()

    private suspend fun make(context: Context, uri: String): CoverColors? = try {
        val pixels = uri.removePrefix(PLAIN).takeIf { uri.startsWith(PLAIN) }?.toIntOrNull()?.let { argb -> IntArray(COVER_TEXELS * COVER_TEXELS) { argb } }
            ?: ArtworkSpriteBaker.decodeArt(context, uri, COVER_TEXELS)
        pixels?.let { put(uri, it, COVER_TEXELS) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "No colours from the cover")
        null
    }
}
