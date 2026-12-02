package app.nimbo.backup.ui.media

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.core.graphics.createBitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.nimbo.backup.data.api.MediaItem
import app.nimbo.backup.ui.MarkdownView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Full-screen preview dialog for text, source code, JSON/YAML/TOML, and Markdown files.
 *
 * - Renders Markdown via [MarkdownView] with an inline Rendered / Raw toggle.
 * - Renders plain text/code in a horizontally and vertically scrollable monospace
 *   [SelectionContainer] with a truncation notice when [truncated] is true.
 * - Handles loading, error + retry, and too-large (>2 MiB) states cleanly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextPreviewDialog(
    item: MediaItem,
    text: String?,
    truncated: Boolean,
    tooLarge: Boolean,
    loading: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    onShowDetails: () -> Unit,
) {
    val context = LocalContext.current
    var showRaw by remember(item.id) { mutableStateOf(false) }
    var copiedFeedback by remember(item.id) { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1800L)
            copiedFeedback = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Close",
                            )
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = item.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = formatMediaSize(item.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    },
                    actions = {
                        if (item.isMarkdown && text != null && !tooLarge) {
                            IconButton(onClick = { showRaw = !showRaw }) {
                                Icon(
                                    imageVector = if (showRaw) {
                                        Icons.AutoMirrored.Filled.Article
                                    } else {
                                        Icons.Default.Code
                                    },
                                    contentDescription = if (showRaw) "Rendered view" else "Raw source",
                                )
                            }
                        }
                        if (text != null && !tooLarge) {
                            IconButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                        as? ClipboardManager
                                    clipboard?.setPrimaryClip(ClipData.newPlainText(item.name, text))
                                    copiedFeedback = true
                                },
                            ) {
                                Icon(
                                    imageVector = if (copiedFeedback) {
                                        Icons.Default.Check
                                    } else {
                                        Icons.Default.ContentCopy
                                    },
                                    contentDescription = if (copiedFeedback) "Copied" else "Copy text",
                                )
                            }
                        }
                        IconButton(onClick = onDownload) {
                            Icon(Icons.Default.Download, contentDescription = "Download")
                        }
                        IconButton(onClick = onShare) {
                            Icon(Icons.Default.Share, contentDescription = "Share")
                        }
                        IconButton(onClick = onShowDetails) {
                            Icon(Icons.Default.Info, contentDescription = "Details")
                        }
                    },
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                when {
                    loading -> {
                        PreviewLoadingState(label = "Loading preview...")
                    }
                    tooLarge -> {
                        PreviewTooLargeState(
                            item = item,
                            onDownload = onDownload,
                            onShare = onShare,
                        )
                    }
                    error != null -> {
                        PreviewErrorState(
                            message = error,
                            onRetry = onRetry,
                            onDownload = onDownload,
                        )
                    }
                    text != null -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (truncated) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Preview truncated to the beginning of this file.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(onClick = onDownload) {
                                            Text("Download")
                                        }
                                    }
                                }
                            }

                            if (item.isMarkdown && !showRaw) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(16.dp),
                                ) {
                                    MarkdownView(markdown = text)
                                }
                            } else {
                                SelectionContainer(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .horizontalScroll(rememberScrollState())
                                        .padding(16.dp),
                                ) {
                                    Text(
                                        text = text,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        PreviewEmptyState(label = "No text content available.")
                    }
                }
            }
        }
    }
}

/**
 * Full-screen PDF preview dialog backed by Android's built-in [PdfRenderer] +
 * [ParcelFileDescriptor].
 *
 * Pages are rendered lazily on [Dispatchers.IO] scaled to the viewport width with a
 * bounded in-memory bitmap cache, and both [PdfRenderer] and [ParcelFileDescriptor]
 * are closed safely inside [DisposableEffect].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfPreviewDialog(
    item: MediaItem,
    localFile: File?,
    loading: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    onShowDetails: () -> Unit,
) {
    var openError by remember(localFile) { mutableStateOf<String?>(null) }
    var pdfHandle by remember(localFile) { mutableStateOf<PdfDocumentHandle?>(null) }
    var opening by remember(localFile) { mutableStateOf(false) }

    LaunchedEffect(localFile) {
        openError = null
        pdfHandle = null
        val file = localFile ?: return@LaunchedEffect
        opening = true
        val parentJob = coroutineContext[Job]
        var unownedHandle: PdfDocumentHandle? = null
        try {
            val result = withContext(Dispatchers.IO + NonCancellable) {
                val opened = runCatching { PdfDocumentHandle.open(file) }
                val handle = opened.getOrNull()
                if (parentJob?.isActive != true) {
                    handle?.close()
                } else {
                    unownedHandle = handle
                }
                opened
            }
            if (!isActive) {
                return@LaunchedEffect
            }
            opening = false
            result.onSuccess { handle ->
                pdfHandle = handle
                unownedHandle = null
            }.onFailure { err ->
                openError = err.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Unable to open PDF document"
            }
        } finally {
            unownedHandle?.closeAsync()
        }
    }

    DisposableEffect(pdfHandle) {
        val handle = pdfHandle
        onDispose {
            handle?.closeAsync()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Close",
                            )
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = item.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val count = pdfHandle?.pageCount
                            val subtitle = if (count != null && count > 0) {
                                "$count ${if (count == 1) "page" else "pages"} · ${formatMediaSize(item.size)}"
                            } else {
                                formatMediaSize(item.size)
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = onDownload) {
                            Icon(Icons.Default.Download, contentDescription = "Download")
                        }
                        IconButton(onClick = onShare) {
                            Icon(Icons.Default.Share, contentDescription = "Share")
                        }
                        IconButton(onClick = onShowDetails) {
                            Icon(Icons.Default.Info, contentDescription = "Details")
                        }
                    },
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
            ) {
                val effectiveError = error ?: openError
                val activeHandle = pdfHandle
                when {
                    loading || opening -> {
                        PreviewLoadingState(label = "Loading PDF...")
                    }
                    effectiveError != null -> {
                        PreviewErrorState(
                            message = effectiveError,
                            onRetry = onRetry,
                            onDownload = onDownload,
                        )
                    }
                    activeHandle == null -> {
                        PreviewEmptyState(label = "PDF preview unavailable.")
                    }
                    activeHandle.pageCount == 0 -> {
                        PreviewEmptyState(label = "This PDF has no pages.")
                    }
                    else -> {
                        PdfPagesList(handle = activeHandle)
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPagesList(handle: PdfDocumentHandle) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val targetWidthPx = remember(maxWidth, density) {
            with(density) { (maxWidth - 24.dp).toPx().roundToInt() }.coerceIn(320, 1800)
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(
                count = handle.pageCount,
                key = { pageIndex -> pageIndex },
            ) { pageIndex ->
                PdfPageCard(
                    handle = handle,
                    pageIndex = pageIndex,
                    pageCount = handle.pageCount,
                    targetWidthPx = targetWidthPx,
                )
            }
        }
    }
}

@Composable
private fun PdfPageCard(
    handle: PdfDocumentHandle,
    pageIndex: Int,
    pageCount: Int,
    targetWidthPx: Int,
) {
    val bitmap by produceState<Bitmap?>(
        initialValue = handle.cachedPage(pageIndex),
        key1 = handle,
        key2 = pageIndex,
        key3 = targetWidthPx,
    ) {
        if (value == null) {
            value = handle.renderPage(pageIndex, targetWidthPx)
        }
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        tonalElevation = 1.dp,
        shadowElevation = 2.dp,
        color = Color.White,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            val rendered = bitmap
            if (rendered != null && !rendered.isRecycled) {
                val aspect = (rendered.width.toFloat() / rendered.height.coerceAtLeast(1).toFloat())
                    .coerceIn(0.3f, 3.0f)
                Image(
                    bitmap = rendered.asImageBitmap(),
                    contentDescription = "Page ${pageIndex + 1} of $pageCount",
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspect),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.77f),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.62f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp),
            ) {
                Text(
                    text = "${pageIndex + 1} / $pageCount",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/**
 * Thread-safe wrapper around Android's [PdfRenderer] + [ParcelFileDescriptor] with a
 * bounded in-memory [LruCache] (~24 MiB) so large PDFs scroll smoothly without OOM.
 */
private class PdfDocumentHandle private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
) {
    private val lock = Any()
    @Volatile
    private var closed = false
    private var resourcesClosed = false

    val pageCount: Int = renderer.pageCount

    private val pageCache = object : LruCache<Int, Bitmap>(PDF_CACHE_KB) {
        override fun sizeOf(key: Int, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun cachedPage(index: Int): Bitmap? {
        if (closed) return null
        return synchronized(lock) {
            if (closed || resourcesClosed) null else pageCache.get(index)?.takeUnless { it.isRecycled }
        }
    }

    suspend fun renderPage(index: Int, targetWidthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (closed || index !in 0 until pageCount) return@withContext null
        synchronized(lock) {
            if (closed || resourcesClosed || index !in 0 until pageCount) return@withContext null
            pageCache.get(index)?.takeUnless { it.isRecycled }?.let { return@withContext it }

            try {
                renderer.openPage(index).use { page ->
                    val pageWidth = page.width.coerceAtLeast(1)
                    val pageHeight = page.height.coerceAtLeast(1)
                    val scale = targetWidthPx.toFloat() / pageWidth.toFloat()
                    val width = targetWidthPx.coerceIn(1, MAX_RENDER_WIDTH_PX)
                    val height = (pageHeight * scale).roundToInt().coerceIn(1, MAX_RENDER_HEIGHT_PX)

                    val bitmap = createBitmap(width, height)
                    Canvas(bitmap).drawColor(AndroidColor.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pageCache.put(index, bitmap)
                    bitmap
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    fun closeAsync() {
        closed = true
        closeScope.launch {
            close()
        }
    }

    fun close() {
        closed = true
        synchronized(lock) {
            if (resourcesClosed) return
            resourcesClosed = true
            pageCache.evictAll()
            try {
                renderer.close()
            } catch (_: Exception) {
            }
            try {
                pfd.close()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        private const val PDF_CACHE_KB = 24 * 1024 // 24 MiB
        private const val MAX_RENDER_WIDTH_PX = 1800
        private const val MAX_RENDER_HEIGHT_PX = 4096
        private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun open(file: File): PdfDocumentHandle {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try {
                PdfRenderer(pfd)
            } catch (e: Exception) {
                try {
                    pfd.close()
                } catch (_: Exception) {
                }
                throw e
            }
            return PdfDocumentHandle(pfd, renderer)
        }
    }
}

@Composable
private fun PreviewLoadingState(label: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PreviewTooLargeState(
    item: MediaItem,
    onDownload: () -> Unit,
    onShare: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = if (item.isPdf) Icons.Default.PictureAsPdf else Icons.Default.Description,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = "File is too large for inline preview",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "${item.name} (${formatMediaSize(item.size)}) exceeds the inline preview limit. Download or share it to open externally.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onDownload) {
                Icon(Icons.Default.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Download")
            }
            OutlinedButton(onClick = onShare) {
                Icon(Icons.Default.Share, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Share")
            }
        }
    }
}

@Composable
private fun PreviewErrorState(
    message: String,
    onRetry: () -> Unit,
    onDownload: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onRetry) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Retry")
            }
            OutlinedButton(onClick = onDownload) {
                Icon(Icons.Default.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Download")
            }
        }
    }
}

@Composable
private fun PreviewEmptyState(label: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
