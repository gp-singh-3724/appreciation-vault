package com.example.vault.android.export

import com.example.vault.shared.model.VaultId

/**
 * What goes into an export archive.
 *
 * Flat, string-shaped and deliberately not the sync model. An export is a **document**, not a
 * database dump: it has to be readable in ten years by someone with no app, no account and quite
 * possibly no idea what a `prompt_id` is. So enums arrive here already resolved to the words
 * that will be written into the archive, and every id is carried only because a machine-readable
 * copy is also in the zip.
 */
data class ExportSnapshot(
    val vaultId: VaultId,
    /** ISO-8601, for the archive's own header. */
    val exportedAt: String,
    /** The owner's display name, if the local vault knows it. */
    val ownerName: String?,
    val items: List<ExportItem>,
    val people: List<ExportPerson>,
    /**
     * The raw `export_vault` JSON when the archive was built from the server, or a locally
     * composed equivalent when it was not. Written out verbatim as `vault.json`.
     */
    val machineReadable: String,
    /** Where the snapshot came from, which the README states plainly. */
    val origin: ExportOrigin,
)

/**
 * Which copy this archive was built from.
 *
 * Stated in the README rather than hidden, because it changes what the archive is. A [LOCAL]
 * archive is everything this phone has synced; a [SERVER] archive is everything the vault holds.
 * Somebody opening a backup years later deserves to know which one they are holding.
 */
enum class ExportOrigin {
    /** Built from the on-device SQLCipher vault. Works signed out, works on a plane. */
    LOCAL,

    /** Built from the `export_vault` RPC. Requires a session and a network. */
    SERVER,
}

/** One message, already flattened for writing. */
data class ExportItem(
    val id: String,
    /** `appreciation`, `note`, `photo`, `saved_message`, `milestone`, … */
    val type: String,
    /** The contributor's name, or null when the author is genuinely unknown. */
    val author: String?,
    /**
     * `FEATURES.md` §1.1's hard flag. The archive keeps others' words and the owner's own
     * material in separate sections because of it — never blended, never ranked.
     */
    val authoredByOwner: Boolean,
    /** The first half of the scaffold. Null for a pure-media item. */
    val whatHappened: String?,
    /** The second half. Never merged with the first — `PROMPTS.md` §2. */
    val whyItMattered: String?,
    /** BCP-47. Written into the HTML's `lang` so Devanagari and Gurmukhi shape correctly. */
    val bodyLang: String,
    /** When it was written, as an ISO date. */
    val createdOn: String,
    /** When the remembered thing happened, if it is known. Different from [createdOn]. */
    val eventDate: String?,
    /** `normal`, `archived` or `hidden`. Archived and hidden items are still exported. */
    val visibility: String,
    val media: List<ExportMedia>,
) {
    /** True when there is nothing to read — a photo the owner added with nothing written on it. */
    val hasWords: Boolean
        get() = !whatHappened.isNullOrBlank() || !whyItMattered.isNullOrBlank()
}

/** A person who wrote something, for the archive's own index. */
data class ExportPerson(
    val id: String,
    val displayName: String,
)

/**
 * One attached blob.
 *
 * [localPath] is null when the file has not been prefetched to this device. That is a normal
 * state, not an error — `Media.sq` prefetches by recency in the background — and the archive
 * records the absence honestly rather than pretending the photo does not exist.
 */
data class ExportMedia(
    val id: String,
    val mime: String,
    val byteSize: Long,
    val localPath: String?,
)

/**
 * How far along an export is.
 *
 * Note what this does **not** carry: a count, a percentage or an item total. `DESIGN.md` §13
 * forbids turning the vault into a number, and it does not stop being true because the number
 * happens to be a progress figure — "47 of 112 messages" is a score with a progress bar around
 * it. The screen renders a stage, in words.
 */
enum class ExportStage {
    PREPARING,

    /** Reading the vault, from the local database or from the server. */
    GATHERING,

    /** Writing text into the archive. */
    WRITING,

    /** Copying photos and other blobs in. The long part on a full vault. */
    COPYING_MEDIA,

    DONE,
}

/** How an export finished. */
sealed interface ExportResult {

    /**
     * The archive was written.
     *
     * [mediaMissing] is true when at least one blob had not been prefetched to this device and so
     * could not be included. The archive is still complete as text and says so in its README —
     * silently dropping a photo would be the worse failure.
     */
    data class Written(
        val origin: ExportOrigin,
        val mediaMissing: Boolean,
    ) : ExportResult

    data class Failed(val failure: ExportFailure) : ExportResult
}

/** Why an export did not finish. One honest sentence each, no stack traces on screen. */
sealed interface ExportFailure {

    /** The owner backed out of the file picker. Not an error; show nothing. */
    data object Cancelled : ExportFailure

    /** The destination could not be opened or written — a full disk, a removed SD card. */
    data object CannotWrite : ExportFailure

    /** There is no vault on this device yet. */
    data object NothingToExport : ExportFailure

    /** Something else. Carries no message: an exception's text can quote a file path. */
    data object Unknown : ExportFailure
}
