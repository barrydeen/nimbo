package app.nimbo.backup.ui.explorer

import app.nimbo.backup.data.api.MediaItem
import app.nimbo.backup.data.api.NodeSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class ExplorerLogicTest {

    // -------------------------------------------------------------- sortNodes

    private fun folder(id: String, name: String, updatedAt: Long = 100L) = NodeSummary(
        id = id,
        kind = "folder",
        name = name,
        updated_at = updatedAt,
    )

    private fun file(
        id: String,
        name: String,
        mime: String? = "application/octet-stream",
        size: Long = 100L,
        updatedAt: Long = 100L,
    ) = NodeSummary(
        id = id,
        kind = "file",
        name = name,
        mime = mime,
        size = size,
        updated_at = updatedAt,
    )

    @Test
    fun `sortNodes keeps folders before files across every sort field and direction`() {
        val mixed = listOf(
            file("f1", "aaa.txt", mime = "text/plain", size = 5000, updatedAt = 900),
            folder("d1", "Zeta", updatedAt = 100),
            file("f2", "zzz.jpg", mime = "image/jpeg", size = 10, updatedAt = 50),
            folder("d2", "alpha", updatedAt = 500),
        )

        for (field in SortField.entries) {
            for (dir in SortDirection.entries) {
                val sorted = sortNodes(mixed, SortOption(field, dir))
                assertEquals(
                    "First two items must be folders for $field/$dir",
                    listOf("folder", "folder", "file", "file"),
                    sorted.map { it.kind },
                )
            }
        }
    }

    @Test
    fun `sortNodes sorts by name case-insensitively with deterministic tie-breakers`() {
        val items = listOf(
            file("id-2", "Beta.txt"),
            file("id-1", "alpha.txt"),
            file("id-4", "beta.txt"),
            file("id-3", "Alpha.txt"),
            folder("dir-b", "Photos"),
            folder("dir-a", "archive"),
        )

        val asc = sortNodes(items, SortOption(SortField.NAME, SortDirection.ASC))
        assertEquals(
            listOf("dir-a", "dir-b", "id-3", "id-1", "id-2", "id-4"),
            asc.map { it.id },
        )

        val desc = sortNodes(items, SortOption(SortField.NAME, SortDirection.DESC))
        assertEquals(
            listOf("dir-b", "dir-a", "id-2", "id-4", "id-3", "id-1"),
            desc.map { it.id },
        )
    }

    @Test
    fun `sortNodes breaks identical name ties by node id`() {
        val items = listOf(
            file("id-c", "same.txt"),
            file("id-a", "same.txt"),
            file("id-b", "same.txt"),
        )
        val sorted = sortNodes(items, SortOption(SortField.NAME, SortDirection.ASC))
        assertEquals(listOf("id-a", "id-b", "id-c"), sorted.map { it.id })
    }

    @Test
    fun `sortNodes sorts by date ascending and descending`() {
        val items = listOf(
            folder("d-old", "Old", updatedAt = 10),
            folder("d-new", "New", updatedAt = 20),
            file("f-mid", "mid.txt", updatedAt = 50),
            file("f-new", "new.txt", updatedAt = 100),
            file("f-old", "old.txt", updatedAt = 5),
        )

        val asc = sortNodes(items, SortOption(SortField.DATE, SortDirection.ASC))
        assertEquals(listOf("d-old", "d-new", "f-old", "f-mid", "f-new"), asc.map { it.id })

        val desc = sortNodes(items, SortOption(SortField.DATE, SortDirection.DESC))
        assertEquals(listOf("d-new", "d-old", "f-new", "f-mid", "f-old"), desc.map { it.id })
    }

    @Test
    fun `sortNodes sorts by size ascending and descending with name tie-breaker`() {
        val items = listOf(
            file("f1", "b.bin", size = 500),
            file("f2", "a.bin", size = 500),
            file("f3", "small.bin", size = 10),
            file("f4", "large.bin", size = 9000),
        )

        val asc = sortNodes(items, SortOption(SortField.SIZE, SortDirection.ASC))
        assertEquals(listOf("f3", "f2", "f1", "f4"), asc.map { it.id })

        val desc = sortNodes(items, SortOption(SortField.SIZE, SortDirection.DESC))
        assertEquals(listOf("f4", "f2", "f1", "f3"), desc.map { it.id })
    }

    @Test
    fun `sortNodes sorts by type using mime and extension fallback`() {
        val items = listOf(
            file("v", "clip.mp4", mime = "video/mp4"),
            file("p", "doc.pdf", mime = "application/pdf"),
            file("i", "pic.jpg", mime = "image/jpeg"),
            file("u", "archive.zip", mime = null),
        )

        val asc = sortNodes(items, SortOption(SortField.TYPE, SortDirection.ASC))
        assertEquals(listOf("p", "i", "v", "u"), asc.map { it.id })

        val desc = sortNodes(items, SortOption(SortField.TYPE, SortDirection.DESC))
        assertEquals(listOf("u", "v", "i", "p"), desc.map { it.id })
    }

    // ------------------------------------------------------- groupMediaByDate

    private fun media(id: String, updatedAt: Long) = MediaItem(
        id = id,
        name = "$id.jpg",
        mime = "image/jpeg",
        size = 1024,
        updatedAt = updatedAt,
    )

    private fun utcEpoch(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).toEpochSecond(ZoneOffset.UTC)

    @Test
    fun `groupMediaByDate buckets Today, Yesterday, This Week, and Month Year`() {
        val utc = ZoneId.of("UTC")
        // Now: Wednesday Dec 2, 2026 18:00 UTC
        val now = utcEpoch(2026, 12, 2, 18, 0)

        val items = listOf(
            media("today-2", utcEpoch(2026, 12, 2, 15, 0)),
            media("today-1", utcEpoch(2026, 12, 2, 0, 5)),
            media("yesterday", utcEpoch(2026, 12, 1, 23, 59)),
            media("three-days-ago", utcEpoch(2026, 11, 29, 12, 0)),
            media("six-days-ago", utcEpoch(2026, 11, 26, 8, 0)),
            media("seven-days-ago", utcEpoch(2026, 11, 25, 22, 0)),
            media("last-year", utcEpoch(2025, 12, 15, 10, 0)),
        )

        val sections = groupMediaByDate(items, nowEpochSeconds = now, zoneId = utc)
        assertEquals(
            listOf("Today", "Yesterday", "This Week", "November 2026", "December 2025"),
            sections.map { it.label },
        )
        assertEquals(listOf("today-2", "today-1"), sections[0].items.map { it.id })
        assertEquals(listOf("yesterday"), sections[1].items.map { it.id })
        assertEquals(listOf("three-days-ago", "six-days-ago"), sections[2].items.map { it.id })
        assertEquals(listOf("seven-days-ago"), sections[3].items.map { it.id })
        assertEquals(listOf("last-year"), sections[4].items.map { it.id })
    }

    @Test
    fun `groupMediaByDate respects caller time zone boundaries`() {
        val ny = ZoneId.of("America/New_York")
        // Dec 2, 2026 03:00 UTC = Dec 1, 2026 22:00 EST (still Dec 1 in NY)
        val ts = utcEpoch(2026, 12, 2, 3, 0)
        // Now: Dec 2, 2026 15:00 UTC = Dec 2, 2026 10:00 EST
        val now = utcEpoch(2026, 12, 2, 15, 0)

        val nySections = groupMediaByDate(listOf(media("m1", ts)), now, ny)
        val utcSections = groupMediaByDate(listOf(media("m1", ts)), now, ZoneId.of("UTC"))

        assertEquals("Yesterday", nySections.single().label)
        assertEquals("Today", utcSections.single().label)
    }

    @Test
    fun `groupMediaByDate handles empty list and unknown timestamps`() {
        assertTrue(groupMediaByDate(emptyList(), 1_700_000_000L, ZoneId.of("UTC")).isEmpty())
        val sections = groupMediaByDate(listOf(media("m0", 0L)), 1_700_000_000L, ZoneId.of("UTC"))
        assertEquals(listOf("Unknown Date"), sections.map { it.label })
    }

    // ----------------------------------------------------- parseSearchSnippet

    @Test
    fun `parseSearchSnippet splits mark highlights and unescapes HTML entities safely`() {
        val raw = "Budget &amp; <mark>Q4 &quot;2026&quot;</mark> &lt;draft&gt; it&#39;s &#x27;final&#X27;"
        val spans = parseSearchSnippet(raw)

        assertEquals(
            listOf(
                SnippetSpan("Budget & ", highlighted = false),
                SnippetSpan("Q4 \"2026\"", highlighted = true),
                SnippetSpan(" <draft> it's 'final'", highlighted = false),
            ),
            spans,
        )
    }

    @Test
    fun `parseSearchSnippet does not double unescape or treat escaped mark as tag`() {
        val raw = "Literal &lt;mark&gt;not highlighted&lt;/mark&gt; and &amp;lt; and <mark>hit</mark>"
        val spans = parseSearchSnippet(raw)

        assertEquals(
            listOf(
                SnippetSpan("Literal <mark>not highlighted</mark> and &lt; and ", highlighted = false),
                SnippetSpan("hit", highlighted = true),
            ),
            spans,
        )
    }

    @Test
    fun `parseSearchSnippet handles empty, unclosed mark, and stray closing mark`() {
        assertTrue(parseSearchSnippet("").isEmpty())
        assertEquals(
            listOf(SnippetSpan("plain text", highlighted = false)),
            parseSearchSnippet("plain text"),
        )
        assertEquals(
            listOf(
                SnippetSpan("before ", highlighted = false),
                SnippetSpan("unclosed", highlighted = true),
            ),
            parseSearchSnippet("before <mark>unclosed"),
        )
        assertEquals(
            listOf(SnippetSpan("stray close", highlighted = false)),
            parseSearchSnippet("stray</mark> close"),
        )
    }

    // ------------------------------------------------------- validateNodeName

    @Test
    fun `validateNodeName accepts valid names and exact 255 UTF-8 byte boundary`() {
        assertNull(validateNodeName("Vacation Photos"))
        assertNull(validateNodeName("  trimmed.txt  "))
        assertNull(validateNodeName("a".repeat(255)))
        // 63 x 4-byte emoji = 252 UTF-8 bytes <= 255
        assertNull(validateNodeName("\uD83D\uDE00".repeat(63)))
    }

    @Test
    fun `validateNodeName rejects empty, dot segments, slashes, control chars, and overlong names`() {
        assertNotNull(validateNodeName(""))
        assertNotNull(validateNodeName("    "))
        assertNotNull(validateNodeName("."))
        assertNotNull(validateNodeName(".."))
        assertNotNull(validateNodeName("  ..  "))
        assertNotNull(validateNodeName("a/b"))
        assertNotNull(validateNodeName("a\\b"))
        assertNotNull(validateNodeName("bad\u0000name"))
        assertNotNull(validateNodeName("\u0000leading"))
        assertNotNull(validateNodeName("line\nbreak"))
        assertNotNull(validateNodeName("tab\tchar"))
        assertNotNull(validateNodeName("bell\u0007"))
        assertNotNull(validateNodeName("a".repeat(256)))
        // 64 x 4-byte emoji = 256 UTF-8 bytes > 255
        assertNotNull(validateNodeName("\uD83D\uDE00".repeat(64)))
    }

    // ------------------------------------------------- backup-scope permission

    @Test
    fun `backup-scope helpers guard writes, deletes, and shares accurately`() {
        val backupRoot = "backup-root-uuid"

        // Full-scope token
        assertTrue(canWriteInFolder("", backupScope = false, backupRootId = null))
        assertTrue(canWriteInFolder("root", backupScope = false, backupRootId = null))
        assertTrue(canWriteInFolder("folder-1", backupScope = false, backupRootId = null))
        assertFalse(canDeleteNode("", backupScope = false, backupRootId = null))
        assertFalse(canDeleteNode("root", backupScope = false, backupRootId = null))
        assertTrue(canDeleteNode(backupRoot, backupScope = false, backupRootId = backupRoot))
        assertTrue(canUseShares(backupScope = false))

        // Backup-scoped token
        assertFalse(canWriteInFolder("", backupScope = true, backupRootId = backupRoot))
        assertFalse(canWriteInFolder("root", backupScope = true, backupRootId = backupRoot))
        assertTrue(canWriteInFolder(backupRoot, backupScope = true, backupRootId = backupRoot))
        assertTrue(canWriteInFolder("subfolder-1", backupScope = true, backupRootId = backupRoot))

        assertFalse(canDeleteNode("", backupScope = true, backupRootId = backupRoot))
        assertFalse(canDeleteNode("root", backupScope = true, backupRootId = backupRoot))
        assertFalse(canDeleteNode(backupRoot, backupScope = true, backupRootId = backupRoot))
        assertTrue(canDeleteNode("child-file-1", backupScope = true, backupRootId = backupRoot))
        assertFalse(canModifyNode(backupRoot, backupScope = true, backupRootId = backupRoot))
        assertTrue(canModifyNode("child-file-1", backupScope = true, backupRootId = backupRoot))

        assertFalse(canUseShares(backupScope = true))
    }

    // ------------------------------------------------ size & date formatting

    @Test
    fun `formatFileSize formats bytes across units`() {
        assertEquals("0 B", formatFileSize(-5))
        assertEquals("0 B", formatFileSize(0))
        assertEquals("512 B", formatFileSize(512))
        assertEquals("1.0 KB", formatFileSize(1024))
        assertEquals("1.5 KB", formatFileSize(1536))
        assertEquals("1.0 MB", formatFileSize(1024L * 1024L))
        assertEquals("2.5 MB", formatFileSize((2.5 * 1024 * 1024).toLong()))
        assertEquals("1.0 GB", formatFileSize(1024L * 1024L * 1024L))
        assertEquals("1.5 TB", formatFileSize((1.5 * 1024 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun `formatEpochDate and formatEpochDateTime format timestamps cleanly`() {
        val utc = ZoneId.of("UTC")
        val ts = utcEpoch(2026, 12, 2, 15, 4)
        assertEquals("", formatEpochDate(0L, utc))
        assertEquals("", formatEpochDate(-10L, utc))
        assertEquals("Dec 2, 2026", formatEpochDate(ts, utc))
        assertEquals("Dec 2, 2026, 15:04", formatEpochDateTime(ts, utc))
    }
}
