package com.example.vault.android.data.media

import android.content.Context
import com.example.vault.shared.model.MediaId
import java.io.File
import java.io.IOException

/**
 * Where blobs live on disk.
 *
 * `noBackupFilesDir`, not `filesDir`. Two reasons, and the second is the one that matters: an ADB
 * or cloud backup of the app would otherwise carry every photo in the vault out of the encrypted
 * database's protection and into a copy nobody is guarding (`TECH.md` §6.3 — the on-device copy is
 * the one that gets stolen). Prefetched blobs are also re-fetchable from R2, so backing them up
 * buys nothing even when it is safe.
 *
 * Files are named by media id, which is opaque, so the directory listing itself says nothing about
 * anyone. **No original filename ever reaches this directory** — a filename carries names, dates
 * and sometimes the contents of a message, and `TECH.md` §6 rules that class of leak out.
 *
 * ## Two areas, and the difference is ownership
 *
 * | area | what is in it | who may delete it |
 * | --- | --- | --- |
 * | the store | blobs a `media_object` row points at | only a real removal of that row |
 * | `staging/` | bytes the owner picked but has not kept yet | anything, at any time |
 *
 * The staging area exists because the composer picks a photo *before* the item it belongs to
 * exists, and the owner may close the composer without keeping anything. Writing the blob straight
 * into the store at pick time would leave a file no row references and no query can find, on a
 * phone, forever. Staging makes the cleanup trivially correct instead: nothing in `staging/` is
 * ever referenced by anything, so [clearStaging] can drop all of it without consulting the
 * database.
 */
class MediaBlobStore internal constructor(private val root: File) {

    constructor(context: Context) :
        this(File(context.applicationContext.noBackupFilesDir, DIRECTORY))

    private val staging: File get() = File(root, STAGING)

    // ---------------------------------------------------------------------------------------
    // The store
    // ---------------------------------------------------------------------------------------

    fun write(id: MediaId, mime: String, bytes: ByteArray): String =
        writeInto(root, id, mime, bytes)

    fun exists(id: MediaId, mime: String): Boolean = File(root, fileName(id, mime)).exists()

    /** Used only when a media row is really removed. Archive and hide keep their photos. */
    fun delete(id: MediaId, mime: String): Boolean = File(root, fileName(id, mime)).delete()

    // ---------------------------------------------------------------------------------------
    // Staging
    // ---------------------------------------------------------------------------------------

    /** Bytes the owner has picked. Nothing points at this file and nothing has to. */
    fun writeStaged(id: MediaId, mime: String, bytes: ByteArray): String =
        writeInto(staging, id, mime, bytes)

    /**
     * The owner kept the item: the staged blob becomes a stored one.
     *
     * A rename inside one directory tree, so it is atomic and costs nothing however large the
     * photo is. Returns the path the `media_object` row should carry.
     *
     * **Idempotent, and that is the whole point of the first branch.** `keep()` runs before
     * `addOwnItem`, so a second tap on Add — or a retry after `addOwnItem` threw — calls this
     * again with a [StagedPhoto] whose staged copy was already consumed by the first, successful
     * promotion. Deleting the destination first and *then* discovering the source is gone would
     * destroy the only copy of the owner's photo: the row written by the first attach survives
     * with `state = 'pending'` and `r2_key = 'local:…'`, which `selectPrefetchQueue` will never
     * re-fetch and no upload path exists to have backed up. So: nothing is deleted until the
     * source is known to exist, and a blob already in the store is simply reported as promoted.
     */
    fun promote(id: MediaId, mime: String): String {
        val from = File(staging, fileName(id, mime))
        val to = File(root, fileName(id, mime))
        if (!root.exists()) root.mkdirs()
        if (!from.exists()) {
            // Already promoted by an earlier call: the stored blob is the photo, return it.
            if (to.exists()) return to.absolutePath
            throw IOException("no staged media to promote")
        }
        if (to.exists()) to.delete()
        if (!from.renameTo(to)) {
            // A rename can only fail here for a reason that will also break the copy (a full
            // disk, a revoked directory). Reported rather than swallowed: the caller has not
            // written a row yet, so failing loudly leaves nothing half-done.
            throw IOException("could not promote staged media")
        }
        return to.absolutePath
    }

    /** The owner removed the photo, or closed the composer. */
    fun discardStaged(id: MediaId, mime: String): Boolean =
        File(staging, fileName(id, mime)).delete()

    /**
     * Drops everything staged.
     *
     * Safe to call at any moment, including at app start: a staged blob is by definition one no
     * row references. This is what stops a composer abandoned by a process death from leaving a
     * photo on the disk forever.
     */
    fun clearStaging() {
        staging.deleteRecursively()
    }

    // ---------------------------------------------------------------------------------------

    private fun writeInto(directory: File, id: MediaId, mime: String, bytes: ByteArray): String {
        if (!directory.exists()) directory.mkdirs()
        val target = File(directory, fileName(id, mime))
        // Written to a sibling and renamed, so a run killed mid-write can never leave a truncated
        // file that the reader would then render as a corrupt photo.
        val staging = File(directory, fileName(id, mime) + ".part")
        staging.writeBytes(bytes)
        if (!staging.renameTo(target)) {
            staging.delete()
            throw IOException("could not write media blob")
        }
        return target.absolutePath
    }

    private fun fileName(id: MediaId, mime: String): String = id.value + extensionFor(mime)

    private fun extensionFor(mime: String): String = when (mime.lowercase()) {
        "image/jpeg", "image/jpg" -> ".jpg"
        "image/png" -> ".png"
        "image/webp" -> ".webp"
        "image/heic", "image/heif" -> ".heic"
        "image/gif" -> ".gif"
        else -> ".bin"
    }

    companion object {
        private const val DIRECTORY = "vault-media"

        /** Nothing in here is referenced by any row. See the class KDoc. */
        private const val STAGING = "staging"

        /**
         * Drops every cached blob.
         *
         * Called only when the encrypted database is discarded: the blobs are named by media id and
         * nothing else knows which of them are still referenced once the metadata is gone, so keeping
         * them would leave orphaned photos on disk that no read path can reach and no prefetch will
         * ever clean up. They are re-fetchable from R2, which is why this is cheap.
         */
        fun deleteAll(context: Context) {
            File(context.applicationContext.noBackupFilesDir, DIRECTORY).deleteRecursively()
        }
    }
}
