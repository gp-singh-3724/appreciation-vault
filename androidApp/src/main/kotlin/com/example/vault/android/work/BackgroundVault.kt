package com.example.vault.android.work

import com.example.vault.android.auth.VaultIdentity

/**
 * How a process WorkManager started finds its vault.
 *
 * Three steps, and the order is the whole fix for a sync that never ran:
 *
 * 1. the graph this process already has, if the Activity opened one;
 * 2. otherwise the identity **persisted on disk** — restored, never minted, because a device that
 *    has not opened the app has nothing to sync;
 * 3. otherwise nothing: not an error, just a device with no vault yet.
 *
 * `SyncWorker` and `MediaPrefetchWorker` used to stop at step 1. In every process WorkManager
 * starts itself — after a reboot, on the six-hourly tick, when the network comes back — step 1 is
 * empty by construction, so the background sync was a no-op and the offline vault was only ever as
 * fresh as the last time the owner opened the app. `TECH.md` C1 makes the local database the read
 * source of truth; a source of truth that only updates while someone is looking at it is not one.
 *
 * Generic over the graph type so the rule is a plain JVM test (`BackgroundVaultTest`), with no
 * `Context` and no WorkManager in it.
 */
internal object BackgroundVault {

    suspend fun <G : Any> resolve(
        peek: () -> G?,
        restore: suspend () -> VaultIdentity?,
        install: suspend (VaultIdentity) -> G,
    ): G? {
        peek()?.let { return it }
        val identity = restore() ?: return null
        return install(identity)
    }
}
