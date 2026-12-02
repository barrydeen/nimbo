package app.nimbo.backup.ui.explorer

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.nimbo.backup.data.api.MediaItem
import app.nimbo.backup.data.api.NimboClient
import app.nimbo.backup.data.api.NodeSummary
import app.nimbo.backup.data.api.toMediaItem
import app.nimbo.backup.ui.media.MediaThumbnail
import coil3.ImageLoader

private const val SEARCH_GALLERY_COLUMNS = 3

@Composable
fun SearchExplorerScreen(
    state: ExplorerUiState,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onRetry: () -> Unit,
    onOpenFolderInDrive: (String) -> Unit,
    onOpenSearchMedia: (items: List<MediaItem>, startFileId: String) -> Unit,
    onOpenFile: (MediaItem) -> Unit,
    onOpenDetails: (String) -> Unit,
    onDownloadFile: (id: String, name: String, mime: String?) -> Unit,
    onShareFile: (id: String, name: String, mime: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    var galleryView by rememberSaveable { mutableStateOf(true) }

    Column(modifier = modifier.fillMaxSize()) {
        if (!state.connected) {
            ExplorerEmptyState(
                icon = Icons.Default.CloudOff,
                title = "Not connected to Nimbo",
                subtitle = "Pair this device in Settings to search your files, document text, and AI descriptions.",
            )
            return
        }

        if (state.authFailed) {
            ExplorerInlineNotice(
                message = "The server rejected the device token. Re-pair in Settings to search files.",
                isError = true,
            )
        }

        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Search",
                )
            },
            placeholder = {
                Text(
                    text = "Search files, folders, text, AI descriptions...",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.searchLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = onClearQuery) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "Clear search",
                            )
                        }
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = { keyboardController?.hide() },
            ),
        )

        if (state.searchLoading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
        }

        val hasResults = state.searchFolders.isNotEmpty() || state.searchFiles.isNotEmpty()

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                state.searchQuery.isBlank() -> {
                    ExplorerEmptyState(
                        icon = Icons.Default.Search,
                        title = "Search your Nimbo drive",
                        subtitle = "Find folders, filenames, extracted document text, EXIF metadata, and AI photo descriptions.",
                    )
                }

                state.searchError != null && !hasResults -> {
                    ExplorerErrorState(
                        message = state.searchError,
                        onRetry = onRetry,
                    )
                }

                state.searchLoading && !hasResults -> {
                    ExplorerLoadingState("Searching…")
                }

                state.searchPerformed && !state.searchLoading && !hasResults -> {
                    ExplorerEmptyState(
                        icon = Icons.Default.SearchOff,
                        title = "No matching files or folders",
                        subtitle = "No results found for \"${state.searchQuery.trim()}\". Try another keyword.",
                    )
                }

                else -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (hasResults) {
                            SearchResultsHeaderBar(
                                totalCount = state.searchFolders.size + state.searchFiles.size,
                                galleryView = galleryView,
                                onToggleView = { galleryView = !galleryView },
                            )
                        }

                        if (galleryView) {
                            SearchResultsGallery(
                                state = state,
                                onOpenFolderInDrive = onOpenFolderInDrive,
                                onOpenSearchMedia = onOpenSearchMedia,
                                onOpenFile = onOpenFile,
                                onOpenDetails = onOpenDetails,
                                onDownloadFile = onDownloadFile,
                                onShareFile = onShareFile,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            )
                        } else {
                            SearchResultsList(
                                state = state,
                                onOpenFolderInDrive = onOpenFolderInDrive,
                                onOpenSearchMedia = onOpenSearchMedia,
                                onOpenFile = onOpenFile,
                                onOpenDetails = onOpenDetails,
                                onDownloadFile = onDownloadFile,
                                onShareFile = onShareFile,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultsHeaderBar(
    totalCount: Int,
    galleryView: Boolean,
    onToggleView: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = if (totalCount == 1) "1 result" else "$totalCount results",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        IconButton(
            onClick = onToggleView,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = if (galleryView) {
                    Icons.AutoMirrored.Filled.ViewList
                } else {
                    Icons.Default.GridView
                },
                contentDescription = if (galleryView) {
                    "Switch to list view"
                } else {
                    "Switch to gallery view"
                },
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SearchResultsGallery(
    state: ExplorerUiState,
    onOpenFolderInDrive: (String) -> Unit,
    onOpenSearchMedia: (items: List<MediaItem>, startFileId: String) -> Unit,
    onOpenFile: (MediaItem) -> Unit,
    onOpenDetails: (String) -> Unit,
    onDownloadFile: (id: String, name: String, mime: String?) -> Unit,
    onShareFile: (id: String, name: String, mime: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val (mediaItems, otherFiles) = remember(state.searchFiles) {
        val media = ArrayList<MediaItem>()
        val others = ArrayList<NodeSummary>()
        for (node in state.searchFiles) {
            val item = node.toMediaItem()
            if (item.isImage || item.isVideo) {
                media.add(item)
            } else {
                others.add(node)
            }
        }
        media to others
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(SEARCH_GALLERY_COLUMNS),
        modifier = modifier,
        contentPadding = PaddingValues(bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (state.searchFolders.isNotEmpty()) {
            item(
                key = "search_gallery_folders",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.searchFolders, key = { "search_folder_chip_${it.id}" }) { folder ->
                        SearchFolderChip(
                            folder = folder,
                            onClick = { onOpenFolderInDrive(folder.id) },
                            onLongClick = { onOpenDetails(folder.id) },
                        )
                    }
                }
            }
        }

        if (mediaItems.isNotEmpty()) {
            gridItems(
                items = mediaItems,
                key = { "search_media_${it.id}" },
            ) { mediaItem ->
                SearchGalleryMediaTile(
                    item = mediaItem,
                    client = state.client,
                    imageLoader = state.imageLoader,
                    downloading = mediaItem.id in state.downloadingIds,
                    onClick = { onOpenSearchMedia(mediaItems, mediaItem.id) },
                    onLongClick = { onOpenDetails(mediaItem.id) },
                )
            }
        }

        if (otherFiles.isNotEmpty()) {
            item(
                key = "search_other_files_header",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 12.dp,
                            end = 12.dp,
                            top = if (mediaItems.isNotEmpty()) 12.dp else 2.dp,
                            bottom = 2.dp,
                        ),
                ) {
                    SearchSectionHeader(
                        title = "Other files",
                        count = otherFiles.size,
                    )
                }
            }

            gridItems(
                items = otherFiles,
                key = { "search_other_file_${it.id}" },
                span = { GridItemSpan(maxLineSpan) },
            ) { file ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                ) {
                    SearchFileRow(
                        node = file,
                        downloading = file.id in state.downloadingIds,
                        client = state.client,
                        imageLoader = state.imageLoader,
                        onClick = { onOpenFile(file.toMediaItem()) },
                        onDetails = { onOpenDetails(file.id) },
                        onDownload = { onDownloadFile(file.id, file.name, file.mime) },
                        onShareFile = { onShareFile(file.id, file.name, file.mime) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchFolderChip(
    folder: NodeSummary,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Folder,
                contentDescription = "Folder",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = folder.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchGalleryMediaTile(
    item: MediaItem,
    client: NimboClient?,
    imageLoader: ImageLoader?,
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

@Composable
private fun SearchResultsList(
    state: ExplorerUiState,
    onOpenFolderInDrive: (String) -> Unit,
    onOpenSearchMedia: (items: List<MediaItem>, startFileId: String) -> Unit,
    onOpenFile: (MediaItem) -> Unit,
    onOpenDetails: (String) -> Unit,
    onDownloadFile: (id: String, name: String, mime: String?) -> Unit,
    onShareFile: (id: String, name: String, mime: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val searchMediaItems = remember(state.searchFiles) {
        state.searchFiles.map { it.toMediaItem() }.filter { it.isMedia }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (state.searchFolders.isNotEmpty()) {
            item(key = "search_folders_header") {
                SearchSectionHeader(
                    title = "Folders",
                    count = state.searchFolders.size,
                )
            }

            items(state.searchFolders, key = { "search_folder_${it.id}" }) { folder ->
                SearchFolderRow(
                    folder = folder,
                    onOpenFolder = { onOpenFolderInDrive(folder.id) },
                    onDetails = { onOpenDetails(folder.id) },
                )
            }
        }

        if (state.searchFiles.isNotEmpty()) {
            item(key = "search_files_header") {
                SearchSectionHeader(
                    title = "Files",
                    count = state.searchFiles.size,
                )
            }

            items(state.searchFiles, key = { "search_file_${it.id}" }) { file ->
                SearchFileRow(
                    node = file,
                    downloading = file.id in state.downloadingIds,
                    client = state.client,
                    imageLoader = state.imageLoader,
                    onClick = {
                        val media = file.toMediaItem()
                        if (media.isMedia) {
                            onOpenSearchMedia(searchMediaItems, file.id)
                        } else {
                            onOpenFile(media)
                        }
                    },
                    onDetails = { onOpenDetails(file.id) },
                    onDownload = { onDownloadFile(file.id, file.name, file.mime) },
                    onShareFile = { onShareFile(file.id, file.name, file.mime) },
                )
            }
        }
    }
}

@Composable
private fun SearchSectionHeader(
    title: String,
    count: Int,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = "$count",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SearchFolderRow(
    folder: NodeSummary,
    onOpenFolder: () -> Unit,
    onDetails: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpenFolder),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FolderIconTile(size = 44.dp)

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = folder.path.takeIf { it.isNotBlank() } ?: "Folder"
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = "Open folder",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Folder actions",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Open in Drive") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onOpenFolder()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Details") },
                        leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onDetails()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchFileRow(
    node: NodeSummary,
    downloading: Boolean,
    client: NimboClient?,
    imageLoader: ImageLoader?,
    onClick: () -> Unit,
    onDetails: () -> Unit,
    onDownload: () -> Unit,
    onShareFile: () -> Unit,
) {
    val mediaItem = remember(node) { node.toMediaItem() }
    var menuExpanded by remember { mutableStateOf(false) }

    val highlightBg = MaterialTheme.colorScheme.primaryContainer
    val highlightFg = MaterialTheme.colorScheme.onPrimaryContainer
    val annotatedSnippet: AnnotatedString? = remember(node.snippet, highlightBg, highlightFg) {
        if (node.snippet.isBlank()) {
            null
        } else {
            val spans = parseSearchSnippet(node.snippet)
            if (spans.isEmpty()) {
                null
            } else {
                buildAnnotatedString {
                    for (span in spans) {
                        if (span.highlighted) {
                            withStyle(
                                SpanStyle(
                                    background = highlightBg,
                                    color = highlightFg,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            ) {
                                append(span.text)
                            }
                        } else {
                            append(span.text)
                        }
                    }
                }
            }
        }
    }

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
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            ExplorerFileThumbOrIcon(
                item = mediaItem,
                client = client,
                imageLoader = imageLoader,
                size = 48.dp,
                cornerRadius = 10.dp,
                showVideoBadge = true,
            )

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                val metaLine = remember(node.path, node.size, node.updated_at) {
                    val parts = buildList {
                        if (node.path.isNotBlank()) add(node.path)
                        add(formatFileSize(node.size))
                        val date = formatEpochDate(node.updated_at)
                        if (date.isNotEmpty()) add(date)
                    }
                    parts.joinToString(" · ")
                }
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (annotatedSnippet != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = annotatedSnippet,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (downloading) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(horizontal = 6.dp, vertical = 8.dp)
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
                        contentDescription = "File actions",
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
