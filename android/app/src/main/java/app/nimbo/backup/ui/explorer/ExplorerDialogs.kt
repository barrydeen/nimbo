package app.nimbo.backup.ui.explorer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nimbo.backup.data.api.FileDetailItem
import app.nimbo.backup.data.api.FileDetailResponse
import app.nimbo.backup.data.api.NimboClient
import app.nimbo.backup.data.api.ShareLink
import app.nimbo.backup.data.api.StorageStats
import app.nimbo.backup.data.api.VisionInfo
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.util.Locale
import kotlin.math.abs

@Composable
fun NewFolderDialog(
    parentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var touched by remember { mutableStateOf(false) }
    val validationError = validateNodeName(name)
    val showError = (touched || name.isNotEmpty()) && validationError != null

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.CreateNewFolder,
                contentDescription = null,
            )
        },
        title = { Text("New folder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (parentName.isNotBlank()) {
                    Text(
                        text = "In $parentName",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        touched = true
                    },
                    label = { Text("Folder name") },
                    singleLine = true,
                    isError = showError,
                    supportingText = if (showError) {
                        { Text(validationError.orEmpty()) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            touched = true
                            if (validationError == null) {
                                onConfirm(name.trim())
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim()) },
                enabled = validationError == null,
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun RenameDialog(
    currentName: String,
    isFolder: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    val validationError = validateNodeName(name)
    val trimmed = name.trim()
    val unchanged = trimmed == currentName.trim()
    val canSave = validationError == null && !unchanged

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.DriveFileRenameOutline,
                contentDescription = null,
            )
        },
        title = { Text(if (isFolder) "Rename folder" else "Rename file") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(if (isFolder) "Folder name" else "File name") },
                singleLine = true,
                isError = validationError != null,
                supportingText = if (validationError != null) {
                    { Text(validationError) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (canSave) {
                            onConfirm(trimmed)
                        }
                    },
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmed) },
                enabled = canSave,
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun FolderPickerMoveDialog(
    state: FolderPickerState,
    backupScope: Boolean,
    backupRootId: String?,
    onNavigate: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onDismiss: () -> Unit,
    onConfirmMove: (targetFolderId: String) -> Unit,
) {
    val canWriteHere = canWriteInFolder(state.folderId, backupScope, backupRootId)
    val isMovingSelf = state.folderId.isNotEmpty() && state.folderId in state.movingIds
    val canConfirm = !state.loading && state.error == null && canWriteHere && !isMovingSelf
    val titleText = if (state.movingIds.size > 1) {
        "Move ${state.movingIds.size} items"
    } else {
        "Move item"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.canNavigateUp) {
                    IconButton(
                        onClick = onNavigateUp,
                        enabled = !state.loading,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Up one folder",
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Breadcrumbs bar
                val crumbScroll = rememberScrollState()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(crumbScroll),
                ) {
                    if (state.breadcrumbs.isNotEmpty()) {
                        state.breadcrumbs.forEachIndexed { index, crumb ->
                            val isCurrent = index == state.breadcrumbs.lastIndex
                            Text(
                                text = crumb.name.ifBlank { "My Drive" },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = !isCurrent && !state.loading) {
                                        onNavigate(crumb.id)
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                            if (!isCurrent) {
                                Icon(
                                    imageVector = Icons.Outlined.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    } else {
                        Text(
                            text = state.folderName.ifBlank { "My Drive" },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                }

                HorizontalDivider()

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 300.dp),
                ) {
                    when {
                        state.loading -> {
                            CircularProgressIndicator(
                                modifier = Modifier.align(Alignment.Center),
                            )
                        }

                        state.error != null -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(16.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                                Text(
                                    text = state.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                OutlinedButton(onClick = { onNavigate(state.folderId) }) {
                                    Text("Retry")
                                }
                            }
                        }

                        state.folders.isEmpty() -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(16.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(32.dp),
                                )
                                Text(
                                    text = "No subfolders",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        else -> {
                            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                                items(state.folders, key = { it.id }) { folder ->
                                    val blockedSelf = folder.id in state.movingIds
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(enabled = !blockedSelf) {
                                                onNavigate(folder.id)
                                            }
                                            .alpha(if (blockedSelf) 0.45f else 1f)
                                            .padding(horizontal = 8.dp, vertical = 10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp),
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Text(
                                            text = folder.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (blockedSelf) {
                                            Text(
                                                text = "Moving",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Outlined.ChevronRight,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (!state.loading && state.error == null && (!canWriteHere || isMovingSelf)) {
                    Text(
                        text = if (isMovingSelf) {
                            "Cannot move a folder into itself."
                        } else {
                            "Open your backup folder to move items here."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmMove(state.folderId) },
                enabled = canConfirm,
            ) {
                Text("Move here")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun DeleteConfirmDialog(
    itemNames: List<String>,
    hasFolders: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val count = itemNames.size
    val title = if (count <= 1) {
        "Delete permanently?"
    } else {
        "Delete $count items permanently?"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.DeleteForever,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
        },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    count == 1 -> {
                        Text(
                            text = "\"${itemNames.first()}\" will be permanently deleted. There is no trash and this action cannot be undone.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }

                    count > 1 -> {
                        Text(
                            text = "These $count items will be permanently deleted. There is no trash and this action cannot be undone.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        val preview = itemNames.take(4)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                preview.forEach { itemName ->
                                    Text(
                                        text = "• $itemName",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val remaining = count - preview.size
                                if (remaining > 0) {
                                    Text(
                                        text = "and $remaining more…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        Text(
                            text = "This item will be permanently deleted. There is no trash and this action cannot be undone.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                if (hasFolders) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (count <= 1) {
                                "This folder and all files and subfolders inside it will be permanently deleted."
                            } else {
                                "Selected folders and all files and subfolders inside them will be permanently deleted."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FileDetailsSheet(
    state: DetailSheetState,
    client: NimboClient?,
    canUseShares: Boolean,
    canModify: Boolean,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onRetryLoad: () -> Unit,
    onDownload: (FileDetailItem) -> Unit,
    onShareFile: (FileDetailItem) -> Unit,
    onRename: (FileDetailItem) -> Unit,
    onMove: (FileDetailItem) -> Unit,
    onDelete: (FileDetailItem) -> Unit,
    onRetryVision: (String) -> Unit,
    onReindex: (String) -> Unit,
    onCreateShare: (targetType: String, targetId: String) -> Unit,
    onEditShare: (ShareLink) -> Unit,
    onRevokeShare: (ShareLink) -> Unit,
    onCopyText: (label: String, value: String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        val detail = state.detail
        when {
            state.loading && detail == null -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 40.dp),
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = "Loading details…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            state.error != null && detail == null -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(32.dp),
                    )
                    Text(
                        text = state.error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    OutlinedButton(onClick = onRetryLoad) {
                        Text("Retry")
                    }
                }
            }

            detail != null -> {
                FileDetailsSheetContent(
                    detail = detail,
                    actionBusy = state.actionBusy,
                    client = client,
                    canUseShares = canUseShares,
                    canModify = canModify,
                    canDelete = canDelete,
                    onDownload = onDownload,
                    onShareFile = onShareFile,
                    onRename = onRename,
                    onMove = onMove,
                    onDelete = onDelete,
                    onRetryVision = onRetryVision,
                    onReindex = onReindex,
                    onCreateShare = onCreateShare,
                    onEditShare = onEditShare,
                    onRevokeShare = onRevokeShare,
                    onCopyText = onCopyText,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FileDetailsSheetContent(
    detail: FileDetailResponse,
    actionBusy: Boolean,
    client: NimboClient?,
    canUseShares: Boolean,
    canModify: Boolean,
    canDelete: Boolean,
    onDownload: (FileDetailItem) -> Unit,
    onShareFile: (FileDetailItem) -> Unit,
    onRename: (FileDetailItem) -> Unit,
    onMove: (FileDetailItem) -> Unit,
    onDelete: (FileDetailItem) -> Unit,
    onRetryVision: (String) -> Unit,
    onReindex: (String) -> Unit,
    onCreateShare: (targetType: String, targetId: String) -> Unit,
    onEditShare: (ShareLink) -> Unit,
    onRevokeShare: (ShareLink) -> Unit,
    onCopyText: (label: String, value: String) -> Unit,
) {
    val item = detail.item
    val isFolder = item.kind == "folder"
    val scrollState = rememberScrollState()

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
    ) {
        if (actionBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        // Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = detailItemIcon(item),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name.ifBlank { "Untitled" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = if (isFolder) {
                    "Folder"
                } else {
                    listOfNotNull(
                        item.mime?.takeIf { it.isNotBlank() },
                        formatFileSize(item.size),
                    ).joinToString(" • ")
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Quick action chips
        if (!isFolder || canModify || canDelete) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (!isFolder) {
                    AssistChip(
                        onClick = { onDownload(item) },
                        label = { Text("Download") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = null,
                                modifier = Modifier.size(AssistChipDefaults.IconSize),
                            )
                        },
                    )
                    AssistChip(
                        onClick = { onShareFile(item) },
                        label = { Text("Share") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = null,
                                modifier = Modifier.size(AssistChipDefaults.IconSize),
                            )
                        },
                    )
                }
                if (canModify) {
                    AssistChip(
                        onClick = { onRename(item) },
                        enabled = !actionBusy,
                        label = { Text("Rename") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.DriveFileRenameOutline,
                                contentDescription = null,
                                modifier = Modifier.size(AssistChipDefaults.IconSize),
                            )
                        },
                    )
                    AssistChip(
                        onClick = { onMove(item) },
                        enabled = !actionBusy,
                        label = { Text("Move") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.DriveFileMove,
                                contentDescription = null,
                                modifier = Modifier.size(AssistChipDefaults.IconSize),
                            )
                        },
                    )
                }
                if (canDelete) {
                    AssistChip(
                        onClick = { onDelete(item) },
                        enabled = !actionBusy,
                        label = { Text("Delete") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = null,
                                modifier = Modifier.size(AssistChipDefaults.IconSize),
                            )
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            labelColor = MaterialTheme.colorScheme.error,
                            leadingIconContentColor = MaterialTheme.colorScheme.error,
                        ),
                    )
                }
            }
        }

        HorizontalDivider()

        // Info section
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("Info")
            val displayPath = detail.path.ifBlank { "/${item.name}" }
            DetailInfoRow(
                label = "Path",
                value = displayPath,
                onCopy = { onCopyText("Path", displayPath) },
            )
            if (item.createdAt > 0L) {
                DetailInfoRow(
                    label = "Created",
                    value = formatEpochDateTime(item.createdAt),
                )
            }
            if (item.updatedAt > 0L) {
                DetailInfoRow(
                    label = "Modified",
                    value = formatEpochDateTime(item.updatedAt),
                )
            }
            if (!isFolder) {
                DetailInfoRow(
                    label = "Size",
                    value = formatFileSize(item.size),
                )
            }
            if (!item.sha256.isNullOrBlank()) {
                DetailInfoRow(
                    label = "SHA-256",
                    value = item.sha256,
                    monospace = true,
                    onCopy = { onCopyText("SHA-256", item.sha256) },
                )
            }
        }

        // AI Vision card
        val vision = item.vision
        if (vision != null && vision.status.isNotBlank()) {
            VisionDetailCard(
                vision = vision,
                actionBusy = actionBusy,
                onRetryVision = { onRetryVision(item.id) },
                onCopyText = onCopyText,
            )
        }

        // Indexing status row
        if (item.indexStatus.isNotBlank()) {
            IndexingStatusSection(
                indexStatus = item.indexStatus,
                indexError = item.indexError,
                actionBusy = actionBusy,
                onReindex = { onReindex(item.id) },
            )
        }

        // Metadata / EXIF section
        val flattenedMetadata = remember(item.metadata) {
            flattenJsonMetadata(item.metadata)
        }
        if (flattenedMetadata.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Metadata")
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(12.dp),
                    ) {
                        flattenedMetadata.forEachIndexed { index, (key, value) ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = formatMetadataKey(key),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(0.42f),
                                )
                                Text(
                                    text = value,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(0.58f),
                                )
                            }
                            if (index < flattenedMetadata.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Share Links section (full-scope tokens only)
        if (canUseShares) {
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SectionTitle("Share links")
                    FilledTonalButton(
                        onClick = {
                            onCreateShare(if (isFolder) "folder" else "file", item.id)
                        },
                        enabled = !actionBusy,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AddLink,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Create share link")
                    }
                }

                if (detail.shares.isEmpty()) {
                    Text(
                        text = "No share links for this ${if (isFolder) "folder" else "file"}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    detail.shares.forEach { share ->
                        ShareLinkDetailCard(
                            share = share,
                            client = client,
                            actionBusy = actionBusy,
                            onCopyLink = { url -> onCopyText("Share link", url) },
                            onEditShare = { onEditShare(share) },
                            onRevokeShare = { onRevokeShare(share) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VisionDetailCard(
    vision: VisionInfo,
    actionBusy: Boolean,
    onRetryVision: () -> Unit,
    onCopyText: (label: String, value: String) -> Unit,
) {
    val normalizedStatus = vision.status.lowercase(Locale.ROOT)
    val canRetry = normalizedStatus == "failed" || normalizedStatus == "skipped"

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "AI Vision",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                StatusPill(status = vision.status)
            }

            if (!vision.description.isNullOrBlank()) {
                Text(
                    text = vision.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            if (vision.tags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    vision.tags.filter { it.isNotBlank() }.forEach { tag ->
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            if (!vision.text.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onCopyText("OCR text", vision.text) },
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Detected text",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = "Copy detected text",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = vision.text,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (!vision.model.isNullOrBlank()) {
                val modelLine = buildString {
                    append("Model: ")
                    append(vision.model)
                    val at = vision.at
                    if (at != null && at > 0L) {
                        append(" • ")
                        append(formatEpochDateTime(at))
                    }
                }
                Text(
                    text = modelLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!vision.error.isNullOrBlank()) {
                Text(
                    text = vision.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (canRetry) {
                OutlinedButton(
                    onClick = onRetryVision,
                    enabled = !actionBusy,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Retry Vision")
                }
            }
        }
    }
}

@Composable
private fun IndexingStatusSection(
    indexStatus: String,
    indexError: String?,
    actionBusy: Boolean,
    onReindex: () -> Unit,
) {
    val normalized = indexStatus.lowercase(Locale.ROOT)
    val canReindex = normalized == "partial" || normalized == "failed"

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Indexing",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                    )
                    StatusPill(status = indexStatus)
                }
                if (canReindex) {
                    OutlinedButton(
                        onClick = onReindex,
                        enabled = !actionBusy,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Reindex")
                    }
                }
            }
            if (!indexError.isNullOrBlank()) {
                Text(
                    text = indexError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShareLinkDetailCard(
    share: ShareLink,
    client: NimboClient?,
    actionBusy: Boolean,
    onCopyLink: (String) -> Unit,
    onEditShare: () -> Unit,
    onRevokeShare: () -> Unit,
) {
    val isRevoked = share.status.equals("revoked", ignoreCase = true)
    // Server sends token/url only in the create response; every other response
    // carries empty strings. Offer Copy/Open only when a real link is known.
    val hasLink = share.token.isNotBlank()
    val publicUrl = client?.sharePublicUrl(share.token)
        ?: share.url.ifBlank { if (hasLink) "/s/${share.token}" else "" }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                StatusPill(status = share.status)
                Text(
                    text = "${share.accessCount} ${if (share.accessCount == 1L) "visit" else "visits"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val expiryText = share.expiresAt
                ?.takeIf { it > 0L }
                ?.let { "Expires ${formatEpochDateTime(it)}" }
                ?: "Never expires"
            Text(
                text = expiryText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (hasLink && !isRevoked) {
                    TextButton(
                        onClick = { onCopyLink(publicUrl) },
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Copy link")
                    }
                } else if (!isRevoked) {
                    Text(
                        text = "Link shown at creation",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!isRevoked) {
                    TextButton(
                        onClick = onEditShare,
                        enabled = !actionBusy,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Edit expiry")
                    }
                    TextButton(
                        onClick = onRevokeShare,
                        enabled = !actionBusy,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.LinkOff,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Revoke")
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun DetailInfoRow(
    label: String,
    value: String,
    monospace: Boolean = false,
    onCopy: (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (onCopy != null) {
                    Modifier.clickable(onClick = onCopy)
                } else {
                    Modifier
                },
            )
            .padding(vertical = 4.dp, horizontal = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = if (monospace) 2 else 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (onCopy != null) {
            Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = "Copy $label",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun StatusPill(status: String) {
    val normalized = status.lowercase(Locale.ROOT)
    val (bg, fg) = when (normalized) {
        "active", "done", "ready", "completed" -> Pair(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )

        "failed", "revoked", "error" -> Pair(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )

        "partial", "expired", "skipped" -> Pair(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )

        else -> Pair(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(12.dp),
    ) {
        Text(
            text = status.replaceFirstChar { it.uppercaseChar() },
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

private enum class ShareExpiryPreset(
    val label: String,
    val durationSeconds: Long?,
) {
    NEVER("Never expires", null),
    ONE_HOUR("1 hour", 3_600L),
    TWENTY_FOUR_HOURS("24 hours", 86_400L),
    SEVEN_DAYS("7 days", 7L * 86_400L),
    THIRTY_DAYS("30 days", 30L * 86_400L),
}

@Composable
fun ShareExpiryDialog(
    title: String,
    initialExpiresAt: Long?,
    isEditing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (expiresAt: Long?, clearExpiry: Boolean) -> Unit,
) {
    val initialPreset = remember(initialExpiresAt) {
        if (initialExpiresAt == null || initialExpiresAt <= 0L) {
            ShareExpiryPreset.NEVER
        } else {
            val remaining = initialExpiresAt - Instant.now().epochSecond
            if (remaining <= 0L) {
                ShareExpiryPreset.SEVEN_DAYS
            } else {
                ShareExpiryPreset.entries
                    .filter { it.durationSeconds != null }
                    .minByOrNull { abs((it.durationSeconds ?: 0L) - remaining) }
                    ?: ShareExpiryPreset.SEVEN_DAYS
            }
        }
    }
    var selected by remember(initialExpiresAt) { mutableStateOf(initialPreset) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Schedule,
                contentDescription = null,
            )
        },
        title = { Text(title) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isEditing && initialExpiresAt != null && initialExpiresAt > 0L) {
                    Text(
                        text = "Current expiry: ${formatEpochDateTime(initialExpiresAt)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(modifier = Modifier.selectableGroup()) {
                    ShareExpiryPreset.entries.forEach { preset ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .selectable(
                                    selected = selected == preset,
                                    onClick = { selected = preset },
                                    role = Role.RadioButton,
                                )
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                        ) {
                            RadioButton(
                                selected = selected == preset,
                                onClick = null,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val duration = selected.durationSeconds
                    if (duration == null) {
                        onConfirm(null, true)
                    } else {
                        val expiresAt = Instant.now().epochSecond + duration
                        onConfirm(expiresAt, false)
                    }
                },
            ) {
                Text(if (isEditing) "Update" else "Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun StorageStatsDialog(
    stats: StorageStats?,
    loading: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Storage")
                IconButton(
                    onClick = onRefresh,
                    enabled = !loading,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh storage stats",
                    )
                }
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (loading && stats != null) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                when {
                    loading && stats == null -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = "Loading storage statistics…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    stats == null -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                        ) {
                            Text(
                                text = "Storage statistics are unavailable.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(onClick = onRefresh) {
                                Text("Retry")
                            }
                        }
                    }

                    else -> {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(16.dp),
                            ) {
                                Text(
                                    text = formatFileSize(stats.bytes),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    text = "Deduplicated storage used",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            StorageStatRow(
                                icon = Icons.AutoMirrored.Outlined.InsertDriveFile,
                                label = "Files",
                                value = stats.files.toString(),
                            )
                            StorageStatRow(
                                icon = Icons.Outlined.Folder,
                                label = "Folders",
                                value = stats.folders.toString(),
                            )
                            StorageStatRow(
                                icon = Icons.Outlined.Image,
                                label = "Images",
                                value = stats.images.toString(),
                            )
                            StorageStatRow(
                                icon = Icons.Outlined.Link,
                                label = "Active shares",
                                value = stats.activeShares.toString(),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}

@Composable
private fun StorageStatRow(
    icon: ImageVector,
    label: String,
    value: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun UploadProgressBanner(
    progress: UploadProgress,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fraction = progress.fraction

    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudUpload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Uploading ${progress.currentIndex}/${progress.totalCount}: ${progress.fileName}",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val bytesText = when {
                        progress.totalBytes > 0L -> {
                            val pct = ((fraction ?: 0f) * 100f).toInt()
                            "${formatFileSize(progress.bytesWritten)} / ${formatFileSize(progress.totalBytes)} • $pct%"
                        }

                        progress.bytesWritten > 0L -> "${formatFileSize(progress.bytesWritten)} uploaded"
                        else -> "Uploading…"
                    }
                    Text(
                        text = bytesText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Cancel upload",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.16f),
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.16f),
                )
            }
        }
    }
}

private fun detailItemIcon(item: FileDetailItem): ImageVector {
    if (item.kind == "folder") return Icons.Outlined.Folder
    val mime = item.mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
    return when {
        mime.startsWith("image/") -> Icons.Outlined.Image
        mime.startsWith("video/") -> Icons.Outlined.VideoFile
        mime.startsWith("audio/") -> Icons.Outlined.AudioFile
        mime == "application/pdf" -> Icons.Outlined.PictureAsPdf
        else -> Icons.AutoMirrored.Outlined.InsertDriveFile
    }
}

private fun flattenJsonMetadata(
    obj: JsonObject,
    prefix: String = "",
    out: MutableList<Pair<String, String>> = mutableListOf(),
): List<Pair<String, String>> {
    for ((rawKey, element) in obj.entries) {
        val fullKey = if (prefix.isEmpty()) rawKey else "$prefix.$rawKey"
        flattenJsonElement(fullKey, element, out)
    }
    return out
}

private fun flattenJsonElement(
    key: String,
    element: JsonElement,
    out: MutableList<Pair<String, String>>,
) {
    when (element) {
        is JsonNull -> Unit
        is JsonPrimitive -> {
            val content = element.content.trim()
            if (content.isNotEmpty()) {
                out.add(key to content)
            }
        }

        is JsonObject -> {
            if (element.isNotEmpty()) {
                flattenJsonMetadata(element, prefix = key, out = out)
            }
        }

        is JsonArray -> {
            if (element.isEmpty()) return
            val allPrimitives = element.all { it is JsonPrimitive && it !is JsonNull }
            if (allPrimitives) {
                val joined = element
                    .mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf { s -> s.isNotEmpty() } }
                    .joinToString(", ")
                if (joined.isNotEmpty()) {
                    out.add(key to joined)
                }
            } else {
                element.forEachIndexed { idx, child ->
                    flattenJsonElement("$key[$idx]", child, out)
                }
            }
        }
    }
}

private fun formatMetadataKey(rawKey: String): String =
    rawKey.split('.')
        .joinToString(" · ") { segment ->
            segment.replace('_', ' ')
                .trim()
                .replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
                }
        }
