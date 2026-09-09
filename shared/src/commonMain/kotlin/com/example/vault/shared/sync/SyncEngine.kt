package com.example.vault.shared.sync

import com.example.vault.shared.model.ClientEventId
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.platform.Log
import com.example.vault.shared.platform.LogEvent
import com.example.vault.shared.platform.LogKey
import com.example.vault.shared.platform.NoopLog
import com.example.vault.shared.platform.info
import com.example.vault.shared.platform.logFields

/** How a pull ended. */
data class PullOutcome(
    val vaultId: VaultId,
    val pagesApplied: Int,
    val rowsApplied: Int,
    /** True when the loop stopped on [SyncEngine.maxPagesPerRun] rather than catching up. */
    val stoppedEarly: Boolean,
    val cursor: String?,
)

/** How a push ended. Ops in [retryable] stay in the outbox; everything else is settled. */
data class PushOutcome(
    val accepted: List<ClientEventId>,
    val dropped: List<RejectedOp>,
    val retryable: List<RejectedOp>,
)

/**
 * Drives [SyncSession] over a [SyncApi]. Deliberately thin: every decision worth testing lives in
 * the session, this is the loop and the retry budget.
 *
 * `suspend` here is a language feature only — the module takes no coroutines dependency, so the
 * Android side is free to run this from WorkManager on whatever dispatcher it likes.
 */
class SyncEngine(
    private val api: SyncApi,
    private val store: LocalStore,
    private val log: Log = NoopLog,
    private val pageSize: Int = SyncSession.DEFAULT_PAGE_SIZE,
    /**
     * A bound on one run, not on the vault. Hitting it means "come back and keep going", never
     * "give up" — a vault that has been offline for months is exactly the case that must not be
     * abandoned halfway.
     */
    private val maxPagesPerRun: Int = 500,
) {

    suspend fun pull(vaultId: VaultId): PullOutcome {
        val session = SyncSession(vaultId, store, pageSize, log)
        var request = session.start()
        var pages = 0
        var rows = 0
        var cursor: String? = request.cursor

        while (true) {
            if (pages >= maxPagesPerRun) {
                return PullOutcome(vaultId, pages, rows, stoppedEarly = true, cursor = cursor)
            }
            val page = api.pull(request)
            rows += page.rowCount
            pages += 1
            when (val step = session.apply(page)) {
                is PullStep.Continue -> {
                    request = step.next
                    cursor = step.next.cursor
                }
                is PullStep.Done -> return PullOutcome(
                    vaultId = vaultId,
                    pagesApplied = pages,
                    rowsApplied = rows,
                    stoppedEarly = false,
                    cursor = step.cursor,
                )
            }
        }
    }

    /**
     * Sends the outbox. Nothing here writes to the local cache: the local row already carries the
     * owner's intent, and the authoritative value comes back on the next pull. That ordering is
     * what keeps a rejected push from leaving a phantom state on the device.
     */
    suspend fun push(batch: PushBatch): PushOutcome {
        if (batch.ops.isEmpty()) return PushOutcome(emptyList(), emptyList(), emptyList())

        log.info(
            LogEvent.SYNC_PUSH_STARTED,
            logFields {
                put(LogKey.VAULT_ID, batch.vaultId)
                put(LogKey.ROW_COUNT, batch.ops.size)
            },
        )

        val result = api.push(batch)
        val retryable = result.rejected.filter { it.reason.isRetryable }
        val dropped = result.rejected.filterNot { it.reason.isRetryable }

        log.info(
            LogEvent.SYNC_PUSH_ACCEPTED,
            logFields {
                put(LogKey.VAULT_ID, batch.vaultId)
                put(LogKey.ROW_COUNT, result.accepted.size)
            },
        )

        return PushOutcome(result.accepted, dropped, retryable)
    }
}
