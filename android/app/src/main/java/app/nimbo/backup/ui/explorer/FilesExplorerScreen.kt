package app.nimbo.backup.ui.explorer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.nimbo.backup.data.api.Breadcrumb
import app.nimbo.backup.data.api.MediaItem
import app.nimbo.backup.data.api.NimboClient
import app.nimbo.backup.data.api.NodeSummary
import app.nimbo.backup.data.api.RecentItem
import app.nimbo.backup.data.api.ShareLink
import app.nimbo.backup.data.api.toMediaItem
import app.nimbo.backup.ui.media.MediaThumbnail
import coil3.ImageLoader
import java.util.Locale

private val ActivePillBgLight = Color(0xFFDCFCE7)
private val ActivePillFgLight = Color(0xFF166534)
private val ActivePillBgDark = Color(0xFF14532D)
private val ActivePillFgDark = Color(0xFF86EFAC)

private val ExpiredPillBgLight = Color(0xFFFEF3C7)
private val ExpiredPillFgLight = Color(0xFF92400E)
private val ExpiredPillBgDark = Color(0xFF78350F)
private val ExpiredPillFgDark = Color(0xFFFDE68A)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FilesExplorerScreen(
    state: ExplorerUiState,
    onSelectSubMode: (FilesSubMode) -> Unit,
    onOpenStats: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onRefreshDrive: () -> Unit,
    onLoadMoreDrive: () -> Unit,
    onSetViewLayout: (ViewLayout) -> Unit,
    onSetSort: (SortOption) -> Unit,
    onUploadClick: () -> Unit,
    onCreateFolderClick: () -> Unit,
    onCancelUpload: () -> Unit,
    onOpenNode: (NodeSummary) -> Unit,
    onOpenDetails: (String) -> Unit,
    onDownloadFile: (id: String, name: String, mime: String?) -> Unit,
    onShareFile: (id: String, name: String, mime: String?) -> Unit,
    onCreateShareLink: (NodeSummary) -> Unit,
    onRenameNode: (NodeSummary) -> Unit,
    onMoveNode: (NodeSummary) -> Unit,
    onDeleteNode: (NodeSummary) -> Unit,
    onToggleSelection: (String) -> Unit,
    onSelectAll: (Collection<String>) -> Unit,
    onClearSelection: () -> Unit,
    onBatchDownload: () -> Unit,
    onBatchMove: (Set<String>) -> Unit,
    onBatchDelete: (Set<String>) -> Unit,
    onRefreshRecent: () -> Unit,
    onOpenRecentMedia: (items: List<MediaItem>, startFileId: String) -> Unit,
    onOpenFile: (MediaItem) -> Unit,
    onRefreshShares: () -> Unit,
    onEditShareExpiry: (ShareLink) -> Unit,
    onRevokeShare: (ShareLink) -> Unit,
    modifier: Modifier = Modifier,
    onShareUrlCopied: (String) -> Unit = {},
) {
    Column(modifier = modifier.fillMaxSize()) {
        if (!state.connected) {
            ExplorerEmptyState(
                icon = Icons.Default.CloudOff,
                title = "Not connected to Nimbo",
                subtitle = "Pair this device in Settings to browse your drive, recent files, and media.",
            )
            return
        }

        if (state.authFailed) {
            ExplorerInlineNotice(
                message = "The server rejected the device token. Re-pair in Settings to browse files.",
                isError = true,
            )
        }

        // Sub-mode bar: My Drive, Recent, Shared Links (full-scope only) + Storage Stats button
        FilesSubModeBar(
            selectedMode = state.subMode,
            canUseShares = state.canUseSharesFeature,
            onSelectMode = onSelectSubMode,
            onOpenStats = onOpenStats,
        )

        // Active upload progress banner (reuses public UploadProgressBanner from ExplorerDialogs.kt)
        state.uploadProgress?.let { progress ->
            UploadProgressBanner(
                progress = progress,
                onCancel = onCancelUpload,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }

        when (state.subMode) {
            FilesSubMode.DRIVE -> DriveModeContent(
                state = state,
                onOpenFolder = onOpenFolder,
                onNavigateUp = onNavigateUp,
                onRefreshDrive = onRefreshDrive,
                onLoadMoreDrive = onLoadMoreDrive,
                onSetViewLayout = onSetViewLayout,
                onSetSort = onSetSort,
                onUploadClick = onUploadClick,
                onCreateFolderClick = onCreateFolderClick,
                onOpenNode = onOpenNode,
                onOpenDetails = onOpenDetails,
                onDownloadFile = onDownloadFile,
                onShareFile = onShareFile,
                onCreateShareLink = onCreateShareLink,
                onRenameNode = onRenameNode,
                onMoveNode = onMoveNode,
                onDeleteNode = onDeleteNode,
                onToggleSelection = onToggleSelection,
                onSelectAll = onSelectAll,
                onClearSelection = onClearSelection,
                onBatchDownload = onBatchDownload,
                onBatchMove = onBatchMove,
                onBatchDelete = onBatchDelete,
            )

            FilesSubMode.RECENT -> RecentModeContent(
                state = state,
                onRefresh = onRefreshRecent,
                onOpenRecentMedia = onOpenRecentMedia,
                onOpenFile = onOpenFile,
                onOpenDetails = onOpenDetails,
                onDownloadFile = onDownloadFile,
                onShareFile = onShareFile,
            )

            FilesSubMode.SHARES -> SharesModeContent(
                state = state,
                onRefresh = onRefreshShares,
                onEditShareExpiry = onEditShareExpiry,
                onRevokeShare = onRevokeShare,
                onShareUrlCopied = onShareUrlCopied,
            )
        }
    }
}

@Composable
private fun FilesSubModeBar(
    selectedMode: FilesSubMode,
    canUseShares: Boolean,
    onSelectMode: (FilesSubMode) -> Unit,
    onOpenStats: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = selectedMode == FilesSubMode.DRIVE,
                onClick = { onSelectMode(FilesSubMode.DRIVE) },
                label = { Text("My Drive") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            )
            FilterChip(
                selected = selectedMode == FilesSubMode.RECENT,
                onClick = { onSelectMode(FilesSubMode.RECENT) },
                label = { Text("Recent") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            )
            if (canUseShares) {
                FilterChip(
                    selected = selectedMode == FilesSubMode.SHARES,
                    onClick = { onSelectMode(FilesSubMode.SHARES) },
                    label = { Text("Shared Links") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Link,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            }
        }
        IconButton(onClick = onOpenStats) {
            Icon(
                imageVector = Icons.Default.Storage,
                contentDescription = "Storage stats",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun DriveModeContent(
    state: ExplorerUiState,
    onOpenFolder: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onRefreshDrive: () -> Unit,
    onLoadMoreDrive: () -> Unit,
    onSetViewLayout: (ViewLayout) -> Unit,
    onSetSort: (SortOption) -> Unit,
    onUploadClick: () -> Unit,
    onCreateFolderClick: () -> Unit,
    onOpenNode: (NodeSummary) -> Unit,
    onOpenDetails: (String) -> Unit,
    onDownloadFile: (id: String, name: String, mime: String?) -> Unit,
    onShareFile: (id: String, name: String, mime: String?) -> Unit,
    onCreateShareLink: (NodeSummary) -> Unit,
    onRenameNode: (NodeSummary) -> Unit,
    onMoveNode: (NodeSummary) -> Unit,
    onDeleteNode: (NodeSummary) -> Unit,
    onToggleSelection: (String) -> Unit,
    onSelectAll: (Collection<String>) -> Unit,
    onClearSelection: () -> Unit,
    onBatchDownload: () -> Unit,
    onBatchMove: (Set<String>) -> Unit,
    onBatchDelete: (Set<String>) -> Unit,
) {
    var lastAttemptedNextOffset by remember(state.currentFolderId, state.driveNextOffset) {
        mutableStateOf<Int?>(null)
    }
    var sawLoadingMoreForOffset by remember(state.currentFolderId, state.driveNextOffset) {
        mutableStateOf(false)
    }
    LaunchedEffect(state.driveRefreshing, state.driveLoading) {
        if (state.driveRefreshing || state.driveLoading) {
            lastAttemptedNextOffset = null
            sawLoadingMoreForOffset = false
        }
    }
    LaunchedEffect(state.driveLoadingMore) {
        if (state.driveLoadingMore) {
            sawLoadingMoreForOffset = true
        }
    }

    val canAutoLoadMore = state.driveNextOffset != null &&
        !state.driveLoadingMore &&
        !state.driveLoading &&
        !state.driveRefreshing &&
        lastAttemptedNextOffset != state.driveNextOffset
    val paginationStalled = state.driveNextOffset != null &&
        !state.driveLoadingMore &&
        !state.driveLoading &&
        !state.driveRefreshing &&
        sawLoadingMoreForOffset &&
        lastAttemptedNextOffset == state.driveNextOffset
    val triggerLoadMore = {
        val targetOffset = state.driveNextOffset
        if (targetOffset != null && lastAttemptedNextOffset != targetOffset) {
            lastAttemptedNextOffset = targetOffset
            sawLoadingMoreForOffset = false
            onLoadMoreDrive()
        }
    }
    val retryLoadMore = {
        val targetOffset = state.driveNextOffset
        if (targetOffset != null) {
            lastAttemptedNextOffset = targetOffset
            sawLoadingMoreForOffset = false
            onLoadMoreDrive()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (state.backupScope && state.currentFolderId.isEmpty()) {
            ExplorerInlineNotice(
                message = "Backup-scoped token: open your backup folder to upload or create folders.",
                isError = false,
            )
        }

        DriveBreadcrumbsRow(
            breadcrumbs = state.breadcrumbs,
            fallbackName = state.currentFolderName,
            canNavigateUp = state.canNavigateUp,
            onNavigateUp = onNavigateUp,
            onOpenFolder = onOpenFolder,
        )

        if (state.isSelectionActive) {
            val allLoadedIds = remember(state.driveItems) { state.driveItems.map { it.id } }
            val hasSelectedFiles = remember(state.driveItems, state.selectedIds) {
                state.driveItems.any { it.id in state.selectedIds && it.kind != "folder" }
            }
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
                canDownload = hasSelectedFiles,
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
            DriveToolbarRow(
                itemCount = state.driveItems.size,
                hasMore = state.driveNextOffset != null,
                viewLayout = state.viewLayout,
                sortOption = state.sortOption,
                canWrite = state.canWriteCurrentFolder,
                onSetViewLayout = onSetViewLayout,
                onSetSort = onSetSort,
                onUploadClick = onUploadClick,
                onCreateFolderClick = onCreateFolderClick,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        PullToRefreshBox(
            isRefreshing = state.driveRefreshing,
            onRefresh = onRefreshDrive,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                state.driveLoading && state.driveItems.isEmpty() -> {
                    ExplorerLoadingState("Loading folder…")
                }

                state.driveError != null && state.driveItems.isEmpty() -> {
                    ExplorerErrorState(
                        message = state.driveError,
                        onRetry = onRefreshDrive,
                    )
                }

                state.driveLoaded && state.driveItems.isEmpty() -> {
                    ExplorerEmptyState(
                        icon = Icons.Default.FolderOpen,
                        title = "This folder is empty",
                        subtitle = if (state.canWriteCurrentFolder) {
                            "Upload files or create a subfolder to get started."
                        } else {
                            "Files synced or uploaded to this folder will appear here."
                        },
                    )
                }

                state.viewLayout == ViewLayout.LIST -> {
                    DriveListView(
                        state = state,
                        canAutoLoadMore = canAutoLoadMore,
                        paginationStalled = paginationStalled,
                        onTriggerLoadMore = triggerLoadMore,
                        onRetryLoadMore = retryLoadMore,
                        onOpenNode = onOpenNode,
                        onOpenDetails = onOpenDetails,
                        onDownloadFile = onDownloadFile,
                        onShareFile = onShareFile,
                        onCreateShareLink = onCreateShareLink,
                        onRenameNode = onRenameNode,
                        onMoveNode = onMoveNode,
                        onDeleteNode = onDeleteNode,
                        onToggleSelection = onToggleSelection,
                    )
                }

                else -> {
                    DriveGridView(
                        state = state,
                        canAutoLoadMore = canAutoLoadMore,
                        paginationStalled = paginationStalled,
                        onTriggerLoadMore = triggerLoadMore,
                        onRetryLoadMore = retryLoadMore,
                        onOpenNode = onOpenNode,
                        onOpenDetails = onOpenDetails,
                        onDownloadFile = onDownloadFile,
                        onShareFile = onShareFile,
                        onCreateShareLink = onCreateShareLink,
                        onRenameNode = onRenameNode,
                        onMoveNode = onMoveNode,
                        onDeleteNode = onDeleteNode,
                        onToggleSelection = onToggleSelection,
                    )
                }
            }
        }
    }
}

@Composable
private fun DriveBreadcrumbsRow(
    breadcrumbs: List<Breadcrumb>,
    fallbackName: String,
    canNavigateUp: Boolean,
    onNavigateUp: () -> Unit,
    onOpenFolder: (String) -> Unit,
) {
    val effectiveCrumbs = remember(breadcrumbs, fallbackName) {
        if (breadcrumbs.isNotEmpty()) {
            breadcrumbs
        } else {
            listOf(Breadcrumb(id = "", name = fallbackName.ifBlank { "My Drive" }))
        }
    }
    val scrollState = rememberScrollState()
    LaunchedEffect(effectiveCrumbs.size, effectiveCrumbs.lastOrNull()?.id) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (canNavigateUp) {
            IconButton(
                onClick = onNavigateUp,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.ArrowUpward,
                    contentDescription = "Parent folder",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(scrollState),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            effectiveCrumbs.forEachIndexed { index, crumb ->
                val isLast = index == effectiveCrumbs.lastIndex
                TextButton(
                    onClick = { if (!isLast) onOpenFolder(crumb.id) },
                    enabled = !isLast,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = crumb.name.ifBlank { "My Drive" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isLast) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }
                if (!isLast) {
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DriveToolbarRow(
    itemCount: Int,
    hasMore: Boolean,
    viewLayout: ViewLayout,
    sortOption: SortOption,
    canWrite: Boolean,
    onSetViewLayout: (ViewLayout) -> Unit,
    onSetSort: (SortOption) -> Unit,
    onUploadClick: () -> Unit,
    onCreateFolderClick: () -> Unit,
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val countLabel = when {
            itemCount == 0 -> "0 items"
            hasMore -> "$itemCount+ items"
            itemCount == 1 -> "1 item"
            else -> "$itemCount items"
        }
        Text(
            text = countLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (canWrite) {
            IconButton(
                onClick = onUploadClick,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.UploadFile,
                    contentDescription = "Upload files",
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = onCreateFolderClick,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.CreateNewFolder,
                    contentDescription = "New folder",
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Box {
            TextButton(
                onClick = { sortMenuExpanded = true },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Sort,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = sortOption.field.label,
                    style = MaterialTheme.typography.labelMedium,
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = if (sortOption.direction == SortDirection.ASC) {
                        Icons.Default.ArrowUpward
                    } else {
                        Icons.Default.ArrowDownward
                    },
                    contentDescription = if (sortOption.direction == SortDirection.ASC) {
                        "Ascending"
                    } else {
                        "Descending"
                    },
                    modifier = Modifier.size(14.dp),
                )
            }
            DropdownMenu(
                expanded = sortMenuExpanded,
                onDismissRequest = { sortMenuExpanded = false },
            ) {
                SortField.entries.forEach { field ->
                    val isSelected = sortOption.field == field
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = field.label,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        leadingIcon = {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            } else {
                                Spacer(Modifier.size(18.dp))
                            }
                        },
                        trailingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = if (sortOption.direction == SortDirection.ASC) {
                                        Icons.Default.ArrowUpward
                                    } else {
                                        Icons.Default.ArrowDownward
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else {
                            null
                        },
                        onClick = {
                            sortMenuExpanded = false
                            val nextOption = if (isSelected) {
                                val nextDir = if (sortOption.direction == SortDirection.ASC) {
                                    SortDirection.DESC
                                } else {
                                    SortDirection.ASC
                                }
                                SortOption(field = field, direction = nextDir)
                            } else {
                                val defaultDir = when (field) {
                                    SortField.DATE, SortField.SIZE -> SortDirection.DESC
                                    SortField.NAME, SortField.TYPE -> SortDirection.ASC
                                }
                                SortOption(field = field, direction = defaultDir)
                            }
                            onSetSort(nextOption)
                        },
                    )
                }
                HorizontalDivider()
                val nextDir = if (sortOption.direction == SortDirection.ASC) {
                    SortDirection.DESC
                } else {
                    SortDirection.ASC
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            if (sortOption.direction == SortDirection.ASC) {
                                "Order: Ascending"
                            } else {
                                "Order: Descending"
                            },
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (sortOption.direction == SortDirection.ASC) {
                                Icons.Default.ArrowUpward
                            } else {
                                Icons.Default.ArrowDownward
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        sortMenuExpanded = false
                        onSetSort(sortOption.copy(direction = nextDir))
                    },
                )
            }
        }

        IconButton(
            onClick = {
                val next = if (viewLayout == ViewLayout.LIST) ViewLayout.GRID else ViewLayout.LIST
                onSetViewLayout(next)
            },
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = if (viewLayout == ViewLayout.LIST) {
                    Icons.Default.GridView
                } else {
                    Icons.AutoMirrored.Filled.ViewList
                },
                contentDescription = if (viewLayout == ViewLayout.LIST) {
                    "Switch to grid view"
                } else {
                    "Switch to list view"
                },
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DriveListView(
    state: ExplorerUiState,
    canAutoLoadMore: Boolean,
    paginationStalled: Boolean,
    onTriggerLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onOpenNode: (NodeSummary) -> Unit,
    onOpenDetails: (String) -> Unit,
    onDownloadFile: (id: String, name: String, mime: String?) -> Unit,
    onShareFile: (id: String, name: String, mime: String?) -> Unit,
    onCreateShareLink: (NodeSummary) -> Unit,
    onRenameNode: (NodeSummary) -> Unit,
    onMoveNode: (NodeSummary) -> Unit,
    onDeleteNode: (NodeSummary) -> Unit,
    onToggleSelection: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            total > 0 && lastVisible >= total - 6
        }
    }
    LaunchedEffect(nearEnd, canAutoLoadMore, state.driveNextOffset) {
        if (nearEnd && canAutoLoadMore) onTriggerLoadMore()
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(state.driveItems, key = { it.id }) { node ->
            val selected = node.id in state.selectedIds
            val downloading = node.id in state.downloadingIds
            DriveListRow(
                node = node,
                selected = selected,
                selectionActive = state.isSelectionActive,
                downloading = downloading,
                client = state.client,
                imageLoader = state.imageLoader,
                canUseShares = state.canUseSharesFeature,
                canModify = canModifyNode(node.id, state.backupScope, state.backupRootId),
                canDelete = canDeleteNode(node.id, state.backupScope, state.backupRootId),
                onClick = {
                    if (state.isSelectionActive) {
                        onToggleSelection(node.id)
                    } else {
                        onOpenNode(node)
                    }
                },
                onLongClick = { onToggleSelection(node.id) },
                onOpen = { onOpenNode(node) },
                onDetails = { onOpenDetails(node.id) },
                onDownload = { onDownloadFile(node.id, node.name, node.mime) },
                onShareFile = { onShareFile(node.id, node.name, node.mime) },
                onCreateShareLink = { onCreateShareLink(node) },
                onRename = { onRenameNode(node) },
                onMove = { onMoveNode(node) },
                onDelete = { onDeleteNode(node) },
            )
        }

        if (state.driveLoadingMore) {
            item(key = "drive_list_loading_more") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                }
            }
        } else if (paginationStalled) {
            item(key = "drive_list_retry_more") {
                ExplorerPaginationRetryFooter(onRetry = onRetryLoadMore)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DriveListRow(
    node: NodeSummary,
    selected: Boolean,
    selectionActive: Boolean,
    downloading: Boolean,
    client: NimboClient?,
    imageLoader: ImageLoader?,
    canUseShares: Boolean,
    canModify: Boolean,
    canDelete: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onOpen: () -> Unit,
    onDetails: () -> Unit,
    onDownload: () -> Unit,
    onShareFile: () -> Unit,
    onCreateShareLink: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    val isFolder = node.kind == "folder"
    val mediaItem = remember(node) { if (isFolder) null else node.toMediaItem() }
    var menuExpanded by remember { mutableStateOf(false) }

    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val border = if (selected) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        null
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = border,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectionActive) {
                Icon(
                    imageVector = if (selected) {
                        Icons.Default.CheckCircle
                    } else {
                        Icons.Default.RadioButtonUnchecked
                    },
                    contentDescription = if (selected) "Selected" else "Not selected",
                    tint = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier
                        .padding(end = 10.dp)
                        .size(22.dp),
                )
            }

            if (isFolder) {
                FolderIconTile(size = 44.dp)
            } else if (mediaItem != null) {
                ExplorerFileThumbOrIcon(
                    item = mediaItem,
                    client = client,
                    imageLoader = imageLoader,
                    size = 44.dp,
                    cornerRadius = 10.dp,
                    showVideoBadge = true,
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isFolder) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = remember(isFolder, node.size, node.updated_at) {
                    val date = formatEpochDate(node.updated_at)
                    if (isFolder) {
                        if (date.isNotEmpty()) "Folder · $date" else "Folder"
                    } else {
                        val size = formatFileSize(node.size)
                        if (date.isNotEmpty()) "$size · $date" else size
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (downloading) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .size(18.dp),
                    strokeWidth = 2.dp,
                )
            }

            if (!selectionActive) {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "More actions",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    NodeActionMenu(
                        expanded = menuExpanded,
                        isFolder = isFolder,
                        canUseShares = canUseShares,
                        canModify = canModify,
                        canDelete = canDelete,
                        onDismiss = { menuExpanded = false },
                        onOpen = onOpen,
                        onDetails = onDetails,
                        onDownload = onDownload,
                        onShareFile = onShareFile,
                        onCreateShareLink = onCreateShareLink,
                        onRename = onRename,
                        onMove = onMove,
                        onDelete = onDelete,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DriveGridView(
    state: ExplorerUiState,
    canAutoLoadMore: Boolean,
    paginationStalled: Boolean,
    onTriggerLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onOpenNode: (NodeSummary) -> Unit,
    onOpenDetails: (String) -> Unit,
    onDownloadFile: (id: String, name: String, mime: String?) -> Unit,
    onShareFile: (id: String, name: String, mime: String?) -> Unit,
    onCreateShareLink: (NodeSummary) -> Unit,
    onRenameNode: (NodeSummary) -> Unit,
    onMoveNode: (NodeSummary) -> Unit,
    onDeleteNode: (NodeSummary) -> Unit,
    onToggleSelection: (String) -> Unit,
) {
    val gridState = rememberLazyGridState()
    val nearEnd by remember {
        derivedStateOf {
            val info = gridState.layoutInfo
            val total = info.totalItemsCount
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            total > 0 && lastVisible >= total - 8
        }
    }
    LaunchedEffect(nearEnd, canAutoLoadMore, state.driveNextOffset) {
        if (nearEnd && canAutoLoadMore) onTriggerLoadMore()
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 152.dp),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        gridItems(state.driveItems, key = { it.id }) { node ->
            val selected = node.id in state.selectedIds
            val downloading = node.id in state.downloadingIds
            DriveGridCard(
                node = node,
                selected = selected,
                selectionActive = state.isSelectionActive,
                downloading = downloading,
                client = state.client,
                imageLoader = state.imageLoader,
                canUseShares = state.canUseSharesFeature,
                canModify = canModifyNode(node.id, state.backupScope, state.backupRootId),
                canDelete = canDeleteNode(node.id, state.backupScope, state.backupRootId),
                onClick = {
                    if (state.isSelectionActive) {
                        onToggleSelection(node.id)
                    } else {
                        onOpenNode(node)
                    }
                },
                onLongClick = { onToggleSelection(node.id) },
                onOpen = { onOpenNode(node) },
                onDetails = { onOpenDetails(node.id) },
                onDownload = { onDownloadFile(node.id, node.name, node.mime) },
                onShareFile = { onShareFile(node.id, node.name, node.mime) },
                onCreateShareLink = { onCreateShareLink(node) },
                onRename = { onRenameNode(node) },
                onMove = { onMoveNode(node) },
                onDelete = { onDeleteNode(node) },
            )
        }

        if (state.driveLoadingMore) {
            item(
                key = "drive_grid_loading_more",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                }
            }
        } else if (paginationStalled) {
            item(
                key = "drive_grid_retry_more",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                ExplorerPaginationRetryFooter(onRetry = onRetryLoadMore)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DriveGridCard(
    node: NodeSummary,
    selected: Boolean,
    selectionActive: Boolean,
    downloading: Boolean,
    client: NimboClient?,
    imageLoader: ImageLoader?,
    canUseShares: Boolean,
    canModify: Boolean,
    canDelete: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onOpen: () -> Unit,
    onDetails: () -> Unit,
    onDownload: () -> Unit,
    onShareFile: () -> Unit,
    onCreateShareLink: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    val isFolder = node.kind == "folder"
    val mediaItem = remember(node) { if (isFolder) null else node.toMediaItem() }
    var menuExpanded by remember { mutableStateOf(false) }

    val cardBg = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
    } else if (isFolder) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f),
                contentAlignment = Alignment.Center,
            ) {
                if (isFolder) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp),
                        )
                    }
                } else if (mediaItem != null) {
                    if (mediaItem.isMedia && client != null && imageLoader != null) {
                        MediaThumbnail(
                            item = mediaItem,
                            client = client,
                            imageLoader = imageLoader,
                            contentScale = ContentScale.Crop,
                            showVideoBadge = true,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val (icon, tint, bg) = fileTypeVisuals(mediaItem)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(bg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(40.dp),
                            )
                        }
                    }
                }

                if (selected) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                    )
                }

                if (selectionActive) {
                    SelectionCheckBadge(
                        selected = selected,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                    )
                }

                if (downloading) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .size(24.dp)
                            .background(Color.Black.copy(alpha = 0.6f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (isFolder) {
                            formatEpochDate(node.updated_at).ifEmpty { "Folder" }
                        } else {
                            formatFileSize(node.size)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!selectionActive) {
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "More actions",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        NodeActionMenu(
                            expanded = menuExpanded,
                            isFolder = isFolder,
                            canUseShares = canUseShares,
                            canModify = canModify,
                            canDelete = canDelete,
                            onDismiss = { menuExpanded = false },
                            onOpen = onOpen,
                            onDetails = onDetails,
                            onDownload = onDownload,
                            onShareFile = onShareFile,
                            onCreateShareLink = onCreateShareLink,
                            onRename = onRename,
                            onMove = onMove,
                            onDelete = onDelete,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NodeActionMenu(
    expanded: Boolean,
    isFolder: Boolean,
    canUseShares: Boolean,
    canModify: Boolean,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onDetails: () -> Unit,
    onDownload: () -> Unit,
    onShareFile: () -> Unit,
    onCreateShareLink: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        DropdownMenuItem(
            text = { Text(if (isFolder) "Open" else "Open / Preview") },
            leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
            onClick = {
                onDismiss()
                onOpen()
            },
        )
        DropdownMenuItem(
            text = { Text("Details") },
            leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
            onClick = {
                onDismiss()
                onDetails()
            },
        )
        if (!isFolder) {
            DropdownMenuItem(
                text = { Text("Download") },
                leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onDownload()
                },
            )
            DropdownMenuItem(
                text = { Text("Share file") },
                leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onShareFile()
                },
            )
        }
        if (canUseShares) {
            DropdownMenuItem(
                text = { Text("Share link") },
                leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onCreateShareLink()
                },
            )
        }
        if (canModify) {
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Rename") },
                leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onRename()
                },
            )
            DropdownMenuItem(
                text = { Text("Move") },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onMove()
                },
            )
        }
        if (canDelete) {
            HorizontalDivider()
            DropdownMenuItem(
                text = {
                    Text(
                        text = "Delete",
                        color = MaterialTheme.colorScheme.error,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                },
                onClick = {
                    onDismiss()
                    onDelete()
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecentModeContent(
    state: ExplorerUiState,
    onRefresh: () -> Unit,
    onOpenRecentMedia: (items: List<MediaItem>, startFileId: String) -> Unit,
    onOpenFile: (MediaItem) -> Unit,
    onOpenDetails: (String) -> Unit,
    onDownloadFile: (id: String, name: String, mime: String?) -> Unit,
    onShareFile: (id: String, name: String, mime: String?) -> Unit,
) {
    val recentMediaItems = remember(state.recentItems) {
        state.recentItems.map { it.toMediaItem() }.filter { it.isMedia }
    }

    PullToRefreshBox(
        isRefreshing = state.recentRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        when {
            state.recentLoading && state.recentItems.isEmpty() -> {
                ExplorerLoadingState("Loading recent files…")
            }

            state.recentError != null && state.recentItems.isEmpty() -> {
                ExplorerErrorState(
                    message = state.recentError,
                    onRetry = onRefresh,
                )
            }

            state.recentLoaded && state.recentItems.isEmpty() -> {
                ExplorerEmptyState(
                    icon = Icons.Default.History,
                    title = "No recent files",
                    subtitle = "Your most recently uploaded or modified files will show up here.",
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(state.recentItems, key = { it.id }) { item ->
                        RecentFileRow(
                            item = item,
                            downloading = item.id in state.downloadingIds,
                            client = state.client,
                            imageLoader = state.imageLoader,
                            onClick = {
                                val media = item.toMediaItem()
                                if (media.isMedia) {
                                    onOpenRecentMedia(recentMediaItems, item.id)
                                } else {
                                    onOpenFile(media)
                                }
                            },
                            onDetails = { onOpenDetails(item.id) },
                            onDownload = { onDownloadFile(item.id, item.name, item.mime) },
                            onShareFile = { onShareFile(item.id, item.name, item.mime) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentFileRow(
    item: RecentItem,
    downloading: Boolean,
    client: NimboClient?,
    imageLoader: ImageLoader?,
    onClick: () -> Unit,
    onDetails: () -> Unit,
    onDownload: () -> Unit,
    onShareFile: () -> Unit,
) {
    val mediaItem = remember(item) { item.toMediaItem() }
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExplorerFileThumbOrIcon(
                item = mediaItem,
                client = client,
                imageLoader = imageLoader,
                size = 46.dp,
                cornerRadius = 10.dp,
                showVideoBadge = true,
            )

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.path.isNotBlank()) {
                    Text(
                        text = item.path,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val meta = remember(item.size, item.updatedAt) {
                    val date = formatEpochDate(item.updatedAt)
                    val size = formatFileSize(item.size)
                    if (date.isNotEmpty()) "$size · $date" else size
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (downloading) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .size(18.dp),
                    strokeWidth = 2.dp,
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "More actions",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Details") },
                        leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onDetails()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Download") },
                        leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onDownload()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Share file") },
                        leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onShareFile()
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharesModeContent(
    state: ExplorerUiState,
    onRefresh: () -> Unit,
    onEditShareExpiry: (ShareLink) -> Unit,
    onRevokeShare: (ShareLink) -> Unit,
    onShareUrlCopied: (String) -> Unit,
) {
    val context = LocalContext.current

    PullToRefreshBox(
        isRefreshing = state.sharesRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        when {
            state.sharesLoading && state.shares.isEmpty() -> {
                ExplorerLoadingState("Loading shared links…")
            }

            state.sharesError != null && state.shares.isEmpty() -> {
                ExplorerErrorState(
                    message = state.sharesError,
                    onRetry = onRefresh,
                )
            }

            state.sharesLoaded && state.shares.isEmpty() -> {
                ExplorerEmptyState(
                    icon = Icons.Default.Link,
                    title = "No shared links",
                    subtitle = "Create a public share link from any file or folder menu in My Drive.",
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.shares, key = { it.id }) { share ->
                        ShareLinkCard(
                            share = share,
                            client = state.client,
                            busy = state.shareActionBusy,
                            onCopyLink = {
                                val client = state.client ?: return@ShareLinkCard
                                val url = client.sharePublicUrl(share.token)
                                copyTextToClipboard(context, "Nimbo share link", url)
                                onShareUrlCopied(url)
                            },
                            onEditExpiry = { onEditShareExpiry(share) },
                            onRevoke = { onRevokeShare(share) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareLinkCard(
    share: ShareLink,
    client: NimboClient?,
    busy: Boolean,
    onCopyLink: () -> Unit,
    onEditExpiry: () -> Unit,
    onRevoke: () -> Unit,
) {
    val statusNormalized = share.status.lowercase(Locale.ROOT)
    val isActive = statusNormalized == "active"
    val isRevoked = statusNormalized == "revoked"
    val isFolder = share.targetType.equals("folder", ignoreCase = true)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (isFolder) Icons.Default.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                    contentDescription = null,
                    tint = if (isFolder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = share.targetName?.takeIf { it.isNotBlank() } ?: share.targetId,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!share.targetPath.isNullOrBlank()) {
                        Text(
                            text = share.targetPath,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                ShareStatusPill(status = statusNormalized)
            }

            Spacer(Modifier.height(10.dp))

            val visitLabel = if (share.accessCount == 1L) "1 visit" else "${share.accessCount} visits"
            val createdLabel = formatEpochDateTime(share.createdAt).ifEmpty { "Unknown" }
            val expiresLabel = share.expiresAt?.let { formatEpochDateTime(it) } ?: "Never"

            Text(
                text = "$visitLabel · Created $createdLabel",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Expires: $expiresLabel",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onCopyLink,
                    enabled = client != null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Copy link")
                }

                if (!isRevoked) {
                    TextButton(
                        onClick = onEditExpiry,
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.EditCalendar,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Edit expiry")
                    }
                }

                if (isActive) {
                    TextButton(
                        onClick = onRevoke,
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.LinkOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Revoke",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareStatusPill(status: String) {
    val dark = isSystemInDarkTheme()
    val (bg, fg, label) = when (status) {
        "active" -> Triple(
            if (dark) ActivePillBgDark else ActivePillBgLight,
            if (dark) ActivePillFgDark else ActivePillFgLight,
            "Active",
        )

        "expired" -> Triple(
            if (dark) ExpiredPillBgDark else ExpiredPillBgLight,
            if (dark) ExpiredPillFgDark else ExpiredPillFgLight,
            "Expired",
        )

        "revoked" -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            "Revoked",
        )

        else -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            status.replaceFirstChar { it.uppercaseChar() },
        )
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

// ------------------------------------------------ Shared internal explorer UI

@Composable
internal fun ExplorerMultiSelectBar(
    selectedCount: Int,
    allSelected: Boolean,
    canDownload: Boolean,
    canMove: Boolean,
    canDelete: Boolean,
    busy: Boolean,
    onSelectAllToggle: () -> Unit,
    onDownload: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onClear,
                enabled = !busy,
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear selection",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(
                text = "$selectedCount selected",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            } else {
                IconButton(onClick = onSelectAllToggle) {
                    Icon(
                        imageVector = Icons.Default.SelectAll,
                        contentDescription = if (allSelected) "Deselect all" else "Select all",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                IconButton(
                    onClick = onDownload,
                    enabled = canDownload,
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = "Download selected",
                        tint = if (canDownload) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.38f)
                        },
                    )
                }
                IconButton(
                    onClick = onMove,
                    enabled = canMove,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.DriveFileMove,
                        contentDescription = "Move selected",
                        tint = if (canMove) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.38f)
                        },
                    )
                }
                if (canDelete) {
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete selected",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun FolderIconTile(
    size: Dp,
    cornerRadius: Dp = 10.dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Folder,
            contentDescription = "Folder",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(size * 0.56f),
        )
    }
}

@Composable
internal fun ExplorerFileThumbOrIcon(
    item: MediaItem,
    client: NimboClient?,
    imageLoader: ImageLoader?,
    size: Dp,
    cornerRadius: Dp = 10.dp,
    showVideoBadge: Boolean = true,
) {
    if (item.isMedia && client != null && imageLoader != null) {
        MediaThumbnail(
            item = item,
            client = client,
            imageLoader = imageLoader,
            contentScale = ContentScale.Crop,
            showVideoBadge = showVideoBadge,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(cornerRadius)),
        )
    } else {
        val (icon, tint, bg) = fileTypeVisuals(item)
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(cornerRadius))
                .background(bg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(size * 0.54f),
            )
        }
    }
}

@Composable
internal fun fileTypeVisuals(item: MediaItem): Triple<ImageVector, Color, Color> {
    val ext = item.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val normalizedMime = item.mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
    return when {
        item.isVideo -> Triple(
            Icons.Default.Videocam,
            Color.White,
            Color(0xFF1A1D26),
        )

        item.isImage || normalizedMime == "image/svg+xml" -> Triple(
            Icons.Default.Image,
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        )

        item.isAudio -> Triple(
            Icons.Default.AudioFile,
            MaterialTheme.colorScheme.tertiary,
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
        )

        item.isPdf -> Triple(
            Icons.Default.PictureAsPdf,
            MaterialTheme.colorScheme.error,
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
        )

        item.isMarkdown || item.isText -> Triple(
            Icons.Default.Description,
            MaterialTheme.colorScheme.secondary,
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        )

        ext in ARCHIVE_EXTENSIONS || normalizedMime == "application/zip" -> Triple(
            Icons.Default.FolderZip,
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.surfaceVariant,
        )

        else -> Triple(
            Icons.AutoMirrored.Filled.InsertDriveFile,
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.surfaceVariant,
        )
    }
}

private val ARCHIVE_EXTENSIONS = setOf("zip", "tar", "gz", "tgz", "7z", "rar", "bz2", "xz")

@Composable
internal fun SelectionCheckBadge(
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(24.dp)
            .background(
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    Color.Black.copy(alpha = 0.42f)
                },
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(15.dp),
            )
        } else {
            Icon(
                imageVector = Icons.Default.RadioButtonUnchecked,
                contentDescription = "Not selected",
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
internal fun ExplorerInlineNotice(
    message: String,
    isError: Boolean,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(10.dp),
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = if (isError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
internal fun ExplorerLoadingState(label: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun ExplorerEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun ExplorerErrorState(
    message: String,
    onRetry: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.ErrorOutline,
                contentDescription = null,
                modifier = Modifier.size(44.dp),
                tint = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Something went wrong",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onRetry) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("Retry")
            }
        }
    }
}

@Composable
internal fun ExplorerPaginationRetryFooter(
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Couldn't load more items",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onRetry) {
            Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text("Retry")
        }
    }
}
