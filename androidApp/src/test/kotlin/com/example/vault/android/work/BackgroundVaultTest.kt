package com.example.vault.android.work

import com.example.vault.android.auth.VaultIdentity
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.VaultId
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A process WorkManager started finds its vault.
 *
 * Both workers used to do `VaultDataGraph.peek() ?: return Result.success()`, and `peek()` is
 * only non-null in a process where the Activity composed. Every process WorkManager started on its
 * own — after a reboot, on the periodic tick — therefore synced nothing and prefetched nothing,
 * and the offline vault was exactly as fresh as the last foreground session. `BackgroundVault` is
 * the rule the workers follow now.
 */
class BackgroundVaultTest {

    private val identity = VaultIdentity(
        personId = PersonId("33333333-3333-3333-3333-333333333333"),
        vaultId = VaultId("11111111-1111-1111-1111-111111111111"),
    )

    @Test
    fun `with no graph in the process, the persisted identity opens one`() = runTest {
        val installed = mutableListOf<VaultIdentity>()

        val graph = BackgroundVault.resolve(
            peek = { null },
            restore = { identity },
            install = { installed += it; "graph for ${it.vaultId}" },
        )

        assertEquals("graph for ${identity.vaultId}", graph)
        assertEquals(listOf(identity), installed, "opened from the identity on disk, once")
    }

    @Test
    fun `a graph the process already has is reused, and nothing is restored`() = runTest {
        var restored = 0
        val graph = BackgroundVault.resolve(
            peek = { "already open" },
            restore = { restored += 1; identity },
            install = { error("must not open a second connection pool") },
        )
        assertEquals("already open", graph)
        assertEquals(0, restored)
    }

    /** No identity on disk means a device that never opened the app. Nothing to sync; not an error. */
    @Test
    fun `a device with no vault installs nothing`() = runTest {
        val graph = BackgroundVault.resolve<String>(
            peek = { null },
            restore = { null },
            install = { error("there is no vault to open") },
        )
        assertNull(graph)
    }
}
