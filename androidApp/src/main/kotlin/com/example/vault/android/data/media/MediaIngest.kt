package com.example.vault.android.data.media

import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.MediaId
import com.example.vault.shared.model.MediaRef
import com.example.vault.shared.model.MediaState
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.platform.Clock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/**
 * Bytes the owner added, on their way *in*.
 *
 * [MediaPrefetcher] is the other direction — blobs arriving from R2 — and the two deliberately
 * share [MediaBlobStore] and the same `media_object` columns rather than growing a second store
 * with its own idea of where a photo lives.
 *
 * ## What M3 left, and what this closes
 *
 * The composer could show a picked photo and the item kept the words written about it, but the
 * bytes went nowhere: no blob, no `media_object` row, and so nothing for `selectMediaForItem` to
 * return the moment the screen was left. This class is the **local half** of the fix — compress,
 * write the blob, write the row, link it — and it is the whole of what a device can honestly do
 * today.
 *
 * ## What is NOT here, and why it is not invented
 *
 * The upload is missing, because the thing it would upload to does not exist: there is no R2
 * bucket and no signed-upload endpoint in this build. The web contributor path shows exactly what
 * that endpoint has to be (`web/src/lib/server/media/tickets.ts`): the **server** mints the object
 * key and signs a descriptor, and `submit_contribution` inserts `r2_key` only from that signed
 * fact. A client that chose its own key could attach any object in the bucket to its own item —
 * that is the reason the descriptor is signed at all.
 *
 * So this class does not choose an `r2_key` and pretend. It writes [LOCAL_KEY_PREFIX] plus the
 * media id, and leaves `state = 'pending'`, which is the schema's own word for "no object exists
 * server-side yet". Nothing pushes that value anywhere: `SupabasePush.createItem` sends no media
 * fields at all, so the placeholder cannot reach a server and cannot be mistaken for a key.
 *
 * Three consequences, stated rather than hidden:
 *
 * - The photo is on **this device only** until an upload path exists. Another device signed into
 *   the same vault pulls the item and renders it with the warm placeholder (`DESIGN.md` §10),
 *   which is the same, correct behaviour as a blob that has not been prefetched yet.
 * - A **full resync** rebuilds the local cache from the server, and the server has never heard
 *   of this photo — so `clearMedia` and `clearItemMedia` (`Media.sq`) leave every row whose
 *   `r2_key` carries [LOCAL_KEY_PREFIX], and its `item_media` link, exactly where they are. The
 *   row is the only thing that names the blob on disk; dropping it would lose the only copy.
 * - The upload worker, when it is written, needs one query this module cannot add: a
 *   `selectPendingUploads` in `shared/.../Media.sq` over `state = 'pending' AND local_path IS NOT
 *   NULL`. Everything else it needs — bytes, size, hash, mime, dimensions — is already on the row
 *   this class writes.
 *
 * ## Nothing here logs
 *
 * There is no `MEDIA_INGEST_*` in `LogEvent` and this area does not own `:shared` to add one.
 * That is not a loss: `TECH.md` §6 forbids message content in logs, a photo is content, and a
 * failure here is reported to the caller as a failure rather than to logcat.
 */
class MediaIngest(
    private val db: VaultDatabase,
    private val blobs: MediaBlobStore,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
) {

    /**
     * The owner picked a photo. The bytes land in the staging area and nothing else happens.
     *
     * Staged rather than stored because the composer is still open: the owner may replace the
     * photo, remove it, or close the sheet without keeping anything, and a `media_object` row for
     * an item that was never written is a row nothing can ever reach.
     */
    suspend fun stage(mediaId: MediaId, encoded: EncodedImage): StagedPhoto = withContext(io) {
        val path = blobs.writeStaged(mediaId, encoded.mime, encoded.bytes)
        StagedPhoto(
            mediaId = mediaId,
            mime = encoded.mime,
            byteSize = encoded.bytes.size.toLong(),
            widthPx = encoded.widthPx,
            heightPx = encoded.heightPx,
            contentHash = sha256Hex(encoded.bytes),
            path = path,
        )
    }

    /**
     * The owner kept the item. The blob becomes a stored one and the two rows are written in a
     * single transaction.
     *
     * Returns the [MediaRef] to put on `Item.media`, so the create that
     * `VaultRepository.addOwnItem` enqueues carries the attachment too. That call re-upserts the
     * same `item_media` row and then refreshes `cover_media_id`; both statements are idempotent,
     * which is why writing the link here as well is safe and why the cover ends up correct
     * whichever order the caller uses.
     *
     * The blob is promoted **before** the rows and cleaned up if they fail, so the two failure
     * modes are the two survivable ones: nothing written at all, or a row whose blob is missing —
     * which every read path already treats as "the photo has not arrived yet".
     */
    suspend fun attach(
        vaultId: VaultId,
        itemId: ItemId,
        staged: StagedPhoto,
        ordinal: Int = 0,
    ): MediaRef = withContext(io) {
        val path = blobs.promote(staged.mediaId, staged.mime)
        try {
            db.transaction {
                db.mediaQueries.upsertMedia(
                    id = staged.mediaId.value,
                    vault_id = vaultId.value,
                    r2_key = LOCAL_KEY_PREFIX + staged.mediaId.value,
                    content_hash = staged.contentHash,
                    byte_size = staged.byteSize,
                    mime = staged.mime,
                    width = staged.widthPx.toLong(),
                    height = staged.heightPx.toLong(),
                    // The schema's own word for "no object exists server-side yet". It is also
                    // what keeps `selectPrefetchQueue` away from this row: that query wants
                    // `state = 'uploaded' AND local_path IS NULL`, and this is neither.
                    state = MediaState.PENDING.wireName,
                    // No KMS in this build, so no wrapped key to record. Left null rather than
                    // filled with something that would read as an envelope that exists.
                    wrapped_object_key = null,
                    key_version = KEY_VERSION,
                    purge_after = null,
                    // `updated_at` is a SYNC CURSOR STAMP and only the server writes one
                    // (`app.stamp()`). Zero means "never stamped", so the first pull that carries
                    // this row wins the upsert instead of losing to a local clock.
                    updated_at = NEVER_STAMPED,
                )
                // The only setter for `local_path`. Named for the prefetch path because that is
                // what wrote it first; what it means is "the local copy is at this path", which
                // is exactly as true for bytes that started here.
                db.mediaQueries.markPrefetched(path, clock.now().epochMillis, staged.mediaId.value)
                db.mediaQueries.upsertItemMedia(
                    item_id = itemId.value,
                    media_id = staged.mediaId.value,
                    ordinal = ordinal.toLong(),
                )
                db.itemQueries.refreshMediaCounts(vaultId.value)
            }
        } catch (failure: Throwable) {
            // A promoted blob with no row is unreachable and uncollectable. Undo it.
            blobs.delete(staged.mediaId, staged.mime)
            throw failure
        }
        MediaRef(mediaId = staged.mediaId, ordinal = ordinal)
    }

    /** The owner removed the photo or replaced it. Nothing referenced these bytes. */
    suspend fun discard(staged: StagedPhoto) = withContext(io) {
        blobs.discardStaged(staged.mediaId, staged.mime)
        Unit
    }

    /**
     * Drops anything left staged by a composer that never finished — a process death, a swipe
     * away, a crash. Safe at any moment; see [MediaBlobStore].
     */
    suspend fun sweepStaging() = withContext(io) { blobs.clearStaging() }

    companion object {
        /**
         * Not an object key. The real one is minted and signed by the server at upload time, and
         * a client-chosen key is precisely the hole `web/src/lib/server/media/tickets.ts` exists
         * to close. The prefix makes a placeholder impossible to mistake for the real thing in a
         * database dump.
         */
        const val LOCAL_KEY_PREFIX: String = "local:"

        private const val KEY_VERSION = 1L
        private const val NEVER_STAMPED = 0L

        /** Lowercase hex, so the column stays a plain `TEXT` the way the sync path writes it. */
        internal fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { byte -> "%02x".format(byte) }
    }
}

/**
 * Bytes ready to be stored: already compressed, already the exact bytes that will one day be
 * uploaded, so the hash and the size on the row are the hash and the size of the object.
 *
 * Platform-free on purpose — the Android decode lives in `android/media`, which keeps everything
 * below it testable on a plain JVM.
 */
class EncodedImage(
    val bytes: ByteArray,
    val mime: String,
    val widthPx: Int,
    val heightPx: Int,
)

/** A blob in the staging area, with everything the `media_object` row needs. */
data class StagedPhoto(
    val mediaId: MediaId,
    val mime: String,
    val byteSize: Long,
    val widthPx: Int,
    val heightPx: Int,
    /** SHA-256 of the stored bytes, lowercase hex. Integrity and, later, de-duplication. */
    val contentHash: String,
    /** Where the staged bytes are. Not a `media_object.local_path` until [MediaIngest.attach]. */
    val path: String,
) {
    val aspectRatio: Float
        get() = if (widthPx > 0 && heightPx > 0) widthPx.toFloat() / heightPx else 1f
}
