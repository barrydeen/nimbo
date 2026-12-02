package app.nimbo.backup.data.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Authenticated user identity returned by `GET /api/auth/me`.
 */
@Serializable
data class AuthUser(
    val id: String = "",
    val username: String = "",
    val role: String = "",
    val scope: String = "full",
    @SerialName("backup_root_id") val backupRootId: String? = null,
) {
    val isBackupScope: Boolean
        get() = scope == "backup"
}

/**
 * Response envelope for `GET /api/auth/me`.
 */
@Serializable
data class AuthMeResponse(
    val user: AuthUser,
    @SerialName("instance_name") val instanceName: String = "",
)

/**
 * AI vision analysis payload embedded in `GET /api/files/{id}`.
 */
@Serializable
data class VisionInfo(
    val status: String = "",
    val description: String? = null,
    val text: String? = null,
    val tags: List<String> = emptyList(),
    val model: String? = null,
    val at: Long? = null,
    val error: String? = null,
)

/**
 * Detailed file or folder metadata returned inside `GET /api/files/{id}`.
 */
@Serializable
data class FileDetailItem(
    val id: String,
    @SerialName("parent_id") val parentId: String = "",
    val kind: String = "file",
    val name: String = "",
    val mime: String? = null,
    val size: Long = 0,
    val sha256: String? = null,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("has_thumb") val hasThumb: Boolean = false,
    @SerialName("index_status") val indexStatus: String = "",
    @SerialName("index_error") val indexError: String? = null,
    val metadata: JsonObject = JsonObject(emptyMap()),
    @SerialName("text_preview") val textPreview: String? = null,
    val vision: VisionInfo? = null,
)

/**
 * Response envelope for `GET /api/files/{id}`.
 */
@Serializable
data class FileDetailResponse(
    val item: FileDetailItem,
    val path: String = "",
    val breadcrumbs: List<Breadcrumb> = emptyList(),
    val shares: List<ShareLink> = emptyList(),
)

/**
 * Recent file entry returned by `GET /api/files/recent`.
 * Note that `/api/files/recent` does not currently include `has_thumb`.
 */
@Serializable
data class RecentItem(
    val id: String,
    val name: String,
    @SerialName("parent_id") val parentId: String = "",
    val kind: String = "file",
    val mime: String? = null,
    val size: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
    val path: String = "",
    val sha256: String? = null,
    @SerialName("has_thumb") val hasThumb: Boolean = false,
)

/**
 * Response envelope for `GET /api/files/recent`.
 */
@Serializable
data class RecentResponse(
    val items: List<RecentItem> = emptyList(),
)

/**
 * Scoped drive storage summary returned by `GET /api/files/stats`.
 */
@Serializable
data class StorageStats(
    val files: Long = 0,
    val folders: Long = 0,
    val images: Long = 0,
    val bytes: Long = 0,
    @SerialName("active_shares") val activeShares: Long = 0,
)

/**
 * Public share link descriptor returned by `/api/shares` and `GET /api/files/{id}`.
 */
@Serializable
data class ShareLink(
    val id: String,
    val token: String = id,
    val url: String = "",
    @SerialName("target_type") val targetType: String = "file",
    @SerialName("target_id") val targetId: String = "",
    @SerialName("target_name") val targetName: String? = null,
    @SerialName("target_path") val targetPath: String? = null,
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("expires_at") val expiresAt: Long? = null,
    @SerialName("revoked_at") val revokedAt: Long? = null,
    @SerialName("last_accessed_at") val lastAccessedAt: Long? = null,
    @SerialName("access_count") val accessCount: Long = 0,
    val status: String = "active",
)

/**
 * Response envelope for `GET /api/shares`.
 */
@Serializable
data class SharesResponse(
    val shares: List<ShareLink> = emptyList(),
)

/**
 * Response envelope for `POST /api/shares`, `PATCH /api/shares/{id}`, and `DELETE /api/shares/{id}`.
 */
@Serializable
data class ShareResponse(
    val share: ShareLink,
)

/**
 * Request body for `POST /api/shares`.
 */
@Serializable
data class CreateShareRequest(
    @SerialName("target_type") val targetType: String,
    @SerialName("target_id") val targetId: String,
    @SerialName("expires_at") val expiresAt: Long? = null,
)

/**
 * Request body for `PATCH /api/shares/{id}`.
 */
@Serializable
data class UpdateShareRequest(
    @SerialName("expires_at") val expiresAt: Long? = null,
    @SerialName("clear_expiry") val clearExpiry: Boolean = false,
)

/**
 * Response envelope for `DELETE /api/files/{id}`.
 */
@Serializable
data class DeleteResponse(
    val deleted: String = "",
    val count: Long = 0,
)

/**
 * Generic acknowledgement response (`POST /api/files/{id}/vision`, `/reindex`, etc.).
 */
@Serializable
data class OkResponse(
    val ok: Boolean = false,
)

/**
 * Bounded UTF-8 text preview returned by [NimboClient.textPreviewRange].
 */
data class TextPreview(
    val text: String,
    val truncated: Boolean,
)

/**
 * UI-neutral representation of a file item for explorer previews, media gallery,
 * lightbox paging, and share/download flows.
 */
data class MediaItem(
    val id: String,
    val name: String,
    val mime: String?,
    val size: Long,
    val updatedAt: Long,
    val path: String = "",
    val hasThumb: Boolean = false,
) {
    private val normalizedMime: String?
        get() = mime?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    private val lowerExtension: String
        get() = name.substringAfterLast('.', "").lowercase()

    /** Raster image previewable inline (`image/…`, explicitly excluding `image/svg+xml`). */
    val isImage: Boolean
        get() {
            val m = normalizedMime ?: return false
            return m.startsWith("image/") && m != "image/svg+xml"
        }

    val isVideo: Boolean
        get() = normalizedMime?.startsWith("video/") == true

    val isAudio: Boolean
        get() = normalizedMime?.startsWith("audio/") == true

    val isPdf: Boolean
        get() = normalizedMime == "application/pdf"

    val isMarkdown: Boolean
        get() {
            val m = normalizedMime
            if (m == "text/markdown" || m == "text/x-markdown") return true
            val ext = lowerExtension
            return (ext == "md" || ext == "markdown") &&
                (m == null || m == "text/plain" || m == "application/octet-stream")
        }

    val isText: Boolean
        get() {
            if (isMarkdown) return true
            val m = normalizedMime ?: return false
            return m.startsWith("text/") || m in TEXT_APPLICATION_MIMES
        }

    /** True for raster images and videos eligible for the media lightbox / gallery. */
    val isMedia: Boolean
        get() = isImage || isVideo

    companion object {
        private val TEXT_APPLICATION_MIMES = setOf(
            "application/json",
            "application/ld+json",
            "application/xml",
            "application/xhtml+xml",
            "application/javascript",
            "application/x-javascript",
            "application/x-yaml",
            "application/yaml",
            "application/toml",
        )
    }
}

fun NodeSummary.toMediaItem(): MediaItem = MediaItem(
    id = id,
    name = name,
    mime = mime,
    size = size,
    updatedAt = updated_at,
    path = path,
    hasThumb = has_thumb,
)

fun RecentItem.toMediaItem(): MediaItem = MediaItem(
    id = id,
    name = name,
    mime = mime,
    size = size,
    updatedAt = updatedAt,
    path = path,
    hasThumb = hasThumb,
)

fun RecentItem.toNodeSummary(): NodeSummary = NodeSummary(
    id = id,
    kind = kind,
    name = name,
    mime = mime,
    size = size,
    sha256 = sha256,
    parent_id = parentId,
    updated_at = updatedAt,
    has_thumb = hasThumb,
    path = path,
)

fun FileDetailItem.toMediaItem(path: String = ""): MediaItem = MediaItem(
    id = id,
    name = name,
    mime = mime,
    size = size,
    updatedAt = updatedAt,
    path = path,
    hasThumb = hasThumb,
)

fun FileDetailResponse.toMediaItem(): MediaItem = item.toMediaItem(path = path)
