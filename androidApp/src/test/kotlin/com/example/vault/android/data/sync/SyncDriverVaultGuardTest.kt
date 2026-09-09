package com.example.vault.android.data.sync

import com.example.vault.android.data.db.SqlDelightLocalStore
import com.example.vault.android.data.db.TestVault
import com.example.vault.android.data.db.TestVault.VAULT
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.android.data.remote.SupabaseConfig
import com.example.vault.android.data.remote.SupabaseSyncApi
import com.example.vault.shared.model.ClientEventId
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.platform.FixedClock
import com.example.vault.shared.sync.SyncEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The run that must not happen.
 *
 * A device with no account opens a **device-local** vault (`AuthController.identityOrCreateLocal`,
 * added so the vault works offline — `TECH.md` C1). Everything the owner writes into it carries
 * that local `vault_id`, outbox rows included. When that owner later signs in, the auth layer
 * resolves or provisions the *server's* vault and writes it over the cached identity, while this
 * process's graph stays bound to the vault it opened with.
 *
 * Draining the outbox at that moment sends the owner's own items to a vault the server has never
 * heard of. The answer is a 4xx, `SupabasePush.classify` calls that `INVALID`, and `drainOutbox`
 * settles the op as **dropped** — permanently, with no retry and nothing said to anyone. It is the
 * same permanent-drop failure `SupabasePushAuthorTest` guards for a person id, arriving by way of a
 * vault id instead.
 *
 * So the run stops before the outbox is even read, and these tests hold that: nothing is sent, and
 * every op is still queued for a reconciliation to migrate.
 */
class SyncDriverVaultGuardTest {

    private val db = TestVault.database()
    private val clock = FixedClock(Timestamp(1_700_000_000_000L))
    private val config = SupabaseConfig("http://10.0.2.2:54321", "anon-key")
    private val requests = mutableListOf<String>()

    private fun engine(body: (String) -> String) = SyncEngine(
        api = SupabaseSyncApi(
            HttpClient(
                MockEngine { request ->
                    requests += request.url.encodedPath
                    respond(
                        content = body(request.url.encodedPath),
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            ),
            config,
            { "token" },
        ),
        store = SqlDelightLocalStore(db, VAULT),
    )

    private fun driver(
        ownsVault: suspend () -> Boolean,
        hasSession: suspend () -> Boolean = { true },
        responder: (String) -> String = { "[]" },
    ) = SyncDriver(
        engine = engine(responder),
        outbox = OutboxStore(db),
        vaultId = VAULT,
        clock = clock,
        hasSession = hasSession,
        ownsVault = ownsVault,
    )

    private fun queueOneItem() {
        OutboxStore(db).enqueueCreate(
            clientEventId = ClientEventId("11111111-aaaa-4444-8888-000000000001"),
            item = TestVault.item("aaaaaaaa-0000-4000-8000-000000000001", authoredByOwner = true),
            observedAt = Timestamp(1_700_000_000_000L),
        )
    }

    // ---------------------------------------------------------------------------------------

    /** A session for another vault: nothing is sent, and the owner's op is still there. */
    @Test
    fun `a session for a different vault sends nothing and drops nothing`() = runTest {
        queueOneItem()

        val result = driver(ownsVault = { false }).runOnce()

        assertEquals(SyncResult.VaultNotTheSession, result)
        assertEquals(emptyList(), requests, "not one request may leave the device")
        assertTrue(
            OutboxStore(db).hasPending(VAULT),
            "the op is still queued: dropping it is the loss this guard exists to prevent",
        )
    }

    /** No session at all is the ordinary offline case, and reads the same as it always did. */
    @Test
    fun `no session is still NotSignedIn`() = runTest {
        queueOneItem()

        val result = driver(ownsVault = { false }, hasSession = { false }).runOnce()

        assertEquals(SyncResult.NotSignedIn, result)
        assertTrue(OutboxStore(db).hasPending(VAULT))
    }

    /** The session owns this vault: the guard is not in the way of an ordinary run. */
    @Test
    fun `a session for this vault syncs as before`() = runTest {
        val result = driver(
            ownsVault = { true },
            responder = { path ->
                if (path.endsWith("sync_state")) """{"sync_epoch":1,"purged_before":null}""" else "[]"
            },
        ).runOnce()

        assertTrue(result is SyncResult.Completed, "got $result")
        assertTrue(requests.isNotEmpty(), "an owned vault is actually pulled")
    }

    /** Unknown is not a mismatch: this is the shape `VaultDataGraph` hands the driver. */
    @Test
    fun `a session whose vault is unknown does not stop a run`() = runTest {
        val sessionVault: suspend () -> VaultId? = { null }
        val result = driver(
            ownsVault = { sessionVault()?.let { it == VAULT } ?: true },
            responder = { path ->
                if (path.endsWith("sync_state")) """{"sync_epoch":1,"purged_before":null}""" else "[]"
            },
        ).runOnce()

        assertTrue(result is SyncResult.Completed, "got $result")
    }
}
