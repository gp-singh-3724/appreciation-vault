package com.example.vault.shared.sync

import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.platform.Log
import com.example.vault.shared.platform.LogEvent
import com.example.vault.shared.platform.LogKey
import com.example.vault.shared.platform.NoopLog
import com.example.vault.shared.platform.info
import com.example.vault.shared.platform.logFields
import com.example.vault.shared.platform.warn

/** What to do after a page was handed to [SyncSession.apply]. */
sealed class PullStep {
    /** Ask for another page with this request. */
    data class Continue(val next: PullRequest) : PullStep()

    /** The stream is caught up. [cursor] is what is now persisted. */
    data class Done(val cursor: String?) : PullStep()
}

/**
 * The whole of the pull protocol, as a synchronous state machine.
 *
 * No transport, no coroutines, no I/O beyond the local store — so every correctness property the
 * sync layer has (cursor monotonicity, gap-freedom, transactional cursor advance, epoch
 * handling) is testable without a network or a database.
 *
 * The three rules from `TECH.md` §5.2 land here as follows:
 *
 * 1. *Never filter the stream.* [apply] writes every row in the page, whatever its `visibility`
 *    or `moderation_state`. It has no predicate and no way to acquire one. A hidden item stays
 *    hidden because the *read query* filters it, not because it was withheld from the stream.
 * 2. *Field deltas, never whole rows.* Enforced by [MutableField] on the push side.
 * 3. *Archive and hide are not tombstones.* [PullPage.items] and [PullPage.tombstones] are
 *    separate lists of separate types; a state change can only arrive as the former.
 */
class SyncSession(
    private val vaultId: VaultId,
    private val store: LocalStore,
    private val pageSize: Int = DEFAULT_PAGE_SIZE,
    private val log: Log = NoopLog,
) {
    init { require(pageSize > 0) { "page size must be positive" } }

    /** The epoch this session believes it is synced against. Null until the first page. */
    private var knownEpoch: Long? = null

    /** The last cursor successfully committed, decoded. Guards against a server replaying pages. */
    private var lastCursor: SyncCursor? = null

    private var pageIndex = 0

    /** The first request. Resumes from whatever this device already committed. */
    fun start(): PullRequest {
        val state = store.readSyncState(vaultId)
        knownEpoch = state?.epoch
        lastCursor = SyncCursorCodec.decode(state?.cursor)
        pageIndex = 0
        log.info(
            LogEvent.SYNC_PULL_STARTED,
            logFields {
                put(LogKey.VAULT_ID, vaultId)
                put(LogKey.EPOCH, state?.epoch ?: 0L)
                put(LogKey.FULL_RESYNC, state?.cursor == null)
            },
        )
        return PullRequest(vaultId, state?.cursor, pageSize)
    }

    /**
     * Applies one page and advances the cursor **in the same local transaction**.
     *
     * If the transaction throws, nothing is committed — not the rows and not the cursor — and the
     * next call to [start] resumes from the previous cursor, re-fetching this page. Repeating
     * work is free; skipping it is not.
     */
    fun apply(page: PullPage): PullStep {
        require(page.vaultId == vaultId) { "page belongs to a different vault" }

        if (requiresFullResync(page)) {
            store.transaction {
                clearVault(vaultId)
                writeSyncState(SyncState(vaultId, cursor = null, epoch = page.epoch))
            }
            knownEpoch = page.epoch
            lastCursor = null
            pageIndex = 0
            log.warn(
                LogEvent.SYNC_FULL_RESYNC_REQUIRED,
                logFields {
                    put(LogKey.VAULT_ID, vaultId)
                    put(LogKey.EPOCH, page.epoch)
                },
            )
            // Restart the stream from the beginning of the new epoch. The page just received was
            // built against an epoch this device can no longer reconcile with, so it is dropped.
            return PullStep.Continue(PullRequest(vaultId, cursor = null, limit = pageSize))
        }

        val next = SyncCursorCodec.decode(page.nextCursor)
        val previous = lastCursor
        // An empty, caught-up page legitimately hands back the cursor it was given; that is not a
        // stalled stream. A page that carries rows or claims more while failing to advance is.
        val stalled = next != null && previous != null && next <= previous &&
            (page.hasMore || page.rowCount > 0)
        if (stalled) {
            // The server handed back a cursor that does not advance. Applying it would loop
            // forever; refusing it leaves the committed cursor untouched and surfaces the bug.
            log.warn(
                LogEvent.SYNC_CURSOR_REJECTED,
                logFields {
                    put(LogKey.VAULT_ID, vaultId)
                    put(LogKey.PAGE_INDEX, pageIndex)
                    put(LogKey.ROW_COUNT, page.rowCount)
                },
            )
            return PullStep.Done(previous.encode())
        }

        store.transaction {
            // Order within the transaction is irrelevant to correctness — it all commits at once
            // — but referenced rows are written before the items that point at them so that a
            // reader mid-migration never sees a dangling media reference. The vault row is
            // written first for the same reason: everything else in the page hangs off it.
            page.vault?.let { upsertVault(it) }

            page.people.forEach { upsertPerson(it) }
            page.relationships.forEach { upsertRelationship(it) }
            page.collections.forEach { upsertCollection(it) }
            page.media.forEach { upsertMedia(it) }
            page.surfacingRules.forEach { upsertSurfacingRule(it) }

            // Every item, unconditionally. Hidden and archived rows are live rows and are cached
            // exactly as they arrive; the read queries decide what the owner sees.
            page.items.forEach { upsertItem(it) }

            // Real removal only.
            page.tombstones.forEach { applyTombstone(it) }

            writeSyncState(
                SyncState(
                    vaultId = vaultId,
                    cursor = page.nextCursor,
                    epoch = page.epoch,
                    lastPulledAt = latestStamp(page),
                ),
            )
        }

        knownEpoch = page.epoch
        lastCursor = next ?: previous
        pageIndex += 1

        log.info(
            LogEvent.SYNC_PAGE_APPLIED,
            logFields {
                put(LogKey.VAULT_ID, vaultId)
                put(LogKey.PAGE_INDEX, pageIndex)
                put(LogKey.ROW_COUNT, page.rowCount)
                put(LogKey.TOMBSTONE_COUNT, page.tombstones.size)
                put(LogKey.HAS_MORE, page.hasMore)
            },
        )

        return if (page.hasMore) {
            PullStep.Continue(PullRequest(vaultId, page.nextCursor, pageSize))
        } else {
            log.info(
                LogEvent.SYNC_PULL_COMPLETED,
                logFields {
                    put(LogKey.VAULT_ID, vaultId)
                    put(LogKey.PAGE_INDEX, pageIndex)
                },
            )
            PullStep.Done(page.nextCursor)
        }
    }

    /**
     * Two reasons to throw the cache away:
     *
     * - the vault's `sync_epoch` moved, which is the explicit "everyone start over" lever; or
     * - the server has purged tombstones from before our last pull, so we can no longer learn
     *   about rows that were removed while we were away.
     */
    private fun requiresFullResync(page: PullPage): Boolean {
        val epoch = knownEpoch
        if (epoch != null && epoch != page.epoch) return true

        val purgedBefore = page.purgedBefore ?: return false
        val lastPulled = store.readSyncState(vaultId)?.lastPulledAt ?: return false
        return lastPulled < purgedBefore
    }

    private fun latestStamp(page: PullPage): Timestamp? {
        var latest: Timestamp? = null
        fun consider(candidate: Timestamp) {
            val current = latest
            if (current == null || candidate > current) latest = candidate
        }
        page.vault?.let { consider(it.updatedAt) }
        page.items.forEach { consider(it.updatedAt) }
        page.tombstones.forEach { consider(it.updatedAt) }
        page.relationships.forEach { consider(it.updatedAt) }
        page.collections.forEach { consider(it.updatedAt) }
        page.media.forEach { consider(it.updatedAt) }
        page.surfacingRules.forEach { consider(it.updatedAt) }
        return latest ?: store.readSyncState(vaultId)?.lastPulledAt
    }

    companion object {
        /**
         * Metadata rows are small; the cost of a page is a round trip, not bytes. Blobs are
         * prefetched separately in the background (`TECH.md` §5).
         */
        const val DEFAULT_PAGE_SIZE: Int = 200
    }
}
