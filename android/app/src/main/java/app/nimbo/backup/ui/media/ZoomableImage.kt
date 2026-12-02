package app.nimbo.backup.ui.media

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.nimbo.backup.data.api.MediaItem
import app.nimbo.backup.data.api.NimboClient
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val MIN_ZOOM = 1f
private const val DOUBLE_TAP_ZOOM = 2.5f
private const val MAX_ZOOM = 5f
private const val ZOOM_ACTIVE_THRESHOLD = 1.01f

/**
 * Full-resolution image viewer with pinch-to-zoom (`1f..5f`), bounded panning,
 * double-tap zoom (`1f <-> 2.5f`), single-tap chrome toggle, and smooth gesture
 * cooperation with an enclosing `HorizontalPager`.
 *
 * At `1f` zoom, single-finger drags are left unconsumed so pager swipes remain
 * responsive; pointer events are consumed only while pinching (`2+` pointers)
 * or while zoomed in (`scale > 1.01f`).
 */
@Composable
fun ZoomableImage(
    item: MediaItem,
    client: NimboClient,
    imageLoader: ImageLoader,
    modifier: Modifier = Modifier,
    isActive: Boolean = true,
    onTap: () -> Unit = {},
    onZoomChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnZoomChanged by rememberUpdatedState(onZoomChanged)

    var scale by remember(item.id) { mutableFloatStateOf(MIN_ZOOM) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var animJob by remember(item.id) { mutableStateOf<Job?>(null) }

    var retryGeneration by remember(item.id) { mutableIntStateOf(0) }
    var loadState by remember(item.id, retryGeneration) {
        mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty)
    }

    val isZoomed = scale > ZOOM_ACTIVE_THRESHOLD
    LaunchedEffect(isZoomed) {
        currentOnZoomChanged(isZoomed)
    }

    // Smoothly reset zoom when the user swipes away from this page.
    LaunchedEffect(isActive) {
        if (!isActive && (scale > MIN_ZOOM || offset != Offset.Zero)) {
            animJob?.cancel()
            val startScale = scale
            val startOffset = offset
            animate(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
            ) { progress, _ ->
                scale = startScale + (MIN_ZOOM - startScale) * progress
                offset = Offset(
                    x = startOffset.x * (1f - progress),
                    y = startOffset.y * (1f - progress),
                )
            }
            scale = MIN_ZOOM
            offset = Offset.Zero
        }
    }

    val fullUrl = remember(item.id, client) { client.contentUrl(item.id) }
    val thumbUrl = remember(item.id, item.hasThumb, client) {
        if (item.hasThumb) client.thumbnailUrl(item.id) else null
    }

    val fullRequest = remember(fullUrl, retryGeneration, context) {
        ImageRequest.Builder(context)
            .data(fullUrl)
            .apply {
                if (retryGeneration > 0) {
                    memoryCachePolicy(CachePolicy.WRITE_ONLY)
                    diskCachePolicy(CachePolicy.WRITE_ONLY)
                }
            }
            .crossfade(false)
            .build()
    }
    val thumbRequest = remember(thumbUrl, context) {
        thumbUrl?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .crossfade(false)
                .build()
        }
    }

    fun animateTransform(targetScale: Float, targetOffset: Offset) {
        animJob?.cancel()
        val startScale = scale
        val startOffset = offset
        val clampedTarget = clampPanOffset(targetOffset, targetScale, containerSize)
        animJob = scope.launch {
            animate(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            ) { progress, _ ->
                scale = startScale + (targetScale - startScale) * progress
                offset = Offset(
                    x = startOffset.x + (clampedTarget.x - startOffset.x) * progress,
                    y = startOffset.y + (clampedTarget.y - startOffset.y) * progress,
                )
            }
            scale = targetScale
            offset = clampedTarget
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerSize = it }
            .pointerInput(item.id) {
                detectTapGestures(
                    onTap = { currentOnTap() },
                    onDoubleTap = { tapPos ->
                        if (scale > ZOOM_ACTIVE_THRESHOLD) {
                            animateTransform(MIN_ZOOM, Offset.Zero)
                        } else {
                            val center = Offset(
                                x = containerSize.width / 2f,
                                y = containerSize.height / 2f,
                            )
                            val focal = tapPos - center
                            val targetOffset = -focal * (DOUBLE_TAP_ZOOM - 1f)
                            animateTransform(DOUBLE_TAP_ZOOM, targetOffset)
                        }
                    },
                )
            }
            .pointerInput(item.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var zoomAccum = 1f
                    var panAccum = Offset.Zero
                    var pastTouchSlop = false
                    val touchSlop = viewConfiguration.touchSlop

                    do {
                        val event = awaitPointerEvent()
                        val canceled = event.changes.any { it.isConsumed }
                        if (!canceled) {
                            val activePointers = event.changes.count { it.pressed }
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()

                            if (!pastTouchSlop) {
                                zoomAccum *= zoomChange
                                panAccum += panChange
                                val centroidSize = event.calculateCentroidSize(useCurrent = false)
                                val zoomMotion = abs(1f - zoomAccum) * centroidSize
                                val panMotion = panAccum.getDistance()
                                if (zoomMotion > touchSlop || panMotion > touchSlop) {
                                    pastTouchSlop = true
                                }
                            }

                            if (pastTouchSlop) {
                                val isPinching = activePointers >= 2 || abs(zoomChange - 1f) > 0.001f
                                val currentlyZoomed = scale > ZOOM_ACTIVE_THRESHOLD

                                if (isPinching || currentlyZoomed) {
                                    animJob?.cancel()
                                    val oldScale = scale
                                    val newScale = (oldScale * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
                                    val newOffset = if (newScale <= MIN_ZOOM) {
                                        Offset.Zero
                                    } else {
                                        val centroid = event.calculateCentroid(useCurrent = false)
                                        val center = Offset(
                                            x = containerSize.width / 2f,
                                            y = containerSize.height / 2f,
                                        )
                                        val focal = if (centroid != Offset.Unspecified) {
                                            centroid - center
                                        } else {
                                            Offset.Zero
                                        }
                                        val factor = newScale / oldScale
                                        val raw = (offset - focal) * factor + focal + panChange
                                        clampPanOffset(raw, newScale, containerSize)
                                    }

                                    scale = newScale
                                    offset = newOffset

                                    event.changes.forEach { change ->
                                        if (change.positionChanged()) {
                                            change.consume()
                                        }
                                    }
                                }
                            }
                        }
                    } while (!canceled && event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val imageTransformModifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }

        // Show cached thumbnail underneath while full-resolution image loads.
        if (thumbRequest != null && loadState !is AsyncImagePainter.State.Success) {
            AsyncImage(
                model = thumbRequest,
                contentDescription = null,
                imageLoader = imageLoader,
                contentScale = ContentScale.Fit,
                modifier = imageTransformModifier,
            )
        }

        key(retryGeneration) {
            AsyncImage(
                model = fullRequest,
                contentDescription = item.name,
                imageLoader = imageLoader,
                contentScale = ContentScale.Fit,
                onState = { state -> loadState = state },
                modifier = imageTransformModifier,
            )
        }

        when (val state = loadState) {
            is AsyncImagePainter.State.Loading, is AsyncImagePainter.State.Empty -> {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(36.dp),
                )
            }
            is AsyncImagePainter.State.Error -> {
                Column(
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.BrokenImage,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = state.result.throwable.message?.takeIf { it.isNotBlank() }
                            ?: "Could not load image",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { retryGeneration++ }) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Retry")
                    }
                }
            }
            is AsyncImagePainter.State.Success -> Unit
        }
    }
}

private fun clampPanOffset(offset: Offset, scale: Float, containerSize: IntSize): Offset {
    if (scale <= MIN_ZOOM || containerSize.width <= 0 || containerSize.height <= 0) {
        return Offset.Zero
    }
    val maxX = (containerSize.width * (scale - 1f)) / 2f
    val maxY = (containerSize.height * (scale - 1f)) / 2f
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY),
    )
}
