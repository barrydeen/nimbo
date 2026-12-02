package app.nimbo.backup.data.api

import app.nimbo.backup.data.ServerOrigin
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** Server rejected our credentials (HTTP 401). */
class NimboAuthException(message: String) : IOException(message)

/** Server answered with a non-2xx status. */
class NimboApiException(
    val code: Int,
    message: String,
    val retryAfterMs: Long? = null,
) : IOException("HTTP $code: $message") {
    /** Raw backend error detail without the `"HTTP <code>: "` prefix. */
    val detail: String = message
}

@Serializable
data class NodeSummary(
    val id: String,
    val kind: String,
    val name: String,
    val mime: String? = null,
    val size: Long = 0,
    /** Trusted server-side content hash; required before adoption. */
    val sha256: String? = null,
    val parent_id: String = "",
    val updated_at: Long = 0,
    val has_thumb: Boolean = false,
    /** Full path for flat search/gallery results (empty in folder listings). */
    val path: String = "",
    /** Pre-escaped FTS snippet with `<mark>` highlights, when searching. */
    val snippet: String = "",
)

@Serializable
data class Breadcrumb(val id: String, val name: String)

@Serializable
data class FolderListing(
    val folder: FolderRef,
    val breadcrumbs: List<Breadcrumb> = emptyList(),
    val items: List<NodeSummary> = emptyList(),
    val next_offset: Int? = null,
) {
    val nextOffset: Int?
        get() = next_offset

    @Serializable
    data class FolderRef(val id: String, val name: String, val parent_id: String = "")
}

@Serializable
data class MediaListing(
    val items: List<NodeSummary> = emptyList(),
    val next_offset: Int? = null,
) {
    val nextOffset: Int?
        get() = next_offset
}

@Serializable
data class FileSearchResponse(val results: List<NodeSummary> = emptyList())

@Serializable
data class DocSummary(
    val path: String,
    val title: String = "",
    val updated_at: Long = 0,
)

@Serializable
data class DocsTreeResponse(val documents: List<DocSummary> = emptyList())

@Serializable
data class DocContent(
    val path: String,
    val content: String,
    val hash: String = "",
    val title: String = "",
)

@Serializable
data class InstanceInfo(
    val setup_complete: Boolean = false,
    val instance_name: String = "",
    val max_upload_bytes: Long? = null,
    val backup_scope: Boolean? = null,
)

/**
 * Thin client for the Nimbo files API, authenticated with a device token via
 * `Authorization: Bearer`.
 *
 * Every network call is suspending and ties `Call.cancel()` to coroutine
 * cancellation. HTTPS certificate and hostname validation is left untouched;
 * plain HTTP must be explicitly enabled by the user.
 */
class NimboClient(
    baseUrl: String,
    private val token: String,
    allowInsecureTransport: Boolean = false,
) {

    private val server = ServerOrigin.parse(baseUrl, allowInsecureTransport)
    private val root = server.rootUrl
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val http: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $token")
                    .build(),
            )
        }
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    private val mediaHttp: OkHttpClient = http.newBuilder()
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Accept-Encoding", "identity")
                    .build(),
            )
        }
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    /**
     * Authenticated [OkHttpClient] sharing this client's connection pool and
     * attaching `Authorization: Bearer`. Suitable for Coil 3 image fetching.
     */
    fun authenticatedHttpClient(): OkHttpClient = http

    /**
     * Authenticated [OkHttpClient] tailored for Media3/ExoPlayer RFC 7233 range
     * streaming: attaches `Authorization: Bearer` and `Accept-Encoding: identity`
     * (preventing Axum gzip interference) with a longer read timeout.
     */
    fun mediaStreamHttpClient(): OkHttpClient = mediaHttp

    /** Authenticated thumbnail endpoint URL (`GET /api/files/{id}/thumbnail`). */
    fun thumbnailUrl(id: String): String = "$root/api/files/${encodePathSegment(id)}/thumbnail"

    /** Authenticated inline content / streaming endpoint URL (`GET /api/files/{id}/content`). */
    fun contentUrl(id: String): String = "$root/api/files/${encodePathSegment(id)}/content"

    /** Authenticated attachment download endpoint URL (`GET /api/files/{id}/download`). */
    fun downloadUrl(id: String): String = "$root/api/files/${encodePathSegment(id)}/download"

    /** Public share link URL (`{root}/s/{token}`). */
    fun sharePublicUrl(token: String): String = "$root/s/${encodePathSegment(token)}"

    /** Cheap connectivity + credential check; also returns upload capabilities. */
    suspend fun testConnection(): InstanceInfo = instance()

    suspend fun instance(): InstanceInfo {
        val resp = execute(buildRequest("/api/instance")).requireSuccess()
        return json.decodeFromString(InstanceInfo.serializer(), resp.body)
    }

    /** GET /api/auth/me — returns authenticated user identity, token scope, and backup root. */
    suspend fun me(): AuthMeResponse {
        val resp = execute(buildRequest("/api/auth/me")).requireSuccess()
        return json.decodeFromString(AuthMeResponse.serializer(), resp.body)
    }

    /** Authenticated account id, used to invalidate cached remote ids across re-pairs. */
    suspend fun accountId(): String? {
        val resp = execute(buildRequest("/api/auth/me")).requireSuccess()
        return try {
            json.decodeFromString(AuthMeResponse.serializer(), resp.body).user.id.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * GET /api/files?folder_id= — lists every child of a folder through bounded
     * pages. The old server returns no `next_offset` and remains compatible.
     */
    suspend fun listFolder(folderId: String): FolderListing {
        val folderQuery = if (folderId.isBlank()) "" else "&folder_id=${urlEncode(folderId)}"
        val first = fetchFolderPage(folderQuery, offset = 0, limit = LIST_PAGE_SIZE)
        val items = first.items.toMutableList()
        var next = first.next_offset
        var pages = 1
        while (next != null) {
            if (pages++ >= MAX_LIST_PAGES) {
                throw NimboApiException(500, "folder listing exceeded its safety bound")
            }
            val page = fetchFolderPage(folderQuery, next.toLong(), limit = LIST_PAGE_SIZE)
            items += page.items
            next = page.next_offset
        }
        return first.copy(items = items, next_offset = null)
    }

    /**
     * GET /api/files?folder_id=&offset=&limit= — fetches a single page of a folder
     * listing and preserves [FolderListing.nextOffset] for incremental pagination.
     */
    suspend fun listFolder(
        folderId: String,
        offset: Int,
        limit: Int = LIST_PAGE_SIZE,
    ): FolderListing {
        val folderQuery = if (folderId.isBlank()) "" else "&folder_id=${urlEncode(folderId)}"
        val clampedLimit = limit.coerceIn(1, MAX_SINGLE_LIST_LIMIT)
        return fetchFolderPage(folderQuery, offset.coerceAtLeast(0).toLong(), clampedLimit)
    }

    private suspend fun fetchFolderPage(
        folderQuery: String,
        offset: Long,
        limit: Int,
    ): FolderListing {
        val q = "?offset=$offset&limit=$limit$folderQuery"
        val resp = execute(buildRequest("/api/files$q")).requireSuccess()
        return json.decodeFromString(FolderListing.serializer(), resp.body)
    }

    /** GET /api/files/{id} — detailed metadata, EXIF, vision, text preview, breadcrumbs, and shares. */
    suspend fun fileDetail(id: String): FileDetailResponse {
        val resp = execute(buildRequest("/api/files/${encodePathSegment(id)}")).requireSuccess()
        return json.decodeFromString(FileDetailResponse.serializer(), resp.body)
    }

    /** GET /api/files/recent — up to 50 most recently modified files in scope. */
    suspend fun recentFiles(): List<RecentItem> {
        val resp = execute(buildRequest("/api/files/recent")).requireSuccess()
        return json.decodeFromString(RecentResponse.serializer(), resp.body).items
    }

    /** GET /api/files/stats — deduplicated storage statistics scoped to the current token. */
    suspend fun storageStats(): StorageStats {
        val resp = execute(buildRequest("/api/files/stats")).requireSuccess()
        return json.decodeFromString(StorageStats.serializer(), resp.body)
    }

    /**
     * GET /api/files/{id}/content with `Range: bytes=0-(maxBytes-1)` — fetches a
     * bounded UTF-8 text prefix without downloading huge files in full.
     */
    suspend fun textPreviewRange(
        id: String,
        maxBytes: Int = DEFAULT_TEXT_PREVIEW_BYTES,
    ): TextPreview {
        if (maxBytes <= 0) return TextPreview(text = "", truncated = false)
        val request = Request.Builder()
            .url(contentUrl(id))
            .header("Range", "bytes=0-${maxBytes - 1}")
            .header("Accept-Encoding", "identity")
            .get()
            .build()
        return executeTextRange(request, maxBytes)
    }

    /** POST /api/files/{id}/vision — requeues AI vision description for an image. */
    suspend fun retryVision(id: String): OkResponse {
        val resp = execute(
            buildRequest("/api/files/${encodePathSegment(id)}/vision", "POST"),
        ).requireSuccess()
        return json.decodeFromString(OkResponse.serializer(), resp.body)
    }

    /** POST /api/files/{id}/reindex — requeues text/metadata extraction for a file. */
    suspend fun reindexFile(id: String): OkResponse {
        val resp = execute(
            buildRequest("/api/files/${encodePathSegment(id)}/reindex", "POST"),
        ).requireSuccess()
        return json.decodeFromString(OkResponse.serializer(), resp.body)
    }

    /** GET /api/shares — lists all share links (full-scope tokens only; 403 on backup scope). */
    suspend fun listShares(): List<ShareLink> {
        val resp = execute(buildRequest("/api/shares")).requireSuccess()
        return json.decodeFromString(SharesResponse.serializer(), resp.body).shares
    }

    /**
     * POST /api/shares — creates a public share link for a file or folder
     * (full-scope tokens only; 403 on backup scope).
     */
    suspend fun createShare(
        targetType: String,
        targetId: String,
        expiresAt: Long? = null,
    ): ShareLink {
        val payload = json
            .encodeToString(
                CreateShareRequest.serializer(),
                CreateShareRequest(
                    targetType = targetType,
                    targetId = targetId,
                    expiresAt = expiresAt,
                ),
            )
            .toRequestBody(jsonMediaType)
        val resp = execute(buildRequest("/api/shares", "POST", payload)).requireSuccess()
        return json.decodeFromString(ShareResponse.serializer(), resp.body).share
    }

    /**
     * PATCH /api/shares/{id} — updates or clears a share link's expiration timestamp
     * (full-scope tokens only; 403 on backup scope).
     */
    suspend fun updateShare(
        id: String,
        expiresAt: Long? = null,
        clearExpiry: Boolean = false,
    ): ShareLink {
        val payload = json
            .encodeToString(
                UpdateShareRequest.serializer(),
                UpdateShareRequest(
                    expiresAt = if (clearExpiry) null else expiresAt,
                    clearExpiry = clearExpiry,
                ),
            )
            .toRequestBody(jsonMediaType)
        val resp = execute(
            buildRequest("/api/shares/${encodePathSegment(id)}", "PATCH", payload),
        ).requireSuccess()
        return json.decodeFromString(ShareResponse.serializer(), resp.body).share
    }

    /** DELETE /api/shares/{id} — revokes a share link (full-scope tokens only). */
    suspend fun revokeShare(id: String): ShareLink {
        val resp = execute(
            buildRequest("/api/shares/${encodePathSegment(id)}", "DELETE"),
        ).requireSuccess()
        return json.decodeFromString(ShareResponse.serializer(), resp.body).share
    }

    /**
     * GET /api/files/media — flat newest-first image/video listing across the
     * accessible subtree, used by the gallery.
     */
    suspend fun media(kind: String?, offset: Int, limit: Int): MediaListing {
        val kindQuery = if (kind.isNullOrBlank()) "" else "&kind=${urlEncode(kind)}"
        val resp = execute(
            buildRequest("/api/files/media?offset=$offset&limit=$limit$kindQuery"),
        ).requireSuccess()
        return json.decodeFromString(MediaListing.serializer(), resp.body)
    }

    /** GET /api/files/search — names, extracted text, metadata and descriptions. */
    suspend fun searchFiles(query: String): List<NodeSummary> {
        val resp = execute(
            buildRequest("/api/files/search?q=${urlEncode(query)}"),
        ).requireSuccess()
        return json.decodeFromString(FileSearchResponse.serializer(), resp.body).results
    }

    /** GET /api/docs/tree — read-only vault index. Requires a full-scope token. */
    suspend fun docsTree(): List<DocSummary> {
        val resp = execute(buildRequest("/api/docs/tree")).requireSuccess()
        return json.decodeFromString(DocsTreeResponse.serializer(), resp.body).documents
    }

    /** GET /api/docs/content?path= — read-only document content. */
    suspend fun docContent(path: String): DocContent {
        val resp = execute(
            buildRequest("/api/docs/content?path=${urlEncode(path)}"),
        ).requireSuccess()
        return json.decodeFromString(DocContent.serializer(), resp.body)
    }

    /** GET /api/files/{id}/thumbnail — generated JPEG thumbnail. */
    suspend fun thumbnail(id: String, maxBytes: Long = 4L * 1024 * 1024): ByteArray =
        executeBytes(buildRequest("/api/files/${urlEncode(id)}/thumbnail"), maxBytes)

    /** GET /api/files/{id}/content — inline bytes for an in-app image viewer. */
    suspend fun contentBytes(id: String, maxBytes: Long = 40L * 1024 * 1024): ByteArray =
        executeBytes(buildRequest("/api/files/${urlEncode(id)}/content"), maxBytes)

    /**
     * GET /api/files/{id}/download — streams attachment bytes into [out] without
     * materialising the whole file in memory.
     */
    suspend fun downloadTo(id: String, out: OutputStream): Long = suspendCancellableCoroutine { cont ->
        val call = http.newCall(buildRequest("/api/files/${urlEncode(id)}/download"))
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWith(Result.failure(e))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (resp.code == 401) {
                        if (cont.isActive) {
                            cont.resumeWith(Result.failure(NimboAuthException("token rejected by server")))
                        }
                        return
                    }
                    if (resp.code !in 200..299) {
                        val message = try {
                            resp.body?.string().orEmpty().errorMessage()
                        } catch (_: Exception) {
                            "download failed"
                        }
                        if (cont.isActive) {
                            cont.resumeWith(
                                Result.failure(
                                    NimboApiException(resp.code, message, retryAfterMs(resp.headers)),
                                ),
                            )
                        }
                        return
                    }
                    val body = resp.body ?: run {
                        if (cont.isActive) {
                            cont.resumeWith(Result.failure(NimboApiException(500, "empty download")))
                        }
                        return
                    }
                    try {
                        body.byteStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            var total = 0L
                            while (true) {
                                if (!cont.isActive) {
                                    call.cancel()
                                    return
                                }
                                val read = input.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                total += read
                            }
                            if (cont.isActive) cont.resumeWith(Result.success(total))
                        }
                    } catch (e: Exception) {
                        if (cont.isActive) cont.resumeWith(Result.failure(e))
                    }
                }
            }
        })
    }

    /** POST /api/files/folders — create a folder; fails 409 when the name is taken. */
    suspend fun createFolder(parentId: String, name: String): NodeSummary {
        val payload = json
            .encodeToString(
                CreateFolderRequest.serializer(),
                CreateFolderRequest(parentId.ifBlank { null }, name),
            )
            .toRequestBody(jsonMediaType)
        val resp = execute(buildRequest("/api/files/folders", "POST", payload)).requireSuccess()
        return json.decodeFromString(CreateFolderResponse.serializer(), resp.body).item
    }

    /** PATCH /api/files/{id} — reconcile a rename or move for a stable local URI. */
    suspend fun updateNode(id: String, name: String, parentId: String): NodeSummary {
        val payload = json
            .encodeToString(
                UpdateNodeRequest.serializer(),
                UpdateNodeRequest(name = name, parent_id = parentId),
            )
            .toRequestBody(jsonMediaType)
        val resp = execute(buildRequest("/api/files/${encodePathSegment(id)}", "PATCH", payload))
            .requireSuccess()
        return json.decodeFromString(CreateFolderResponse.serializer(), resp.body).item
    }

    /**
     * PATCH /api/files/{id} — rename and/or move a file or folder by omitting
     * unchanged fields (`null` fields are omitted from JSON).
     */
    suspend fun patchNode(
        id: String,
        name: String? = null,
        parentId: String? = null,
    ): NodeSummary {
        val payload = json
            .encodeToString(
                PatchNodeRequest.serializer(),
                PatchNodeRequest(name = name, parent_id = parentId),
            )
            .toRequestBody(jsonMediaType)
        val resp = execute(buildRequest("/api/files/${encodePathSegment(id)}", "PATCH", payload))
            .requireSuccess()
        return json.decodeFromString(CreateFolderResponse.serializer(), resp.body).item
    }

    /** PATCH /api/files/{id} — rename a file or folder in place. */
    suspend fun renameNode(id: String, name: String): NodeSummary =
        patchNode(id = id, name = name)

    /** PATCH /api/files/{id} — move a file or folder to a new parent folder. */
    suspend fun moveNode(id: String, parentId: String): NodeSummary =
        patchNode(id = id, parentId = parentId)

    /** DELETE /api/files/{id}; only explicit 404s are safe to ignore by callers. */
    suspend fun deleteNode(id: String) {
        deleteItem(id)
    }

    /** DELETE /api/files/{id} — permanently deletes a node (and subtree if folder) and returns counts. */
    suspend fun deleteItem(id: String): DeleteResponse {
        val resp = execute(buildRequest("/api/files/${encodePathSegment(id)}", "DELETE"))
            .requireSuccess()
        return if (resp.body.isBlank()) {
            DeleteResponse(deleted = id, count = 1)
        } else {
            json.decodeFromString(DeleteResponse.serializer(), resp.body)
        }
    }

    /** POST /api/files/upload?folder_id= — multipart upload, field name `file`. */
    suspend fun upload(folderId: String, name: String, tempFile: File): NodeSummary {
        val q = if (folderId.isBlank()) "" else "?folder_id=${urlEncode(folderId)}"
        val part = multipart(name, tempFile)
        val resp = execute(buildRequest("/api/files/upload$q", "POST", part)).requireSuccess()
        return parseUploadResponse(resp.body)
    }

    /**
     * POST /api/files/upload?folder_id= — streaming multipart upload from an [InputStream]
     * with optional upload progress reporting. Always passes [fileName] (with extension)
     * in the multipart `filename` parameter so the backend can sniff MIME accurately.
     *
     * The [inputStream] is closed when the upload finishes or fails.
     */
    suspend fun uploadFile(
        folderId: String,
        fileName: String,
        inputStream: InputStream,
        contentLength: Long = -1L,
        mimeType: String? = null,
        onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
    ): NodeSummary {
        val q = if (folderId.isBlank()) "" else "?folder_id=${urlEncode(folderId)}"
        val mediaType = mimeType?.toMediaTypeOrNull() ?: "application/octet-stream".toMediaType()
        val body = StreamingUploadBody(
            inputStream = inputStream,
            contentLength = contentLength,
            mediaType = mediaType,
            onProgress = onProgress,
        )
        val part = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, body)
            .build()
        val resp = try {
            execute(buildRequest("/api/files/upload$q", "POST", part)).requireSuccess()
        } finally {
            try {
                inputStream.close()
            } catch (_: IOException) {
            }
        }
        return parseUploadResponse(resp.body)
    }

    /**
     * POST /api/files/upload?folder_id= — streaming multipart upload from a local [File]
     * with optional progress callback.
     */
    suspend fun uploadFile(
        folderId: String,
        fileName: String,
        file: File,
        mimeType: String? = null,
        onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
    ): NodeSummary = uploadFile(
        folderId = folderId,
        fileName = fileName,
        inputStream = FileInputStream(file),
        contentLength = file.length(),
        mimeType = mimeType,
        onProgress = onProgress,
    )

    private fun parseUploadResponse(body: String): NodeSummary {
        val parsed = json.decodeFromString(UploadResponse.serializer(), body)
        val failed = parsed.failed.firstOrNull()
        if (failed != null) throw NimboApiException(400, failed.error)
        return parsed.uploaded.firstOrNull()
            ?: throw NimboApiException(500, "upload returned no file entry")
    }

    /**
     * PUT /api/files/{id}/content — atomically replace an existing node's bytes.
     * The server keeps the node id/name and retires the old blob only after the
     * new reference commits, so the previous good copy survives client failure.
     */
    suspend fun replaceContent(id: String, name: String, tempFile: File): NodeSummary {
        val part = multipart(name, tempFile)
        val resp = execute(
            buildRequest("/api/files/${encodePathSegment(id)}/content", "PUT", part),
        ).requireSuccess()
        return json.decodeFromString(CreateFolderResponse.serializer(), resp.body).item
    }

    private fun multipart(name: String, tempFile: File): MultipartBody =
        MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                name,
                tempFile.asRequestBody("application/octet-stream".toMediaType()),
            )
            .build()

    private class StreamingUploadBody(
        private val inputStream: InputStream,
        private val contentLength: Long,
        private val mediaType: MediaType,
        private val onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)?,
    ) : RequestBody() {
        override fun contentType(): MediaType = mediaType

        override fun contentLength(): Long = if (contentLength >= 0L) contentLength else -1L

        override fun isOneShot(): Boolean = true

        override fun writeTo(sink: BufferedSink) {
            val buffer = ByteArray(UPLOAD_BUFFER_BYTES)
            var written = 0L
            onProgress?.invoke(0L, contentLength)
            inputStream.use { stream ->
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    sink.write(buffer, 0, read)
                    written += read
                    onProgress?.invoke(written, contentLength)
                }
            }
            sink.flush()
        }
    }

    private fun buildRequest(path: String, method: String = "GET", body: RequestBody? = null): Request {
        val builder = Request.Builder().url(root + path)
        when (method) {
            "DELETE" -> builder.delete(body)
            "PATCH" -> builder.patch(body ?: ByteArray(0).toRequestBody(null))
            "PUT" -> builder.put(body ?: ByteArray(0).toRequestBody(null))
            "POST" -> builder.post(body ?: ByteArray(0).toRequestBody(null))
            else -> builder.get()
        }
        return builder.build()
    }

    private suspend fun execute(request: Request): HttpResponse = suspendCancellableCoroutine { cont ->
        val call = http.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWith(Result.failure(e))
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (cont.isActive) {
                            cont.resumeWith(
                                Result.success(
                                    HttpResponse(
                                        code = resp.code,
                                        message = resp.message,
                                        headers = resp.headers,
                                        body = body,
                                    ),
                                ),
                            )
                        }
                    }
                } catch (e: Throwable) {
                    if (cont.isActive) cont.resumeWith(Result.failure(e))
                }
            }
        })
    }

    /** Bounded binary GET used for thumbnails and inline image previews. */
    private suspend fun executeBytes(request: Request, maxBytes: Long): ByteArray =
        suspendCancellableCoroutine { cont ->
            val call = http.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        if (resp.code == 401) {
                            if (cont.isActive) {
                                cont.resumeWith(
                                    Result.failure(NimboAuthException("token rejected by server")),
                                )
                            }
                            return
                        }
                        if (resp.code !in 200..299) {
                            val message = try {
                                resp.body?.string().orEmpty().errorMessage()
                            } catch (_: Exception) {
                                "HTTP error"
                            }
                            if (cont.isActive) {
                                cont.resumeWith(
                                    Result.failure(
                                        NimboApiException(
                                            resp.code,
                                            message,
                                            retryAfterMs(resp.headers),
                                        ),
                                    ),
                                )
                            }
                            return
                        }
                        val body = resp.body ?: run {
                            if (cont.isActive) {
                                cont.resumeWith(
                                    Result.failure(NimboApiException(500, "empty response")),
                                )
                            }
                            return
                        }
                        val declared = body.contentLength()
                        if (declared > maxBytes) {
                            if (cont.isActive) {
                                cont.resumeWith(
                                    Result.failure(
                                        NimboApiException(413, "response exceeds the preview limit"),
                                    ),
                                )
                            }
                            return
                        }
                        try {
                            body.byteStream().use { input ->
                                val initial = if (declared in 1..maxBytes) declared.toInt() else 16 * 1024
                                val output = ByteArrayOutputStream(initial)
                                val buffer = ByteArray(64 * 1024)
                                var total = 0L
                                while (true) {
                                    if (!cont.isActive) {
                                        call.cancel()
                                        return
                                    }
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    total += read
                                    if (total > maxBytes) {
                                        if (cont.isActive) {
                                            cont.resumeWith(
                                                Result.failure(
                                                    NimboApiException(
                                                        413,
                                                        "response exceeds the preview limit",
                                                    ),
                                                ),
                                            )
                                        }
                                        return
                                    }
                                    output.write(buffer, 0, read)
                                }
                                if (cont.isActive) cont.resumeWith(Result.success(output.toByteArray()))
                            }
                        } catch (e: Exception) {
                            if (cont.isActive) cont.resumeWith(Result.failure(e))
                        }
                    }
                }
            })
        }

    /** Bounded prefix GET used for inline text/code preview via HTTP Range. */
    private suspend fun executeTextRange(request: Request, maxBytes: Int): TextPreview =
        suspendCancellableCoroutine { cont ->
            val call = http.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        if (resp.code == 401) {
                            if (cont.isActive) {
                                cont.resumeWith(
                                    Result.failure(NimboAuthException("token rejected by server")),
                                )
                            }
                            return
                        }
                        if (resp.code == 416) {
                            if (cont.isActive) {
                                cont.resumeWith(Result.success(TextPreview(text = "", truncated = false)))
                            }
                            return
                        }
                        if (resp.code !in 200..299) {
                            val message = try {
                                resp.body?.string().orEmpty().errorMessage()
                            } catch (_: Exception) {
                                "HTTP error"
                            }
                            if (cont.isActive) {
                                cont.resumeWith(
                                    Result.failure(
                                        NimboApiException(
                                            resp.code,
                                            message,
                                            retryAfterMs(resp.headers),
                                        ),
                                    ),
                                )
                            }
                            return
                        }
                        val body = resp.body ?: run {
                            if (cont.isActive) {
                                cont.resumeWith(Result.success(TextPreview(text = "", truncated = false)))
                            }
                            return
                        }
                        try {
                            val output = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
                            val buffer = ByteArray(16 * 1024)
                            var bytesRead = 0
                            var streamTruncated = false
                            body.byteStream().use { input ->
                                while (bytesRead < maxBytes) {
                                    if (!cont.isActive) {
                                        call.cancel()
                                        return
                                    }
                                    val toRead = minOf(buffer.size, maxBytes - bytesRead)
                                    val read = input.read(buffer, 0, toRead)
                                    if (read < 0) break
                                    if (read > 0) {
                                        output.write(buffer, 0, read)
                                        bytesRead += read
                                    }
                                }
                                if (bytesRead == maxBytes && input.read() >= 0) {
                                    streamTruncated = true
                                    call.cancel()
                                }
                            }
                            val rangeTotal = parseContentRangeTotal(resp.header("Content-Range"))
                            val rangeTruncated = streamTruncated ||
                                (rangeTotal != null && rangeTotal > bytesRead.toLong())
                            val rawBytes = output.toByteArray()
                            val validLen = if (rangeTruncated) {
                                trimIncompleteUtf8Tail(rawBytes, rawBytes.size)
                            } else {
                                rawBytes.size
                            }
                            val decoded = String(rawBytes, 0, validLen, Charsets.UTF_8)
                            val (finalText, charsTruncated) = truncateCodePoints(
                                decoded,
                                MAX_TEXT_PREVIEW_CODE_POINTS,
                            )
                            if (cont.isActive) {
                                cont.resumeWith(
                                    Result.success(
                                        TextPreview(
                                            text = finalText,
                                            truncated = rangeTruncated || charsTruncated,
                                        ),
                                    ),
                                )
                            }
                        } catch (e: Exception) {
                            if (cont.isActive) cont.resumeWith(Result.failure(e))
                        }
                    }
                }
            })
        }

    private fun HttpResponse.requireSuccess(): HttpResponse {
        if (code == 401) throw NimboAuthException("token rejected by server")
        if (code !in 200..299) {
            throw NimboApiException(code, body.errorMessage(), retryAfterMs(headers))
        }
        return this
    }

    private fun String.errorMessage(): String = try {
        val parsed = json.decodeFromString(ErrorResponse.serializer(), this)
        parsed.error.ifBlank { parsed.message }.ifBlank { "HTTP error" }
    } catch (_: Exception) {
        trim().take(200).ifBlank { "HTTP error" }
    }

    private fun urlEncode(value: String): String =
        java.net.URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun encodePathSegment(value: String): String =
        urlEncode(value).replace("+", "%20")

    private data class HttpResponse(
        val code: Int,
        val message: String,
        val headers: Headers,
        val body: String,
    )

    private fun retryAfterMs(headers: Headers): Long? {
        val raw = headers["Retry-After"]?.trim() ?: return null
        raw.toLongOrNull()?.let { return (it.coerceAtLeast(0) * 1000L) }
        return try {
            val at = ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME)
            (at.toInstant().toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseContentRangeTotal(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val slash = header.lastIndexOf('/')
        if (slash < 0 || slash == header.lastIndex) return null
        return header.substring(slash + 1).trim().toLongOrNull()
    }

    private fun trimIncompleteUtf8Tail(bytes: ByteArray, length: Int): Int {
        if (length <= 0) return 0
        var end = length
        var cont = 0
        while (end > 0 && cont < 3 && (bytes[end - 1].toInt() and 0xC0) == 0x80) {
            end--
            cont++
        }
        if (end == 0) return length
        val lead = bytes[end - 1].toInt() and 0xFF
        val expectedLen = when {
            lead < 0x80 -> 1
            (lead and 0xE0) == 0xC0 -> 2
            (lead and 0xF0) == 0xE0 -> 3
            (lead and 0xF8) == 0xF0 -> 4
            else -> 1
        }
        val actualLen = cont + 1
        return if (actualLen < expectedLen) end - 1 else length
    }

    private fun truncateCodePoints(text: String, maxCodePoints: Int): Pair<String, Boolean> {
        if (text.length <= maxCodePoints) return text to false
        var count = 0
        var index = 0
        while (index < text.length && count < maxCodePoints) {
            index += Character.charCount(text.codePointAt(index))
            count++
        }
        return if (index < text.length) text.substring(0, index) to true else text to false
    }

    @Serializable
    private data class CreateFolderRequest(
        val parent_id: String? = null,
        val name: String,
    )

    @Serializable
    private data class UpdateNodeRequest(
        val name: String,
        val parent_id: String,
    )

    @Serializable
    private data class PatchNodeRequest(
        val name: String? = null,
        val parent_id: String? = null,
    )

    @Serializable
    private data class ErrorResponse(val error: String = "", val message: String = "")

    @Serializable
    private data class CreateFolderResponse(val item: NodeSummary)

    @Serializable
    private data class FailedUpload(val name: String = "", val error: String = "")

    @Serializable
    private data class UploadResponse(
        val uploaded: List<NodeSummary> = emptyList(),
        val failed: List<FailedUpload> = emptyList(),
    )

    companion object {
        const val DEFAULT_TEXT_PREVIEW_BYTES = 262_144
        const val MAX_TEXT_PREVIEW_CODE_POINTS = 120_000
        private const val LIST_PAGE_SIZE = 500
        private const val MAX_SINGLE_LIST_LIMIT = 1_000
        private const val MAX_LIST_PAGES = 200
        private const val UPLOAD_BUFFER_BYTES = 32 * 1024
    }
}
