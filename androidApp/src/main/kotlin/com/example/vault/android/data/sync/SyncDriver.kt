package com.example.vault.android.data.sync

import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.Log
import com.example.vault.shared.platform.LogEvent
import com.example.vault.shared.platform.LogKey
import com.example.vault.shared.platform.NoopLog
import com.example.vault.shared.platform.info
import com.example.vault.shared.platform.logFields
import com.example.vault.shared.platform.warn
import com.example.vault.shared.sync.SyncEngine
import java.io.IOException

/** How a run ended. Read by the worker to decide retry; never rendered. */
sealed class SyncResult {
    data class Completed(val pagesApplied: Int, val stoppedEarly: Boolean) : SyncResult()

    /** Nothing was wrong; there was just nobody signed in. */
    data object NotSignedIn : SyncResult()

    /** Transient. Come back. */
    data class Transient(val cause: String) : SyncResult()
}

/**
 * One sync run: push what the owner decided, then pull what changed.
 *
 * ### Push before pull, deliberately
 *
 * The owner's local intent goes up first so the pull that follows brings back the *settled* truth
 * rather than the state the row had before their change landed. Pulling first would deliver the old
 * value, overwrite the local row with it, and make a hide the owner just performed flicker back —
 * which looks exactly like the bug `TECH.md` §5.2 is about, from the owner's side of the screen.
 *
 * ### The transaction boundary is not here
 *
 * Applying a page and persisting its cursor happens inside `SyncSession`, in a single local
 * transaction, and this class never sees a cursor. That is on purpose: a cursor written anywhere
 * outside that transaction skips rows forever, silently, and the way to make a mistake impossible
 * is to make it unreachable.
 */
class SyncDriver(
    private val engine: SyncEngine,
    private val outbox: OutboxStore,
    private val vaultId: VaultId,
    private val clock: Clock,
    private val hasSession: suspend () -> Boolean,
    private val log: Log = NoopLog,
) {

    suspend fun runOnce(): SyncResult {
        if (!hasSession()) return SyncResult.NotSignedIn

        return try {
            drainOutbox(clock.now())

            val outcome = engine.pull(vaultId)
            log.info(
                LogEvent.SYNC_PULL_COMPLETED,
                logFields {
                    put(LogKey.VAULT_ID, vaultId)
                    put(LogKey.PAGE_INDEX, outcome.pagesApplied)
                    put(LogKey.ROW_COUNT, outcome.rowsApplied)
                },
            )
            SyncResult.Completed(outcome.pagesApplied, outcome.stoppedEarly)
        } catch (e: IOException) {
            // The network is an optimisation (`TECH.md` C1). Losing it is not an error state the
            // owner ever sees; the vault reads from SQLite either way.
            SyncResult.Transient(e::class.simpleName ?: "io")
        } catch (e: IllegalStateException) {
            log.warn(
                LogEvent.SYNC_PAGE_APPLY_FAILED,
                logFields { put(LogKey.VAULT_ID, vaultId) },
            )
            SyncResult.Transient(e::class.simpleName ?: "state")
        }
    }

    /**
     * Sends the outbox until it is empty or nothing more can be sent.
     *
     * The loop terminates because every pass either settles at least one op or stops: an op that
     * is neither accepted nor permanently rejected stays, and a pass that settles nothing means the
     * remainder is all retryable, so there is no progress to be had this run.
     */
    private suspend fun drainOutbox(at: Timestamp) {
        while (true) {
            val batch = outbox.nextBatch(vaultId)
            if (batch.ops.isEmpty()) return

            val result = engine.push(batch)
            outbox.settle(
                accepted = result.accepted,
                dropped = result.dropped.map { it.clientEventId },
                retried = result.retryable.map { it.clientEventId },
                at = at,
            )

            if (result.dropped.isNotEmpty()) {
                log.warn(
                    LogEvent.SYNC_PUSH_REJECTED,
                    logFields {
                        put(LogKey.VAULT_ID, vaultId)
                        put(LogKey.ROW_COUNT, result.dropped.size)
                    },
                )
            }

            val settled = result.accepted.size + result.dropped.size
            if (settled == 0) return
        }
    }
}
