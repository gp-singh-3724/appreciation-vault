package com.example.vault.android.data.remote

import com.example.vault.android.data.db.TestVault
import com.example.vault.shared.sync.PullRequest
import com.example.vault.shared.sync.SyncCursorCodec
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SupabaseSyncApiTest {

    private val config = SupabaseConfig("http://10.0.2.2:54321", "anon-key")
    private val recorded = mutableListOf<RecordedCall>()

    private data class RecordedCall(val path: String, val body: JsonObject?)

    private fun api(responder: (RecordedCall) -> String): SupabaseSyncApi {
        val engine = MockEngine { request ->
            val raw = runCatching { String(request.body.toByteArray()) }.getOrDefault("")
            val body = raw.takeIf { it.isNotBlank() }
                ?.let { Json.parseToJsonElement(it) as? JsonObject }
            val call = RecordedCall(request.url.encodedPath, body)
            recorded += call
            respond(
                content = responder(call),
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        return SupabaseSyncApi(HttpClient(engine), config, { "token" })
    }

    // ---------------------------------------------------------------------------------------
    // RULE 1
    // ---------------------------------------------------------------------------------------

    /**
     * `TECH.md` §5.2 cause 1. If the request could carry `visibility` or `moderation_state`,
     * hiding an item would drop it out of the delta and a device that never saw the change would
     * never learn. This asserts the request body has no such key — for every entity, on every
     * page.
     */
    @Test
    fun `the pull request carries no mutable predicate`() = runTest {
        val api = api { call ->
            when {
                call.path.endsWith("sync_state") -> """{"sync_epoch":1,"purged_before":null}"""
                else -> "[]"
            }
        }

        api.pull(PullRequest(TestVault.VAULT, cursor = null, limit = 200))

        val pulls = recorded.filter { it.path.endsWith("sync_pull") }
        assertTrue(pulls.isNotEmpty(), "every entity must actually be asked for")
        pulls.forEach { call ->
            val keys = call.body?.keys.orEmpty()
            assertEquals(
                setOf("p_vault_id", "p_entity", "p_limit"),
                keys,
                "a first pull sends only vault, entity and limit — no predicate of any kind",
            )
            listOf("visibility", "moderation", "revealed", "state", "filter").forEach { forbidden ->
                assertFalse(
                    keys.any { it.contains(forbidden) },
                    "the stream must never be filtered on $forbidden",
                )
            }
        }
    }

    @Test
    fun `every syncable entity is pulled`() = runTest {
        val api = api { call ->
            if (call.path.endsWith("sync_state")) """{"sync_epoch":1}""" else "[]"
        }
        api.pull(PullRequest(TestVault.VAULT, cursor = null, limit = 50))

        val entities = recorded
            .filter { it.path.endsWith("sync_pull") }
            .mapNotNull { call -> (call.body?.get("p_entity"))?.toString()?.trim('"') }
            .toSet()

        assertEquals(SupabaseSyncApi.ENTITIES.toSet(), entities)
        assertFalse(
            "surfacing_event" in entities,
            "this device's own telemetry is not worth a round trip back",
        )
    }

    // ---------------------------------------------------------------------------------------
    // The cursor
    // ---------------------------------------------------------------------------------------

    /**
     * `sync_pull` is per-entity, but every `updated_at` in a vault is allocated from that vault's
     * `change_clock` under its row lock, so the stamps are ordered across the whole vault. One
     * watermark is therefore a correct global position — and the cursor must land on the last row
     * actually applied, never past it.
     */
    @Test
    fun `the cursor advances to the last row taken and not beyond`() = runTest {
        val itemRow = """
            {"id":"aaaaaaaa-0000-0000-0000-000000000001","vault_id":"${TestVault.VAULT.value}",
             "type":"appreciation","author_person_id":"${TestVault.ALICE.value}",
             "authored_by_owner":false,"provenance":"collected",
             "body":{"what_happened":"x","why_it_mattered":"y"},"body_lang":"en",
             "prompt_id":"anchor.showed_up","prompt_version":1,
             "created_at":"2026-01-01T00:00:00Z","event_date_precision":"unknown",
             "visibility":"normal","moderation_state":"approved",
             "revealed_at":"2026-01-01T00:00:00Z",
             "consent_surfaceable_unprompted":true,"consent_printable":true,
             "consent_author_revocable":true,"updated_at":"2026-02-01T10:00:00.000Z"}
        """.trimIndent()

        val api = api { call ->
            when {
                call.path.endsWith("sync_state") -> """{"sync_epoch":7,"purged_before":null}"""
                call.path.endsWith("sync_people") -> "[]"
                call.path.endsWith("sync_pull") -> {
                    val entity = call.body?.get("p_entity")?.toString()?.trim('"')
                    if (entity == "item") "[$itemRow]" else "[]"
                }
                else -> "[]"
            }
        }

        val page = api.pull(PullRequest(TestVault.VAULT, cursor = null, limit = 200))

        assertEquals(1, page.items.size)
        assertEquals(7L, page.epoch)
        val cursor = assertNotNull(SyncCursorCodec.decode(page.nextCursor))
        assertEquals(7L, cursor.epoch, "the epoch rides along so a stale cursor is recognisable")
        assertEquals("aaaaaaaa-0000-0000-0000-000000000001", cursor.id)
        assertEquals(
            page.items.single().updatedAt,
            cursor.updatedAt,
            "the cursor is the last APPLIED row, not the newest row the server has",
        )
        assertFalse(page.hasMore)
    }

    /** A caught-up stream must hand back the cursor it was given rather than null it. */
    @Test
    fun `an empty page keeps the cursor it was given`() = runTest {
        val api = api { call ->
            if (call.path.endsWith("sync_state")) """{"sync_epoch":1}""" else "[]"
        }
        val existing = SyncCursorCodec.encode(
            com.example.vault.shared.sync.SyncCursor(
                epoch = 1L,
                updatedAt = com.example.vault.shared.model.Timestamp(1_700_000_000_000L),
                id = "aaaaaaaa-0000-0000-0000-000000000001",
            ),
        )

        val page = api.pull(PullRequest(TestVault.VAULT, cursor = existing, limit = 200))

        assertEquals(existing, page.nextCursor)
        assertFalse(page.hasMore)
    }

    @Test
    fun `a resumed pull sends the cursor tuple as a row constructor pair`() = runTest {
        val api = api { call ->
            if (call.path.endsWith("sync_state")) """{"sync_epoch":1}""" else "[]"
        }
        val existing = SyncCursorCodec.encode(
            com.example.vault.shared.sync.SyncCursor(
                epoch = 1L,
                updatedAt = com.example.vault.shared.model.Timestamp(1_700_000_000_000L),
                id = "aaaaaaaa-0000-0000-0000-000000000001",
            ),
        )

        api.pull(PullRequest(TestVault.VAULT, cursor = existing, limit = 200))

        recorded.filter { it.path.endsWith("sync_pull") }.forEach { call ->
            val keys = call.body?.keys.orEmpty()
            assertTrue("p_after_updated_at" in keys && "p_after_id" in keys)
        }
    }

    /**
     * The vault row has no `sync_pull` entity, and without it a second device would sit on
     * `prefs_timezone = 'UTC'` forever and make every quiet-hours and blackout decision hours off,
     * silently.
     */
    @Test
    fun `the vault row and its surfacing prefs arrive on the first page of a run`() = runTest {
        val vaultRow = """
            {"id":"${TestVault.VAULT.value}","owner_person_id":"${TestVault.OWNER.value}",
             "surfacing_prefs":{"unprompted_enabled":true,"include_own_material":false,
                                "timezone":"Asia/Kolkata"},
             "change_clock":"2026-02-01T10:00:00Z","sync_epoch":1,
             "purged_before":"-infinity","updated_at":"2026-02-01T10:00:00Z"}
        """.trimIndent()

        val api = api { call ->
            when {
                call.path.endsWith("sync_state") -> """{"sync_epoch":1}"""
                call.path.endsWith("/vault") -> "[$vaultRow]"
                call.path.endsWith("sync_people") -> "[]"
                else -> "[]"
            }
        }

        val page = api.pull(PullRequest(TestVault.VAULT, cursor = null, limit = 200))

        val vault = assertNotNull(page.vault)
        assertTrue(vault.surfacingPrefs.unpromptedEnabled)
        assertFalse(vault.surfacingPrefs.includeOwnMaterial)
        assertEquals("Asia/Kolkata", vault.surfacingPrefs.timezone.value)
        assertEquals(
            null,
            page.purgedBefore,
            "'-infinity' is not an instant and must not become one",
        )
    }

    /**
     * The server tombstones media and links as well as items, and `LocalWriter.applyTombstone`
     * deletes an *item*. Non-item tombstones are dropped from the page but still counted by the
     * cursor, so the stream stays gap-free.
     */
    @Test
    fun `only item tombstones become tombstones on this side`() = runTest {
        val stamp = "2026-02-01T10:00:00.000Z"
        val tombstones = """
            [{"id":"t1","vault_id":"${TestVault.VAULT.value}","entity":"item",
              "entity_id":"aaaaaaaa-0000-0000-0000-000000000001",
              "reason":"contributor_blocked","deleted_at":"$stamp","updated_at":"$stamp"},
             {"id":"t2","vault_id":"${TestVault.VAULT.value}","entity":"media_object",
              "entity_id":"bbbbbbbb-0000-0000-0000-000000000001",
              "reason":"owner_deleted","deleted_at":"$stamp","updated_at":"2026-02-01T10:00:01.000Z"}]
        """.trimIndent()

        val api = api { call ->
            when {
                call.path.endsWith("sync_state") -> """{"sync_epoch":1}"""
                call.path.endsWith("sync_people") -> "[]"
                call.path.endsWith("sync_pull") ->
                    if (call.body?.get("p_entity")?.toString()?.trim('"') == "tombstone") {
                        tombstones
                    } else {
                        "[]"
                    }
                else -> "[]"
            }
        }

        val page = api.pull(PullRequest(TestVault.VAULT, cursor = null, limit = 200))

        assertEquals(1, page.tombstones.size)
        assertEquals("aaaaaaaa-0000-0000-0000-000000000001", page.tombstones.single().id.value)
        val cursor = assertNotNull(SyncCursorCodec.decode(page.nextCursor))
        assertEquals(
            "t2",
            cursor.id,
            "the cursor advances past the row we chose not to apply, or it is fetched forever",
        )
    }
}
