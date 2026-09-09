package com.example.vault.android.data.sync

import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.android.data.remote.SupabaseException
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
import io.ktor.http.HttpStatusCode
import java.io.IOException

/** How a run ended. Read by the worker to decide retry; never rendered. */
sealed class SyncResult {
    data class Completed(val pagesApplied: Int, val stoppedEarly: Boolean) : SyncResult()

    /** Nothing was wrong; there was just nobody signed in. */
    data object NotSignedIn : SyncResult()

    /**
     * There is a session, and it belongs to a **different vault** than the one this device has
     * open. Nothing was sent and nothing was fetched.
     *
     * See [SyncDriver.ownsVault]. Like [NotSignedIn] this is not a failure and not something to
     * back off from: the vault reads from SQLite either way, and the outbox is still there.
     */
    data object VaultNotTheSession : SyncResult()

    /** Transient. Come back. */
    data class Transient(val cause: String) : SyncResult()

    /**
     * The server answered, and the answer will be the same next time — a 403 from RLS, a 404, a
     * malformed row this build cannot read. Backing off would only repeat it on a schedule, so the
     * run ends here and the next scheduled run starts clean.
     *
     * Nothing about this reaches the owner. The vault reads from SQLite either way (`TECH.md` C1);
     * a sync that cannot complete changes what is *in* the vault, not whether it opens.
     */
    data class Rejected(val cause: String) : SyncResult()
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
    /**
     * Whether the current session is a session **for this vault**.
     *
     * ### What this is protecting
     *
     * `AuthController.identityOrCreateLocal` mints a device-local `VaultIdentity` so that a phone
     * with no account still opens a real vault (`TECH.md` C1). The items the owner writes into it
     * carry that local `vault_id`, and so do the `outbox` rows queued beside them. When that owner
     * later signs in, the auth layer resolves — or provisions — the **server's** vault and writes
     * it over the cached identity, while this graph stays bound for the life of the process to the
     * vault it opened with.
     *
     * Draining the outbox at that point sends the owner's items to a vault the server has never
     * heard of. PostgREST answers 4xx (RLS, or the vault's foreign key), `SupabasePush.classify`
     * reads that as `INVALID`, and `drainOutbox` **settles the op as dropped** — permanently, with
     * no retry and nothing said. That is the precise failure `SupabasePushAuthorTest` was written
     * to prevent for a person id, arriving instead by way of a vault id.
     *
     * So a run that would push into the wrong vault does not happen. Nothing is lost: the ops stay
     * queued exactly as they are, which is what a reconciliation — migrating the local rows onto
     * the server's vault id, the migration `AuthController.identityOrCreateLocal`'s own note asks
     * for — will need them to be. Until that exists, sync on such a device is off, and off is
     * strictly better than dropping.
     *
     * Null-vault sessions do **not** stop a run: `AuthState.SignedIn` may carry a null identity,
     * and "unknown" is not evidence of a mismatch.
     */
    private val ownsVault: suspend () -> Boolean = { true },
    /**
     * Called once at the top of every run, before anything is sent.
     *
     * The transport needs to know where a run begins: the vault row and the person set have no
     * cursor stream of their own and are fetched on the first page of each run, and "first page"
     * cannot be inferred from a cursor that is non-null from the second sync onward forever.
     */
    private val onRunStart: suspend () -> Unit = {},
    private val log: Log = NoopLog,
) {

    suspend fun runOnce(): SyncResult {
        if (!hasSession()) return SyncResult.NotSignedIn
        // Before anything is sent, and before the outbox is even read. See [ownsVault].
        if (!ownsVault()) {
            log.warn(
                LogEvent.SYNC_PUSH_REJECTED,
                logFields { put(LogKey.VAULT_ID, vaultId) },
            )
            return SyncResult.VaultNotTheSession
        }

        return try {
            onRunStart()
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
        } catch (e: SupabaseException) {
            // The pull path throws on every non-2xx. Left uncaught it would leave `runOnce`, leave
            // `doWork`, and WorkManager would turn a throwing worker into `Result.failure()` — so an
            // access token that expired mid-run, a PostgREST 502 or a 429 would burn the run with no
            // backoff at all. The push side has always classified these (`SupabasePush.classify`);
            // this is the same judgement on the read side.
            classify(e)
        } catch (e: IllegalArgumentException) {
            // A column `Wire` requires was absent — a server schema this build cannot read. Waiting
            // does not fix that, and the message is never logged: it would name columns, and the
            // logger takes structured fields only (`TECH.md` §6).
            log.warn(
                LogEvent.SYNC_PAGE_APPLY_FAILED,
                logFields { put(LogKey.VAULT_ID, vaultId) },
            )
            SyncResult.Rejected(e::class.simpleName ?: "wire")
        } catch (e: IllegalStateException) {
            log.warn(
                LogEvent.SYNC_PAGE_APPLY_FAILED,
                logFields { put(LogKey.VAULT_ID, vaultId) },
            )
            SyncResult.Transient(e::class.simpleName ?: "state")
        }
    }

    /**
     * Which HTTP failures are worth coming back for.
     *
     * Same shape as `SupabasePush.classify` and the same asymmetry: calling a permanent failure
     * transient costs a backoff schedule spent on something no amount of waiting fixes, and calling
     * a transient one permanent costs this run. Only the statuses that genuinely mean "the server
     * could not answer right now" retry.
     *
     * The status is logged; the body never is — it is a server error string, and the logger has no
     * free-text field precisely so that decision cannot be made at a call site.
     */
    private fun classify(e: SupabaseException): SyncResult {
        val transient = when {
            e.status == HttpStatusCode.Unauthorized -> true
            e.status == HttpStatusCode.RequestTimeout -> true
            e.status == HttpStatusCode.TooManyRequests -> true
            e.status.value >= 500 -> true
            else -> false
        }
        log.warn(
            LogEvent.SYNC_PAGE_APPLY_FAILED,
            logFields {
                put(LogKey.VAULT_ID, vaultId)
                put(LogKey.HTTP_STATUS, e.status.value)
            },
        )
        return if (transient) {
            SyncResult.Transient("http")
        } else {
            SyncResult.Rejected("http")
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
