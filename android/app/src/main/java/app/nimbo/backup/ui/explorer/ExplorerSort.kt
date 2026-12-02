package app.nimbo.backup.ui.explorer

import app.nimbo.backup.data.api.MediaItem
import app.nimbo.backup.data.api.NodeSummary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private const val MAX_NODE_NAME_BYTES = 255
private const val ROOT_FOLDER_ID = "root"

private val MONTH_YEAR_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)

private val SHORT_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

private val DATE_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, yyyy, HH:mm", Locale.US)

/**
 * Sorts drive nodes while ALWAYS placing folders before files regardless of
 * [SortField] or [SortDirection]. Tie-breaks deterministically by case-insensitive
 * name, exact name, and finally node ID.
 */
fun sortNodes(items: List<NodeSummary>, sort: SortOption): List<NodeSummary> {
    if (items.size <= 1) return items
    val directionSign = if (sort.direction == SortDirection.ASC) 1 else -1
    return items.sortedWith { a, b ->
        val aIsFolder = a.kind == "folder"
        val bIsFolder = b.kind == "folder"
        if (aIsFolder != bIsFolder) {
            return@sortedWith if (aIsFolder) -1 else 1
        }
        val primary = when (sort.field) {
            SortField.NAME -> compareNamesIgnoreCase(a.name, b.name)
            SortField.DATE -> a.updated_at.compareTo(b.updated_at)
            SortField.SIZE -> a.size.compareTo(b.size)
            SortField.TYPE -> nodeTypeSortKey(a).compareTo(nodeTypeSortKey(b))
        } * directionSign
        if (primary != 0) return@sortedWith primary

        val nameCmp = compareNamesIgnoreCase(a.name, b.name)
        if (nameCmp != 0) return@sortedWith nameCmp

        val exactNameCmp = a.name.compareTo(b.name)
        if (exactNameCmp != 0) return@sortedWith exactNameCmp

        a.id.compareTo(b.id)
    }
}

private fun compareNamesIgnoreCase(a: String, b: String): Int =
    a.lowercase(Locale.ROOT).compareTo(b.lowercase(Locale.ROOT))

private fun nodeTypeSortKey(node: NodeSummary): String {
    if (node.kind == "folder") return "folder"
    val normalizedMime = node.mime
        ?.substringBefore(';')
        ?.trim()
        ?.lowercase(Locale.ROOT)
        .orEmpty()
    val dot = node.name.lastIndexOf('.')
    val ext = if (dot > 0 && dot < node.name.lastIndex) {
        node.name.substring(dot + 1).lowercase(Locale.ROOT)
    } else {
        ""
    }
    return when {
        normalizedMime.isNotEmpty() && normalizedMime != "application/octet-stream" -> {
            if (ext.isNotEmpty()) "$normalizedMime|$ext" else normalizedMime
        }
        ext.isNotEmpty() -> ext
        else -> normalizedMime
    }
}

/**
 * Groups media items (typically newest-first) into date sections:
 * `"Today"`, `"Yesterday"`, `"This Week"` (2–6 days ago), or `"MMMM yyyy"`
 * (e.g. `"December 2026"`). Preserves item order within each section.
 */
fun groupMediaByDate(
    items: List<MediaItem>,
    nowEpochSeconds: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): List<GalleryDateSection> {
    if (items.isEmpty()) return emptyList()
    val today = Instant.ofEpochSecond(nowEpochSeconds).atZone(zoneId).toLocalDate()
    val buckets = LinkedHashMap<String, MutableList<MediaItem>>()
    for (item in items) {
        val label = if (item.updatedAt <= 0L) {
            "Unknown Date"
        } else {
            val itemDate = Instant.ofEpochSecond(item.updatedAt).atZone(zoneId).toLocalDate()
            val daysAgo = ChronoUnit.DAYS.between(itemDate, today)
            when {
                daysAgo == 0L -> "Today"
                daysAgo == 1L -> "Yesterday"
                daysAgo in 2L..6L -> "This Week"
                else -> itemDate.format(MONTH_YEAR_FORMATTER)
            }
        }
        buckets.getOrPut(label) { mutableListOf() }.add(item)
    }
    return buckets.map { (label, sectionItems) ->
        GalleryDateSection(label = label, items = sectionItems)
    }
}

/**
 * Parses a backend FTS5 search snippet containing `<mark>...</mark>` highlight
 * markers and HTML-escaped entities (`&amp;`, `&lt;`, `&gt;`, `&quot;`, `&#39;`,
 * `&#x27;`) into [SnippetSpan] segments without double-unescaping.
 */
fun parseSearchSnippet(raw: String): List<SnippetSpan> {
    if (raw.isEmpty()) return emptyList()
    val spans = mutableListOf<SnippetSpan>()
    var highlighted = false
    var cursor = 0
    val len = raw.length

    fun appendSegment(segment: String, isHighlighted: Boolean) {
        if (segment.isEmpty()) return
        val decoded = unescapeHtmlEntities(segment)
        if (decoded.isEmpty()) return
        val last = spans.lastOrNull()
        if (last != null && last.highlighted == isHighlighted) {
            spans[spans.lastIndex] = last.copy(text = last.text + decoded)
        } else {
            spans.add(SnippetSpan(text = decoded, highlighted = isHighlighted))
        }
    }

    var i = 0
    while (i < len) {
        if (raw[i] == '<') {
            when {
                raw.regionMatches(i, "<mark>", 0, 6, ignoreCase = true) -> {
                    appendSegment(raw.substring(cursor, i), highlighted)
                    highlighted = true
                    i += 6
                    cursor = i
                    continue
                }
                raw.regionMatches(i, "</mark>", 0, 7, ignoreCase = true) -> {
                    appendSegment(raw.substring(cursor, i), highlighted)
                    highlighted = false
                    i += 7
                    cursor = i
                    continue
                }
            }
        }
        i++
    }
    if (cursor < len) {
        appendSegment(raw.substring(cursor, len), highlighted)
    }
    return spans
}

private fun unescapeHtmlEntities(text: String): String {
    if (!text.contains('&')) return text
    val out = StringBuilder(text.length)
    var i = 0
    val len = text.length
    while (i < len) {
        if (text[i] == '&') {
            when {
                text.startsWith("&amp;", i) -> {
                    out.append('&')
                    i += 5
                    continue
                }
                text.startsWith("&lt;", i) -> {
                    out.append('<')
                    i += 4
                    continue
                }
                text.startsWith("&gt;", i) -> {
                    out.append('>')
                    i += 4
                    continue
                }
                text.startsWith("&quot;", i) -> {
                    out.append('"')
                    i += 6
                    continue
                }
                text.startsWith("&#39;", i) -> {
                    out.append('\'')
                    i += 5
                    continue
                }
                text.regionMatches(i, "&#x27;", 0, 6, ignoreCase = true) -> {
                    out.append('\'')
                    i += 6
                    continue
                }
                text.startsWith("&apos;", i) -> {
                    out.append('\'')
                    i += 6
                    continue
                }
            }
        }
        out.append(text[i])
        i++
    }
    return out.toString()
}

/**
 * Validates a file or folder name against the Nimbo backend rules:
 * non-empty after trim, <= 255 UTF-8 bytes, no `/`, `\`, `\0`, ISO control
 * characters, `.`, or `..`. Returns an error message or `null` if valid.
 */
fun validateNodeName(name: String): String? {
    if (name.any { it == '\u0000' || it.isISOControl() }) {
        return "Name contains invalid control characters"
    }
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return "Name cannot be empty"
    if (trimmed == "." || trimmed == "..") return "Name cannot be '.' or '..'"
    if (trimmed.contains('/') || trimmed.contains('\\')) {
        return "Name cannot contain '/' or '\\'"
    }
    if (trimmed.toByteArray(Charsets.UTF_8).size > MAX_NODE_NAME_BYTES) {
        return "Name must be $MAX_NODE_NAME_BYTES bytes or fewer"
    }
    return null
}

/**
 * Returns true if the current token may create folders, upload, or move items
 * into [folderId]. Backup-scoped tokens cannot write directly at `"root"`.
 */
fun canWriteInFolder(
    folderId: String,
    backupScope: Boolean,
    backupRootId: String?,
): Boolean {
    if (!backupScope) return true
    val normalized = if (folderId == ROOT_FOLDER_ID) "" else folderId.trim()
    if (normalized.isEmpty()) return false
    // Inside backup scope, any concrete folder within the backup subtree (including
    // backupRootId itself) is writable.
    return backupRootId.isNullOrBlank() || normalized.isNotEmpty()
}

/**
 * Returns true if the current token may delete [nodeId]. Neither the drive root
 * nor the assigned backup root folder (under backup scope) may be deleted.
 */
fun canDeleteNode(
    nodeId: String,
    backupScope: Boolean,
    backupRootId: String?,
): Boolean {
    val trimmed = nodeId.trim()
    if (trimmed.isEmpty() || trimmed == ROOT_FOLDER_ID) return false
    if (backupScope && !backupRootId.isNullOrBlank() && trimmed == backupRootId) return false
    return true
}

/**
 * Returns true if the current token may rename or move [nodeId].
 */
fun canModifyNode(
    nodeId: String,
    backupScope: Boolean,
    backupRootId: String?,
): Boolean = canDeleteNode(nodeId, backupScope, backupRootId)

/**
 * Public share link management is only permitted for full-scope tokens.
 */
fun canUseShares(backupScope: Boolean): Boolean = !backupScope

/**
 * Formats a byte size into a compact human-readable label (`0 B`, `512 B`,
 * `1.5 KB`, `12.4 MB`, `2.0 GB`, `1.1 TB`).
 */
fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    return when {
        bytes >= 1L shl 40 -> String.format(Locale.US, "%.1f TB", bytes / 1099511627776.0)
        bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", bytes / 1073741824.0)
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1L shl 10 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

/**
 * Formats a Unix epoch timestamp in seconds as a compact date (`Dec 2, 2026`).
 */
fun formatEpochDate(
    epochSeconds: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    if (epochSeconds <= 0L) return ""
    return Instant.ofEpochSecond(epochSeconds)
        .atZone(zoneId)
        .format(SHORT_DATE_FORMATTER)
}

/**
 * Formats a Unix epoch timestamp in seconds with time (`Dec 2, 2026, 15:04`).
 */
fun formatEpochDateTime(
    epochSeconds: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    if (epochSeconds <= 0L) return ""
    return Instant.ofEpochSecond(epochSeconds)
        .atZone(zoneId)
        .format(DATE_TIME_FORMATTER)
}
