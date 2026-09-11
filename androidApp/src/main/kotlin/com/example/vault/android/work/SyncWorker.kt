package com.example.vault.android.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.vault.AppBootstrap
import com.example.vault.android.data.sync.SyncResult
import kotlinx.coroutines.CancellationException

/**
 * The background sync.
 *
 * ### Nothing on the read path waits for this
 *
 * `TECH.md` C1: the local database is the read source of truth and the network is an optimisation.
 * This worker failing, being deferred by Doze, or never having run at all changes what is *in* the
 * vault, not whether the vault opens. There is no UI state anywhere that says "syncing", because
 * there is no moment at which the owner is supposed to wait for it.
 *
 * ### It opens the vault itself
 *
 * This used to be `VaultDataGraph.peek() ?: return Result.success()`, and `peek()` is only ever
 * non-null in a process where `MainActivity` has composed. WorkManager starts its own processes —
 * after a reboot, on the periodic tick, when connectivity returns — and in every one of them this
 * worker returned success having done nothing. See [BackgroundVault] and
 * [AppBootstrap.vaultForBackground]: the vault is now opened from the persisted identity, exactly
 * as the Activity would open it, and the worker declines only on a device that holds none.
 *
 * ### Retry means retry, failure means stop
 *
 * `Result.retry()` for anything transient — no network, a 5xx, a 429, an expired token, a dropped
 * socket, a vault that would not open this time — so WorkManager's exponential backoff handles it.
 * `Result.success()` when there is no session: not being signed in is not a failure to back off
 * from, and returning retry would burn the backoff schedule on something no amount of waiting
 * fixes. `Result.failure()` only for a server answer that will not change — the run ends, and the
 * next scheduled run starts clean.
 *
 * The driver classifies all three; nothing is left to reach here as a thrown exception, because
 * WorkManager turns a throwing `doWork` into failure and a transport error would then never retry.
 */
class SyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // A vault that would not open THIS time — the Keystore not answering yet after a reboot is
        // the common case — is a retry, not a failure: the rows are on disk and the next attempt
        // is a minute away. Null is different: this device holds no vault, and there is nothing
        // to come back for.
        val graph = try {
            AppBootstrap.vaultForBackground(applicationContext)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (@Suppress("TooGenericExceptionCaught") _: Throwable) {
            return Result.retry()
        } ?: return Result.success()

        return when (graph.syncDriver.runOnce()) {
            is SyncResult.Completed -> {
                // The reveal predicate is evaluated against a captured instant, so a page that
                // brought in an item whose reveal has already fired needs the reader's `now` moved
                // before it will show. Cheap, and it is the difference between a birthday message
                // appearing at midnight and appearing whenever something else happened to change.
                graph.repository.refreshNow()

                // Blobs only after metadata (`TECH.md` §5). An item whose photo has not arrived is
                // a complete item with a warm placeholder; an item that has not arrived is nothing.
                VaultWork.prefetchMedia(applicationContext)
                Result.success()
            }

            SyncResult.NotSignedIn -> Result.success()

            // The session belongs to another vault, so there was nothing this run could legally
            // send. Waiting does not change that — only a reconciliation does — and the outbox is
            // untouched and still queued. Success, for the same reason as not being signed in.
            SyncResult.VaultNotTheSession -> Result.success()

            // The session's own vault is one the server never issued — a refused claim left the
            // phone signed in over its device-local vault. Pushing would drop every op; a claim
            // or a provision, not time, is what changes it. Success, as above.
            SyncResult.VaultNotIssued -> Result.success()

            is SyncResult.Transient -> Result.retry()

            is SyncResult.Rejected -> Result.failure()
        }
    }

    /** See [VaultWork.foregroundInfo]: required on API 26–30 for an expedited request to run at all. */
    override suspend fun getForegroundInfo(): ForegroundInfo = VaultWork.foregroundInfo(applicationContext)
}
