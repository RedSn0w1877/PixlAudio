package com.theveloper.pixelplay.presentation.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.Paint
import kotlin.math.roundToInt
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.Size as GeometrySize
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.mutableStateOf
import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Size // Import Coil's Size
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.image.RemoteThumbnailInterceptor

val SmartImageCompactListTargetSize = Size(96, 96)
val SmartImageListTargetSize = Size(128, 128)

@Composable
fun SmartImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    placeholderResId: Int = R.drawable.ic_music_placeholder,
    errorResId: Int = R.drawable.ic_music_placeholder,
    shape: Shape = RectangleShape,
    contentScale: ContentScale = ContentScale.Crop,
    /** Which part of the picture stays when it is cropped. */
    alignment: Alignment = Alignment.Center,
    crossfadeDurationMillis: Int = 300,
    useDiskCache: Boolean = true,
    useMemoryCache: Boolean = true,
    // Hardware bitmaps keep decoded pixels in GPU memory: no Java-heap allocation for the
    // pixel data, no CPU->GPU upload on every draw, and far less GC pressure while scrolling.
    // The default used to be `false`, which silently overrode the ImageLoader's global
    // `allowHardware(true)` for *every* call site that didn't opt in — i.e. every song row,
    // queue entry, search result and home shelf, exactly the surfaces that scroll. That
    // showed up as a UI-thread-bound profile (slow bitmap uploads, ~3ms GPU time) and also
    // wasted PrefetchAlbumNeighbors, which primes the cache with hardware bitmaps a
    // software-only request can't reuse, forcing a full re-decode.
    //
    // Every path that genuinely needs to read pixels back already passes `false` explicitly
    // (ColorSchemeProcessor for palette extraction, CoilBitmapLoader/MusicService for the
    // MediaSession artwork, PlayerAmbientEffects, CreatePlaylistScreen's collage capture),
    // so flipping the default only affects display-only surfaces.
    allowHardware: Boolean = true,
    // null = decode at the size the image is laid out at (Coil reads it from the layout
    // constraints). It used to default to a fixed 300x300, which over-decoded 48 dp rows about
    // 4x and left 120-136 dp cards blurry. Pass an explicit size only when it must be fixed.
    targetSize: Size? = null,
    colorFilter: ColorFilter? = null,
    alpha: Float = 1f,
    placeholderModel: Any? = null,
    placeHolderBackgroundColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    /** false = nothing stands in while it loads or when it cannot be had: for big pictures on a colour of their own. */
    showsNote: Boolean = true,
    onState: ((AsyncImagePainter.State) -> Unit)? = null
) {
    val context = LocalContext.current
    val clippedModifier = modifier.clip(shape)
    val requestTargetSize = remember(targetSize) {
        targetSize?.let { safeAlbumArtTargetSize(it) }
    }

    // Handle direct models (Bitmap, Vector, etc) early to avoid ImageRequest overhead
    if (model == null || model is ImageVector || model is Painter || model is ImageBitmap || model is Bitmap) {
        if (model == null) {
            Placeholder(
                modifier = clippedModifier,
                drawableResId = placeholderResId,
                contentDescription = contentDescription,
                containerColor = placeHolderBackgroundColor,
                iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                alpha = alpha
            )
        } else {
            handleDirectModel(
                data = model,
                modifier = clippedModifier,
                contentDescription = contentDescription,
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha
            )
        }
        return
    }

    val request = remember(
        context,
        model,
        crossfadeDurationMillis,
        useDiskCache,
        useMemoryCache,
        allowHardware,
        requestTargetSize
    ) {
        if (model is ImageRequest) {
            if (requestTargetSize == null) {
                model
            } else {
                model.newBuilder(context)
                    .size(requestTargetSize)
                    .build()
            }
        } else {
            ImageRequest.Builder(context)
                .data(model)
                .crossfade(crossfadeDurationMillis)
                .diskCachePolicy(if (useDiskCache) CachePolicy.ENABLED else CachePolicy.DISABLED)
                .memoryCachePolicy(if (useMemoryCache) CachePolicy.ENABLED else CachePolicy.DISABLED)
                .allowHardware(allowHardware)
                .apply { if (requestTargetSize != null) size(requestTargetSize) }
                // Display request: a CDN that encodes the size in the URL may serve a variant
                // no smaller than this image's size instead of the 640-1000 px original.
                .apply { RemoteThumbnailInterceptor.optIn(this) }
                .build()
        }
    }

    if (onState != null && placeholderModel == null) {
        // Same look as the subcompose path below (placeholder while loading or on error, then the
        // image crossfades in over nothing), without a subcomposition per image: the placeholder
        // is drawn behind the image and the load state is read only in draw.
        var loadState by remember(request) {
            mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty)
        }
        val placeholderPainter = painterResource(placeholderResId)
        val errorPainter = painterResource(errorResId)
        val iconColor = MaterialTheme.colorScheme.onSurfaceVariant
        val iconFilter = remember(iconColor) { ColorFilter.tint(iconColor) }
        // Placeholder() fades the background and icon together as one layer; do the same here.
        val placeholderLayerPaint = remember(alpha) { Paint().apply { this.alpha = alpha } }
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            modifier = clippedModifier.drawBehind {
                val state = loadState
                if (state !is AsyncImagePainter.State.Success) {
                    val iconPainter = if (state is AsyncImagePainter.State.Error) errorPainter else placeholderPainter
                    if (alpha < 1f) {
                        drawIntoCanvas { canvas ->
                            canvas.saveLayer(Rect(Offset.Zero, size), placeholderLayerPaint)
                            drawRect(color = placeHolderBackgroundColor)
                            drawPlaceholderIcon(iconPainter, iconFilter, 1f)
                            canvas.restore()
                        }
                    } else {
                        drawRect(color = placeHolderBackgroundColor)
                        drawPlaceholderIcon(iconPainter, iconFilter, 1f)
                    }
                }
            },
            onState = { state ->
                loadState = state
                onState(state)
            },
            alignment = alignment,
            contentScale = contentScale,
            colorFilter = colorFilter,
            alpha = alpha
        )
    } else if (placeholderModel != null) {
        SubcomposeAsyncImage(
            model = request,
            contentDescription = contentDescription,
            modifier = clippedModifier,
            contentScale = contentScale,
            colorFilter = colorFilter,
            alpha = alpha
        ) {
            val state = painter.state
            LaunchedEffect(state) {
                onState?.invoke(state)
            }

            when (state) {
                is AsyncImagePainter.State.Success -> {
                    SubcomposeAsyncImageContent()
                }
                is AsyncImagePainter.State.Loading -> {
                    if (placeholderModel != null) {
                        AsyncImage(
                            model = placeholderModel,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = contentScale,
                            colorFilter = colorFilter,
                            alpha = alpha
                        )
                    } else {
                        Placeholder(
                            modifier = Modifier.fillMaxSize(),
                            drawableResId = placeholderResId,
                            contentDescription = contentDescription,
                            containerColor = placeHolderBackgroundColor,
                            iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            alpha = alpha
                        )
                    }
                }
                else -> {
                    Placeholder(
                        modifier = Modifier.fillMaxSize(),
                        drawableResId = if (state is AsyncImagePainter.State.Error) errorResId else placeholderResId,
                        contentDescription = contentDescription,
                        containerColor = placeHolderBackgroundColor,
                        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        alpha = alpha
                    )
                }
            }
        }
    } else {
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            modifier = clippedModifier,
            alignment = alignment,
            contentScale = contentScale,
            colorFilter = colorFilter,
            alpha = alpha,
            placeholder = if (showsNote) painterResource(placeholderResId) else null,
            error = if (showsNote) painterResource(errorResId) else null
        )
    }
}

private val PlaceholderIconSize = 32.dp

/** Draws [painter] centred, fitted into a 32 dp box, exactly like [Placeholder]'s icon. */
private fun DrawScope.drawPlaceholderIcon(painter: Painter, colorFilter: ColorFilter, alpha: Float) {
    val boxPx = PlaceholderIconSize.toPx()
    val boxSize = GeometrySize(minOf(boxPx, size.width), minOf(boxPx, size.height))
    val intrinsic = painter.intrinsicSize
    val drawSize = if (intrinsic.isSpecified && intrinsic.width > 0f && intrinsic.height > 0f) {
        val scale = ContentScale.Fit.computeScaleFactor(intrinsic, boxSize)
        GeometrySize(intrinsic.width * scale.scaleX, intrinsic.height * scale.scaleY)
    } else {
        boxSize
    }
    translate(
        left = ((size.width - drawSize.width) / 2f).roundToInt().toFloat(),
        top = ((size.height - drawSize.height) / 2f).roundToInt().toFloat()
    ) {
        with(painter) { draw(drawSize, alpha, colorFilter) }
    }
}

@Composable
private fun handleDirectModel(
    data: Any?,
    modifier: Modifier,
    contentDescription: String?,
    contentScale: ContentScale,
    colorFilter: ColorFilter?,
    alpha: Float
): Any? {
    return when (data) {
        is ImageVector -> {
            Image(
                imageVector = data,
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha
            )
            data
        }
        is Painter -> {
            Image(
                painter = data,
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha
            )
            data
        }
        is ImageBitmap -> {
            Image(
                bitmap = data,
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha
            )
            data
        }
        is Bitmap -> {
            Image(
                bitmap = data.asImageBitmap(),
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha
            )
            data
        }
        else -> null
    }
}

@Composable
private fun Placeholder(
    modifier: Modifier,
    @DrawableRes drawableResId: Int,
    contentDescription: String?,
    containerColor: Color,
    iconColor: Color,
    alpha: Float,
) {
    Box(
        modifier = modifier
            .alpha(alpha)
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(drawableResId),
            contentDescription = contentDescription,
            colorFilter = ColorFilter.tint(iconColor),
            modifier = Modifier.size(32.dp),
            contentScale = ContentScale.Fit
        )
    }
}
