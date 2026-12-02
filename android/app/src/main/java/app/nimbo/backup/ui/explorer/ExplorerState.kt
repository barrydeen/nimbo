package app.nimbo.backup.ui.explorer

import android.net.Uri
import app.nimbo.backup.data.api.Breadcrumb
import app.nimbo.backup.data.api.FileDetailResponse
import app.nimbo.backup.data.api.MediaItem
import app.nimbo.backup.data.api.NimboClient
import app.nimbo.backup.data.api.NodeSummary
import app.nimbo.backup.data.api.RecentItem
import app.nimbo.backup.data.api.ShareLink
import app.nimbo.backup.data.api.StorageStats
import coil3.ImageLoader
import java.io.File

enum class FilesSubMode(val label: String) {
    DRIVE("Drive"),
    RECENT("Recent"),
    SHARES("Shares"),
}

enum class ViewLayout {
    LIST,
    GRID,
}

enum class SortField(val label: String) {
    NAME("Name"),
    DATE("Date"),
    SIZE("Size"),
    TYPE("Type"),
}

enum class SortDirection {
    ASC,
    DESC,
}

data class SortOption(
    val field: SortField = SortField.NAME,
    val direction: SortDirection = SortDirection.ASC,
)

enum class GalleryFilter(val apiValue: String?, val label: String) {
    ALL(null, "All"),
    PHOTOS("image", "Photos"),
    VIDEOS("video", "Videos"),
}

data class GalleryDateSection(
    val label: String,
    val items: List<MediaItem>,
)

data class SnippetSpan(
    val text: String,
    val highlighted: Boolean,
)

data class UploadProgress(
    val currentIndex: Int,
    val totalCount: Int,
    val fileName: String,
    val bytesWritten: Long,
    val totalBytes: Long,
) {
    val fraction: Float?
        get() = if (totalBytes > 0L) {
            (bytesWritten.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
}

data class FolderPickerState(
    val open: Boolean = false,
    val folderId: String = "",
    val folderName: String = "My Drive",
    val breadcrumbs: List<Breadcrumb> = emptyList(),
    val folders: List<NodeSummary> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val movingIds: Set<String> = emptySet(),
) {
    val canNavigateUp: Boolean
        get() = breadcrumbs.size >= 2 || folderId.isNotEmpty()
}

data class DetailSheetState(
    val loading: Boolean = false,
    val nodeId: String = "",
    val detail: FileDetailResponse? = null,
    val error: String? = null,
    val actionBusy: Boolean = false,
)

enum class LightboxSource {
    FOLDER,
    GALLERY,
    RECENT,
    SEARCH,
    SINGLE,
}

data class LightboxState(
    val items: List<MediaItem>,
    val currentIndex: Int,
    val source: LightboxSource,
) {
    val currentItem: MediaItem?
        get() = items.getOrNull(currentIndex)
}

sealed interface ActivePreview {
    val item: MediaItem

    data class Audio(
        override val item: MediaItem,
    ) : ActivePreview

    data class Text(
        override val item: MediaItem,
        val text: String? = null,
        val truncated: Boolean = false,
        val tooLarge: Boolean = false,
        val loading: Boolean = false,
        val error: String? = null,
    ) : ActivePreview

    data class Pdf(
        override val item: MediaItem,
        val localFile: File? = null,
        val loading: Boolean = false,
        val error: String? = null,
    ) : ActivePreview
}

data class PendingLegacyDownload(
    val fileId: String,
    val fileName: String,
    val mimeType: String,
)

data class PendingShareIntent(
    val uri: Uri,
    val mimeType: String,
    val fileName: String,
)

data class ExplorerUiState(
    // Connection & token scope
    val connected: Boolean = false,
    val authFailed: Boolean = false,
    val backupScope: Boolean = false,
    val backupRootId: String? = null,
    val maxUploadBytes: Long? = null,
    val instanceName: String = "",
    val client: NimboClient? = null,
    val imageLoader: ImageLoader? = null,

    // Drive
    val currentFolderId: String = "",
    val currentFolderName: String = "My Drive",
    val breadcrumbs: List<Breadcrumb> = emptyList(),
    val rawDriveItems: List<NodeSummary> = emptyList(),
    val driveItems: List<NodeSummary> = emptyList(),
    val driveNextOffset: Int? = null,
    val driveLoaded: Boolean = false,
    val driveLoading: Boolean = false,
    val driveRefreshing: Boolean = false,
    val driveLoadingMore: Boolean = false,
    val driveError: String? = null,
    val subMode: FilesSubMode = FilesSubMode.DRIVE,
    val viewLayout: ViewLayout = ViewLayout.LIST,
    val sortOption: SortOption = SortOption(),

    // Recent
    val recentItems: List<RecentItem> = emptyList(),
    val recentLoaded: Boolean = false,
    val recentLoading: Boolean = false,
    val recentRefreshing: Boolean = false,
    val recentError: String? = null,

    // Shares
    val shares: List<ShareLink> = emptyList(),
    val sharesLoaded: Boolean = false,
    val sharesLoading: Boolean = false,
    val sharesRefreshing: Boolean = false,
    val sharesError: String? = null,
    val shareActionBusy: Boolean = false,

    // Storage stats
    val stats: StorageStats? = null,
    val statsLoading: Boolean = false,

    // Gallery
    val galleryFilter: GalleryFilter = GalleryFilter.ALL,
    val galleryItems: List<MediaItem> = emptyList(),
    val galleryDateSections: List<GalleryDateSection> = emptyList(),
    val galleryNextOffset: Int? = null,
    val galleryLoaded: Boolean = false,
    val galleryLoading: Boolean = false,
    val galleryRefreshing: Boolean = false,
    val galleryLoadingMore: Boolean = false,
    val galleryError: String? = null,

    // Search
    val searchQuery: String = "",
    val searchFolders: List<NodeSummary> = emptyList(),
    val searchFiles: List<NodeSummary> = emptyList(),
    val searchLoading: Boolean = false,
    val searchPerformed: Boolean = false,
    val searchError: String? = null,

    // Multi-select, downloads, uploads & batch ops
    val selectedIds: Set<String> = emptySet(),
    val downloadingIds: Set<String> = emptySet(),
    val uploadProgress: UploadProgress? = null,
    val batchBusy: Boolean = false,

    // Overlays, sheets & one-shot UI effects
    val folderPicker: FolderPickerState = FolderPickerState(),
    val detailSheet: DetailSheetState? = null,
    val lightbox: LightboxState? = null,
    val activePreview: ActivePreview? = null,
    val pendingLegacyDownload: PendingLegacyDownload? = null,
    val pendingShareIntent: PendingShareIntent? = null,
    val snackbarMessage: String? = null,
) {
    val isSelectionActive: Boolean
        get() = selectedIds.isNotEmpty()

    val canWriteCurrentFolder: Boolean
        get() = canWriteInFolder(currentFolderId, backupScope, backupRootId)

    val canUseSharesFeature: Boolean
        get() = canUseShares(backupScope)

    val canNavigateUp: Boolean
        get() = breadcrumbs.size >= 2 || currentFolderId.isNotEmpty()
}
