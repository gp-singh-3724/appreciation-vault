package com.example.vault.android.data.db

import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.VaultId

/**
 * The `vault` row on a device that has never synced.
 *
 * ## Why this has to exist
 *
 * Until now the **only** writer of the local `vault` row was the sync pull —
 * `SqlDelightLocalStore.upsertVault`, reached from `SyncSession` when a page carries the vault
 * object. Every other row an offline device writes (`item`, `person`, `relationship`, `outbox`)
 * carries `vault_id` as a plain column with no foreign key, so items written offline are perfectly
 * readable without it and nothing looked broken.
 *
 * One thing is not readable without it, and it is the one the product promises hardest.
 * `LocalVaultExportSource.snapshot` opens with
 *
 * ```
 * val vault = database.vaultQueries.selectVault(vaultId.value).executeAsOneOrNull() ?: return null
 * ```
 *
 * and a null snapshot is `ExportResult.Failed(NothingToExport)`. So on a device that has never
 * signed in — the device `AuthController.identityOrCreateLocal` exists for, and `TECH.md` C1's
 * whole point — "export everything, any time, **no account needed** to keep it" (`STRATEGY.md` §4)
 * would have produced *nothing at all*, for a vault full of items sitting on the same disk. That is
 * the failure the archive exists to prevent, so the row is written when the vault is opened rather
 * than waited for from a server this device may never talk to.
 *
 * ## What it does and does not claim
 *
 * Only what is actually known: the vault's own id and the owner it belongs to. The preferences are
 * the schema's own defaults — unprompted surfacing **off**, which is where it already effectively
 * was (`VaultRepository.surfacingPrefs` reads an absent row as `unpromptedEnabled = false`), so
 * nothing starts surfacing because of this row.
 *
 * `updated_at` is [NEVER_STAMPED]. That column is a **sync cursor stamp and only the server writes
 * one**; zero means "never stamped", so the first pull that carries this vault wins the upsert
 * outright instead of losing to a local clock. And the row is only ever written when there is none:
 * a real one that has been synced is never overwritten by this.
 */
object LocalVaultRow {

    /**
     * Write the `vault` row for [vaultId] if this database has none.
     *
     * @param timezone the zone quiet-hours maths is done in — the owner's, which on a device with
     *   no server row is this device's. Replaced by the server's value on the first pull.
     * @return true when a row was written, false when one was already there.
     */
    fun ensure(
        db: VaultDatabase,
        vaultId: VaultId,
        ownerPersonId: PersonId,
        timezone: String,
    ): Boolean {
        var written = false
        db.transaction {
            val existing = db.vaultQueries.selectVault(vaultId.value).executeAsOneOrNull()
            if (existing != null) return@transaction
            db.vaultQueries.upsertVault(
                id = vaultId.value,
                owner_person_id = ownerPersonId.value,
                // Off, exactly as an absent row already read. Nothing is surfaced unprompted until
                // the owner asks for it (`SurfacingPrefs`).
                prefs_unprompted_enabled = false,
                prefs_include_own = true,
                prefs_timezone = timezone,
                sync_epoch = INITIAL_EPOCH,
                purged_before = null,
                updated_at = NEVER_STAMPED,
            )
            written = true
        }
        return written
    }

    /** The schema's own default. A resync bumps it; a device that has never synced is at one. */
    private const val INITIAL_EPOCH = 1L

    /** `updated_at` is the server's cursor stamp. Zero is "the server has never stamped this". */
    private const val NEVER_STAMPED = 0L
}
