package com.example.vault.android.data.media

import com.example.vault.shared.db.SelectPrefetchQueue
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.MediaId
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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** What a prefetch run did. Consumed by the worker's retry decision, never by the UI. */
data class PrefetchOutcome(
    val fetched: Int,
    val failed: Int,
    val remaining: Boolean,
)

/** One blob to fetch. */
data class PrefetchTarget(
    val id: MediaId,
    val r2Key: String,
    val byteSize: Long,
    val mime: String,
    /** True when this is the item's first photo — the one the reader renders. */
    val isCover: Boolean,
)

/**
 * Blobs, after metadata.
 *
 * ### The metadata path is never blocked on a blob
 *
 * `TECH.md` §5: metadata syncs first, blobs prefetch in the background. An item whose photo has not
 * arrived is a complete, readable item with a warm placeholder where the picture goes
 * (`DESIGN.md` §10 — never a grey box, never a spinner). Nothing in the read path waits on this
 * class, and this class holds no lock the read path needs.
 *
 * ### The order
 *
 * Recency first: `selectPrefetchQueue` joins through to the item and orders by `i.created_at DESC`,
 * over blobs that are `uploaded`, not yet local, and attached to an item the owner can actually
 * read. Nothing pending, nothing quarantined, nothing behind moderation or an unfired reveal.
 *
 * Then the second key. `TECH.md` §5 says "recency **and favourites**", and v1 has no favourite flag
 * — the schema deliberately carries no such column, because the obvious implementation of
 * favourites is a count of them and `DESIGN.md` §13 forbids counters. The honest stand-in, and the
 * one that actually changes what the owner sees, is **cover photos first**: `item.cover_media_id` is
 * the photo the reader renders for that item, so fetching covers ahead of second and third
 * attachments is what makes the next message the owner opens already have its picture. Secondary
 * photos follow, still newest-first.
 */
class MediaPrefetcher(
    private val db: VaultDatabase,
    private val blobs: MediaBlobStore,
    private val fetch: BlobFetcher,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    private val log: Log = NoopLog,
) {

    /**
     * Fetches at most [budget] blobs.
     *
     * A budget rather than "everything" because this runs on someone else's battery and someone
     * else's data plan. Whatever is left is picked up by the next run, in the same order.
     */
    suspend fun run(
        vaultId: VaultId,
        at: Timestamp = clock.now(),
        budget: Int = DEFAULT_BUDGET,
    ): PrefetchOutcome = withContext(io) {
        val queue = orderedQueue(vaultId, at, budget)
        if (queue.isEmpty()) return@withContext PrefetchOutcome(0, 0, remaining = false)

        log.info(
            LogEvent.MEDIA_PREFETCH_STARTED,
            logFields {
                put(LogKey.VAULT_ID, vaultId)
                put(LogKey.ROW_COUNT, queue.size)
            },
        )

        var fetched = 0
        var failed = 0
        for (target in queue) {
            val bytes = runCatching { fetch.fetch(target) }.getOrNull()
            if (bytes == null) {
                failed += 1
                log.warn(
                    LogEvent.MEDIA_PREFETCH_FAILED,
                    logFields {
                        put(LogKey.VAULT_ID, vaultId)
                        put(LogKey.MEDIA_ID, target.id)
                        put(LogKey.BYTE_SIZE, target.byteSize)
                    },
                )
                continue
            }
            // A full disk fails one blob, not the run. The item stays complete with its warm
            // placeholder (`DESIGN.md` §10) and the next run picks the blob up again, because
            // nothing was marked.
            val path = runCatching { blobs.write(target.id, target.mime, bytes) }.getOrNull()
            if (path == null) {
                failed += 1
                log.warn(
                    LogEvent.MEDIA_PREFETCH_FAILED,
                    logFields {
                        put(LogKey.VAULT_ID, vaultId)
                        put(LogKey.MEDIA_ID, target.id)
                        put(LogKey.BYTE_SIZE, target.byteSize)
                    },
                )
                continue
            }
            db.mediaQueries.markPrefetched(path, clock.now().epochMillis, target.id.value)
            fetched += 1
            log.info(
                LogEvent.MEDIA_PREFETCH_COMPLETED,
                logFields {
                    put(LogKey.VAULT_ID, vaultId)
                    put(LogKey.MEDIA_ID, target.id)
                    put(LogKey.BYTE_SIZE, target.byteSize)
                },
            )
        }

        PrefetchOutcome(
            fetched = fetched,
            failed = failed,
            // A full budget means the queue was at least this long; come back for the rest.
            remaining = queue.size >= budget,
        )
    }

    /**
     * The queue, in fetch order. Pure enough to test: it takes rows and a cover-id set and returns
     * an order, with no I/O of its own.
     */
    internal fun orderedQueue(vaultId: VaultId, at: Timestamp, budget: Int): List<PrefetchTarget> {
        // Ask for more than the budget so the cover-first reordering has something to reorder. A
        // budget-sized window that happened to contain only secondary photos would otherwise fetch
        // them ahead of a cover sitting one row below the cut.
        val window = (budget * WINDOW_FACTOR).coerceAtMost(MAX_WINDOW)
        val rows = db.mediaQueries
            .selectPrefetchQueue(vaultId.value, at.epochMillis, window.toLong())
            .executeAsList()
        return order(rows, coverIds(vaultId, at)).take(budget)
    }

    /**
     * The cover photo of every readable item.
     *
     * Read off `item.cover_media_id`, the denormalised column `refreshMediaCounts` filled in inside
     * the transaction that applied the last sync page. That is one indexed scan of the reader's own
     * index, rather than a join per blob — the same reason the reader itself renders from one row.
     */
    private fun coverIds(vaultId: VaultId, at: Timestamp): Set<String> =
        db.itemQueries
            // The mapper's type parameter is bound to `Any`, so an item with no cover comes back as
            // an empty string rather than as null and is dropped here.
            .selectReadable(vaultId.value, at.epochMillis) { _, _, _, _, _, _, _, _, _, _, _, _, _,
                _, _, _, _, _, _, _, _, _, _, _, _, _, coverMediaId, _, _, _ ->
                coverMediaId.orEmpty()
            }
            .executeAsList()
            .filterTo(HashSet()) { it.isNotEmpty() }

    companion object {
        /**
         * Small on purpose. A phone on a bad connection at 3am should spend its radio on the next
         * message's photo, not on a hundred of them.
         */
        const val DEFAULT_BUDGET: Int = 12

        private const val WINDOW_FACTOR = 4
        private const val MAX_WINDOW = 200

        /**
         * Recency is already the SQL order; this is the stable second key.
         *
         * `sortedBy` is stable in Kotlin, so items keep their newest-first order inside each tier
         * and only the tier boundary moves.
         */
        internal fun order(
            rows: List<SelectPrefetchQueue>,
            coverIds: Set<String>,
        ): List<PrefetchTarget> = rows
            .map { row ->
                PrefetchTarget(
                    id = MediaId(row.id),
                    r2Key = row.r2_key,
                    byteSize = row.byte_size,
                    mime = row.mime,
                    isCover = row.id in coverIds,
                )
            }
            .sortedBy { if (it.isCover) 0 else 1 }
    }
}

/** Where the bytes come from. Separated so the ordering and the bookkeeping are testable. */
fun interface BlobFetcher {
    /** Returns null when the blob could not be fetched. Never throws for an ordinary 404. */
    suspend fun fetch(target: PrefetchTarget): ByteArray?
}
