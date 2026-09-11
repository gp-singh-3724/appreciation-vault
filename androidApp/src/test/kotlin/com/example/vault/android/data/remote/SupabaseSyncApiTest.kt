package com.example.vault.android.data.remote

import com.example.vault.android.data.db.TestVault
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.sync.PullPage
import com.example.vault.shared.sync.PullRequest
import com.example.vault.shared.sync.ServerStamp
import com.example.vault.shared.sync.SyncCursor
import com.example.vault.shared.sync.SyncCursorCodec
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SupabaseSyncApiTest {

    private val config = SupabaseConfig("http://10.0.2.2:54321", "anon-key")
    private val recorded = mutableListOf<RecordedCall>()

    private data class RecordedCall(val path: String, val params: Parameters, val body: JsonObject?) {
        val entity: String? get() = body?.get("p_entity")?.jsonPrimitive?.content
        fun param(name: String): String? = params[name]
    }

    private fun api(responder: (RecordedCall) -> String): SupabaseSyncApi {
        val engine = MockEngine { request ->
            val raw = runCatching { String(request.body.toByteArray()) }.getOrDefault("")
            val body = raw.takeIf { it.isNotBlank() }
                ?.let { Json.parseToJsonElement(it) as? JsonObject }
            val call = RecordedCall(request.url.encodedPath, request.url.parameters, body)
            recorded += call
            respond(
                content = responder(call),
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        return SupabaseSyncApi(HttpClient(engine), config, { "token" })
    }

    /** `sync_state` as the real RPC answers it: the epoch and the fence are always present. */
    private fun syncState(epoch: Long = 1L, changeClock: String = FAR_FUTURE): String =
        """{"vault_id":"${TestVault.VAULT.value}","sync_epoch":$epoch,"purged_before":null,
            "change_clock":"$changeClock","server_time":"$changeClock"}"""

    private fun itemRow(id: String, updatedAt: String): String = """
        {"id":"$id","vault_id":"${TestVault.VAULT.value}",
         "type":"appreciation","author_person_id":"${TestVault.ALICE.value}",
         "authored_by_owner":false,"provenance":"collected",
         "body":{"what_happened":"x","why_it_mattered":"y"},"body_lang":"en",
         "prompt_id":"anchor.showed_up","prompt_version":1,
         "created_at":"2026-01-01T00:00:00Z","event_date_precision":"unknown",
         "visibility":"normal","moderation_state":"approved",
         "revealed_at":"2026-01-01T00:00:00Z",
         "consent_surfaceable_unprompted":true,"consent_printable":true,
         "consent_author_revocable":true,"updated_at":"$updatedAt"}
    """.trimIndent()

    private fun relationshipRow(id: String, updatedAt: String): String = """
        {"id":"$id","vault_id":"${TestVault.VAULT.value}","person_id":"${TestVault.ALICE.value}",
         "kind":"contributor","state":"active","permissions":[],
         "surfaceable_unprompted_default":true,"created_at":"2026-01-01T00:00:00Z",
         "updated_at":"$updatedAt"}
    """.trimIndent()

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
                call.path.endsWith("sync_state") -> syncState()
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
            if (call.path.endsWith("sync_state")) syncState() else "[]"
        }
        api.pull(PullRequest(TestVault.VAULT, cursor = null, limit = 50))

        val entities = recorded
            .filter { it.path.endsWith("sync_pull") }
            .mapNotNull { it.entity }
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
        val api = api { call ->
            when {
                call.path.endsWith("sync_state") -> syncState(epoch = 7)
                call.path.endsWith("sync_people") -> "[]"
                call.path.endsWith("sync_pull") ->
                    if (call.entity == "item") "[${itemRow(ITEM_1, "2026-02-01T10:00:00.000Z")}]" else "[]"
                else -> "[]"
            }
        }

        val page = api.pull(PullRequest(TestVault.VAULT, cursor = null, limit = 200))

        assertEquals(1, page.items.size)
        assertEquals(7L, page.epoch)
        val cursor = assertNotNull(SyncCursorCodec.decode(page.nextCursor))
        assertEquals(7L, cursor.epoch, "the epoch rides along so a stale cursor is recognisable")
        assertEquals(ITEM_1, cursor.id)
        assertEquals(
            page.items.single().updatedAt,
            cursor.updatedAt.toTimestamp(),
            "the cursor is the last APPLIED row, not the newest row the server has",
        )
        assertEquals("2026-02-01T10:00:00.000Z", cursor.updatedAt.wire, "and it is the server's string")
        assertFalse(page.hasMore)
    }

    /** A caught-up stream must hand back the cursor it was given rather than null it. */
    @Test
    fun `an empty page keeps the cursor it was given`() = runTest {
        val api = api { call ->
            if (call.path.endsWith("sync_state")) syncState() else "[]"
        }
        val existing = SyncCursorCodec.encode(
            SyncCursor(
                epoch = 1L,
                updatedAt = ServerStamp.of(Timestamp(1_700_000_000_000L)),
                id = ITEM_1,
            ),
        )

        val page = api.pull(PullRequest(TestVault.VAULT, cursor = existing, limit = 200))

        assertEquals(existing, page.nextCursor)
        assertFalse(page.hasMore)
    }

    @Test
    fun `a resumed pull sends the cursor tuple as a row constructor pair`() = runTest {
        val api = api { call ->
            if (call.path.endsWith("sync_state")) syncState() else "[]"
        }
        val existing = SyncCursorCodec.encode(
            SyncCursor(
                epoch = 1L,
                updatedAt = ServerStamp.of(Timestamp(1_700_000_000_000L)),
                id = ITEM_1,
            ),
        )

        api.pull(PullRequest(TestVault.VAULT, cursor = existing, limit = 200))

        recorded.filter { it.path.endsWith("sync_pull") }.forEach { call ->
            val keys = call.body?.keys.orEmpty()
            assertTrue("p_after_updated_at" in keys && "p_after_id" in keys)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Precision: the client honours the server's clock
    // ---------------------------------------------------------------------------------------

    /**
     * A reveal restamps every approved item one microsecond apart, so a page routinely ends
     * inside a millisecond. Two rows here share a millisecond and their ids sort the *opposite*
     * way to their microseconds: a client ordering by (millisecond, id) would take the wrong row
     * first and, worse, send the cursor back as `.123000` — the server would then re-deliver the
     * whole millisecond, the session would see its own cursor come back, and the tail of the
     * reveal would never be written.
     */
    @Test
    fun `rows in one millisecond are ordered and resumed at the server's precision`() = runTest {
        val earlier = "2026-02-01T10:00:00.123456+00:00" // the larger id
        val later = "2026-02-01T10:00:00.123457+00:00" // the smaller id
        val api = api { call ->
            when {
                call.path.endsWith("sync_state") -> syncState(changeClock = later)
                call.path.endsWith("sync_pull") ->
                    if (call.entity == "item") "[${itemRow(ITEM_1, later)},${itemRow(ITEM_2, earlier)}]" else "[]"
                else -> "[]"
            }
        }

        val first = api.pull(PullRequest(TestVault.VAULT, cursor = null, limit = 1))

        assertEquals(listOf(ITEM_2), first.items.map { it.id.value }, "server order, not millisecond order")
        assertTrue(first.hasMore)
        val cursor = assertNotNull(SyncCursorCodec.decode(first.nextCursor))
        assertEquals(earlier, cursor.updatedAt.wire, "the cursor names the exact microsecond")
        assertEquals(ITEM_2, cursor.id)

        recorded.clear()
        api.pull(PullRequest(TestVault.VAULT, cursor = first.nextCursor, limit = 1))
        recorded.filter { it.path.endsWith("sync_pull") }.forEach { call ->
            assertEquals(
                earlier,
                call.body?.get("p_after_updated_at")?.jsonPrimitive?.content,
                "the server's own string goes back to the server, character for character",
            )
        }
    }

    /**
     * The eight entity streams are eight snapshots. `relationship` is asked first and `item`
     * last; a relationship row that commits between the two carries a stamp *below* the item's,
     * so a cursor advanced to the item would step over it — forever. `sync_state.change_clock`,
     * read before any stream, is the fence: nothing above it is taken, and the page's cursor
     * never passes it. The late row arrives on the next page.
     */
    @Test
    fun `a row committed between two entity pulls is delivered and not skipped`() = runTest {
        val fence = "2026-02-01T10:00:00.000100+00:00"
        val lateRelationship = "2026-02-01T10:00:00.000101+00:00" // commits after the fence was read
        val laterItem = "2026-02-01T10:00:00.000102+00:00" // commits after that, before item is asked
        var relationshipCommitted = false
        var changeClock = fence

        val api = api { call ->
            when {
                call.path.endsWith("sync_state") -> syncState(changeClock = changeClock)
                call.path.endsWith("sync_pull") -> when (call.entity) {
                    "relationship" -> {
                        val rows = if (relationshipCommitted) "[${relationshipRow(REL_1, lateRelationship)}]" else "[]"
                        // The row commits right after the relationship stream was read, and the
                        // item below it commits right after that: both before `item` is asked.
                        relationshipCommitted = true
                        changeClock = laterItem
                        rows
                    }
                    "item" -> "[${itemRow(ITEM_1, laterItem)}]"
                    else -> "[]"
                }
                else -> "[]"
            }
        }

        val first = api.pull(PullRequest(TestVault.VAULT, cursor = null, limit = 200))

        assertTrue(first.items.isEmpty(), "a row above the fence is not taken on this page")
        assertTrue(first.hasMore, "and the page says so")
        val cursor = assertNotNull(SyncCursorCodec.decode(first.nextCursor))
        assertTrue(
            cursor.updatedAt <= ServerStamp.parse(fence),
            "the cursor never passes the fence: it must stay at or below $fence, was ${cursor.updatedAt.wire}",
        )

        val second = api.pull(PullRequest(TestVault.VAULT, cursor = first.nextCursor, limit = 200))

        assertEquals(
            listOf(TestVault.ALICE.value),
            second.relationships.map { it.personId.value },
            "the row that committed between the pulls is delivered",
        )
        assertEquals(listOf(ITEM_1), second.items.map { it.id.value }, "and so is the row that was held back")
        assertFalse(second.hasMore)
        val settled = assertNotNull(SyncCursorCodec.decode(second.nextCursor))
        assertEquals(laterItem, settled.updatedAt.wire)
    }

    @Test
    fun `an empty page above the fence still moves the cursor forward rather than stalling`() = runTest {
        val previous = SyncCursor(1L, ServerStamp.parse("2026-02-01T10:00:00.000050+00:00"), ITEM_1)
        val fence = "2026-02-01T10:00:00.000100+00:00"
        val api = api { call ->
            when {
                call.path.endsWith("sync_state") -> syncState(changeClock = fence)
                call.path.endsWith("sync_pull") ->
                    if (call.entity == "item") "[${itemRow(ITEM_2, "2026-02-01T10:00:00.000200+00:00")}]" else "[]"
                else -> "[]"
            }
        }

        val page = api.pull(PullRequest(TestVault.VAULT, cursor = previous.encode(), limit = 200))

        assertEquals(0, page.rowCount)
        assertTrue(page.hasMore)
        val next = assertNotNull(SyncCursorCodec.decode(page.nextCursor))
        assertTrue(next > previous, "the session would read a non-advancing cursor as a stall")
        assertEquals(fence, next.updatedAt.wire)
        assertEquals(SupabaseSyncApi.ID_AFTER_EVERY_UUID, next.id)
        assertTrue(
            next.isAfter(ServerStamp.parse("2026-02-01T10:00:00.000200+00:00"), ITEM_2),
            "the row held back is above the new cursor, so the next page re-fetches it",
        )
    }

    // ---------------------------------------------------------------------------------------
    // Direct table reads name their columns
    // ---------------------------------------------------------------------------------------

    /**
     * The `authenticated` SELECT grant on `item` is a column list without `receipt_token_hash`,
     * and PostgREST expands `*` to every column — so `item?select=*` is a `403 42501`, which the
     * driver classifies as permanent. Inbound sync then halts silently and for good. The read
     * must name exactly the columns `sync_pull` projects.
     */
    @Test
    fun `a direct item read names every column and never star`() = runTest {
        val stamp = "2026-02-01T10:00:00.000Z"
        val joinRow = """
            {"id":"${JOIN_1}","item_id":"$ITEM_1","media_id":"$MEDIA_1","ordinal":0,
             "vault_id":"${TestVault.VAULT.value}","updated_at":"$stamp"}
        """.trimIndent()
        val api = api { call ->
            when {
                call.path.endsWith("sync_state") -> syncState()
                call.path.endsWith("sync_pull") -> if (call.entity == "item_media") "[$joinRow]" else "[]"
                call.path.endsWith("/item") -> "[${itemRow(ITEM_1, stamp)}]"
                call.path.endsWith("/item_media") -> "[$joinRow]"
                else -> "[]"
            }
        }

        val page = api.pull(PullRequest(TestVault.VAULT, cursor = null, limit = 200))

        assertEquals(listOf(ITEM_1), page.items.map { it.id.value }, "a join-only item is re-hydrated")
        val reads = recorded.filter { it.path.endsWith("/item") }
        assertTrue(reads.isNotEmpty(), "the join-only item must have been fetched")
        reads.forEach { call ->
            val select = assertNotNull(call.param("select"), "a table read without a projection is a *")
            assertFalse(select.contains("*"), "select=* is a 403 on item")
            assertEquals(
                SupabaseSyncApi.ITEM_COLUMNS,
                select.split(','),
                "the projection is sync_pull's, column for column",
            )
            assertFalse("receipt_token_hash" in select, "granted to nobody, and never asked for")
        }
    }

    @Test
    fun `the item projection is the grant`() {
        // The column list in 0002_rls.sql, in its order. If the grant changes, this changes
        // with it — in the same review.
        assertEquals(
            listOf(
                "id", "vault_id", "type", "author_person_id", "authored_by_owner", "provenance",
                "body", "body_sealed", "body_key_version", "body_lang", "collection_id",
                "submitted_via_link_id", "prompt_id", "prompt_version", "created_at",
                "event_date", "event_date_precision", "visibility", "moderation_state",
                "revealed_at", "consent_surfaceable_unprompted", "consent_printable",
                "consent_author_revocable", "updated_at",
            ),
            SupabaseSyncApi.ITEM_COLUMNS,
        )
    }

    // ---------------------------------------------------------------------------------------
    // The vault row
    // ---------------------------------------------------------------------------------------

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
                call.path.endsWith("sync_state") -> syncState()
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
              "entity_id":"$ITEM_1",
              "reason":"contributor_blocked","deleted_at":"$stamp","updated_at":"$stamp"},
             {"id":"t2","vault_id":"${TestVault.VAULT.value}","entity":"media_object",
              "entity_id":"$MEDIA_1",
              "reason":"owner_deleted","deleted_at":"$stamp","updated_at":"2026-02-01T10:00:01.000Z"}]
        """.trimIndent()

        val api = api { call ->
            when {
                call.path.endsWith("sync_state") -> syncState()
                call.path.endsWith("sync_people") -> "[]"
                call.path.endsWith("sync_pull") -> if (call.entity == "tombstone") tombstones else "[]"
                else -> "[]"
            }
        }

        val page: PullPage = api.pull(PullRequest(TestVault.VAULT, cursor = null, limit = 200))

        assertEquals(1, page.tombstones.size)
        assertEquals(ITEM_1, page.tombstones.single().id.value)
        val cursor = assertNotNull(SyncCursorCodec.decode(page.nextCursor))
        assertEquals(
            "t2",
            cursor.id,
            "the cursor advances past the row we chose not to apply, or it is fetched forever",
        )
    }

    private companion object {
        const val ITEM_1 = "aaaaaaaa-0000-0000-0000-000000000001"
        const val ITEM_2 = "aaaaaaaa-0000-0000-0000-000000000002"
        const val MEDIA_1 = "bbbbbbbb-0000-0000-0000-000000000001"
        const val JOIN_1 = "cccccccc-0000-0000-0000-000000000001"
        const val REL_1 = "dddddddd-0000-0000-0000-000000000001"

        /** A fence nothing in these fixtures is above. */
        const val FAR_FUTURE = "2030-01-01T00:00:00.000000+00:00"
    }
}
