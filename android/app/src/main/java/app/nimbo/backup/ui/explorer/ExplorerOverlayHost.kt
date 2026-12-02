package app.nimbo.backup.ui.explorer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.nimbo.backup.data.api.FileDetailItem
import app.nimbo.backup.data.api.MediaItem
import app.nimbo.backup.data.api.NodeSummary
import app.nimbo.backup.data.api.ShareLink
import app.nimbo.backup.ui.media.AudioPlayerDialog
import app.nimbo.backup.ui.media.MediaLightbox
import app.nimbo.backup.ui.media.PdfPreviewDialog
import app.nimbo.backup.ui.media.TextPreviewDialog

data class RenameTarget(
    val id: String,
    val currentName: String,
    val isFolder: Boolean,
)

data class DeleteTarget(
    val ids: Set<String>,
    val itemNames: List<String>,
    val hasFolders: Boolean,
)

sealed interface ShareDialogMode {
    data class Create(
        val targetType: String,
        val targetId: String,
        val targetName: String,
    ) : ShareDialogMode

    data class Edit(
        val share: ShareLink,
    ) : ShareDialogMode
}

@Stable
class ExplorerDialogState {
    var showNewFolder by mutableStateOf(false)
        private set
    var renameTarget by mutableStateOf<RenameTarget?>(null)
        private set
    var deleteTarget by mutableStateOf<DeleteTarget?>(null)
        private set
    var shareDialog by mutableStateOf<ShareDialogMode?>(null)
        private set
    var showStats by mutableStateOf(false)
        private set

    fun openNewFolder() {
        showNewFolder = true
    }

    fun dismissNewFolder() {
        showNewFolder = false
    }

    fun openRename(id: String, currentName: String, isFolder: Boolean) {
        renameTarget = RenameTarget(id = id, currentName = currentName, isFolder = isFolder)
    }

    fun openRename(node: NodeSummary) {
        openRename(id = node.id, currentName = node.name, isFolder = node.kind == "folder")
    }

    fun openRename(item: MediaItem) {
        openRename(id = item.id, currentName = item.name, isFolder = false)
    }

    fun openRename(item: FileDetailItem) {
        openRename(id = item.id, currentName = item.name, isFolder = item.kind == "folder")
    }

    fun dismissRename() {
        renameTarget = null
    }

    fun openDeleteSingle(id: String, name: String, isFolder: Boolean) {
        deleteTarget = DeleteTarget(
            ids = setOf(id),
            itemNames = listOf(name.ifBlank { id }),
            hasFolders = isFolder,
        )
    }

    fun openDeleteSingle(node: NodeSummary) {
        openDeleteSingle(id = node.id, name = node.name, isFolder = node.kind == "folder")
    }

    fun openDeleteSingle(item: MediaItem) {
        openDeleteSingle(id = item.id, name = item.name, isFolder = false)
    }

    fun openDeleteSingle(item: FileDetailItem) {
        openDeleteSingle(id = item.id, name = item.name, isFolder = item.kind == "folder")
    }

    fun openDeleteBatch(ids: Set<String>, state: ExplorerUiState) {
        val target = resolveDeleteTarget(ids, state) ?: return
        deleteTarget = target
    }

    fun dismissDelete() {
        deleteTarget = null
    }

    fun openCreateShare(targetType: String, targetId: String, targetName: String = "") {
        shareDialog = ShareDialogMode.Create(
            targetType = targetType,
            targetId = targetId,
            targetName = targetName,
        )
    }

    fun openCreateShare(node: NodeSummary) {
        openCreateShare(
            targetType = if (node.kind == "folder") "folder" else "file",
            targetId = node.id,
            targetName = node.name,
        )
    }

    fun openEditShare(share: ShareLink) {
        shareDialog = ShareDialogMode.Edit(share = share)
    }

    fun dismissShareDialog() {
        shareDialog = null
    }

    fun openStats(vm: ExplorerViewModel) {
        showStats = true
        vm.loadStats()
    }

    fun dismissStats() {
        showStats = false
    }

    fun dismissAll() {
        showNewFolder = false
        renameTarget = null
        deleteTarget = null
        shareDialog = null
        showStats = false
    }
}

@Composable
fun rememberExplorerDialogState(): ExplorerDialogState = remember { ExplorerDialogState() }

internal fun resolveDeleteTarget(ids: Set<String>, state: ExplorerUiState): DeleteTarget? {
    val deletableIds = ids.filter { canDeleteNode(it, state.backupScope, state.backupRootId) }.toSet()
    if (deletableIds.isEmpty()) return null

    val resolvedById = LinkedHashMap<String, Pair<String, Boolean>>()
    for (node in state.rawDriveItems) {
        if (node.id in deletableIds) {
            resolvedById[node.id] = node.name to (node.kind == "folder")
        }
    }
    for (item in state.galleryItems) {
        if (item.id in deletableIds) {
            resolvedById.putIfAbsent(item.id, item.name to false)
        }
    }
    for (item in state.recentItems) {
        if (item.id in deletableIds) {
            resolvedById.putIfAbsent(item.id, item.name to (item.kind == "folder"))
        }
    }
    for (node in state.searchFolders) {
        if (node.id in deletableIds) {
            resolvedById.putIfAbsent(node.id, node.name to true)
        }
    }
    for (node in state.searchFiles) {
        if (node.id in deletableIds) {
            resolvedById.putIfAbsent(node.id, node.name to (node.kind == "folder"))
        }
    }
    state.detailSheet?.detail?.item?.let { item ->
        if (item.id in deletableIds) {
            resolvedById.putIfAbsent(item.id, item.name to (item.kind == "folder"))
        }
    }
    state.lightbox?.items?.forEach { item ->
        if (item.id in deletableIds) {
            resolvedById.putIfAbsent(item.id, item.name to false)
        }
    }

    val names = mutableListOf<String>()
    var hasFolders = false
    for (id in deletableIds) {
        val info = resolvedById[id]
        if (info != null) {
            names.add(info.first.ifBlank { id })
            if (info.second) hasFolders = true
        } else {
            names.add(id)
        }
    }

    return DeleteTarget(
        ids = deletableIds,
        itemNames = names,
        hasFolders = hasFolders,
    )
}

@Composable
fun ExplorerOverlayHost(
    state: ExplorerUiState,
    vm: ExplorerViewModel,
    dialogState: ExplorerDialogState,
) {
    val context = LocalContext.current

    LaunchedEffect(state.connected) {
        if (!state.connected) {
            dialogState.dismissAll()
        }
    }

    // 1. Full-screen media lightbox (rendered first so sheets/dialogs sit above it)
    val lightbox = state.lightbox
    val client = state.client
    val imageLoader = state.imageLoader
    if (lightbox != null && lightbox.items.isNotEmpty() && client != null && imageLoader != null) {
        MediaLightbox(
            items = lightbox.items,
            initialIndex = lightbox.currentIndex.coerceIn(0, lightbox.items.lastIndex),
            client = client,
            imageLoader = imageLoader,
            onDismiss = vm::closeLightbox,
            onPageChanged = vm::updateLightboxIndex,
            onLoadMore = if (lightbox.source == LightboxSource.GALLERY) vm::loadMoreGallery else null,
            onDownload = { item -> vm.downloadNode(item.id, item.name, item.mime) },
            onShare = { item -> vm.shareFileExternally(item.id, item.name, item.mime) },
            onShowDetails = { item -> vm.openDetails(item.id) },
            onRename = { item -> dialogState.openRename(item) },
            onMove = { item -> vm.openMovePicker(setOf(item.id)) },
            onDelete = { item -> dialogState.openDeleteSingle(item) },
            canEdit = { item -> canModifyNode(item.id, state.backupScope, state.backupRootId) },
            canDelete = { item -> canDeleteNode(item.id, state.backupScope, state.backupRootId) },
        )
    }

    // 2. Active file previews (Audio / Text / PDF dialogs)
    when (val preview = state.activePreview) {
        is ActivePreview.Audio -> {
            if (client != null) {
                AudioPlayerDialog(
                    item = preview.item,
                    client = client,
                    onDismiss = vm::closePreview,
                    onDownload = { vm.downloadNode(preview.item.id, preview.item.name, preview.item.mime) },
                    onShare = { vm.shareFileExternally(preview.item.id, preview.item.name, preview.item.mime) },
                    onShowDetails = { vm.openDetails(preview.item.id) },
                )
            }
        }

        is ActivePreview.Text -> {
            TextPreviewDialog(
                item = preview.item,
                text = preview.text,
                truncated = preview.truncated,
                tooLarge = preview.tooLarge,
                loading = preview.loading,
                error = preview.error,
                onDismiss = vm::closePreview,
                onRetry = vm::retryActivePreview,
                onDownload = { vm.downloadNode(preview.item.id, preview.item.name, preview.item.mime) },
                onShare = { vm.shareFileExternally(preview.item.id, preview.item.name, preview.item.mime) },
                onShowDetails = { vm.openDetails(preview.item.id) },
            )
        }

        is ActivePreview.Pdf -> {
            PdfPreviewDialog(
                item = preview.item,
                localFile = preview.localFile,
                loading = preview.loading,
                error = preview.error,
                onDismiss = vm::closePreview,
                onRetry = vm::retryActivePreview,
                onDownload = { vm.downloadNode(preview.item.id, preview.item.name, preview.item.mime) },
                onShare = { vm.shareFileExternally(preview.item.id, preview.item.name, preview.item.mime) },
                onShowDetails = { vm.openDetails(preview.item.id) },
            )
        }

        null -> Unit
    }

    // 3. File Details bottom sheet (ModalBottomSheet window renders cleanly above lightbox/previews)
    state.detailSheet?.let { detailSheet ->
        val nodeId = detailSheet.detail?.item?.id?.takeIf { it.isNotBlank() } ?: detailSheet.nodeId
        FileDetailsSheet(
            state = detailSheet,
            client = state.client,
            canUseShares = state.canUseSharesFeature,
            canModify = canModifyNode(nodeId, state.backupScope, state.backupRootId),
            canDelete = canDeleteNode(nodeId, state.backupScope, state.backupRootId),
            onDismiss = vm::closeDetails,
            onRetryLoad = { vm.openDetails(detailSheet.nodeId) },
            onDownload = { item -> vm.downloadNode(item.id, item.name, item.mime) },
            onShareFile = { item -> vm.shareFileExternally(item.id, item.name, item.mime) },
            onRename = { item -> dialogState.openRename(item) },
            onMove = { item -> vm.openMovePicker(setOf(item.id)) },
            onDelete = { item -> dialogState.openDeleteSingle(item) },
            onRetryVision = vm::retryVision,
            onReindex = vm::reindexFile,
            onCreateShare = { targetType, targetId ->
                val targetName = detailSheet.detail?.item?.name.orEmpty()
                dialogState.openCreateShare(
                    targetType = targetType,
                    targetId = targetId,
                    targetName = targetName,
                )
            },
            onEditShare = dialogState::openEditShare,
            onRevokeShare = { share -> vm.revokeShare(share.id) },
            onCopyText = { label, value ->
                copyOverlayTextToClipboard(context, label, value)
                Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
            },
        )
    }

    // 4. Action dialogs (AlertDialog windows sit above both lightbox and details sheet)
    if (dialogState.showNewFolder) {
        NewFolderDialog(
            parentName = state.currentFolderName,
            onDismiss = dialogState::dismissNewFolder,
            onConfirm = { name ->
                dialogState.dismissNewFolder()
                vm.createFolder(name)
            },
        )
    }

    dialogState.renameTarget?.let { target ->
        RenameDialog(
            currentName = target.currentName,
            isFolder = target.isFolder,
            onDismiss = dialogState::dismissRename,
            onConfirm = { newName ->
                dialogState.dismissRename()
                vm.renameNode(target.id, newName)
            },
        )
    }

    if (state.folderPicker.open) {
        FolderPickerMoveDialog(
            state = state.folderPicker,
            backupScope = state.backupScope,
            backupRootId = state.backupRootId,
            onNavigate = vm::movePickerNavigate,
            onNavigateUp = vm::movePickerNavigateUp,
            onDismiss = vm::closeMovePicker,
            onConfirmMove = vm::confirmMove,
        )
    }

    dialogState.deleteTarget?.let { target ->
        DeleteConfirmDialog(
            itemNames = target.itemNames,
            hasFolders = target.hasFolders,
            onDismiss = dialogState::dismissDelete,
            onConfirm = {
                dialogState.dismissDelete()
                vm.deleteNodes(target.ids)
            },
        )
    }

    when (val shareMode = dialogState.shareDialog) {
        is ShareDialogMode.Create -> {
            ShareExpiryDialog(
                title = if (shareMode.targetName.isNotBlank()) {
                    "Share \"${shareMode.targetName}\""
                } else {
                    "Create share link"
                },
                initialExpiresAt = null,
                isEditing = false,
                onDismiss = dialogState::dismissShareDialog,
                onConfirm = { expiresAt, _ ->
                    dialogState.dismissShareDialog()
                    vm.createShare(shareMode.targetType, shareMode.targetId, expiresAt)
                },
            )
        }

        is ShareDialogMode.Edit -> {
            ShareExpiryDialog(
                title = "Edit share expiry",
                initialExpiresAt = shareMode.share.expiresAt,
                isEditing = true,
                onDismiss = dialogState::dismissShareDialog,
                onConfirm = { expiresAt, clearExpiry ->
                    dialogState.dismissShareDialog()
                    vm.updateShare(shareMode.share.id, expiresAt, clearExpiry)
                },
            )
        }

        null -> Unit
    }

    if (dialogState.showStats) {
        StorageStatsDialog(
            stats = state.stats,
            loading = state.statsLoading,
            onRefresh = vm::loadStats,
            onDismiss = dialogState::dismissStats,
        )
    }
}

private fun copyOverlayTextToClipboard(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
}
