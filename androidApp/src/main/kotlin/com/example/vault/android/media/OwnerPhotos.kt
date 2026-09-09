package com.example.vault.android.media

import android.content.Context
import android.net.Uri
import com.example.vault.android.data.media.MediaBlobStore
import com.example.vault.android.data.media.MediaIngest
import com.example.vault.android.data.media.StagedPhoto
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.MediaId
import com.example.vault.shared.model.MediaRef
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.systemClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * The owner's photo, from the picker to the vault, as two calls.
 *
 * ── THE WIRING POINT ─────────────────────────────────────────────────────────────────────────
 *
 * The composer flow already exists in `AppVaultHost` and is one line short in each of two places
 * (that file is the app module's, not this area's, which is why the seam is a class rather than
 * an edit):
 *
 * ```
 * private val photos = OwnerPhotos(context, db, clock)          // once, beside the repository
 *
 * fun photoPicked(...)  { staged = photos.pick(mediaId, uri) }  // keep the StagedPhoto
 * fun add(draft)        { val ref = photos.keep(vault, item.id, staged)   // before addOwnItem
 *                         repo.addOwnItem(item.copy(media = listOf(ref))) }
 * fun clearPickedPhoto(){ photos.forget(staged) }
 * ```
 *
 * `MediaIngest.attach` writes `media_object` + `item_media`; `addOwnItem` re-upserts the same
 * link from `Item.media` and refreshes the cover. Both statements are idempotent, so the order
 * above is safe and so is the reverse.
 *
 * Nothing here uploads anything — there is no bucket to upload to, and [MediaIngest] says at
 * length what the missing half is and why no key is invented in its place.
 */
class OwnerPhotos(
    context: Context,
    db: VaultDatabase,
    clock: Clock = systemClock(),
    io: CoroutineDispatcher = Dispatchers.IO,
    blobs: MediaBlobStore = MediaBlobStore(context),
) {

    private val encoder = PhotoEncoder(context, io)
    private val ingest = MediaIngest(db, blobs, clock, io)

    /**
     * The picker returned a URI. Compresses it and puts the bytes in the staging area.
     *
     * Null when the image cannot be decoded or is too large for any upload to ever carry — the
     * composer should then say the photo could not be added, rather than showing one that is not
     * going to be kept.
     */
    suspend fun pick(mediaId: MediaId, uri: Uri): StagedPhoto? =
        encoder.encode(uri)?.let { ingest.stage(mediaId, it) }

    /** The owner kept the item. Returns the ref to hang on `Item.media`. */
    suspend fun keep(vaultId: VaultId, itemId: ItemId, staged: StagedPhoto, ordinal: Int = 0):
        MediaRef = ingest.attach(vaultId, itemId, staged, ordinal)

    /** Replaced, removed, or the composer was closed. */
    suspend fun forget(staged: StagedPhoto) = ingest.discard(staged)

    /** Call once at start-up: drops whatever a killed composer left behind. */
    suspend fun sweep() = ingest.sweepStaging()
}
