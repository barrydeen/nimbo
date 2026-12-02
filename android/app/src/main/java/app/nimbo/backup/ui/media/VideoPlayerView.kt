package app.nimbo.backup.ui.media

import android.annotation.SuppressLint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import app.nimbo.backup.data.MediaClients
import app.nimbo.backup.data.api.MediaItem
import app.nimbo.backup.data.api.NimboClient
import coil3.ImageLoader

/**
 * Authenticated streaming video player backed by AndroidX Media3 [ExoPlayer] and
 * [MediaClients.createMediaDataSourceFactory] (`Authorization: Bearer` +
 * `Accept-Encoding: identity` RFC 7233 range requests).
 *
 * Lifecycle guarantees:
 * - Prepares lazily once [isActive] becomes `true`, and auto-plays when active.
 * - Immediately pauses whenever [isActive] flips to `false` (page swiped away) or
 *   when the host lifecycle enters `ON_PAUSE` / `ON_STOP`.
 * - Releases [ExoPlayer] cleanly inside [DisposableEffect].
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerView(
    item: MediaItem,
    client: NimboClient,
    imageLoader: ImageLoader,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    onTap: () -> Unit = {},
    onDownloadFallback: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnTap by rememberUpdatedState(onTap)

    var playbackState by remember(item.id) { mutableIntStateOf(Player.STATE_IDLE) }
    var isPlaying by remember(item.id) { mutableStateOf(false) }
    var renderedFirstFrame by remember(item.id) { mutableStateOf(false) }
    var isMuted by remember(item.id) { mutableStateOf(false) }
    var playerError by remember(item.id) { mutableStateOf<String?>(null) }
    var prepared by remember(item.id) { mutableStateOf(false) }

    val exoPlayer = remember(item.id, client) {
        val dataSourceFactory = MediaClients.createMediaDataSourceFactory(client)
        ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                setMediaItem(ExoMediaItem.fromUri(client.contentUrl(item.id)))
                repeatMode = Player.REPEAT_MODE_OFF
            }
    }

    // Attach listener and release player on disposal.
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onRenderedFirstFrame() {
                renderedFirstFrame = true
            }

            override fun onPlayerError(error: PlaybackException) {
                playerError = error.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Unable to play video (${error.errorCodeName})"
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Pause automatically when the activity/fragment is backgrounded.
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Respond to pager active state changes.
    LaunchedEffect(isActive, exoPlayer) {
        if (isActive) {
            if (!prepared && playerError == null) {
                exoPlayer.prepare()
                prepared = true
            }
            if (playerError == null) {
                exoPlayer.playWhenReady = true
            }
        } else {
            exoPlayer.pause()
        }
    }

    // Sync mute volume.
    LaunchedEffect(isMuted, exoPlayer) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { viewContext ->
                val tapDetector = GestureDetector(
                    viewContext,
                    object : GestureDetector.SimpleOnGestureListener() {
                        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                            currentOnTap()
                            return false
                        }
                    },
                )
                PlayerView(viewContext).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    setBackgroundColor(android.graphics.Color.BLACK)
                    useController = true
                    controllerAutoShow = true
                    controllerShowTimeoutMs = 3000
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    player = exoPlayer
                    @SuppressLint("ClickableViewAccessibility")
                    setOnTouchListener { _, event ->
                        tapDetector.onTouchEvent(event)
                        false
                    }
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
                view.keepScreenOn = isPlaying
            },
            onRelease = { view ->
                view.player = null
                view.keepScreenOn = false
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Show poster thumbnail while waiting for the first video frame.
        if (!renderedFirstFrame && playerError == null && item.hasThumb) {
            MediaThumbnail(
                item = item,
                client = client,
                imageLoader = imageLoader,
                contentScale = ContentScale.Fit,
                showVideoBadge = false,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Buffering spinner until first frame renders or during mid-stream rebuffering.
        val showBuffering = playerError == null && (
            playbackState == Player.STATE_BUFFERING ||
                (isActive && !renderedFirstFrame && playbackState != Player.STATE_ENDED)
            )
        if (showBuffering) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 3.dp,
                modifier = Modifier.size(40.dp),
            )
        }

        // Quick mute toggle positioned clear of both top bar and bottom transport controls.
        if (playerError == null) {
            IconButton(
                onClick = { isMuted = !isMuted },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp)
                    .size(40.dp)
                    .background(Color.Black.copy(alpha = 0.55f), CircleShape),
            ) {
                Icon(
                    imageVector = if (isMuted) {
                        Icons.AutoMirrored.Filled.VolumeOff
                    } else {
                        Icons.AutoMirrored.Filled.VolumeUp
                    },
                    contentDescription = if (isMuted) "Unmute" else "Mute",
                    tint = Color.White,
                )
            }
        }

        // Friendly error overlay with Retry and optional Download fallback.
        if (playerError != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.82f))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(44.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = playerError ?: "Video playback failed",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            playerError = null
                            renderedFirstFrame = false
                            exoPlayer.setMediaItem(ExoMediaItem.fromUri(client.contentUrl(item.id)))
                            exoPlayer.prepare()
                            prepared = true
                            exoPlayer.playWhenReady = true
                        },
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Retry")
                    }
                    if (onDownloadFallback != null) {
                        OutlinedButton(onClick = onDownloadFallback) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                tint = Color.White,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Download", color = Color.White)
                        }
                    }
                }
            }
        }
    }
}
