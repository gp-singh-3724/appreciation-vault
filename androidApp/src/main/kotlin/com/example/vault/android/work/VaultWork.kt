package com.example.vault.android.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * When sync runs.
 *
 * Two shapes, and the difference between them is the whole scheduling story:
 *
 * - **Periodic**, on unmetered-agnostic connectivity, every six hours. This is the background
 *   catch-up. It is not urgent by definition: the vault reads from SQLite whether or not it has
 *   ever run today (`TECH.md` C1).
 * - **Expedited on demand**, when the owner has just done something or has just opened the app.
 *   Expedited because the alternative is the owner watching a hide they performed sit unsent, and
 *   because a reveal notification that arrives before its item does is worse than useless.
 *
 * `setExpedited` needs a fallback for the case where the app has no expedited quota left — the
 * quota is per-app and finite. Dropping to a normal-priority request is the right fallback: it runs
 * a little later, which is a delay, not a failure.
 */
object VaultWork {

    const val PERIODIC_SYNC = "vault.sync.periodic"
    const val ON_DEMAND_SYNC = "vault.sync.now"
    const val MEDIA_PREFETCH = "vault.media.prefetch"

    private val connected = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    /**
     * Blobs wait for a connection that is not being paid for by the megabyte, and for a battery
     * that is not about to die. Metadata does not: one message's text is a few hundred bytes and it
     * is the thing the owner actually came for.
     */
    private val cheapNetwork = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.UNMETERED)
        .setRequiresBatteryNotLow(true)
        .build()

    fun schedulePeriodic(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_SYNC,
            // KEEP, not UPDATE: re-enqueuing on every cold start would reset the period and a phone
            // that is opened often would never actually reach a periodic run.
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(connected)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                .build(),
        )
    }

    /** After a local write, or on resume. Coalesces: three taps enqueue one run. */
    fun syncNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            ON_DEMAND_SYNC,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(connected)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build(),
        )
    }

    /**
     * Blobs, after metadata.
     *
     * Enqueued by [SyncWorker] once a pull has completed, never before: an item's photo is
     * meaningless without the item, and fetching blobs first would spend the radio on bytes for
     * rows this device cannot yet render.
     */
    fun prefetchMedia(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            MEDIA_PREFETCH,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<MediaPrefetchWorker>()
                .setConstraints(cheapNetwork)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build(),
        )
    }

    fun cancelAll(context: Context) {
        val manager = WorkManager.getInstance(context)
        manager.cancelUniqueWork(PERIODIC_SYNC)
        manager.cancelUniqueWork(ON_DEMAND_SYNC)
        manager.cancelUniqueWork(MEDIA_PREFETCH)
    }
}
