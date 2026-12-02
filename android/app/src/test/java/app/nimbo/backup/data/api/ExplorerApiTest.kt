package app.nimbo.backup.data.api

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.concurrent.CopyOnWriteArrayList

class ExplorerApiTest {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Test
    fun decodesAuthMeFullAndBackupScope() {
        val backupPayload = """
            {
              "user": {
                "id": "u-1",
                "username": "alice",
                "role": "admin",
                "scope": "backup",
                "backup_root_id": "folder-backups"
              },
              "instance_name": "Home Cloud"
            }
        """.trimIndent()
        val backupMe = json.decodeFromString(AuthMeResponse.serializer(), backupPayload)
        assertEquals("u-1", backupMe.user.id)
        assertEquals("alice", backupMe.user.username)
        assertEquals("admin", backupMe.user.role)
        assertEquals("backup", backupMe.user.scope)
        assertEquals("folder-backups", backupMe.user.backupRootId)
        assertTrue(backupMe.user.isBackupScope)
        assertEquals("Home Cloud", backupMe.instanceName)

        val fullPayload = """
            {
              "user": {
                "id": "u-2",
                "username": "bob",
                "role": "member",
                "scope": "full"
              },
              "instance_name": "Nimbo"
            }
        """.trimIndent()
        val fullMe = json.decodeFromString(AuthMeResponse.serializer(), fullPayload)
        assertFalse(fullMe.user.isBackupScope)
        assertNull(fullMe.user.backupRootId)
    }

    @Test
    fun decodesFileDetailWithExifVisionAndShares() {
        val payload = """
            {
              "item": {
                "id": "file-1",
                "parent_id": "folder-1",
                "kind": "file",
                "name": "sunset.heic",
                "mime": "image/heic",
                "size": 4567890,
                "sha256": "deadbeef",
                "created_at": 1700000100,
                "updated_at": 1700000200,
                "has_thumb": false,
                "index_status": "done",
                "index_error": null,
                "metadata": {
                  "camera_make": "Apple",
                  "camera_model": "iPhone 15 Pro",
                  "width": 4032,
                  "height": 3024,
                  "iso": 100
                },
                "text_preview": null,
                "vision": {
                  "status": "done",
                  "description": "Golden sunset over calm ocean waves",
                  "text": "BEACH",
                  "tags": ["sunset", "ocean", "beach"],
                  "model": "qwen2.5vl",
                  "at": 1700000250,
                  "error": null
                }
              },
              "path": "Photos/2026/sunset.heic",
              "breadcrumbs": [
                {"id": "root", "name": "My Drive"},
                {"id": "folder-1", "name": "2026"}
              ],
              "shares": [
                {
                  "id": "tok-abc",
                  "token": "tok-abc",
                  "url": "/s/tok-abc",
                  "target_type": "file",
                  "target_id": "file-1",
                  "target_name": "sunset.heic",
                  "target_path": null,
                  "created_by": "u-1",
                  "created_at": 1700000300,
                  "expires_at": 1700086700,
                  "revoked_at": null,
                  "last_accessed_at": 1700000400,
                  "access_count": 3,
                  "status": "active"
                }
              ]
            }
        """.trimIndent()

        val detail = json.decodeFromString(FileDetailResponse.serializer(), payload)
        assertEquals("file-1", detail.item.id)
        assertEquals("folder-1", detail.item.parentId)
        assertEquals("sunset.heic", detail.item.name)
        assertEquals("image/heic", detail.item.mime)
        assertEquals(4567890L, detail.item.size)
        assertFalse(detail.item.hasThumb)
        assertEquals("done", detail.item.indexStatus)
        assertEquals("Apple", detail.item.metadata["camera_make"]?.jsonPrimitive?.content)
        assertEquals("4032", detail.item.metadata["width"]?.jsonPrimitive?.content)
        val vision = detail.item.vision
        assertNotNull(vision)
        assertEquals("done", vision?.status)
        assertEquals("Golden sunset over calm ocean waves", vision?.description)
        assertEquals("BEACH", vision?.text)
        assertEquals(listOf("sunset", "ocean", "beach"), vision?.tags)
        assertEquals("qwen2.5vl", vision?.model)
        assertEquals(1700000250L, vision?.at)
        assertEquals("Photos/2026/sunset.heic", detail.path)
        assertEquals(2, detail.breadcrumbs.size)
        assertEquals(1, detail.shares.size)
        assertEquals("active", detail.shares[0].status)
        assertEquals(3L, detail.shares[0].accessCount)

        val mediaItem = detail.toMediaItem()
        assertEquals("file-1", mediaItem.id)
        assertEquals("Photos/2026/sunset.heic", mediaItem.path)
        assertTrue(mediaItem.isImage)
        assertTrue(mediaItem.isMedia)
    }

    @Test
    fun decodesRecentStatsSharesAndAckDtos() {
        val recent = json.decodeFromString(
            RecentResponse.serializer(),
            """
            {
              "items": [
                {
                  "id": "r1",
                  "name": "notes.md",
                  "parent_id": "root",
                  "mime": "text/markdown",
                  "size": 512,
                  "updated_at": 1700000500,
                  "path": "notes.md",
                  "kind": "file",
                  "sha256": "abc123"
                }
              ]
            }
            """.trimIndent(),
        )
        assertEquals(1, recent.items.size)
        val recentMedia = recent.items[0].toMediaItem()
        assertTrue(recentMedia.isMarkdown)
        assertTrue(recentMedia.isText)
        assertFalse(recentMedia.hasThumb)

        val stats = json.decodeFromString(
            StorageStats.serializer(),
            """{"files": 42, "folders": 7, "images": 18, "bytes": 1048576, "active_shares": 3}""",
        )
        assertEquals(42L, stats.files)
        assertEquals(7L, stats.folders)
        assertEquals(18L, stats.images)
        assertEquals(1048576L, stats.bytes)
        assertEquals(3L, stats.activeShares)

        val shares = json.decodeFromString(
            SharesResponse.serializer(),
            """
            {
              "shares": [
                {
                  "id": "s1",
                  "token": "s1",
                  "url": "/s/s1",
                  "target_type": "folder",
                  "target_id": "d1",
                  "target_name": "Trips",
                  "target_path": "Photos/Trips",
                  "created_by": "u1",
                  "created_at": 1700000000,
                  "expires_at": null,
                  "revoked_at": 1700000900,
                  "last_accessed_at": null,
                  "access_count": 0,
                  "status": "revoked"
                }
              ]
            }
            """.trimIndent(),
        )
        assertEquals(1, shares.shares.size)
        assertEquals("revoked", shares.shares[0].status)
        assertEquals("Photos/Trips", shares.shares[0].targetPath)
        assertEquals(1700000900L, shares.shares[0].revokedAt)

        val deleteResp = json.decodeFromString(
            DeleteResponse.serializer(),
            """{"deleted": "d1", "count": 5}""",
        )
        assertEquals("d1", deleteResp.deleted)
        assertEquals(5L, deleteResp.count)

        val okResp = json.decodeFromString(OkResponse.serializer(), """{"ok": true}""")
        assertTrue(okResp.ok)

        val createJson = json.encodeToString(
            CreateShareRequest.serializer(),
            CreateShareRequest(targetType = "file", targetId = "f1", expiresAt = 1799999999L),
        )
        assertTrue(createJson.contains("\"target_type\":\"file\""))
        assertTrue(createJson.contains("\"target_id\":\"f1\""))
        assertTrue(createJson.contains("\"expires_at\":1799999999"))

        val clearExpiryJson = json.encodeToString(
            UpdateShareRequest.serializer(),
            UpdateShareRequest(expiresAt = null, clearExpiry = true),
        )
        assertTrue(clearExpiryJson.contains("\"clear_expiry\":true"))
        assertFalse(clearExpiryJson.contains("expires_at"))
    }

    @Test
    fun urlBuildersHandleBasePathAndEncoding() {
        val client = NimboClient(
            baseUrl = "https://cloud.example.com/nimbo/",
            token = "nmb_secret",
        )
        assertEquals(
            "https://cloud.example.com/nimbo/api/files/abc-123/thumbnail",
            client.thumbnailUrl("abc-123"),
        )
        assertEquals(
            "https://cloud.example.com/nimbo/api/files/abc-123/content",
            client.contentUrl("abc-123"),
        )
        assertEquals(
            "https://cloud.example.com/nimbo/api/files/abc-123/download",
            client.downloadUrl("abc-123"),
        )
        assertEquals(
            "https://cloud.example.com/nimbo/s/tok_xyz",
            client.sharePublicUrl("tok_xyz"),
        )
    }

    @Test
    fun mediaItemMimeClassificationsMatchContract() {
        val jpeg = MediaItem("1", "photo.jpg", "image/jpeg", 10, 0, hasThumb = true)
        assertTrue(jpeg.isImage)
        assertTrue(jpeg.isMedia)
        assertFalse(jpeg.isVideo)
        assertFalse(jpeg.isText)

        val heic = MediaItem("2", "photo.heic", "IMAGE/HEIC; charset=binary", 10, 0)
        assertTrue(heic.isImage)
        assertTrue(heic.isMedia)

        val svg = MediaItem("3", "logo.svg", "image/svg+xml", 10, 0)
        assertFalse("SVG must be excluded from isImage", svg.isImage)
        assertFalse("SVG must be excluded from isMedia", svg.isMedia)

        val mp4 = MediaItem("4", "clip.mp4", "video/mp4", 100, 0, hasThumb = true)
        assertTrue(mp4.isVideo)
        assertTrue(mp4.isMedia)
        assertFalse(mp4.isImage)

        val mp3 = MediaItem("5", "track.mp3", "audio/mpeg", 100, 0)
        assertTrue(mp3.isAudio)
        assertFalse(mp3.isMedia)

        val pdf = MediaItem("6", "doc.pdf", "application/pdf", 100, 0)
        assertTrue(pdf.isPdf)
        assertFalse(pdf.isText)

        val jsonFile = MediaItem("7", "config.json", "application/json", 50, 0)
        assertTrue(jsonFile.isText)
        assertFalse(jsonFile.isMarkdown)

        val yamlFile = MediaItem("8", "ci.yaml", "application/x-yaml", 50, 0)
        assertTrue(yamlFile.isText)

        val tomlFile = MediaItem("9", "Cargo.toml", "application/toml", 50, 0)
        assertTrue(tomlFile.isText)

        val mdByMime = MediaItem("10", "README", "text/markdown", 50, 0)
        assertTrue(mdByMime.isMarkdown)
        assertTrue(mdByMime.isText)

        val mdByExt = MediaItem("11", "notes.MD", "text/plain", 50, 0)
        assertTrue(mdByExt.isMarkdown)
        assertTrue(mdByExt.isText)

        val bin = MediaItem("12", "archive.zip", "application/zip", 500, 0)
        assertFalse(bin.isImage)
        assertFalse(bin.isVideo)
        assertFalse(bin.isAudio)
        assertFalse(bin.isPdf)
        assertFalse(bin.isText)
        assertFalse(bin.isMarkdown)
        assertFalse(bin.isMedia)

        val fromNode = NodeSummary(
            id = "n1",
            kind = "file",
            name = "movie.mov",
            mime = "video/quicktime",
            size = 999,
            updated_at = 1700000001,
            has_thumb = true,
            path = "Videos/movie.mov",
        ).toMediaItem()
        assertEquals("n1", fromNode.id)
        assertEquals("Videos/movie.mov", fromNode.path)
        assertTrue(fromNode.isVideo)
        assertTrue(fromNode.hasThumb)
    }

    @Test
    fun mediaStreamClientSendsBearerAndIdentityEncodingAndSharesPool() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.start()
        try {
            val client = NimboClient(
                baseUrl = server.url("/").toString(),
                token = "nmb_test_token_123",
                allowInsecureTransport = true,
            )
            val authHttp = client.authenticatedHttpClient()
            val mediaHttp = client.mediaStreamHttpClient()
            assertSame(authHttp.connectionPool, mediaHttp.connectionPool)

            mediaHttp.newCall(
                Request.Builder().url(client.contentUrl("vid-1")).get().build(),
            ).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            val mediaReq = server.takeRequest()
            assertEquals("/api/files/vid-1/content", mediaReq.path)
            assertEquals("Bearer nmb_test_token_123", mediaReq.getHeader("Authorization"))
            assertEquals("identity", mediaReq.getHeader("Accept-Encoding"))

            authHttp.newCall(
                Request.Builder().url(client.thumbnailUrl("img-1")).get().build(),
            ).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            val authReq = server.takeRequest()
            assertEquals("/api/files/img-1/thumbnail", authReq.path)
            assertEquals("Bearer nmb_test_token_123", authReq.getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun textPreviewRangeHandlesPartialContentAndUtf8Boundary() = runBlocking {
        // "ab€cd" in UTF-8 is: 'a'(1) 'b'(1) '€'(3: E2 82 AC) 'c'(1) 'd'(1) = 7 bytes.
        // Requesting maxBytes = 4 yields bytes [a, b, E2, 82] -> trimmed to "ab", truncated = true.
        val fullBytes = "ab€cd".toByteArray(Charsets.UTF_8)
        val slice = fullBytes.copyOfRange(0, 4)
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .addHeader("Content-Range", "bytes 0-3/${fullBytes.size}")
                .setBody(Buffer().write(slice)),
        )
        server.enqueue(MockResponse().setResponseCode(416))
        server.start()
        try {
            val client = NimboClient(
                baseUrl = server.url("/").toString(),
                token = "nmb_tok",
                allowInsecureTransport = true,
            )
            val preview = client.textPreviewRange("txt-1", maxBytes = 4)
            val req = server.takeRequest()
            assertEquals("/api/files/txt-1/content", req.path)
            assertEquals("bytes=0-3", req.getHeader("Range"))
            assertEquals("identity", req.getHeader("Accept-Encoding"))
            assertEquals("Bearer nmb_tok", req.getHeader("Authorization"))
            assertEquals("ab", preview.text)
            assertTrue(preview.truncated)

            val emptyPreview = client.textPreviewRange("txt-empty", maxBytes = 1024)
            assertEquals("", emptyPreview.text)
            assertFalse(emptyPreview.truncated)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun streamingUploadSendsRealFilenameAndReportsProgress() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "uploaded": [
                        {"id": "up-1", "kind": "file", "name": "report.pdf", "mime": "application/pdf", "size": 100000}
                      ],
                      "failed": []
                    }
                    """.trimIndent(),
                ),
        )
        server.start()
        try {
            val client = NimboClient(
                baseUrl = server.url("/").toString(),
                token = "nmb_tok",
                allowInsecureTransport = true,
            )
            val payload = ByteArray(100_000) { (it % 26 + 'a'.code).toByte() }
            val progressEvents = CopyOnWriteArrayList<Pair<Long, Long>>()
            val uploaded = client.uploadFile(
                folderId = "folder-9",
                fileName = "report.pdf",
                inputStream = ByteArrayInputStream(payload),
                contentLength = payload.size.toLong(),
                onProgress = { written, total -> progressEvents += (written to total) },
            )
            assertEquals("up-1", uploaded.id)
            val req = server.takeRequest()
            assertEquals("/api/files/upload?folder_id=folder-9", req.path)
            val multipartText = req.body.readUtf8()
            assertTrue(multipartText.contains("name=\"file\""))
            assertTrue(multipartText.contains("filename=\"report.pdf\""))
            assertTrue("expected multiple progress callbacks", progressEvents.size >= 2)
            assertEquals(0L to 100_000L, progressEvents.first())
            assertEquals(100_000L to 100_000L, progressEvents.last())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun endpointsAndErrorDecodingPreserveStatusCodes() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val method = request.method.orEmpty()
                return when {
                    method == "GET" && path == "/api/auth/me" -> jsonResp(
                        200,
                        """{"user":{"id":"u1","username":"alice","role":"admin","scope":"backup","backup_root_id":"bk-1"},"instance_name":"Nimbo"}""",
                    )
                    method == "GET" && path.startsWith("/api/files?") && path.contains("offset=50") -> jsonResp(
                        200,
                        """{"folder":{"id":"root","name":"My Drive"},"items":[{"id":"f1","kind":"file","name":"a.txt"}],"next_offset":100}""",
                    )
                    method == "GET" && path == "/api/files/recent" -> jsonResp(
                        200,
                        """{"items":[{"id":"r1","name":"notes.txt","parent_id":"root","mime":"text/plain","size":12,"updated_at":1700000000,"path":"notes.txt","kind":"file"}]}""",
                    )
                    method == "GET" && path == "/api/files/stats" -> jsonResp(
                        200,
                        """{"files":10,"folders":2,"images":4,"bytes":9000,"active_shares":1}""",
                    )
                    method == "GET" && path == "/api/shares" -> jsonResp(
                        403,
                        """{"error":"backup tokens cannot manage share links"}""",
                    )
                    method == "POST" && path == "/api/shares" -> jsonResp(
                        200,
                        """{"share":{"id":"s1","token":"s1","url":"/s/s1","target_type":"file","target_id":"f1","status":"active"}}""",
                    )
                    method == "PATCH" && path == "/api/shares/s1" -> jsonResp(
                        200,
                        """{"share":{"id":"s1","token":"s1","url":"/s/s1","target_type":"file","target_id":"f1","expires_at":null,"status":"active"}}""",
                    )
                    method == "DELETE" && path == "/api/shares/s1" -> jsonResp(
                        200,
                        """{"share":{"id":"s1","token":"s1","url":"/s/s1","target_type":"file","target_id":"f1","revoked_at":1700000100,"status":"revoked"}}""",
                    )
                    method == "GET" && path == "/api/files/missing" -> jsonResp(
                        404,
                        """{"error":"item not found"}""",
                    )
                    method == "PATCH" && path == "/api/files/f1" -> jsonResp(
                        409,
                        """{"error":"a folder or file with that name already exists"}""",
                    )
                    method == "POST" && path == "/api/files/f1/vision" -> jsonResp(200, """{"ok":true}""")
                    method == "POST" && path == "/api/files/f1/reindex" -> jsonResp(200, """{"ok":true}""")
                    method == "DELETE" && path == "/api/files/f1" -> jsonResp(200, """{"deleted":"f1","count":1}""")
                    else -> jsonResp(404, """{"error":"unexpected $method $path"}""")
                }
            }
        }
        server.start()
        try {
            val client = NimboClient(
                baseUrl = server.url("/").toString(),
                token = "nmb_tok",
                allowInsecureTransport = true,
            )

            val me = client.me()
            assertTrue(me.user.isBackupScope)
            assertEquals("bk-1", me.user.backupRootId)

            val page = client.listFolder(folderId = "", offset = 50, limit = 50)
            assertEquals(1, page.items.size)
            assertEquals(100, page.nextOffset)
            assertEquals(100, page.next_offset)

            assertEquals(1, client.recentFiles().size)
            assertEquals(9000L, client.storageStats().bytes)
            assertEquals("s1", client.createShare("file", "f1").id)
            assertEquals("active", client.updateShare("s1", clearExpiry = true).status)
            assertEquals("revoked", client.revokeShare("s1").status)
            assertTrue(client.retryVision("f1").ok)
            assertTrue(client.reindexFile("f1").ok)
            val deleted = client.deleteItem("f1")
            assertEquals("f1", deleted.deleted)
            assertEquals(1L, deleted.count)

            try {
                client.listShares()
                fail("expected 403")
            } catch (e: NimboApiException) {
                assertEquals(403, e.code)
                assertEquals("backup tokens cannot manage share links", e.detail)
            }

            try {
                client.fileDetail("missing")
                fail("expected 404")
            } catch (e: NimboApiException) {
                assertEquals(404, e.code)
                assertEquals("item not found", e.detail)
            }

            try {
                client.renameNode("f1", "duplicate.txt")
                fail("expected 409")
            } catch (e: NimboApiException) {
                assertEquals(409, e.code)
                assertEquals("a folder or file with that name already exists", e.detail)
            }
        } finally {
            server.shutdown()
        }
    }

    private fun jsonResp(code: Int, body: String): MockResponse =
        MockResponse()
            .setResponseCode(code)
            .addHeader("Content-Type", "application/json")
            .setBody(body)
}
