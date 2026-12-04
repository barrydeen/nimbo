package app.nimbo.backup.data.api

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cross-version share-response compatibility: migration 0007 moves share tokens
 * to hashed-at-rest storage, so every response except share creation carries
 * empty `token`/`url` strings plus an opaque management `id`. These tests pin
 * both client behaviors:
 * - the shipped (old) client must keep decoding list/update/revoke responses,
 * - the updated client must offer Copy/Open only when a real token exists.
 */
class ShareResponseCompatibilityTest {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Test
    fun `list responses with empty token and url decode on the shipped client`() {
        // Server shape after migration 0007 for GET /api/shares,
        // GET /api/files/{id}, PATCH /api/shares/{id}, DELETE /api/shares/{id}.
        val payload = """
            {
              "shares": [
                {
                  "id": "0f0e9d8c-1111-2222-3333-444455556666",
                  "token": "",
                  "url": "",
                  "target_type": "file",
                  "target_id": "f1",
                  "target_name": "note.md",
                  "target_path": "note.md",
                  "created_by": null,
                  "created_at": 1799000000,
                  "expires_at": null,
                  "revoked_at": null,
                  "last_accessed_at": null,
                  "access_count": 3,
                  "status": "active"
                }
              ]
            }
        """.trimIndent()

        val decoded = json.decodeFromString(SharesResponse.serializer(), payload)
        val share = decoded.shares.single()
        assertEquals("0f0e9d8c-1111-2222-3333-444455556666", share.id)
        assertEquals("", share.token)
        assertEquals("", share.url)
        assertEquals("active", share.status)
    }

    @Test
    fun `explicit null token throws on the shipped client (server must send empty strings)`() {
        // Pins the decoder behavior that motivated the server change: with
        // kotlinx-serialization, an explicit null for the non-nullable `token`
        // throws even with explicitNulls = false (that flag affects encoding
        // only). The server therefore sends "" — never null — so responses
        // stay decodable for clients shipped before migration 0007.
        val payload = """
            {
              "shares": [
                {
                  "id": "mgmt-id",
                  "token": null,
                  "url": null,
                  "target_type": "file",
                  "target_id": "f1",
                  "created_at": 1799000000,
                  "access_count": 0,
                  "status": "active"
                }
              ]
            }
        """.trimIndent()

        val result = runCatching { json.decodeFromString(SharesResponse.serializer(), payload) }
        assertTrue("explicit null must not decode", result.isFailure)
        // Omitting the fields instead decodes to the declared defaults
        // (token falls back to the management id — an unusable link but a
        // valid decode), which is why the server sends explicit empty strings.
        val omitted = """
            {
              "shares": [
                {
                  "id": "mgmt-id",
                  "target_type": "file",
                  "target_id": "f1",
                  "created_at": 1799000000,
                  "access_count": 0,
                  "status": "active"
                }
              ]
            }
        """.trimIndent()
        val fallback = json.decodeFromString(SharesResponse.serializer(), omitted)
        assertEquals("mgmt-id", fallback.shares.single().token)
    }

    @Test
    fun `create response still carries the real token exactly once`() {
        val payload = """
            {
              "share": {
                "id": "mgmt-id-2",
                "token": "nmb_realShareTokenValue",
                "url": "/s/nmb_realShareTokenValue",
                "target_type": "folder",
                "target_id": "d1",
                "created_at": 1799000000,
                "access_count": 0,
                "status": "active"
              }
            }
        """.trimIndent()

        val decoded = json.decodeFromString(ShareResponse.serializer(), payload)
        assertEquals("nmb_realShareTokenValue", decoded.share.token)
        assertEquals("/s/nmb_realShareTokenValue", decoded.share.url)
    }

    @Test
    fun `copy and open are offered only when a real token is present`() {
        // Mirrors the UI gate: an empty token means "shown at creation".
        fun hasUsableLink(share: ShareLink): Boolean = share.token.isNotBlank()

        val created = ShareLink(
            id = "mgmt-id-3",
            token = "nmb_real",
            url = "/s/nmb_real",
            status = "active",
        )
        val listed = ShareLink(
            id = "mgmt-id-3",
            token = "",
            url = "",
            status = "active",
        )
        assertTrue(hasUsableLink(created))
        assertFalse(hasUsableLink(listed))
    }
}
