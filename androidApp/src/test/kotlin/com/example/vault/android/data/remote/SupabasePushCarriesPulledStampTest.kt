package com.example.vault.android.data.remote

import com.example.vault.android.data.db.SqlDelightLocalStore
import com.example.vault.android.data.db.TestVault
import com.example.vault.android.data.db.TestVault.VAULT
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.android.data.repo.VaultRepository
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.UuidGenerator
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

/**
 * The whole path, end to end: a pull writes the server's stamp onto the local row, the owner's
 * tap copies it into the outbox in the same transaction as the local write, and the push hands
 * it back to `push_item_fields` character for character — **whatever the device clock says**,
 * and across a process death.
 *
 * `0008` defines `p_observed_at` as *the row's `updated_at` as the client last pulled it*. Sending
 * the device clock instead is how the owner's own hide is silently undone: a reveal restamps every
 * item at `R`, the owner hides one thirty seconds later on a phone running a minute slow,
 * `R > R − 30s` is a stale push, the outbox drops it, and the next pull un-hides the item. Nothing
 * tells the owner. `TECH.md` §5.2, through the path built to prevent it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SupabasePushCarriesPulledStampTest {

    private companion object {
        const val ITEM = "aaaaaaaa-0000-0000-0000-000000000001"

        /** `R`: the stamp the reveal wrote, as the pull delivered it. */
        const val REVEAL_STAMP = "2026-02-01T10:00:00.123456+00:00"
        const val REVEAL_MILLIS = 1_769_940_000_123L
    }

    private val config = SupabaseConfig("http://10.0.2.2:54321", "anon-key")
    private val db: VaultDatabase = TestVault.database()
    private val outbox = OutboxStore(db)
    private val store = SqlDelightLocalStore(db, VAULT)
    private val bodies = mutableListOf<JsonObject>()

    /** A phone whose clock is set by hand. */
    private class HandSetClock(var instant: Timestamp) : Clock {
        override fun now(): Timestamp = instant
    }

    private class CountingUuids : UuidGenerator {
        private var n = 0
        override fun newUuid(): String = "ffffffff-0000-0000-0000-%012d".format(++n)
    }

    private fun repository(clock: Clock) = VaultRepository(
        db = db,
        vaultId = VAULT,
        outbox = outbox,
        clock = clock,
        uuids = CountingUuids(),
        io = UnconfinedTestDispatcher(),
    )

    /** A fresh transport each time: nothing remembered in memory from an earlier push. */
    private fun push(updatedAt: String): SupabasePush {
        val engine = MockEngine { request ->
            val raw = runCatching { String(request.body.toByteArray()) }.getOrDefault("")
            if (request.url.encodedPath.endsWith("/rpc/push_item_fields")) {
                bodies += Json.parseToJsonElement(raw) as JsonObject
            }
            respond(
                content = """{"item_id":"$ITEM","updated_at":"$updatedAt"}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        return SupabasePush(HttpClient(engine), config, { "token" })
    }

    private fun pulled(stamp: String, millis: Long) {
        store.transaction {
            upsertVault(TestVault.vault())
            upsertItem(TestVault.item(ITEM, stamp = millis).copy(updatedAtWire = stamp))
        }
    }

    private fun observedAtSent(): String =
        assertNotNull(bodies.single()[SupabasePush.P_OBSERVED_AT]?.jsonPrimitive?.content)

    // ---------------------------------------------------------------------------------------

    @Test
    fun `a hide made on a slow clock sends the stamp the pull delivered, not the clock`() = runTest {
        pulled(REVEAL_STAMP, REVEAL_MILLIS)
        val slowClock = HandSetClock(Timestamp(REVEAL_MILLIS - 30_000L)) // R − 30s: a minute slow

        repository(slowClock).setVisibility(ItemId(ITEM), Visibility.HIDDEN)
        val result = push("2026-02-01T10:00:30.000001+00:00").push(outbox.nextBatch(VAULT))

        assertEquals(emptyList(), result.rejected)
        val sent = observedAtSent()
        assertEquals(REVEAL_STAMP, sent, "the row's updated_at as this device last pulled it, verbatim")
        assertNotEquals(slowClock.now().toIso8601(), sent, "the device clock is not a version of the row")
    }

    @Test
    fun `the surfaceable toggle carries the pulled stamp the same way`() = runTest {
        pulled(REVEAL_STAMP, REVEAL_MILLIS)
        val slowClock = HandSetClock(Timestamp(REVEAL_MILLIS - 30_000L))

        repository(slowClock).setSurfaceableUnprompted(ItemId(ITEM), surfaceable = false)
        push("2026-02-01T10:00:30.000001+00:00").push(outbox.nextBatch(VAULT))

        assertEquals(REVEAL_STAMP, observedAtSent())
    }

    /**
     * Hide, drain (the server stamps the row `S1`), the pull that follows every drain writes `S1`
     * onto the local row, the process is killed. The owner un-hides on a clock that reads before
     * `S1`. Nothing is in memory any more; the stamp is on the row and travels through the outbox.
     */
    @Test
    fun `an un-hide after a process death is measured against the stamp the hide produced`() = runTest {
        pulled(REVEAL_STAMP, REVEAL_MILLIS)
        val clock = HandSetClock(Timestamp(REVEAL_MILLIS + 1_000L))
        val s1 = "2026-02-01T10:00:30.000001+00:00"
        val s1Millis = REVEAL_MILLIS + 30_000L

        // Run 1: hide, drain.
        repository(clock).setVisibility(ItemId(ITEM), Visibility.HIDDEN)
        val drained = push(s1).push(outbox.nextBatch(VAULT))
        outbox.settle(drained.accepted, emptyList(), emptyList(), clock.now())
        // The pull at the end of the same run brings S1 down onto the row.
        store.transaction {
            upsertItem(
                TestVault.item(ITEM, visibility = Visibility.HIDDEN, stamp = s1Millis).copy(updatedAtWire = s1),
            )
        }
        bodies.clear()

        // Process death. Run 2 on a fresh repository and a fresh transport, and a clock that
        // reads earlier than S1.
        clock.instant = Timestamp(s1Millis - 20_000L)
        repository(clock).setVisibility(ItemId(ITEM), Visibility.NORMAL)
        val result = push("2026-02-01T10:01:00.000001+00:00").push(outbox.nextBatch(VAULT))

        assertEquals(emptyList(), result.rejected)
        assertEquals(s1, observedAtSent(), "the un-hide must not be refused as stale against the owner's own hide")
    }

    /** A row the server has never stamped — the owner's own note, not yet pulled back — falls back to the clock. */
    @Test
    fun `a row without a server stamp still sends the clock rather than nothing`() = runTest {
        store.transaction {
            upsertVault(TestVault.vault())
            upsertItem(TestVault.item(ITEM, authoredByOwner = true))
        }
        val clock = HandSetClock(Timestamp(REVEAL_MILLIS))

        repository(clock).setVisibility(ItemId(ITEM), Visibility.ARCHIVED)
        push(REVEAL_STAMP).push(outbox.nextBatch(VAULT))

        assertEquals(clock.now().toIso8601(), observedAtSent())
    }
}
