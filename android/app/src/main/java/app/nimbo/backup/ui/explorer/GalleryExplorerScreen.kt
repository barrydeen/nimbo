package app.nimbo.backup.ui.explorer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nimbo.backup.data.api.MediaItem
import app.nimbo.backup.data.api.NimboClient
import app.nimbo.backup.ui.media.MediaThumbnail
import coil3.ImageLoader

private const val GALLERY_COLUMNS = 3
private const val GALLERY_PREFETCH_THRESHOLD = 12

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun GalleryExplorerScreen(
    state: ExplorerUiState,
    onSelectFilter: (GalleryFilter) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenMedia: (String) -> Unit,
    onToggleSelection: (String) -> Unit,
    onSelectAll: (Collection<String>) -> Unit,
    onClearSelection: () -> Unit,
    onBatchDownload: () -> Unit,
    onBatchMove: (Set<String>) -> Unit,
    onBatchDelete: (Set<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        if (!state.connected) {
            ExplorerEmptyState(
                icon = Icons.Default.CloudOff,
                title = "Not connected to Nimbo",
                subtitle = "Pair this device in Settings to view your backed-up photos and videos.",
            )
            return
        }

        if (state.authFailed) {
            ExplorerInlineNotice(
                message = "The server rejected the device token. Re-pair in Settings to browse media.",
                isError = true,
            )
        }

        if (state.isSelectionActive) {
            val allLoadedIds = remember(state.galleryItems) { state.galleryItems.map { it.id } }
            val canBatchMove = remember(state.selectedIds, state.backupScope, state.backupRootId) {
                state.selectedIds.isNotEmpty() && state.selectedIds.all {
                    canModifyNode(it, state.backupScope, state.backupRootId)
                }
            }
            val canBatchDelete = remember(state.selectedIds, state.backupScope, state.backupRootId) {
                state.selectedIds.isNotEmpty() && state.selectedIds.all {
                    canDeleteNode(it, state.backupScope, state.backupRootId)
                }
            }
            ExplorerMultiSelectBar(
                selectedCount = state.selectedIds.size,
                allSelected = allLoadedIds.isNotEmpty() && allLoadedIds.all { it in state.selectedIds },
                canDownload = state.selectedIds.isNotEmpty(),
                canMove = canBatchMove,
                canDelete = canBatchDelete,
                busy = state.batchBusy,
                onSelectAllToggle = {
                    if (allLoadedIds.isNotEmpty() && allLoadedIds.all { it in state.selectedIds }) {
                        onClearSelection()
                    } else {
                        onSelectAll(allLoadedIds)
                    }
                },
                onDownload = onBatchDownload,
                onMove = { onBatchMove(state.selectedIds) },
                onDelete = { onBatchDelete(state.selectedIds) },
                onClear = onClearSelection,
            )
        } else {
            GalleryFilterBar(
                selectedFilter = state.galleryFilter,
                itemCount = state.galleryItems.size,
                hasMore = state.galleryNextOffset != null,
                refreshing = state.galleryRefreshing || state.galleryLoading,
                onSelectFilter = onSelectFilter,
                onRefresh = onRefresh,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        PullToRefreshBox(
            isRefreshing = state.galleryRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                state.galleryLoading && state.galleryItems.isEmpty() -> {
                    ExplorerLoadingState("Loading gallery…")
                }

                state.galleryError != null && state.galleryItems.isEmpty() -> {
                    ExplorerErrorState(
                        message = state.galleryError,
                        onRetry = onRefresh,
                    )
                }

                state.galleryLoaded && state.galleryItems.isEmpty() -> {
                    val emptySubtitle = when (state.galleryFilter) {
                        GalleryFilter.ALL ->
                            "Photos and videos backed up from your device or uploaded to Nimbo will appear here."
                        GalleryFilter.PHOTOS ->
                            "No backed-up photos found. Switch to All or back up a camera folder."
                        GalleryFilter.VIDEOS ->
                            "No backed-up videos found. Switch to All or back up a video folder."
                    }
                    ExplorerEmptyState(
                        icon = Icons.Default.PhotoLibrary,
                        title = "No photos or videos backed up yet",
                        subtitle = emptySubtitle,
                    )
                }

                else -> {
                    GalleryMediaGrid(
                        state = state,
                        onLoadMore = onLoadMore,
                        onOpenMedia = onOpenMedia,
                        onToggleSelection = onToggleSelection,
                    )
                }
            }
        }
    }
}

@Composable
private fun GalleryFilterBar(
    selectedFilter: GalleryFilter,
    itemCount: Int,
    hasMore: Boolean,
    refreshing: Boolean,
    onSelectFilter: (GalleryFilter) -> Unit,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GalleryFilter.entries.forEach { filter ->
                val icon = when (filter) {
                    GalleryFilter.ALL -> Icons.Default.PhotoLibrary
                    GalleryFilter.PHOTOS -> Icons.Default.Image
                    GalleryFilter.VIDEOS -> Icons.Default.Videocam
                }
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { onSelectFilter(filter) },
                    label = { Text(filter.label) },
                    leadingIcon = {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            }
        }

        if (itemCount > 0) {
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (hasMore) "$itemCount+" else "$itemCount",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }

        IconButton(
            onClick = onRefresh,
            enabled = !refreshing,
        ) {
            Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = "Refresh gallery",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GalleryMediaGrid(
    state: ExplorerUiState,
    onLoadMore: () -> Unit,
    onOpenMedia: (String) -> Unit,
    onToggleSelection: (String) -> Unit,
) {
    val gridState = rememberLazyGridState()
    var lastAttemptedNextOffset by remember(state.galleryFilter, state.galleryNextOffset) {
        mutableStateOf<Int?>(null)
    }
    var sawLoadingMoreForOffset by remember(state.galleryFilter, state.galleryNextOffset) {
        mutableStateOf(false)
    }
    LaunchedEffect(state.galleryRefreshing, state.galleryLoading) {
        if (state.galleryRefreshing || state.galleryLoading) {
            lastAttemptedNextOffset = null
            sawLoadingMoreForOffset = false
        }
    }
    LaunchedEffect(state.galleryLoadingMore) {
        if (state.galleryLoadingMore) {
            sawLoadingMoreForOffset = true
        }
    }

    val canAutoLoadMore = state.galleryNextOffset != null &&
        !state.galleryLoadingMore &&
        !state.galleryLoading &&
        !state.galleryRefreshing &&
        lastAttemptedNextOffset != state.galleryNextOffset
    val paginationStalled = state.galleryNextOffset != null &&
        !state.galleryLoadingMore &&
        !state.galleryLoading &&
        !state.galleryRefreshing &&
        sawLoadingMoreForOffset &&
        lastAttemptedNextOffset == state.galleryNextOffset

    val nearEnd by remember {
        derivedStateOf {
            val info = gridState.layoutInfo
            val total = info.totalItemsCount
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            total > 0 && lastVisible >= total - GALLERY_PREFETCH_THRESHOLD
        }
    }
    LaunchedEffect(nearEnd, canAutoLoadMore, state.galleryNextOffset) {
        if (nearEnd && canAutoLoadMore) {
            lastAttemptedNextOffset = state.galleryNextOffset
            sawLoadingMoreForOffset = false
            onLoadMore()
        }
    }

    val sections = state.galleryDateSections
    val client = state.client
    val imageLoader = state.imageLoader

    LazyVerticalGrid(
        columns = GridCells.Fixed(GALLERY_COLUMNS),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 88.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        sections.forEach { section ->
            item(
                key = "gallery_section_${section.label}",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                GalleryDateSectionHeader(
                    label = section.label,
                    count = section.items.size,
                )
            }

            items(
                items = section.items,
                key = { it.id },
            ) { mediaItem ->
                val selected = mediaItem.id in state.selectedIds
                val downloading = mediaItem.id in state.downloadingIds
                GalleryMediaTile(
                    item = mediaItem,
                    client = client,
                    imageLoader = imageLoader,
                    selected = selected,
                    selectionActive = state.isSelectionActive,
                    downloading = downloading,
                    onClick = {
                        if (state.isSelectionActive) {
                            onToggleSelection(mediaItem.id)
                        } else {
                            onOpenMedia(mediaItem.id)
                        }
                    },
                    onLongClick = { onToggleSelection(mediaItem.id) },
                )
            }
        }

        if (state.galleryLoadingMore) {
            item(
                key = "gallery_loading_more",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                }
            }
        } else if (paginationStalled) {
            item(
                key = "gallery_retry_more",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                ExplorerPaginationRetryFooter(
                    onRetry = {
                        lastAttemptedNextOffset = state.galleryNextOffset
                        sawLoadingMoreForOffset = false
                        onLoadMore()
                    },
                )
            }
        }
    }
}

@Composable
private fun GalleryDateSectionHeader(
    label: String,
    count: Int,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (count == 1) "1 item" else "$count items",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GalleryMediaTile(
    item: MediaItem,
    client: NimboClient?,
    imageLoader: ImageLoader?,
    selected: Boolean,
    selectionActive: Boolean,
    downloading: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .then(
                if (selected) {
                    Modifier.border(BorderStroke(2.5.dp, MaterialTheme.colorScheme.primary))
                } else {
                    Modifier
                },
            ),
    ) {
        if (client != null && imageLoader != null) {
            MediaThumbnail(
                item = item,
                client = client,
                imageLoader = imageLoader,
                contentScale = ContentScale.Crop,
                showVideoBadge = true,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val (icon, tint, bg) = fileTypeVisuals(item)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = item.name,
                    tint = tint,
                    modifier = Modifier.size(32.dp),
                )
            }
        }

        if (selected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
            )
        }

        if (selectionActive) {
            SelectionCheckBadge(
                selected = selected,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
            )
        }

        if (downloading) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(22.dp)
                    .background(Color.Black.copy(alpha = 0.62f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    strokeWidth = 2.dp,
                    color = Color.White,
                )
            }
        }
    }
}
