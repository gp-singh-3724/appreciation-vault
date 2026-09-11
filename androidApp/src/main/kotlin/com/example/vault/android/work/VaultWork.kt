package com.example.vault.android.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.vault.R
import java.util.Locale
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
 *
 * ### Expedited work on Android 8–11 is a foreground service, and it needs a notification
 *
 * On API 31+ an expedited request is an expedited job. On 26–30 WorkManager has no such thing and
 * runs the worker inside a foreground service instead — for which it calls
 * `getForegroundInfo()`, and the `CoroutineWorker` default **throws**. So on those versions every
 * `syncNow` failed before `doWork` ran, silently, and the on-demand sync never existed. Both
 * workers now hand back [foregroundInfo].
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

    /**
     * The notification a foreground-service run shows on Android 8–11.
     *
     * Quiet on purpose: low importance, no sound, no message content — the title is a sentence
     * about the vault being kept current and nothing else, because a notification is a lock-screen
     * surface (`TECH.md` §6). The channel is created here rather than at install time so a process
     * WorkManager started on its own has it too.
     *
     * The two-argument [ForegroundInfo] is deliberate. WorkManager's `SystemForegroundService`
     * declares no `foregroundServiceType`, and on API 29+ a type the manifest does not declare is
     * an `IllegalArgumentException` at `startForeground`; the untyped form is the one that
     * starts. API 34's requirement that a type be given does not reach this code: from API 31 an
     * expedited request is a job and this method is never called.
     */
    fun foregroundInfo(context: Context): ForegroundInfo {
        val app = context.applicationContext
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, WorkCopy.channelName(), NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) },
        )
        val notification = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(WorkCopy.syncTitle())
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .build()
        return ForegroundInfo(FOREGROUND_NOTIFICATION_ID, notification)
    }

    private const val CHANNEL_ID = "vault.sync"
    private const val FOREGROUND_NOTIFICATION_ID = 0x5A1C
}

/**
 * The one sentence the background work is allowed to say. English and Hindi, like `RevealCopy`;
 * never a count and never a word of anything in the vault.
 */
internal object WorkCopy {

    fun channelName(locale: Locale = Locale.getDefault()): String =
        if (isHindi(locale)) "वॉल्ट को ताज़ा रखना" else "Keeping your vault current"

    fun syncTitle(locale: Locale = Locale.getDefault()): String =
        if (isHindi(locale)) "आपका वॉल्ट ताज़ा किया जा रहा है" else "Keeping your vault up to date"

    private fun isHindi(locale: Locale): Boolean = locale.language == "hi"
}
