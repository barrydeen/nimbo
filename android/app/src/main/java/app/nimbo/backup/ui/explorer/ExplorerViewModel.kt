package app.nimbo.backup.ui.explorer

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.nimbo.backup.data.MediaClients
import app.nimbo.backup.data.Prefs
import app.nimbo.backup.data.ServerConfig
import app.nimbo.backup.data.api.AuthMeResponse
import app.nimbo.backup.data.api.InstanceInfo
import app.nimbo.backup.data.api.MediaItem
import app.nimbo.backup.data.api.NimboApiException
import app.nimbo.backup.data.api.NimboAuthException
import app.nimbo.backup.data.api.NimboClient
import app.nimbo.backup.data.api.NodeSummary
import app.nimbo.backup.data.api.toMediaItem
import app.nimbo.backup.data.isConfigured
import app.nimbo.backup.util.SafeLog
import coil3.ImageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class ExplorerViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = Prefs(app)
    private val context: Context get() = getApplication<Application>().applicationContext

    private val _uiState = MutableStateFlow(ExplorerUiState())
    val uiState: StateFlow<ExplorerUiState> = _uiState.asStateFlow()

    @Volatile
    private var currentConfig: ServerConfig? = null

    @Volatile
    private var currentClient: NimboClient? = null

    @Volatile
    private var currentImageLoader: ImageLoader? = null

    private val driveGeneration = AtomicInteger(0)
    private val recentGeneration = AtomicInteger(0)
    private val sharesGeneration = AtomicInteger(0)
    private val galleryGeneration = AtomicInteger(0)
    private val movePickerGeneration = AtomicInteger(0)
    private val detailGeneration = AtomicInteger(0)

    private val scopeProbed = AtomicBoolean(false)

    @Volatile
    private var pendingDriveLoad = false

    @Volatile
    private var pendingGalleryLoad = false

    @Volatile
    private var scopeProbeJob: Job? = null

    @Volatile
    private var searchJob: Job? = null

    @Volatile
    private var uploadJob: Job? = null

    @Volatile
    private var previewJob: Job? = null

    private val legacyQueueLock = Any()
    private val legacyDownloadQueue = ArrayDeque<PendingLegacyDownload>()

    init {
        observePreferences()
    }

    private fun observePreferences() {
        // prefs.config already runs decryption/DataStore mapping on Dispatchers.IO via flowOn;
        // collecting on viewModelScope's default Main.immediate dispatcher keeps config transitions
        // serialized with UI callbacks.
        viewModelScope.launch {
            prefs.config.collect { config ->
                applyServerConfig(config)
            }
        }
        viewModelScope.launch {
            prefs.authFailed.collect { failed ->
                _uiState.update { it.copy(authFailed = failed) }
            }
        }
    }

    private fun applyServerConfig(config: ServerConfig?) {
        if (config == null || !config.isConfigured) {
            if (currentConfig == null && currentClient == null) return
            cancelTransientJobs()
            scopeProbed.set(false)
            synchronized(legacyQueueLock) { legacyDownloadQueue.clear() }
            currentConfig = null
            currentClient = null
            val previousLoader = currentImageLoader
            currentImageLoader = null
            pendingDriveLoad = false
            pendingGalleryLoad = false
            val preservedLayout = _uiState.value.viewLayout
            val preservedSort = _uiState.value.sortOption
            _uiState.value = ExplorerUiState(
                viewLayout = preservedLayout,
                sortOption = preservedSort,
            )
            previousLoader?.let { loader ->
                viewModelScope.launch(Dispatchers.IO) { loader.shutdown() }
            }
            return
        }

        if (config == currentConfig && currentClient != null) return

        cancelTransientJobs()
        scopeProbed.set(false)
        synchronized(legacyQueueLock) { legacyDownloadQueue.clear() }
        val newClient = try {
            NimboClient(config.serverUrl, config.token, config.allowInsecureHttp)
        } catch (e: Exception) {
            SafeLog.w(TAG, "invalid server config in explorer", e)
            return
        }
        val newLoader = MediaClients.createImageLoader(context, newClient)
        val previousLoader = currentImageLoader

        currentConfig = config
        currentClient = newClient
        currentImageLoader = newLoader

        val preservedLayout = _uiState.value.viewLayout
        val preservedSort = _uiState.value.sortOption
        val authFailedNow = _uiState.value.authFailed

        _uiState.value = ExplorerUiState(
            connected = true,
            authFailed = authFailedNow,
            client = newClient,
            imageLoader = newLoader,
            viewLayout = preservedLayout,
            sortOption = preservedSort,
        )
        previousLoader?.let { loader ->
            viewModelScope.launch(Dispatchers.IO) { loader.shutdown() }
        }

        probeConnectionAndScope(newClient)

        if (pendingDriveLoad) {
            pendingDriveLoad = false
            openFolder("")
            loadStats()
        }
        if (pendingGalleryLoad) {
            pendingGalleryLoad = false
            loadGalleryPage(reset = true, isRefresh = false)
        }
    }

    private fun cancelTransientJobs() {
        scopeProbeJob?.cancel()
        searchJob?.cancel()
        uploadJob?.cancel()
        previewJob?.cancel()
        driveGeneration.incrementAndGet()
        recentGeneration.incrementAndGet()
        sharesGeneration.incrementAndGet()
        galleryGeneration.incrementAndGet()
        movePickerGeneration.incrementAndGet()
        detailGeneration.incrementAndGet()
    }

    private fun ensureScopeProbed() {
        val client = currentClient ?: return
        if (!scopeProbed.get() && scopeProbeJob?.isActive != true) {
            probeConnectionAndScope(client)
        }
    }

    private fun probeConnectionAndScope(client: NimboClient) {
        scopeProbeJob?.cancel()
        scopeProbeJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val (meResult, instanceResult) = coroutineScope {
                    val meDeferred = async { suspendRunCatching { client.me() } }
                    val instanceDeferred = async { suspendRunCatching { client.instance() } }
                    meDeferred.await() to instanceDeferred.await()
                }
                if (currentClient !== client) return@launch

                val authError = meResult.exceptionOrNull() as? NimboAuthException
                    ?: instanceResult.exceptionOrNull() as? NimboAuthException
                if (authError != null) {
                    prefs.markAuthFailed()
                    return@launch
                }

                val me: AuthMeResponse? = meResult.getOrNull()
                val instance: InstanceInfo? = instanceResult.getOrNull()
                if (me == null && instance == null) {
                    meResult.exceptionOrNull()?.let { SafeLog.w(TAG, "auth/me probe failed", it) }
                    instanceResult.exceptionOrNull()?.let { SafeLog.w(TAG, "instance probe failed", it) }
                    return@launch
                }

                if (me != null && instance != null) {
                    scopeProbed.set(true)
                }

                val resolvedBackupScope = me?.user?.isBackupScope ?: instance?.backup_scope
                val backupRootId = me?.user?.backupRootId?.takeIf { it.isNotBlank() }
                val maxUploadBytes = instance?.max_upload_bytes
                val instanceName = me?.instanceName?.takeIf { it.isNotBlank() }
                    ?: instance?.instance_name.orEmpty()

                _uiState.update { state ->
                    val backupScope = resolvedBackupScope ?: state.backupScope
                    val nextSubMode = if (backupScope && state.subMode == FilesSubMode.SHARES) {
                        FilesSubMode.DRIVE
                    } else {
                        state.subMode
                    }
                    state.copy(
                        backupScope = backupScope,
                        backupRootId = backupRootId ?: state.backupRootId,
                        maxUploadBytes = maxUploadBytes ?: state.maxUploadBytes,
                        instanceName = instanceName.ifBlank { state.instanceName },
                        subMode = nextSubMode,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is NimboAuthException) {
                    prefs.markAuthFailed()
                } else {
                    SafeLog.w(TAG, "scope probe failed", e)
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        cancelTransientJobs()
        synchronized(legacyQueueLock) { legacyDownloadQueue.clear() }
        val loader = currentImageLoader
        currentImageLoader = null
        currentClient = null
        _uiState.update { it.copy(client = null, imageLoader = null) }
        loader?.shutdown()
    }

    // ------------------------------------------------------------------ Drive

    fun ensureDriveLoaded() {
        val state = _uiState.value
        if (!state.connected || currentClient == null) {
            pendingDriveLoad = true
            return
        }
        ensureScopeProbed()
        when (state.subMode) {
            FilesSubMode.DRIVE -> {
                if (!state.driveLoaded && !state.driveLoading) {
                    openFolder(state.currentFolderId)
                }
            }
            FilesSubMode.RECENT -> {
                if (!state.recentLoaded && !state.recentLoading) {
                    refreshRecent()
                }
            }
            FilesSubMode.SHARES -> {
                if (!state.sharesLoaded && !state.sharesLoading && canUseShares(state.backupScope)) {
                    refreshShares()
                }
            }
        }
        if (state.stats == null && !state.statsLoading) {
            loadStats()
        }
    }

    fun openFolder(folderId: String) {
        val client = currentClient ?: run {
            pendingDriveLoad = true
            return
        }
        val normalizedId = normalizeFolderId(folderId)
        val generation = driveGeneration.incrementAndGet()
        val changingFolder = normalizedId != _uiState.value.currentFolderId
        _uiState.update { state ->
            state.copy(
                currentFolderId = normalizedId,
                currentFolderName = if (normalizedId.isEmpty()) "My Drive" else state.currentFolderName,
                rawDriveItems = if (changingFolder) emptyList() else state.rawDriveItems,
                driveItems = if (changingFolder) emptyList() else state.driveItems,
                driveNextOffset = if (changingFolder) null else state.driveNextOffset,
                driveLoading = true,
                driveRefreshing = false,
                driveLoadingMore = false,
                driveError = null,
                selectedIds = if (changingFolder) emptySet() else state.selectedIds,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val listing = client.listFolder(normalizedId, offset = 0, limit = DRIVE_PAGE_SIZE)
                if (generation != driveGeneration.get()) return@launch
                val resolvedId = normalizeFolderId(listing.folder.id)
                val normalizedCrumbs = listing.breadcrumbs.map { crumb ->
                    crumb.copy(id = normalizeFolderId(crumb.id))
                }
                _uiState.update { state ->
                    state.copy(
                        currentFolderId = resolvedId,
                        currentFolderName = listing.folder.name.ifBlank { "My Drive" },
                        breadcrumbs = normalizedCrumbs,
                        rawDriveItems = listing.items,
                        driveItems = sortNodes(listing.items, state.sortOption),
                        driveNextOffset = listing.nextOffset,
                        driveLoaded = true,
                        driveLoading = false,
                        driveRefreshing = false,
                        driveLoadingMore = false,
                        driveError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != driveGeneration.get()) return@launch
                val message = describeError(e)
                _uiState.update { state ->
                    state.copy(
                        driveLoading = false,
                        driveRefreshing = false,
                        driveError = message,
                    )
                }
            }
        }
    }

    fun navigateUp() {
        val state = _uiState.value
        val crumbs = state.breadcrumbs
        when {
            crumbs.size >= 2 -> openFolder(crumbs[crumbs.size - 2].id)
            state.currentFolderId.isNotEmpty() -> openFolder("")
        }
    }

    fun refreshDrive() {
        val client = currentClient ?: return
        ensureScopeProbed()
        val state = _uiState.value
        val folderId = state.currentFolderId
        val generation = driveGeneration.incrementAndGet()
        val hasContent = state.driveLoaded
        _uiState.update {
            it.copy(
                driveLoading = !hasContent,
                driveRefreshing = hasContent,
                driveLoadingMore = false,
                driveError = null,
            )
        }
        loadStats()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val listing = client.listFolder(folderId, offset = 0, limit = DRIVE_PAGE_SIZE)
                if (generation != driveGeneration.get()) return@launch
                val resolvedId = normalizeFolderId(listing.folder.id)
                val normalizedCrumbs = listing.breadcrumbs.map { crumb ->
                    crumb.copy(id = normalizeFolderId(crumb.id))
                }
                _uiState.update { current ->
                    current.copy(
                        currentFolderId = resolvedId,
                        currentFolderName = listing.folder.name.ifBlank { "My Drive" },
                        breadcrumbs = normalizedCrumbs,
                        rawDriveItems = listing.items,
                        driveItems = sortNodes(listing.items, current.sortOption),
                        driveNextOffset = listing.nextOffset,
                        driveLoaded = true,
                        driveLoading = false,
                        driveRefreshing = false,
                        driveError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != driveGeneration.get()) return@launch
                val message = describeError(e)
                _uiState.update { current ->
                    current.copy(
                        driveLoading = false,
                        driveRefreshing = false,
                        driveError = if (current.rawDriveItems.isEmpty()) message else null,
                        snackbarMessage = if (current.rawDriveItems.isNotEmpty()) message else current.snackbarMessage,
                    )
                }
            }
        }
    }

    fun loadMoreDrive() {
        val client = currentClient ?: return
        val state = _uiState.value
        if (state.driveLoading || state.driveRefreshing || state.driveLoadingMore) return
        val nextOffset = state.driveNextOffset ?: return
        val generation = driveGeneration.get()
        val folderId = state.currentFolderId
        _uiState.update { it.copy(driveLoadingMore = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val page = client.listFolder(folderId, offset = nextOffset, limit = DRIVE_PAGE_SIZE)
                if (generation != driveGeneration.get()) return@launch
                _uiState.update { current ->
                    val merged = (current.rawDriveItems + page.items).distinctBy { it.id }
                    current.copy(
                        rawDriveItems = merged,
                        driveItems = sortNodes(merged, current.sortOption),
                        driveNextOffset = page.nextOffset,
                        driveLoadingMore = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != driveGeneration.get()) return@launch
                val message = describeError(e)
                _uiState.update { it.copy(driveLoadingMore = false, snackbarMessage = message) }
            }
        }
    }

    fun setSubMode(mode: FilesSubMode) {
        val state = _uiState.value
        if (mode == FilesSubMode.SHARES && !canUseShares(state.backupScope)) {
            _uiState.update {
                it.copy(snackbarMessage = "Share links require a full-scope token")
            }
            return
        }
        if (state.subMode == mode) return
        _uiState.update { it.copy(subMode = mode, selectedIds = emptySet()) }
        when (mode) {
            FilesSubMode.DRIVE -> {
                if (!state.driveLoaded && !state.driveLoading) {
                    openFolder(state.currentFolderId)
                }
            }
            FilesSubMode.RECENT -> {
                if (!state.recentLoaded && !state.recentLoading) {
                    refreshRecent()
                }
            }
            FilesSubMode.SHARES -> {
                if (!state.sharesLoaded && !state.sharesLoading) {
                    refreshShares()
                }
            }
        }
    }

    fun setViewLayout(layout: ViewLayout) {
        _uiState.update { it.copy(viewLayout = layout) }
    }

    fun setSort(sort: SortOption) {
        _uiState.update { state ->
            state.copy(
                sortOption = sort,
                driveItems = sortNodes(state.rawDriveItems, sort),
            )
        }
    }

    fun loadStats() {
        val client = currentClient ?: return
        _uiState.update { it.copy(statsLoading = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val stats = client.storageStats()
                if (currentClient !== client) return@launch
                _uiState.update { it.copy(stats = stats, statsLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is NimboAuthException) {
                    prefs.markAuthFailed()
                } else {
                    SafeLog.w(TAG, "storage stats failed", e)
                }
                _uiState.update { it.copy(statsLoading = false) }
            }
        }
    }

    // -------------------------------------------------------- Recent & Shares

    fun refreshRecent() {
        val client = currentClient ?: return
        val generation = recentGeneration.incrementAndGet()
        val hasContent = _uiState.value.recentLoaded
        _uiState.update {
            it.copy(
                recentLoading = !hasContent,
                recentRefreshing = hasContent,
                recentError = null,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val items = client.recentFiles()
                if (generation != recentGeneration.get()) return@launch
                _uiState.update {
                    it.copy(
                        recentItems = items,
                        recentLoaded = true,
                        recentLoading = false,
                        recentRefreshing = false,
                        recentError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != recentGeneration.get()) return@launch
                val message = describeError(e)
                _uiState.update { current ->
                    current.copy(
                        recentLoading = false,
                        recentRefreshing = false,
                        recentError = if (current.recentItems.isEmpty()) message else null,
                        snackbarMessage = if (current.recentItems.isNotEmpty()) message else current.snackbarMessage,
                    )
                }
            }
        }
    }

    fun refreshShares() {
        val state = _uiState.value
        if (!canUseShares(state.backupScope)) {
            _uiState.update {
                it.copy(
                    shares = emptyList(),
                    sharesLoading = false,
                    sharesRefreshing = false,
                    sharesError = "Share links require a full-scope token",
                )
            }
            return
        }
        val client = currentClient ?: return
        val generation = sharesGeneration.incrementAndGet()
        val hasContent = state.sharesLoaded
        _uiState.update {
            it.copy(
                sharesLoading = !hasContent,
                sharesRefreshing = hasContent,
                sharesError = null,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val shares = client.listShares()
                if (generation != sharesGeneration.get()) return@launch
                _uiState.update {
                    it.copy(
                        shares = shares,
                        sharesLoaded = true,
                        sharesLoading = false,
                        sharesRefreshing = false,
                        sharesError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != sharesGeneration.get()) return@launch
                val message = describeError(e)
                _uiState.update { current ->
                    current.copy(
                        sharesLoading = false,
                        sharesRefreshing = false,
                        sharesError = if (current.shares.isEmpty()) message else null,
                        snackbarMessage = if (current.shares.isNotEmpty()) message else current.snackbarMessage,
                    )
                }
            }
        }
    }

    fun createShare(targetType: String, targetId: String, expiresAt: Long? = null) {
        val state = _uiState.value
        if (!canUseShares(state.backupScope)) {
            _uiState.update {
                it.copy(snackbarMessage = "Share links require a full-scope token")
            }
            return
        }
        val client = currentClient ?: return
        _uiState.update { current ->
            current.copy(
                shareActionBusy = true,
                detailSheet = current.detailSheet?.let { sheet ->
                    if (sheet.nodeId == targetId) sheet.copy(actionBusy = true) else sheet
                },
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val created = client.createShare(targetType, targetId, expiresAt)
                _uiState.update { current ->
                    val updatedShares = listOf(created) + current.shares.filterNot { it.id == created.id }
                    val updatedDetail = current.detailSheet?.let { sheet ->
                        if (sheet.nodeId == targetId && sheet.detail != null) {
                            val nextLinks = listOf(created) + sheet.detail.shares.filterNot { it.id == created.id }
                            sheet.copy(
                                detail = sheet.detail.copy(shares = nextLinks),
                                actionBusy = false,
                            )
                        } else {
                            sheet.copy(actionBusy = false)
                        }
                    }
                    current.copy(
                        shares = updatedShares,
                        detailSheet = updatedDetail,
                        shareActionBusy = false,
                        snackbarMessage = "Share link created",
                    )
                }
                loadStats()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = describeError(e)
                _uiState.update { current ->
                    current.copy(
                        shareActionBusy = false,
                        detailSheet = current.detailSheet?.copy(actionBusy = false),
                        snackbarMessage = "Could not create share link: $message",
                    )
                }
            }
        }
    }

    fun updateShare(id: String, expiresAt: Long? = null, clearExpiry: Boolean = false) {
        val state = _uiState.value
        if (!canUseShares(state.backupScope)) {
            _uiState.update {
                it.copy(snackbarMessage = "Share links require a full-scope token")
            }
            return
        }
        val client = currentClient ?: return
        _uiState.update { current ->
            current.copy(
                shareActionBusy = true,
                detailSheet = current.detailSheet?.copy(actionBusy = true),
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val updated = client.updateShare(id, expiresAt, clearExpiry)
                _uiState.update { current ->
                    val nextShares = current.shares.map { if (it.id == updated.id) updated else it }
                    val nextDetail = current.detailSheet?.let { sheet ->
                        val detail = sheet.detail
                        if (detail != null) {
                            sheet.copy(
                                detail = detail.copy(
                                    shares = detail.shares.map { if (it.id == updated.id) updated else it },
                                ),
                                actionBusy = false,
                            )
                        } else {
                            sheet.copy(actionBusy = false)
                        }
                    }
                    current.copy(
                        shares = nextShares,
                        detailSheet = nextDetail,
                        shareActionBusy = false,
                        snackbarMessage = "Share link updated",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = describeError(e)
                _uiState.update { current ->
                    current.copy(
                        shareActionBusy = false,
                        detailSheet = current.detailSheet?.copy(actionBusy = false),
                        snackbarMessage = "Could not update share link: $message",
                    )
                }
            }
        }
    }

    fun revokeShare(id: String) {
        val state = _uiState.value
        if (!canUseShares(state.backupScope)) {
            _uiState.update {
                it.copy(snackbarMessage = "Share links require a full-scope token")
            }
            return
        }
        val client = currentClient ?: return
        _uiState.update { current ->
            current.copy(
                shareActionBusy = true,
                detailSheet = current.detailSheet?.copy(actionBusy = true),
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val revoked = client.revokeShare(id)
                _uiState.update { current ->
                    val nextShares = current.shares.map { if (it.id == revoked.id) revoked else it }
                    val nextDetail = current.detailSheet?.let { sheet ->
                        val detail = sheet.detail
                        if (detail != null) {
                            sheet.copy(
                                detail = detail.copy(
                                    shares = detail.shares.map { if (it.id == revoked.id) revoked else it },
                                ),
                                actionBusy = false,
                            )
                        } else {
                            sheet.copy(actionBusy = false)
                        }
                    }
                    current.copy(
                        shares = nextShares,
                        detailSheet = nextDetail,
                        shareActionBusy = false,
                        snackbarMessage = "Share link revoked",
                    )
                }
                loadStats()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = describeError(e)
                _uiState.update { current ->
                    current.copy(
                        shareActionBusy = false,
                        detailSheet = current.detailSheet?.copy(actionBusy = false),
                        snackbarMessage = "Could not revoke share link: $message",
                    )
                }
            }
        }
    }

    // -------------------------------------------------------------- File Ops

    fun createFolder(name: String) {
        val validationError = validateNodeName(name)
        if (validationError != null) {
            _uiState.update { it.copy(snackbarMessage = validationError) }
            return
        }
        val state = _uiState.value
        if (!canWriteInFolder(state.currentFolderId, state.backupScope, state.backupRootId)) {
            _uiState.update {
                it.copy(snackbarMessage = "Open the backup folder to create a new folder")
            }
            return
        }
        val client = currentClient ?: return
        val trimmed = name.trim()
        val parentFolderId = state.currentFolderId
        _uiState.update { it.copy(batchBusy = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val created = client.createFolder(parentFolderId, trimmed)
                _uiState.update { current ->
                    if (current.currentFolderId == parentFolderId) {
                        val nextRaw = (current.rawDriveItems.filterNot { it.id == created.id }) + created
                        current.copy(
                            rawDriveItems = nextRaw,
                            driveItems = sortNodes(nextRaw, current.sortOption),
                            batchBusy = false,
                            snackbarMessage = "Created folder \"$trimmed\"",
                        )
                    } else {
                        current.copy(
                            batchBusy = false,
                            snackbarMessage = "Created folder \"$trimmed\"",
                        )
                    }
                }
                loadStats()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = describeError(e)
                _uiState.update {
                    it.copy(batchBusy = false, snackbarMessage = "Could not create folder: $message")
                }
            }
        }
    }

    fun uploadUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val state = _uiState.value
        if (!canWriteInFolder(state.currentFolderId, state.backupScope, state.backupRootId)) {
            _uiState.update {
                it.copy(snackbarMessage = "Open the backup folder to upload files")
            }
            return
        }
        val client = currentClient ?: return
        if (uploadJob?.isActive == true) {
            _uiState.update { it.copy(snackbarMessage = "An upload is already in progress") }
            return
        }
        val targetFolderId = state.currentFolderId
        val maxUploadBytes = state.maxUploadBytes
        uploadJob = viewModelScope.launch(Dispatchers.IO) {
            val uploadedNodes = mutableListOf<NodeSummary>()
            var failedCount = 0
            var lastError: String? = null
            var lastSingleName = ""
            try {
                for ((index, uri) in uris.withIndex()) {
                    ensureActive()
                    val meta = resolveUploadMeta(uri, index + 1)
                    lastSingleName = meta.fileName

                    if (meta.sizeBytes == 0L) {
                        failedCount++
                        lastError = "${meta.fileName} is empty (0 bytes)"
                        continue
                    }

                    if (maxUploadBytes != null && meta.sizeBytes > maxUploadBytes) {
                        failedCount++
                        lastError = "${meta.fileName} exceeds the ${formatFileSize(maxUploadBytes)} upload limit"
                        continue
                    }

                    _uiState.update {
                        it.copy(
                            uploadProgress = UploadProgress(
                                currentIndex = index + 1,
                                totalCount = uris.size,
                                fileName = meta.fileName,
                                bytesWritten = 0L,
                                totalBytes = meta.sizeBytes.coerceAtLeast(0L),
                            ),
                        )
                    }

                    val inputStream = try {
                        context.contentResolver.openInputStream(uri)
                    } catch (e: Exception) {
                        SafeLog.w(TAG, "failed to open upload URI", e)
                        null
                    }
                    if (inputStream == null) {
                        failedCount++
                        lastError = "Could not read ${meta.fileName}"
                        continue
                    }

                    var lastEmitMs = 0L
                    try {
                        val uploaded = client.uploadFile(
                            folderId = targetFolderId,
                            fileName = meta.fileName,
                            inputStream = inputStream,
                            contentLength = meta.sizeBytes,
                            mimeType = meta.mimeType,
                            onProgress = { written, total ->
                                val now = SystemClock.elapsedRealtime()
                                val done = total > 0L && written >= total
                                if (done || now - lastEmitMs >= UPLOAD_PROGRESS_THROTTLE_MS) {
                                    lastEmitMs = now
                                    _uiState.update { current ->
                                        val progress = current.uploadProgress ?: return@update current
                                        current.copy(
                                            uploadProgress = progress.copy(
                                                bytesWritten = written,
                                                totalBytes = if (total > 0L) total else progress.totalBytes,
                                            ),
                                        )
                                    }
                                }
                            },
                        )
                        uploadedNodes.add(uploaded)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failedCount++
                        lastError = describeError(e)
                        if (e is NimboAuthException) break
                    }
                }

                val summaryMessage = when {
                    uploadedNodes.size == 1 && failedCount == 0 ->
                        "Uploaded ${uploadedNodes.first().name.ifBlank { lastSingleName }}"
                    uploadedNodes.isNotEmpty() && failedCount == 0 ->
                        "Uploaded ${uploadedNodes.size} files"
                    uploadedNodes.isNotEmpty() && failedCount > 0 ->
                        "Uploaded ${uploadedNodes.size} of ${uris.size} files ($failedCount failed)"
                    else ->
                        "Upload failed: ${lastError ?: "unexpected error"}"
                }

                _uiState.update { current ->
                    val updatedState = if (uploadedNodes.isNotEmpty() && current.currentFolderId == targetFolderId) {
                        val uploadedIds = uploadedNodes.map { it.id }.toSet()
                        val merged = current.rawDriveItems.filterNot { it.id in uploadedIds } + uploadedNodes
                        current.copy(
                            rawDriveItems = merged,
                            driveItems = sortNodes(merged, current.sortOption),
                        )
                    } else {
                        current
                    }
                    updatedState.copy(
                        uploadProgress = null,
                        snackbarMessage = summaryMessage,
                    )
                }
                if (uploadedNodes.isNotEmpty()) {
                    loadStats()
                }
            } catch (e: CancellationException) {
                if (uploadedNodes.isNotEmpty() && _uiState.value.currentFolderId == targetFolderId) {
                    val uploadedIds = uploadedNodes.map { it.id }.toSet()
                    _uiState.update { current ->
                        val merged = current.rawDriveItems.filterNot { it.id in uploadedIds } + uploadedNodes
                        current.copy(
                            rawDriveItems = merged,
                            driveItems = sortNodes(merged, current.sortOption),
                            uploadProgress = null,
                        )
                    }
                    loadStats()
                } else {
                    _uiState.update { it.copy(uploadProgress = null) }
                }
                throw e
            } finally {
                _uiState.update { it.copy(uploadProgress = null) }
            }
        }
    }

    fun cancelUpload() {
        val job = uploadJob
        if (job != null && job.isActive) {
            job.cancel()
            _uiState.update {
                it.copy(
                    uploadProgress = null,
                    snackbarMessage = "Upload cancelled",
                )
            }
        }
    }

    fun renameNode(nodeId: String, newName: String) {
        val validationError = validateNodeName(newName)
        if (validationError != null) {
            _uiState.update { it.copy(snackbarMessage = validationError) }
            return
        }
        val state = _uiState.value
        if (!canModifyNode(nodeId, state.backupScope, state.backupRootId)) {
            _uiState.update { it.copy(snackbarMessage = "This item cannot be renamed") }
            return
        }
        val client = currentClient ?: return
        val trimmed = newName.trim()
        _uiState.update { current ->
            current.copy(
                batchBusy = true,
                detailSheet = current.detailSheet?.let { sheet ->
                    if (sheet.nodeId == nodeId) sheet.copy(actionBusy = true) else sheet
                },
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val updated = client.renameNode(nodeId, trimmed)
                val nowSeconds = Instant.now().epochSecond
                val zoneId = ZoneId.systemDefault()
                _uiState.update { current ->
                    val nextRawDrive = current.rawDriveItems.map { node ->
                        if (node.id == nodeId) {
                            node.copy(name = updated.name, updated_at = updated.updated_at)
                        } else {
                            node
                        }
                    }
                    val nextRecent = current.recentItems.map { item ->
                        if (item.id == nodeId) {
                            item.copy(
                                name = updated.name,
                                updatedAt = updated.updated_at,
                                path = replacePathLeaf(item.path, updated.name),
                            )
                        } else {
                            item
                        }
                    }
                    val nextGallery = current.galleryItems.map { item ->
                        if (item.id == nodeId) {
                            item.copy(
                                name = updated.name,
                                updatedAt = updated.updated_at,
                                path = replacePathLeaf(item.path, updated.name),
                            )
                        } else {
                            item
                        }
                    }
                    val nextSearchFolders = current.searchFolders.map { node ->
                        if (node.id == nodeId) {
                            node.copy(
                                name = updated.name,
                                updated_at = updated.updated_at,
                                path = replacePathLeaf(node.path, updated.name),
                            )
                        } else {
                            node
                        }
                    }
                    val nextSearchFiles = current.searchFiles.map { node ->
                        if (node.id == nodeId) {
                            node.copy(
                                name = updated.name,
                                updated_at = updated.updated_at,
                                path = replacePathLeaf(node.path, updated.name),
                            )
                        } else {
                            node
                        }
                    }
                    val nextLightbox = current.lightbox?.let { lb ->
                        lb.copy(
                            items = lb.items.map { item ->
                                if (item.id == nodeId) {
                                    item.copy(
                                        name = updated.name,
                                        updatedAt = updated.updated_at,
                                        path = replacePathLeaf(item.path, updated.name),
                                    )
                                } else {
                                    item
                                }
                            },
                        )
                    }
                    val nextPreview = current.activePreview?.let { preview ->
                        if (preview.item.id == nodeId) {
                            val renamedItem = preview.item.copy(
                                name = updated.name,
                                updatedAt = updated.updated_at,
                                path = replacePathLeaf(preview.item.path, updated.name),
                            )
                            when (preview) {
                                is ActivePreview.Audio -> preview.copy(item = renamedItem)
                                is ActivePreview.Text -> preview.copy(item = renamedItem)
                                is ActivePreview.Pdf -> preview.copy(item = renamedItem)
                            }
                        } else {
                            preview
                        }
                    }
                    val nextDetail = current.detailSheet?.let { sheet ->
                        if (sheet.nodeId == nodeId && sheet.detail != null) {
                            sheet.copy(
                                detail = sheet.detail.copy(
                                    item = sheet.detail.item.copy(
                                        name = updated.name,
                                        updatedAt = updated.updated_at,
                                    ),
                                    path = replacePathLeaf(sheet.detail.path, updated.name),
                                ),
                                actionBusy = false,
                            )
                        } else {
                            sheet.copy(actionBusy = false)
                        }
                    }
                    current.copy(
                        rawDriveItems = nextRawDrive,
                        driveItems = sortNodes(nextRawDrive, current.sortOption),
                        recentItems = nextRecent,
                        galleryItems = nextGallery,
                        galleryDateSections = if (current.galleryItems.any { it.id == nodeId }) {
                            groupMediaByDate(nextGallery, nowSeconds, zoneId)
                        } else {
                            current.galleryDateSections
                        },
                        searchFolders = nextSearchFolders,
                        searchFiles = nextSearchFiles,
                        lightbox = nextLightbox,
                        activePreview = nextPreview,
                        detailSheet = nextDetail,
                        batchBusy = false,
                        snackbarMessage = "Renamed to \"${updated.name}\"",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = describeError(e)
                _uiState.update { current ->
                    current.copy(
                        batchBusy = false,
                        detailSheet = current.detailSheet?.copy(actionBusy = false),
                        snackbarMessage = "Rename failed: $message",
                    )
                }
            }
        }
    }

    fun openMovePicker(nodeIds: Set<String>) {
        val state = _uiState.value
        val movable = nodeIds.filter { canModifyNode(it, state.backupScope, state.backupRootId) }.toSet()
        if (movable.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "Selected item cannot be moved") }
            return
        }
        val startFolderId = if (state.backupScope && !state.backupRootId.isNullOrBlank()) {
            state.backupRootId
        } else {
            ""
        }
        _uiState.update {
            it.copy(
                folderPicker = FolderPickerState(
                    open = true,
                    folderId = startFolderId,
                    folderName = if (startFolderId.isEmpty()) "My Drive" else "Loading…",
                    breadcrumbs = emptyList(),
                    folders = emptyList(),
                    loading = true,
                    error = null,
                    movingIds = movable,
                ),
            )
        }
        loadMovePickerFolder(startFolderId, movable)
    }

    fun movePickerNavigate(folderId: String) {
        val picker = _uiState.value.folderPicker
        if (!picker.open) return
        val normalizedId = normalizeFolderId(folderId)
        if (normalizedId.isNotEmpty() && normalizedId in picker.movingIds) {
            _uiState.update { it.copy(snackbarMessage = "Cannot move a folder into itself") }
            return
        }
        loadMovePickerFolder(normalizedId, picker.movingIds)
    }

    fun movePickerNavigateUp() {
        val picker = _uiState.value.folderPicker
        if (!picker.open) return
        val crumbs = picker.breadcrumbs
        when {
            crumbs.size >= 2 -> movePickerNavigate(crumbs[crumbs.size - 2].id)
            picker.folderId.isNotEmpty() -> movePickerNavigate("")
        }
    }

    private fun loadMovePickerFolder(folderId: String, movingIds: Set<String>) {
        val client = currentClient ?: return
        val generation = movePickerGeneration.incrementAndGet()
        _uiState.update { state ->
            state.copy(
                folderPicker = state.folderPicker.copy(
                    folderId = folderId,
                    loading = true,
                    error = null,
                ),
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val listing = client.listFolder(folderId)
                if (generation != movePickerGeneration.get()) return@launch
                val resolvedId = normalizeFolderId(listing.folder.id)
                val normalizedCrumbs = listing.breadcrumbs.map { crumb ->
                    crumb.copy(id = normalizeFolderId(crumb.id))
                }
                val folders = sortNodes(
                    listing.items.filter { it.kind == "folder" && it.id !in movingIds },
                    SortOption(SortField.NAME, SortDirection.ASC),
                )
                _uiState.update { state ->
                    if (!state.folderPicker.open) return@update state
                    state.copy(
                        folderPicker = state.folderPicker.copy(
                            folderId = resolvedId,
                            folderName = listing.folder.name.ifBlank { "My Drive" },
                            breadcrumbs = normalizedCrumbs,
                            folders = folders,
                            loading = false,
                            error = null,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != movePickerGeneration.get()) return@launch
                val message = describeError(e)
                _uiState.update { state ->
                    if (!state.folderPicker.open) return@update state
                    state.copy(
                        folderPicker = state.folderPicker.copy(
                            loading = false,
                            error = message,
                        ),
                    )
                }
            }
        }
    }

    fun closeMovePicker() {
        movePickerGeneration.incrementAndGet()
        _uiState.update { it.copy(folderPicker = FolderPickerState()) }
    }

    fun confirmMove(targetFolderId: String) {
        val state = _uiState.value
        val movingIds = state.folderPicker.movingIds
        if (movingIds.isEmpty()) {
            closeMovePicker()
            return
        }
        val destId = normalizeFolderId(targetFolderId)
        if (!canWriteInFolder(destId, state.backupScope, state.backupRootId)) {
            _uiState.update { it.copy(snackbarMessage = "Cannot move items into this folder") }
            return
        }
        if (destId.isNotEmpty() && destId in movingIds) {
            _uiState.update { it.copy(snackbarMessage = "Cannot move a folder into itself") }
            return
        }
        val client = currentClient ?: return

        val knownParents = buildKnownParentMap(state)
        val idsToMove = movingIds.filter { id ->
            val parent = knownParents[id]
            parent == null || parent != destId
        }
        if (idsToMove.isEmpty()) {
            closeMovePicker()
            _uiState.update { it.copy(snackbarMessage = "Already in this folder") }
            return
        }

        val apiDestId = destId.ifEmpty { ROOT_FOLDER_ID }
        movePickerGeneration.incrementAndGet()
        _uiState.update {
            it.copy(
                folderPicker = FolderPickerState(),
                batchBusy = true,
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            val movedIds = mutableSetOf<String>()
            var failedCount = 0
            var lastError: String? = null
            for (id in idsToMove) {
                try {
                    client.moveNode(id, apiDestId)
                    movedIds.add(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failedCount++
                    lastError = describeError(e)
                    if (e is NimboAuthException) break
                }
            }

            val message = when {
                movedIds.size == 1 && failedCount == 0 -> "Moved 1 item"
                movedIds.isNotEmpty() && failedCount == 0 -> "Moved ${movedIds.size} items"
                movedIds.isNotEmpty() && failedCount > 0 ->
                    "Moved ${movedIds.size} items ($failedCount failed)"
                else -> "Move failed: ${lastError ?: "unexpected error"}"
            }

            val needRefreshCurrentFolder = movedIds.isNotEmpty() && _uiState.value.currentFolderId == destId
            val openDetailId = _uiState.value.detailSheet?.nodeId?.takeIf { it in movedIds }

            _uiState.update { current ->
                val movedOutOfCurrent = current.currentFolderId != destId && movedIds.isNotEmpty()
                val nextRaw = if (movedOutOfCurrent) {
                    current.rawDriveItems.filterNot { it.id in movedIds }
                } else {
                    current.rawDriveItems
                }
                val nextLightbox = current.lightbox?.let { lb ->
                    if (movedOutOfCurrent && lb.source == LightboxSource.FOLDER) {
                        val remaining = lb.items.filterNot { it.id in movedIds }
                        if (remaining.isEmpty()) {
                            null
                        } else {
                            lb.copy(
                                items = remaining,
                                currentIndex = lb.currentIndex.coerceIn(0, remaining.lastIndex),
                            )
                        }
                    } else {
                        lb
                    }
                }
                current.copy(
                    rawDriveItems = nextRaw,
                    driveItems = sortNodes(nextRaw, current.sortOption),
                    selectedIds = current.selectedIds - movedIds,
                    lightbox = nextLightbox,
                    batchBusy = false,
                    snackbarMessage = message,
                )
            }

            if (needRefreshCurrentFolder) {
                refreshDrive()
            }
            if (openDetailId != null) {
                openDetails(openDetailId)
            }
            if (movedIds.isNotEmpty() && _uiState.value.recentLoaded) {
                refreshRecent()
            }
        }
    }

    fun deleteNodes(nodeIds: Set<String>) {
        val state = _uiState.value
        val validIds = nodeIds.filter { canDeleteNode(it, state.backupScope, state.backupRootId) }.toSet()
        if (validIds.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "This item cannot be deleted") }
            return
        }
        val client = currentClient ?: return
        _uiState.update { current ->
            current.copy(
                batchBusy = true,
                detailSheet = current.detailSheet?.let { sheet ->
                    if (sheet.nodeId in validIds) sheet.copy(actionBusy = true) else sheet
                },
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val deletedIds = mutableSetOf<String>()
            var failedCount = 0
            var lastError: String? = null
            for (id in validIds) {
                try {
                    client.deleteItem(id)
                    deletedIds.add(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: NimboApiException) {
                    if (e.code == 404) {
                        deletedIds.add(id)
                    } else {
                        failedCount++
                        lastError = describeError(e)
                    }
                } catch (e: Exception) {
                    failedCount++
                    lastError = describeError(e)
                    if (e is NimboAuthException) break
                }
            }

            val message = when {
                deletedIds.size == 1 && failedCount == 0 -> "Deleted 1 item"
                deletedIds.isNotEmpty() && failedCount == 0 -> "Deleted ${deletedIds.size} items"
                deletedIds.isNotEmpty() && failedCount > 0 ->
                    "Deleted ${deletedIds.size} items ($failedCount failed)"
                else -> "Delete failed: ${lastError ?: "unexpected error"}"
            }

            val nowSeconds = Instant.now().epochSecond
            val zoneId = ZoneId.systemDefault()

            _uiState.update { current ->
                val nextRawDrive = current.rawDriveItems.filterNot { it.id in deletedIds }
                val nextRecent = current.recentItems.filterNot { it.id in deletedIds }
                val nextGallery = current.galleryItems.filterNot { it.id in deletedIds }
                val galleryChanged = nextGallery.size != current.galleryItems.size
                val nextSearchFolders = current.searchFolders.filterNot { it.id in deletedIds }
                val nextSearchFiles = current.searchFiles.filterNot { it.id in deletedIds }
                val nextLightbox = current.lightbox?.let { lb ->
                    val remaining = lb.items.filterNot { it.id in deletedIds }
                    if (remaining.isEmpty()) {
                        null
                    } else {
                        lb.copy(
                            items = remaining,
                            currentIndex = lb.currentIndex.coerceIn(0, remaining.lastIndex),
                        )
                    }
                }
                val nextPreview = current.activePreview?.takeUnless { it.item.id in deletedIds }
                val nextDetail = current.detailSheet?.let { sheet ->
                    if (sheet.nodeId in deletedIds) null else sheet.copy(actionBusy = false)
                }
                current.copy(
                    rawDriveItems = nextRawDrive,
                    driveItems = sortNodes(nextRawDrive, current.sortOption),
                    recentItems = nextRecent,
                    galleryItems = nextGallery,
                    galleryDateSections = if (galleryChanged) {
                        groupMediaByDate(nextGallery, nowSeconds, zoneId)
                    } else {
                        current.galleryDateSections
                    },
                    searchFolders = nextSearchFolders,
                    searchFiles = nextSearchFiles,
                    selectedIds = current.selectedIds - deletedIds,
                    lightbox = nextLightbox,
                    activePreview = nextPreview,
                    detailSheet = nextDetail,
                    batchBusy = false,
                    snackbarMessage = message,
                )
            }

            if (deletedIds.isNotEmpty()) {
                loadStats()
            }
        }
    }

    // ------------------------------------------------------------- Selection

    fun toggleSelection(id: String) {
        _uiState.update { state ->
            val next = if (id in state.selectedIds) {
                state.selectedIds - id
            } else {
                state.selectedIds + id
            }
            state.copy(selectedIds = next)
        }
    }

    fun selectAll(ids: Collection<String>) {
        _uiState.update { it.copy(selectedIds = ids.toSet()) }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet()) }
    }

    // ---------------------------------------------- Downloads & Native Share

    fun downloadNode(id: String, name: String, mime: String? = null) {
        if (id in _uiState.value.downloadingIds) return
        val safeName = safeDownloadName(name)
        val resolvedMime = mime?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            _uiState.update {
                it.copy(
                    pendingLegacyDownload = PendingLegacyDownload(
                        fileId = id,
                        fileName = safeName,
                        mimeType = resolvedMime,
                    ),
                )
            }
            return
        }
        val client = currentClient ?: return
        _uiState.update { it.copy(downloadingIds = it.downloadingIds + id) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                downloadToMediaStore(client, id, safeName, resolvedMime)
                _uiState.update { it.copy(snackbarMessage = "Saved $name to Downloads/Nimbo") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = describeError(e)
                _uiState.update { it.copy(snackbarMessage = "Download failed: $message") }
            } finally {
                _uiState.update { it.copy(downloadingIds = it.downloadingIds - id) }
            }
        }
    }

    fun completeLegacyDownload(uri: Uri) {
        val pending = _uiState.value.pendingLegacyDownload ?: return
        _uiState.update { it.copy(pendingLegacyDownload = null) }
        if (pending.fileId in _uiState.value.downloadingIds) return
        val client = currentClient ?: return
        _uiState.update { it.copy(downloadingIds = it.downloadingIds + pending.fileId) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val stream = context.contentResolver.openOutputStream(uri)
                    ?: throw IOException("Could not open the selected file")
                stream.use { output -> client.downloadTo(pending.fileId, output) }
                _uiState.update { it.copy(snackbarMessage = "Saved ${pending.fileName}") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runCatching { context.contentResolver.delete(uri, null, null) }
                val message = describeError(e)
                _uiState.update { it.copy(snackbarMessage = "Download failed: $message") }
            } finally {
                val nextQueued = if (currentClient === client) {
                    synchronized(legacyQueueLock) { legacyDownloadQueue.removeFirstOrNull() }
                } else {
                    null
                }
                _uiState.update { current ->
                    current.copy(
                        downloadingIds = current.downloadingIds - pending.fileId,
                        pendingLegacyDownload = current.pendingLegacyDownload ?: nextQueued,
                    )
                }
            }
        }
    }

    fun clearLegacyDownload() {
        val remaining = synchronized(legacyQueueLock) {
            val count = legacyDownloadQueue.size
            legacyDownloadQueue.clear()
            count
        }
        _uiState.update { current ->
            current.copy(
                pendingLegacyDownload = null,
                snackbarMessage = if (remaining > 0) {
                    "Cancelled remaining downloads"
                } else {
                    current.snackbarMessage
                },
            )
        }
    }

    fun downloadSelected() {
        val state = _uiState.value
        val targets = collectSelectedFiles(state)
        if (targets.isEmpty()) {
            _uiState.update {
                it.copy(snackbarMessage = "Select files to download (folders cannot be downloaded)")
            }
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val pendingList = targets.map { target ->
                PendingLegacyDownload(
                    fileId = target.id,
                    fileName = safeDownloadName(target.name),
                    mimeType = target.mime?.takeIf { it.isNotBlank() } ?: "application/octet-stream",
                )
            }
            val first = pendingList.first()
            synchronized(legacyQueueLock) {
                legacyDownloadQueue.clear()
                for (item in pendingList.drop(1)) {
                    legacyDownloadQueue.addLast(item)
                }
            }
            _uiState.update { current ->
                current.copy(
                    selectedIds = emptySet(),
                    pendingLegacyDownload = first,
                    snackbarMessage = if (pendingList.size > 1) {
                        "Choose a save location for each of the ${pendingList.size} files"
                    } else {
                        current.snackbarMessage
                    },
                )
            }
            return
        }
        val client = currentClient ?: return
        clearSelection()
        viewModelScope.launch(Dispatchers.IO) {
            var saved = 0
            var failed = 0
            var lastError: String? = null
            for (target in targets) {
                _uiState.update { it.copy(downloadingIds = it.downloadingIds + target.id) }
                try {
                    downloadToMediaStore(
                        client = client,
                        id = target.id,
                        safeName = safeDownloadName(target.name),
                        mimeType = target.mime?.takeIf { it.isNotBlank() } ?: "application/octet-stream",
                    )
                    saved++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed++
                    lastError = describeError(e)
                    if (e is NimboAuthException) break
                } finally {
                    _uiState.update { it.copy(downloadingIds = it.downloadingIds - target.id) }
                }
            }
            val message = when {
                saved == 1 && failed == 0 -> "Saved ${targets.first().name} to Downloads/Nimbo"
                saved > 1 && failed == 0 -> "Saved $saved files to Downloads/Nimbo"
                saved > 0 && failed > 0 -> "Saved $saved files ($failed failed)"
                else -> "Download failed: ${lastError ?: "unexpected error"}"
            }
            _uiState.update { it.copy(snackbarMessage = message) }
        }
    }

    fun shareFileExternally(id: String, name: String, mime: String? = null) {
        if (id in _uiState.value.downloadingIds) return
        val client = currentClient ?: return
        _uiState.update { it.copy(downloadingIds = it.downloadingIds + id) }
        viewModelScope.launch(Dispatchers.IO) {
            var destFile: File? = null
            try {
                val sharedDir = MediaClients.sharedFilesDir(context)
                val safeName = safeDownloadName(name)
                val file = File(sharedDir, "share_${sanitizeFileId(id)}_$safeName")
                destFile = file
                val tmp = File(sharedDir, "${file.name}.tmp")
                try {
                    FileOutputStream(tmp).use { output -> client.downloadTo(id, output) }
                    if (file.exists()) file.delete()
                    if (!tmp.renameTo(file)) {
                        tmp.copyTo(file, overwrite = true)
                        tmp.delete()
                    }
                } catch (e: Throwable) {
                    tmp.delete()
                    throw e
                }
                pruneCacheDir(sharedDir, keep = file)
                val uri = FileProvider.getUriForFile(
                    context,
                    MediaClients.fileProviderAuthority(context),
                    file,
                )
                val resolvedMime = mime?.takeIf { it.isNotBlank() } ?: "*/*"
                _uiState.update {
                    it.copy(
                        pendingShareIntent = PendingShareIntent(
                            uri = uri,
                            mimeType = resolvedMime,
                            fileName = name,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                destFile?.delete()
                val message = describeError(e)
                _uiState.update { it.copy(snackbarMessage = "Share failed: $message") }
            } finally {
                _uiState.update { it.copy(downloadingIds = it.downloadingIds - id) }
            }
        }
    }

    fun clearShareIntent() {
        _uiState.update { it.copy(pendingShareIntent = null) }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun downloadToMediaStore(
        client: NimboClient,
        id: String,
        safeName: String,
        mimeType: String,
    ) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Nimbo")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val destination = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create a download entry")
        try {
            val stream = resolver.openOutputStream(destination)
                ?: throw IOException("Could not open the download destination")
            stream.use { output -> client.downloadTo(id, output) }
            resolver.update(
                destination,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null,
            )
        } catch (e: Throwable) {
            runCatching { resolver.delete(destination, null, null) }
            throw e
        }
    }

    // --------------------------------------------------------------- Gallery

    fun ensureGalleryLoaded() {
        val state = _uiState.value
        if (!state.connected || currentClient == null) {
            pendingGalleryLoad = true
            return
        }
        ensureScopeProbed()
        if (!state.galleryLoaded && !state.galleryLoading) {
            loadGalleryPage(reset = true, isRefresh = false)
        }
    }

    fun setGalleryFilter(filter: GalleryFilter) {
        if (_uiState.value.galleryFilter == filter) return
        galleryGeneration.incrementAndGet()
        _uiState.update {
            it.copy(
                galleryFilter = filter,
                galleryItems = emptyList(),
                galleryDateSections = emptyList(),
                galleryNextOffset = null,
                galleryLoaded = false,
                galleryLoading = false,
                galleryRefreshing = false,
                galleryLoadingMore = false,
                galleryError = null,
                selectedIds = emptySet(),
            )
        }
        loadGalleryPage(reset = true, isRefresh = false)
    }

    fun refreshGallery() {
        ensureScopeProbed()
        loadGalleryPage(reset = true, isRefresh = true)
    }

    fun loadMoreGallery() {
        val state = _uiState.value
        if (state.galleryLoading || state.galleryRefreshing || state.galleryLoadingMore) return
        if (state.galleryNextOffset == null) return
        loadGalleryPage(reset = false, isRefresh = false)
    }

    private fun loadGalleryPage(reset: Boolean, isRefresh: Boolean) {
        val client = currentClient ?: run {
            pendingGalleryLoad = true
            return
        }
        val state = _uiState.value
        if (!reset && (state.galleryLoading || state.galleryRefreshing || state.galleryLoadingMore)) {
            return
        }
        val generation = if (reset) galleryGeneration.incrementAndGet() else galleryGeneration.get()
        val filter = state.galleryFilter
        val offset = if (reset) 0 else (state.galleryNextOffset ?: state.galleryItems.size)
        val hasContent = state.galleryLoaded && state.galleryItems.isNotEmpty()

        _uiState.update { current ->
            current.copy(
                galleryLoading = reset && (!isRefresh || !hasContent),
                galleryRefreshing = reset && isRefresh && hasContent,
                galleryLoadingMore = !reset,
                galleryError = null,
                galleryItems = if (reset && !isRefresh) emptyList() else current.galleryItems,
                galleryDateSections = if (reset && !isRefresh) emptyList() else current.galleryDateSections,
                galleryNextOffset = if (reset && !isRefresh) null else current.galleryNextOffset,
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val page = client.media(filter.apiValue, offset, GALLERY_PAGE_SIZE)
                if (generation != galleryGeneration.get()) return@launch
                val incoming = page.items.map { it.toMediaItem() }
                val nowSeconds = Instant.now().epochSecond
                val zoneId = ZoneId.systemDefault()

                _uiState.update { current ->
                    val merged = if (reset) {
                        incoming.distinctBy { it.id }
                    } else {
                        (current.galleryItems + incoming).distinctBy { it.id }
                    }
                    val sections = groupMediaByDate(merged, nowSeconds, zoneId)
                    val updatedLightbox = current.lightbox?.let { lb ->
                        if (lb.source == LightboxSource.GALLERY && merged.isNotEmpty()) {
                            lb.copy(
                                items = merged,
                                currentIndex = lb.currentIndex.coerceIn(0, merged.lastIndex),
                            )
                        } else {
                            lb
                        }
                    }
                    current.copy(
                        galleryItems = merged,
                        galleryDateSections = sections,
                        galleryNextOffset = page.nextOffset,
                        galleryLoaded = true,
                        galleryLoading = false,
                        galleryRefreshing = false,
                        galleryLoadingMore = false,
                        galleryError = null,
                        lightbox = updatedLightbox,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != galleryGeneration.get()) return@launch
                val message = describeError(e)
                _uiState.update { current ->
                    current.copy(
                        galleryLoading = false,
                        galleryRefreshing = false,
                        galleryLoadingMore = false,
                        galleryError = if (current.galleryItems.isEmpty()) message else null,
                        snackbarMessage = if (current.galleryItems.isNotEmpty()) message else current.snackbarMessage,
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------------- Search

    fun updateSearchQuery(query: String) {
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _uiState.update {
                it.copy(
                    searchQuery = query,
                    searchFolders = emptyList(),
                    searchFiles = emptyList(),
                    searchLoading = false,
                    searchPerformed = false,
                    searchError = null,
                )
            }
            return
        }
        val client = currentClient ?: return
        _uiState.update {
            it.copy(
                searchQuery = query,
                searchLoading = true,
                searchError = null,
            )
        }
        searchJob = viewModelScope.launch(Dispatchers.IO) {
            delay(SEARCH_DEBOUNCE_MS)
            try {
                val results = client.searchFiles(trimmed)
                if (_uiState.value.searchQuery != query) return@launch
                val folders = results.filter { it.kind == "folder" }
                val files = results.filter { it.kind != "folder" }
                _uiState.update {
                    it.copy(
                        searchFolders = folders,
                        searchFiles = files,
                        searchLoading = false,
                        searchPerformed = true,
                        searchError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (_uiState.value.searchQuery != query) return@launch
                val message = describeError(e)
                _uiState.update {
                    it.copy(
                        searchLoading = false,
                        searchPerformed = true,
                        searchError = message,
                    )
                }
            }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                searchQuery = "",
                searchFolders = emptyList(),
                searchFiles = emptyList(),
                searchLoading = false,
                searchPerformed = false,
                searchError = null,
            )
        }
    }

    // ---------------------------------------------------------- Details & AI

    fun openDetails(nodeId: String) {
        val client = currentClient ?: return
        val generation = detailGeneration.incrementAndGet()
        _uiState.update {
            it.copy(
                detailSheet = DetailSheetState(
                    loading = true,
                    nodeId = nodeId,
                ),
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val detail = client.fileDetail(nodeId)
                if (generation != detailGeneration.get()) return@launch
                _uiState.update {
                    it.copy(
                        detailSheet = DetailSheetState(
                            loading = false,
                            nodeId = nodeId,
                            detail = detail,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != detailGeneration.get()) return@launch
                val message = describeError(e)
                _uiState.update {
                    it.copy(
                        detailSheet = DetailSheetState(
                            loading = false,
                            nodeId = nodeId,
                            error = message,
                        ),
                    )
                }
            }
        }
    }

    fun closeDetails() {
        detailGeneration.incrementAndGet()
        _uiState.update { it.copy(detailSheet = null) }
    }

    fun retryVision(nodeId: String) {
        val client = currentClient ?: return
        _uiState.update { current ->
            current.copy(
                detailSheet = current.detailSheet?.let { sheet ->
                    if (sheet.nodeId == nodeId) sheet.copy(actionBusy = true) else sheet
                },
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                client.retryVision(nodeId)
                val refreshed = suspendRunCatching { client.fileDetail(nodeId) }.getOrNull()
                _uiState.update { current ->
                    val nextDetail = current.detailSheet?.let { sheet ->
                        if (sheet.nodeId == nodeId) {
                            sheet.copy(
                                detail = refreshed ?: sheet.detail,
                                actionBusy = false,
                            )
                        } else {
                            sheet
                        }
                    }
                    current.copy(
                        detailSheet = nextDetail,
                        snackbarMessage = "AI vision analysis queued",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = describeError(e)
                _uiState.update { current ->
                    current.copy(
                        detailSheet = current.detailSheet?.copy(actionBusy = false),
                        snackbarMessage = "Could not queue AI vision: $message",
                    )
                }
            }
        }
    }

    fun reindexFile(nodeId: String) {
        val client = currentClient ?: return
        _uiState.update { current ->
            current.copy(
                detailSheet = current.detailSheet?.let { sheet ->
                    if (sheet.nodeId == nodeId) sheet.copy(actionBusy = true) else sheet
                },
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                client.reindexFile(nodeId)
                val refreshed = suspendRunCatching { client.fileDetail(nodeId) }.getOrNull()
                _uiState.update { current ->
                    val nextDetail = current.detailSheet?.let { sheet ->
                        if (sheet.nodeId == nodeId) {
                            sheet.copy(
                                detail = refreshed ?: sheet.detail,
                                actionBusy = false,
                            )
                        } else {
                            sheet
                        }
                    }
                    current.copy(
                        detailSheet = nextDetail,
                        snackbarMessage = "Reindexing queued",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = describeError(e)
                _uiState.update { current ->
                    current.copy(
                        detailSheet = current.detailSheet?.copy(actionBusy = false),
                        snackbarMessage = "Could not queue reindex: $message",
                    )
                }
            }
        }
    }

    // --------------------------------------------------- Lightbox & Previews

    fun openLightboxFromFolder(startFileId: String) {
        val mediaItems = _uiState.value.driveItems
            .asSequence()
            .filter { it.kind != "folder" }
            .map { it.toMediaItem() }
            .filter { it.isMedia }
            .toList()
        if (mediaItems.isEmpty()) return
        val index = mediaItems.indexOfFirst { it.id == startFileId }.coerceAtLeast(0)
        _uiState.update {
            it.copy(
                lightbox = LightboxState(
                    items = mediaItems,
                    currentIndex = index,
                    source = LightboxSource.FOLDER,
                ),
            )
        }
    }

    fun openLightboxFromGallery(startFileId: String) {
        val items = _uiState.value.galleryItems
        if (items.isEmpty()) return
        val index = items.indexOfFirst { it.id == startFileId }.coerceAtLeast(0)
        _uiState.update {
            it.copy(
                lightbox = LightboxState(
                    items = items,
                    currentIndex = index,
                    source = LightboxSource.GALLERY,
                ),
            )
        }
    }

    fun openLightboxFromItems(
        items: List<MediaItem>,
        startFileId: String,
        source: LightboxSource = LightboxSource.SINGLE,
    ) {
        val mediaOnly = items.filter { it.isMedia }
        if (mediaOnly.isEmpty()) return
        val index = mediaOnly.indexOfFirst { it.id == startFileId }.coerceAtLeast(0)
        _uiState.update {
            it.copy(
                lightbox = LightboxState(
                    items = mediaOnly,
                    currentIndex = index,
                    source = source,
                ),
            )
        }
    }

    fun updateLightboxIndex(index: Int) {
        _uiState.update { state ->
            val lb = state.lightbox ?: return@update state
            if (lb.items.isEmpty()) return@update state.copy(lightbox = null)
            val clamped = index.coerceIn(0, lb.items.lastIndex)
            if (clamped == lb.currentIndex) state else state.copy(lightbox = lb.copy(currentIndex = clamped))
        }
    }

    fun closeLightbox() {
        _uiState.update { it.copy(lightbox = null) }
    }

    fun openNode(node: NodeSummary) {
        if (node.kind == "folder") {
            openFolder(node.id)
            return
        }
        val mediaItem = node.toMediaItem()
        if (mediaItem.isMedia && _uiState.value.driveItems.any { it.id == node.id }) {
            openLightboxFromFolder(node.id)
        } else {
            openFile(mediaItem)
        }
    }

    fun openFile(item: MediaItem) {
        when {
            item.isMedia -> openLightboxFromItems(listOf(item), item.id, LightboxSource.SINGLE)
            item.isAudio -> {
                previewJob?.cancel()
                _uiState.update { it.copy(activePreview = ActivePreview.Audio(item)) }
            }
            item.isPdf -> loadPdfPreview(item)
            item.isText -> loadTextPreview(item)
            else -> openDetails(item.id)
        }
    }

    fun retryActivePreview() {
        when (val preview = _uiState.value.activePreview) {
            is ActivePreview.Text -> loadTextPreview(preview.item)
            is ActivePreview.Pdf -> loadPdfPreview(preview.item)
            else -> Unit
        }
    }

    fun closePreview() {
        previewJob?.cancel()
        _uiState.update { it.copy(activePreview = null) }
    }

    private fun loadTextPreview(item: MediaItem) {
        previewJob?.cancel()
        if (item.size > MAX_TEXT_PREVIEW_BYTES) {
            _uiState.update {
                it.copy(
                    activePreview = ActivePreview.Text(
                        item = item,
                        tooLarge = true,
                        loading = false,
                    ),
                )
            }
            return
        }
        val client = currentClient ?: return
        _uiState.update {
            it.copy(
                activePreview = ActivePreview.Text(
                    item = item,
                    loading = true,
                ),
            )
        }
        previewJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val preview = client.textPreviewRange(item.id)
                _uiState.update { state ->
                    val active = state.activePreview as? ActivePreview.Text
                    if (active?.item?.id != item.id) return@update state
                    state.copy(
                        activePreview = ActivePreview.Text(
                            item = item,
                            text = preview.text,
                            truncated = preview.truncated,
                            tooLarge = false,
                            loading = false,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = describeError(e)
                _uiState.update { state ->
                    val active = state.activePreview as? ActivePreview.Text
                    if (active?.item?.id != item.id) return@update state
                    state.copy(
                        activePreview = ActivePreview.Text(
                            item = item,
                            loading = false,
                            error = message,
                        ),
                    )
                }
            }
        }
    }

    private fun loadPdfPreview(item: MediaItem) {
        previewJob?.cancel()
        val client = currentClient ?: return
        _uiState.update {
            it.copy(
                activePreview = ActivePreview.Pdf(
                    item = item,
                    loading = true,
                ),
            )
        }
        previewJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val sharedDir = MediaClients.sharedFilesDir(context)
                val destFile = File(sharedDir, "preview_${sanitizeFileId(item.id)}.pdf")
                val cacheValid = destFile.exists() &&
                    destFile.length() > 0L &&
                    (item.size <= 0L || destFile.length() == item.size)
                if (!cacheValid) {
                    val tmp = File(sharedDir, "${destFile.name}.tmp")
                    try {
                        FileOutputStream(tmp).use { output -> client.downloadTo(item.id, output) }
                        if (destFile.exists()) destFile.delete()
                        if (!tmp.renameTo(destFile)) {
                            tmp.copyTo(destFile, overwrite = true)
                            tmp.delete()
                        }
                    } catch (e: Throwable) {
                        tmp.delete()
                        throw e
                    }
                    pruneCacheDir(sharedDir, keep = destFile)
                } else {
                    destFile.setLastModified(System.currentTimeMillis())
                }
                _uiState.update { state ->
                    val active = state.activePreview as? ActivePreview.Pdf
                    if (active?.item?.id != item.id) return@update state
                    state.copy(
                        activePreview = ActivePreview.Pdf(
                            item = item,
                            localFile = destFile,
                            loading = false,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = describeError(e)
                _uiState.update { state ->
                    val active = state.activePreview as? ActivePreview.Pdf
                    if (active?.item?.id != item.id) return@update state
                    state.copy(
                        activePreview = ActivePreview.Pdf(
                            item = item,
                            loading = false,
                            error = message,
                        ),
                    )
                }
            }
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    // --------------------------------------------------------------- Helpers

    private suspend inline fun <T> suspendRunCatching(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private data class UploadMeta(
        val fileName: String,
        val sizeBytes: Long,
        val mimeType: String?,
    )

    private fun resolveUploadMeta(uri: Uri, fallbackIndex: Int): UploadMeta {
        var displayName: String? = null
        var size = -1L
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        } catch (e: Exception) {
            SafeLog.w(TAG, "content query failed for upload URI", e)
        }
        if (displayName.isNullOrBlank()) {
            displayName = runCatching { DocumentFile.fromSingleUri(context, uri)?.name }.getOrNull()
        }
        if (displayName.isNullOrBlank()) {
            displayName = uri.lastPathSegment?.substringAfterLast('/')
        }
        val cleanName = safeUploadName(displayName.orEmpty(), fallbackIndex)
        val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        return UploadMeta(fileName = cleanName, sizeBytes = size, mimeType = mimeType)
    }

    private data class DownloadFileTarget(
        val id: String,
        val name: String,
        val mime: String?,
    )

    private fun collectSelectedFiles(state: ExplorerUiState): List<DownloadFileTarget> {
        if (state.selectedIds.isEmpty()) return emptyList()
        val byId = LinkedHashMap<String, DownloadFileTarget>()
        for (node in state.rawDriveItems) {
            if (node.id in state.selectedIds && node.kind != "folder") {
                byId[node.id] = DownloadFileTarget(node.id, node.name, node.mime)
            }
        }
        for (item in state.recentItems) {
            if (item.id in state.selectedIds && item.kind != "folder") {
                byId.putIfAbsent(item.id, DownloadFileTarget(item.id, item.name, item.mime))
            }
        }
        for (item in state.galleryItems) {
            if (item.id in state.selectedIds) {
                byId.putIfAbsent(item.id, DownloadFileTarget(item.id, item.name, item.mime))
            }
        }
        for (node in state.searchFiles) {
            if (node.id in state.selectedIds && node.kind != "folder") {
                byId.putIfAbsent(node.id, DownloadFileTarget(node.id, node.name, node.mime))
            }
        }
        return byId.values.toList()
    }

    private fun buildKnownParentMap(state: ExplorerUiState): Map<String, String> {
        val parents = mutableMapOf<String, String>()
        for (node in state.rawDriveItems) {
            if (node.parent_id.isNotEmpty() || state.currentFolderId.isEmpty()) {
                parents[node.id] = normalizeFolderId(node.parent_id.ifEmpty { state.currentFolderId })
            }
        }
        for (item in state.recentItems) {
            if (item.parentId.isNotEmpty()) {
                parents.putIfAbsent(item.id, normalizeFolderId(item.parentId))
            }
        }
        for (node in state.searchFolders) {
            if (node.parent_id.isNotEmpty()) {
                parents.putIfAbsent(node.id, normalizeFolderId(node.parent_id))
            }
        }
        for (node in state.searchFiles) {
            if (node.parent_id.isNotEmpty()) {
                parents.putIfAbsent(node.id, normalizeFolderId(node.parent_id))
            }
        }
        state.detailSheet?.detail?.item?.let { item ->
            if (item.parentId.isNotEmpty()) {
                parents[item.id] = normalizeFolderId(item.parentId)
            }
        }
        return parents
    }

    private fun pruneCacheDir(dir: File, keep: File? = null, maxBytes: Long = SHARED_CACHE_MAX_BYTES) {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        val sortedOldest = files
            .filter { keep == null || it.absolutePath != keep.absolutePath }
            .sortedBy { it.lastModified() }
        for (file in sortedOldest) {
            if (total <= maxBytes) break
            val size = file.length()
            if (file.delete()) {
                total -= size
            }
        }
    }

    private fun replacePathLeaf(path: String, newName: String): String {
        if (path.isBlank()) return path
        val slash = path.lastIndexOf('/')
        return if (slash < 0) newName else "${path.substring(0, slash + 1)}$newName"
    }

    private fun normalizeFolderId(id: String): String =
        if (id == ROOT_FOLDER_ID) "" else id.trim()

    private fun sanitizeFileId(id: String): String =
        id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(48).ifBlank { "file" }

    private fun safeDownloadName(name: String): String {
        val cleaned = name.trim().map { ch ->
            if (ch == '/' || ch == '\\' || ch == '\u0000' || ch.isISOControl()) '_' else ch
        }.joinToString("")
        return if (cleaned.isBlank() || cleaned == "." || cleaned == "..") "nimbo-download" else cleaned
    }

    private fun safeUploadName(name: String, fallbackIndex: Int): String {
        val cleaned = name.trim().map { ch ->
            if (ch == '/' || ch == '\\' || ch == '\u0000' || ch.isISOControl()) '_' else ch
        }.joinToString("")
        if (cleaned.isBlank() || cleaned == "." || cleaned == "..") {
            return "upload_$fallbackIndex"
        }
        return if (cleaned.toByteArray(Charsets.UTF_8).size <= 255) {
            cleaned
        } else {
            val dot = cleaned.lastIndexOf('.')
            val ext = if (dot > 0 && cleaned.length - dot <= 16) cleaned.substring(dot) else ""
            val maxBaseBytes = (255 - ext.toByteArray(Charsets.UTF_8).size).coerceAtLeast(1)
            val sb = StringBuilder()
            var used = 0
            for (ch in cleaned.substring(0, if (ext.isEmpty()) cleaned.length else dot)) {
                val b = ch.toString().toByteArray(Charsets.UTF_8).size
                if (used + b > maxBaseBytes) break
                sb.append(ch)
                used += b
            }
            sb.toString() + ext
        }
    }

    private suspend fun describeError(e: Exception): String {
        if (e is NimboAuthException) {
            prefs.markAuthFailed()
            return "The device token was rejected. Re-pair to continue."
        }
        if (e is NimboApiException) {
            return when (e.code) {
                400 -> e.detail.ifBlank { "Invalid request." }
                403 -> e.detail.ifBlank {
                    "This device token does not have permission for this action."
                }
                404 -> "That item no longer exists."
                409 -> e.detail.ifBlank { "A file or folder with that name already exists." }
                413 -> e.detail.ifBlank { "That file exceeds the server size limit." }
                429 -> "The server is busy. Try again shortly."
                else -> e.detail.ifBlank { "Server error ${e.code}" }
            }
        }
        return e.message ?: "Network error"
    }

    companion object {
        private const val TAG = "NimboExplorer"
        private const val ROOT_FOLDER_ID = "root"
        private const val DRIVE_PAGE_SIZE = 200
        private const val GALLERY_PAGE_SIZE = 120
        private const val SEARCH_DEBOUNCE_MS = 300L
        private const val UPLOAD_PROGRESS_THROTTLE_MS = 40L
        private const val MAX_TEXT_PREVIEW_BYTES = 2L * 1024L * 1024L
        private const val SHARED_CACHE_MAX_BYTES = 100L * 1024L * 1024L
    }
}
