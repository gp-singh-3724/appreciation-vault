package com.example.vault.android.data.adopt

import com.example.vault.android.auth.VaultIdentity
import com.example.vault.shared.model.VaultId

/**
 * How a process takes on the vault the server says is the owner's, when it may already be
 * holding a different one open.
 *
 * Three cases, and the order is the rule (compare `BackgroundVault`, which this is shaped after
 * so it can be a plain JVM test):
 *
 * 1. **Nothing is open.** The server's vault is opened from cold, like any other launch.
 * 2. **The open vault is already the server's.** Reuse it; nothing to do.
 * 3. **The open vault is a different one.** Its rows are moved onto the server's vault
 *    ([VaultMigration]) and the process's graph is rebound to the new id over the same
 *    connection. Only *after* the move commits is the graph swapped, so a failure inside the
 *    migration leaves the old graph, the old rows and the old identity exactly as they were —
 *    which is the one state this must never leave behind half-changed.
 *
 * Generic over the graph type so the rule is testable without a `Context`, a SQLCipher file or a
 * WorkManager. `AppBootstrap.adoptIdentity` supplies the real pieces.
 */
internal object VaultAdoption {

    /** What the adoption did, for the caller's log line. */
    sealed interface Result<out G> {
        val graph: G

        data class Opened<G>(override val graph: G) : Result<G>
        data class Unchanged<G>(override val graph: G) : Result<G>
        data class Adopted<G>(override val graph: G, val outcome: VaultMigration.Outcome) : Result<G>
    }

    suspend fun <G : Any> perform(
        from: VaultIdentity?,
        to: VaultIdentity,
        peek: () -> G?,
        vaultOf: (G) -> VaultId,
        open: suspend (VaultIdentity) -> G,
        migrate: suspend (G, from: VaultIdentity, to: VaultIdentity) -> VaultMigration.Outcome,
        rebind: suspend (G, VaultIdentity) -> G,
    ): Result<G> {
        val current = peek() ?: return Result.Opened(open(to))
        val held = vaultOf(current)
        if (held == to.vaultId) return Result.Unchanged(current)

        // The identity the rows were written under. The cached one is the truth when it agrees
        // with the graph; when it does not — a caller passing a stale identity — the graph's own
        // vault id is what the rows actually carry, and the person id is the best remaining guess.
        val source = if (from != null && from.vaultId == held) from else VaultIdentity(
            personId = from?.personId ?: to.personId,
            vaultId = held,
        )

        val outcome = migrate(current, source, to)
        return Result.Adopted(rebind(current, to), outcome)
    }
}
