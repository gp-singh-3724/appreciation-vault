package com.example.vault.android.data.media

import android.content.Context
import com.example.vault.shared.model.MediaId
import java.io.File

/**
 * Where prefetched blobs live on disk.
 *
 * `noBackupFilesDir`, not `filesDir`. Two reasons, and the second is the one that matters: an ADB
 * or cloud backup of the app would otherwise carry every photo in the vault out of the encrypted
 * database's protection and into a copy nobody is guarding (`TECH.md` §6.3 — the on-device copy is
 * the one that gets stolen). The blobs are also re-fetchable from R2, so backing them up buys
 * nothing even when it is safe.
 *
 * Files are named by media id, which is opaque, so the directory listing itself says nothing about
 * anyone.
 */
class MediaBlobStore(context: Context) {

    private val root: File = File(context.applicationContext.noBackupFilesDir, DIRECTORY)

    fun write(id: MediaId, mime: String, bytes: ByteArray): String {
        if (!root.exists()) root.mkdirs()
        val target = File(root, fileName(id, mime))
        // Written to a sibling and renamed, so a run killed mid-write can never leave a truncated
        // file that the reader would then render as a corrupt photo.
        val staging = File(root, fileName(id, mime) + ".part")
        staging.writeBytes(bytes)
        staging.renameTo(target)
        return target.absolutePath
    }

    fun exists(id: MediaId, mime: String): Boolean = File(root, fileName(id, mime)).exists()

    /** Used only when a media row is really removed. Archive and hide keep their photos. */
    fun delete(id: MediaId, mime: String): Boolean = File(root, fileName(id, mime)).delete()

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
