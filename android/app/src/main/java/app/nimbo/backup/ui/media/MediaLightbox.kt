package app.nimbo.backup.ui.media

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nimbo.backup.data.api.MediaItem
import app.nimbo.backup.data.api.NimboClient
import coil3.ImageLoader

private val TopScrim = Brush.verticalGradient(
    colors = listOf(
        Color.Black.copy(alpha = 0.80f),
        Color.Black.copy(alpha = 0.45f),
        Color.Transparent,
    ),
)

private val BottomScrim = Brush.verticalGradient(
    colors = listOf(
        Color.Transparent,
        Color.Black.copy(alpha = 0.50f),
        Color.Black.copy(alpha = 0.85f),
    ),
)

/**
 * Full-screen swipeable media lightbox supporting both zoomable raster images
 * ([ZoomableImage]) and authenticated streaming videos ([VideoPlayerView]).
 *
 * - Disables [HorizontalPager] scrolling while the active image is zoomed in so
 *   panning never accidentally turns pages.
 * - Triggers [onLoadMore] when approaching the end of [items] (`lastIndex - 3`)
 *   for seamless infinite-scroll gallery browsing.
 * - Toggleable top/bottom chrome fades cleanly over dark scrim gradients.
 */
@Composable
fun MediaLightbox(
    items: List<MediaItem>,
    initialIndex: Int,
    client: NimboClient,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onPageChanged: (Int) -> Unit = {},
    onLoadMore: (() -> Unit)? = null,
    onDownload: (MediaItem) -> Unit,
    onShare: (MediaItem) -> Unit,
    onShowDetails: (MediaItem) -> Unit,
    onRename: ((MediaItem) -> Unit)? = null,
    onMove: ((MediaItem) -> Unit)? = null,
    onDelete: ((MediaItem) -> Unit)? = null,
    canEdit: (MediaItem) -> Boolean = { true },
    canDelete: (MediaItem) -> Boolean = { true },
) {
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val currentOnPageChanged by rememberUpdatedState(onPageChanged)
    val currentOnLoadMore by rememberUpdatedState(onLoadMore)

    if (items.isEmpty()) {
        LaunchedEffect(Unit) { currentOnDismiss() }
        return
    }

    BackHandler(onBack = onDismiss)

    val safeInitial = initialIndex.coerceIn(0, items.lastIndex)
    val pagerState = rememberPagerState(
        initialPage = safeInitial,
        pageCount = { items.size },
    )

    var chromeVisible by remember { mutableStateOf(true) }
    var isZoomed by remember { mutableStateOf(false) }
    var lastLoadMoreTrigger by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    val currentIndex = pagerState.currentPage.coerceIn(0, items.lastIndex)
    val currentItem = items[currentIndex]

    // Reset zoom lock only when the active page or item changes (never on pagination growth).
    LaunchedEffect(pagerState.currentPage, currentItem.id) {
        isZoomed = false
        currentOnPageChanged(currentIndex)
    }

    // Trigger infinite-scroll pagination near the end of the list. Keying the trigger on
    // (page, items.size) prevents tight retry loops while still allowing retries when the
    // user swipes to another page near the end after a transient network failure.
    LaunchedEffect(pagerState.currentPage, items.size) {
        val loadMore = currentOnLoadMore
        val triggerKey = currentIndex to items.size
        if (loadMore != null &&
            currentIndex >= items.lastIndex - 3 &&
            lastLoadMoreTrigger != triggerKey
        ) {
            lastLoadMoreTrigger = triggerKey
            loadMore()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !isZoomed,
            key = { page -> items.getOrNull(page)?.id ?: page },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val pageItem = items.getOrNull(page) ?: return@HorizontalPager
            val isActive = pagerState.currentPage == page

            if (pageItem.isVideo) {
                VideoPlayerView(
                    item = pageItem,
                    client = client,
                    imageLoader = imageLoader,
                    isActive = isActive,
                    onTap = { chromeVisible = !chromeVisible },
                    onDownloadFallback = { onDownload(pageItem) },
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .padding(bottom = 72.dp),
                )
            } else {
                ZoomableImage(
                    item = pageItem,
                    client = client,
                    imageLoader = imageLoader,
                    isActive = isActive,
                    onTap = { chromeVisible = !chromeVisible },
                    onZoomChanged = { zoomed ->
                        if (isActive) {
                            isZoomed = zoomed
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Top bar overlay
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TopScrim)
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Close",
                        tint = Color.White,
                    )
                }
                Spacer(Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentItem.name,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${currentIndex + 1} / ${items.size} · ${formatMediaSize(currentItem.size)}",
                        color = Color.White.copy(alpha = 0.78f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { onShowDetails(currentItem) }) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "Details",
                        tint = Color.White,
                    )
                }
            }
        }

        // Bottom action bar overlay
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
        ) {
            val allowEdit = canEdit(currentItem)
            val allowDelete = onDelete != null && canDelete(currentItem)
            val hasMoreActions = allowEdit && (onRename != null || onMove != null)
            var moreMenuExpanded by remember(currentItem.id) { mutableStateOf(false) }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BottomScrim)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LightboxActionButton(
                    icon = Icons.Default.Download,
                    label = "Download",
                    onClick = { onDownload(currentItem) },
                )
                LightboxActionButton(
                    icon = Icons.Default.Share,
                    label = "Share",
                    onClick = { onShare(currentItem) },
                )
                LightboxActionButton(
                    icon = Icons.Default.Info,
                    label = "Details",
                    onClick = { onShowDetails(currentItem) },
                )
                if (allowDelete) {
                    LightboxActionButton(
                        icon = Icons.Default.Delete,
                        label = "Delete",
                        onClick = { onDelete?.invoke(currentItem) },
                    )
                }
                if (hasMoreActions) {
                    Box {
                        LightboxActionButton(
                            icon = Icons.Default.MoreVert,
                            label = "More",
                            onClick = { moreMenuExpanded = true },
                        )
                        DropdownMenu(
                            expanded = moreMenuExpanded,
                            onDismissRequest = { moreMenuExpanded = false },
                        ) {
                            if (onRename != null) {
                                DropdownMenuItem(
                                    text = { Text("Rename") },
                                    leadingIcon = {
                                        Icon(Icons.Default.Edit, contentDescription = null)
                                    },
                                    onClick = {
                                        moreMenuExpanded = false
                                        onRename(currentItem)
                                    },
                                )
                            }
                            if (onMove != null) {
                                DropdownMenuItem(
                                    text = { Text("Move") },
                                    leadingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Filled.DriveFileMove,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        moreMenuExpanded = false
                                        onMove(currentItem)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LightboxActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.9f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}
