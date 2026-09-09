package com.example.vault.android.export

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.vault.android.auth.AuthConfig
import com.example.vault.android.auth.AuthController
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.VaultId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The export feature, end to end.
 *
 * ### The promise this keeps
 *
 * `STRATEGY.md` §4: *"Export everything, any time, no account needed to keep it."* All three
 * clauses are load-bearing and each one shows up in the code:
 *
 * · **everything** — archived and hidden items included, because `TECH.md` §5.2 says an archived
 *   item is still exportable, and photos included, because a vault of text is not the vault.
 * · **any time** — the local source needs no network and no session, so this works on a plane and
 *   works after the account is gone.
 * · **no account needed to keep it** — the archive opens in a browser with no app and no login.
 *
 * ### Why the destination is the Storage Access Framework
 *
 * `ACTION_CREATE_DOCUMENT` puts the file wherever the owner says: Drive, a memory card, a folder
 * they can find again. It needs **no storage permission at all**, which matters here beyond the
 * usual reasons — a runtime permission prompt in the middle of "get my dead mother's messages
 * off this phone" is precisely the wrong moment to ask for anything.
 *
 * Writing into the app's own directory and then sharing would be simpler and is worse: the copy
 * would still be inside the app, which is the thing the owner is trying to survive the loss of.
 */
class ExportController(
    context: Context,
    private val auth: AuthController? = null,
    /**
     * The open vault database, or null when there is none yet. A provider rather than an
     * instance because the database's lifecycle belongs to the data layer, not to export.
     */
    private val database: () -> VaultDatabase?,
    private val config: AuthConfig = AuthConfig.from(context),
    private val writer: VaultArchiveWriter = VaultArchiveWriter(),
) {

    private val appContext = context.applicationContext

    /**
     * What to call the file. Dated, lowercase, no spaces — it is going to be typed into a search
     * box on a laptop one day.
     */
    fun suggestedFileName(): String {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        return "vault-$today.zip"
    }

    /** The MIME type to hand `ActivityResultContracts.CreateDocument`. */
    val mimeType: String get() = "application/zip"

    /**
     * Build the archive and write it to [destination].
     *
     * [destination] is the `content://` URI the system file picker returned. Runs entirely on
     * [Dispatchers.IO]; a full vault with photos is not a main-thread operation.
     */
    suspend fun export(
        vaultId: VaultId,
        destination: Uri,
        onStage: (ExportStage) -> Unit = {},
    ): ExportResult = withContext(Dispatchers.IO) {
        onStage(ExportStage.PREPARING)

        val local = database()
        if (local == null) {
            ExportLog.record(ExportLog.Event.EXPORT_NOTHING_TO_EXPORT)
            return@withContext ExportResult.Failed(ExportFailure.NothingToExport)
        }

        onStage(ExportStage.GATHERING)
        val snapshot = gather(vaultId, local)
            ?: return@withContext ExportResult.Failed(ExportFailure.NothingToExport)

        try {
            val stream = appContext.contentResolver.openOutputStream(destination, "w")
                ?: return@withContext ExportResult.Failed(ExportFailure.CannotWrite)

            val mediaMissing = stream.use { writer.write(snapshot, it, onStage) }

            ExportLog.record(
                ExportLog.Event.EXPORT_WRITTEN,
                ExportLog.Field.ORIGIN,
                snapshot.origin,
            )
            ExportResult.Written(origin = snapshot.origin, mediaMissing = mediaMissing)
        } catch (_: FileNotFoundException) {
            ExportLog.record(ExportLog.Event.EXPORT_FAILED)
            ExportResult.Failed(ExportFailure.CannotWrite)
        } catch (_: IOException) {
            // A full disk, an ejected card, a Drive upload that gave up. All the same to the
            // owner: it did not save, and they should try somewhere else.
            ExportLog.record(ExportLog.Event.EXPORT_FAILED)
            ExportResult.Failed(ExportFailure.CannotWrite)
        } catch (_: SecurityException) {
            ExportLog.record(ExportLog.Event.EXPORT_FAILED)
            ExportResult.Failed(ExportFailure.CannotWrite)
        }
    }

    /**
     * Read the vault, preferring the server copy when one is reachable.
     *
     * The order here is deliberate and is the opposite of what it looks like it should be. The
     * **local snapshot is taken first and unconditionally**, for three reasons: it is the
     * fallback that always works, it is where the owner's display name comes from (the server's
     * `export_vault` projection has no room for it), and it is the only place that knows which
     * blobs this device actually holds. The server is then tried on top, and *any* failure at all
     * — offline, expired session, a 500 — keeps the local copy rather than failing the export. An
     * export that refuses to run because a server was unreachable would break the one promise
     * this feature exists to keep.
     */
    private suspend fun gather(vaultId: VaultId, local: VaultDatabase): ExportSnapshot? {
        val localSnapshot = LocalVaultExportSource(local).snapshot(vaultId) ?: return null

        val token = runCatching { auth?.accessToken() }.getOrNull() ?: return localSnapshot

        // The bytes of a blob only ever exist locally. R2 objects are reached through short-TTL
        // signed URLs that export_vault does not mint, and inventing an endpoint to mint them is
        // not this milestone's to do — so a server-sourced archive still carries this device's
        // photos, or honestly records that it could not.
        val localMediaPaths = localSnapshot.items
            .asSequence()
            .flatMap { it.media }
            .mapNotNull { blob -> blob.localPath?.let { blob.id to it } }
            .toMap()

        val remote = RemoteExportSource(
            baseUrl = config.baseUrl,
            anonKey = config.anonKey,
            accessToken = token,
            localMediaPaths = localMediaPaths,
        ).snapshot(vaultId)

        if (remote == null || remote.items.isEmpty()) {
            ExportLog.record(ExportLog.Event.EXPORT_FELL_BACK_TO_LOCAL)
            return localSnapshot
        }
        return remote.copy(ownerName = localSnapshot.ownerName)
    }

}

/**
 * Structured logging for export.
 *
 * Same discipline as [com.example.vault.android.auth.AuthLog] and the shared logger: closed enums
 * for the event and the field name, and **no string parameter anywhere**. An export log line
 * could otherwise carry a file path, a `content://` URI naming a Drive account, or — through an
 * exception message — a fragment of a message body. None of those may be written to disk
 * (`TECH.md` §6).
 *
 * TODO(shared) — fold [Event] into `com.example.vault.shared.platform.LogEvent` when that file is
 *  editable, and log through `systemLog()` instead.
 */
internal object ExportLog {

    private const val TAG = "vault"

    enum class Event {
        EXPORT_WRITTEN,
        EXPORT_FAILED,
        EXPORT_NOTHING_TO_EXPORT,
        EXPORT_FELL_BACK_TO_LOCAL,
    }

    enum class Field { ORIGIN }

    fun record(event: Event) {
        Log.i(TAG, event.name.lowercase())
    }

    fun record(event: Event, field: Field, value: Enum<*>) {
        Log.i(TAG, "${event.name.lowercase()} ${field.name.lowercase()}=${value.name.lowercase()}")
    }
}
