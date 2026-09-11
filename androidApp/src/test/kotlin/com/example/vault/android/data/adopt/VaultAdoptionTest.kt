package com.example.vault.android.data.adopt

import com.example.vault.android.auth.VaultIdentity
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.VaultId
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * How a process takes on the identity the server resolved, when it may already hold a vault.
 *
 * The rule is small and the order inside it is the point: the rows move **before** the graph is
 * swapped, so a migration that throws leaves the process exactly as it was. `AppBootstrap.
 * adoptIdentity` supplies the real database, graph and WorkManager; this holds the rule.
 */
class VaultAdoptionTest {

    private val local = VaultIdentity(
        personId = PersonId("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"),
        vaultId = VaultId("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"),
    )
    private val server = VaultIdentity(
        personId = PersonId("cccccccc-cccc-4ccc-8ccc-cccccccccccc"),
        vaultId = VaultId("dddddddd-dddd-4ddd-8ddd-dddddddddddd"),
    )

    /** A stand-in graph: the vault it is bound to, and nothing else. */
    private data class Graph(val vault: VaultId)

    @Test
    fun `with nothing open, the server's vault is opened from cold`() = runTest {
        val result = VaultAdoption.perform(
            from = null,
            to = server,
            peek = { null },
            vaultOf = Graph::vault,
            open = { Graph(it.vaultId) },
            migrate = { _, _, _ -> error("nothing to migrate from") },
            rebind = { _, _ -> error("nothing to rebind") },
        )
        assertEquals(VaultAdoption.Result.Opened(Graph(server.vaultId)), result)
    }

    @Test
    fun `a graph already bound to the server's vault is reused untouched`() = runTest {
        val open = Graph(server.vaultId)
        val result = VaultAdoption.perform(
            from = server,
            to = server,
            peek = { open },
            vaultOf = Graph::vault,
            open = { error("must not open a second connection") },
            migrate = { _, _, _ -> error("must not migrate") },
            rebind = { _, _ -> error("must not rebind") },
        )
        assertEquals(VaultAdoption.Result.Unchanged(open), result)
    }

    @Test
    fun `a graph bound to a different vault is migrated, then rebound`() = runTest {
        val open = Graph(local.vaultId)
        val order = mutableListOf<String>()

        val result = VaultAdoption.perform(
            from = local,
            to = server,
            peek = { open },
            vaultOf = Graph::vault,
            open = { error("the vault is already open") },
            migrate = { graph, from, to ->
                order += "migrate"
                assertEquals(open, graph)
                assertEquals(local, from, "the rows are moved from the identity they were written under")
                assertEquals(server, to)
                VaultMigration.Outcome.Migrated(items = 1, outboxOps = 1)
            },
            rebind = { graph, to ->
                order += "rebind"
                assertEquals(open, graph)
                Graph(to.vaultId)
            },
        )

        val adopted = assertIs<VaultAdoption.Result.Adopted<Graph>>(result)
        assertEquals(Graph(server.vaultId), adopted.graph)
        assertEquals(listOf("migrate", "rebind"), order, "rows first, graph second — never the reverse")
    }

    /** The one state this must never leave behind: a swapped graph over rows that did not move. */
    @Test
    fun `a migration that throws leaves the graph exactly where it was`() = runTest {
        val open = Graph(local.vaultId)
        var rebound = false

        assertFailsWith<IllegalStateException> {
            VaultAdoption.perform(
                from = local,
                to = server,
                peek = { open },
                vaultOf = Graph::vault,
                open = { error("already open") },
                migrate = { _, _, _ -> error("disk full") },
                rebind = { _, _ -> rebound = true; Graph(server.vaultId) },
            )
        }
        assertEquals(false, rebound, "the graph must not be swapped after a failed move")
    }

    /**
     * A caller whose cached identity disagrees with the graph — the graph is the truth about
     * which vault the rows carry, so that is what they are moved from.
     */
    @Test
    fun `a stale cached identity does not misdirect the move`() = runTest {
        val open = Graph(local.vaultId)
        val stale = VaultIdentity(local.personId, VaultId("99999999-9999-4999-8999-999999999999"))

        VaultAdoption.perform(
            from = stale,
            to = server,
            peek = { open },
            vaultOf = Graph::vault,
            open = { error("already open") },
            migrate = { _, from, _ ->
                assertEquals(local.vaultId, from.vaultId, "moved from the vault the graph holds")
                assertEquals(local.personId, from.personId, "the person id is the best remaining guess")
                VaultMigration.Outcome.Replaced
            },
            rebind = { _, to -> Graph(to.vaultId) },
        )
    }
}
