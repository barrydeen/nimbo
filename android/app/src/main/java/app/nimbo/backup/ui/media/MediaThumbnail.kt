package app.nimbo.backup.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.nimbo.backup.data.api.MediaItem
import app.nimbo.backup.data.api.NimboClient
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import java.util.Locale

private val VideoPlaceholderBg = Color(0xFF1A1D26)
private val VideoBadgeScrim = Color.Black.copy(alpha = 0.62f)

/**
 * Authenticated thumbnail / file-type preview tile backed by Coil 3.
 *
 * Loading rules (matching Nimbo's backend capabilities):
 * - If [MediaItem.hasThumb] is true, loads `/api/files/{id}/thumbnail` (works for both
 *   images and ffmpeg-thumbnailed videos).
 * - Else if [MediaItem.isImage] is true, falls back to `/api/files/{id}/content` so
 *   formats without server thumbnails (HEIC, AVIF, RAW) still render natively on Android.
 * - Else if [MediaItem.isVideo] is true, renders a dark tonal video placeholder without
 *   fetching the full video blob.
 * - Else renders a Material file-type icon for audio, PDF, text/markdown, or generic files.
 */
@Composable
fun MediaThumbnail(
    item: MediaItem,
    client: NimboClient,
    imageLoader: ImageLoader,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    showVideoBadge: Boolean = true,
) {
    val context = LocalContext.current
    val imageUrl = remember(item.id, item.hasThumb, item.isImage, client) {
        when {
            item.hasThumb -> client.thumbnailUrl(item.id)
            item.isImage -> client.contentUrl(item.id)
            else -> null
        }
    }

    Box(
        modifier = modifier.background(
            if (item.isVideo) VideoPlaceholderBg else MaterialTheme.colorScheme.surfaceVariant,
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (imageUrl != null) {
            var loadFailed by remember(imageUrl) { mutableStateOf(false) }
            var loaded by remember(imageUrl) { mutableStateOf(false) }

            val request = remember(imageUrl, context) {
                ImageRequest.Builder(context)
                    .data(imageUrl)
                    .crossfade(true)
                    .build()
            }

            if (!loaded || loadFailed) {
                MediaPlaceholderIcon(item = item)
            }

            if (!loadFailed) {
                AsyncImage(
                    model = request,
                    contentDescription = item.name,
                    imageLoader = imageLoader,
                    contentScale = contentScale,
                    onState = { state ->
                        when (state) {
                            is AsyncImagePainter.State.Success -> {
                                loaded = true
                                loadFailed = false
                            }
                            is AsyncImagePainter.State.Error -> {
                                loadFailed = true
                                loaded = false
                            }
                            else -> Unit
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else {
            MediaPlaceholderIcon(item = item)
        }

        if (item.isVideo && showVideoBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
                    .size(22.dp)
                    .background(VideoBadgeScrim, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Video",
                    tint = Color.White,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun MediaPlaceholderIcon(item: MediaItem) {
    val icon = remember(item.mime, item.name) { placeholderIconFor(item) }
    val tint = if (item.isVideo) {
        Color.White.copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(28.dp),
    )
}

private fun placeholderIconFor(item: MediaItem): ImageVector = when {
    item.isVideo -> Icons.Default.Videocam
    item.isImage -> Icons.Default.Image
    item.isAudio -> Icons.Default.AudioFile
    item.isPdf -> Icons.Default.PictureAsPdf
    item.isMarkdown || item.isText -> Icons.Default.Description
    item.mime?.substringBefore(';')?.trim()?.equals("image/svg+xml", ignoreCase = true) == true ->
        Icons.Default.Image
    else -> Icons.AutoMirrored.Filled.InsertDriveFile
}

internal fun formatMediaSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", bytes / 1_073_741_824.0)
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
    bytes >= 1L shl 10 -> String.format(Locale.US, "%.1f KB", bytes / 1_024.0)
    else -> "$bytes B"
}

internal fun formatDurationMs(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L)) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
