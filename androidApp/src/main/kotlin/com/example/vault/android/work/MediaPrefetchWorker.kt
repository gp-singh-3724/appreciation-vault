package com.example.vault.android.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.vault.AppBootstrap
import kotlinx.coroutines.CancellationException

/**
 * Blobs, in the background, after metadata.
 *
 * Runs only on an unmetered connection with the battery not low, and only after a pull has already
 * landed the rows the blobs belong to. A photo that has not arrived renders as a warm placeholder
 * (`DESIGN.md` §10), so being deferred for a week costs the owner a picture, never a message.
 *
 * A partial run is a success: whatever is left keeps its place in the queue and the next run picks
 * it up in the same order. Only a run that fetched nothing while there was something to fetch is
 * worth retrying, which is what stops a permanently-404ing object from holding the schedule open.
 *
 * Opens the vault itself when the process has none — see [SyncWorker] and [BackgroundVault] for
 * why `peek() ?: success` was a prefetch that never ran in any process WorkManager started.
 */
class MediaPrefetchWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val graph = try {
            AppBootstrap.vaultForBackground(applicationContext)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (@Suppress("TooGenericExceptionCaught") _: Throwable) {
            return Result.retry()
        } ?: return Result.success()

        // Rounds inside one run, rather than the worker re-enqueuing itself. A unique work request
        // enqueued with KEEP while its own previous instance is still RUNNING is discarded, so
        // self-rescheduling would silently stop after the first budget — the queue would drain a
        // dozen photos every six hours and no faster.
        var fetched = 0
        var failed = 0
        var remaining = true
        var round = 0
        while (remaining && round < MAX_ROUNDS && !isStopped) {
            val outcome = graph.prefetcher.run(graph.vault)
            fetched += outcome.fetched
            failed += outcome.failed
            remaining = outcome.remaining
            round += 1
        }

        // Retry only when there was work and none of it succeeded — a dead connection or an edge
        // that is down. A run that fetched some and failed some has made progress, and the failures
        // keep their place in the queue for next time.
        return if (fetched == 0 && failed > 0) Result.retry() else Result.success()
    }

    /** Never expedited today, but a worker that cannot run in the foreground is a trap left armed. */
    override suspend fun getForegroundInfo(): ForegroundInfo = VaultWork.foregroundInfo(applicationContext)

    private companion object {
        const val MAX_ROUNDS = 8
    }
}
