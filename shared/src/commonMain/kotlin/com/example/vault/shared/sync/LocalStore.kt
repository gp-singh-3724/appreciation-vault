package com.example.vault.shared.sync

import com.example.vault.shared.model.Item
import com.example.vault.shared.model.MediaObject
import com.example.vault.shared.model.Person
import com.example.vault.shared.model.Relationship
import com.example.vault.shared.model.SurfacingRule
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Tombstone
import com.example.vault.shared.model.Vault
import com.example.vault.shared.model.VaultCollection
import com.example.vault.shared.model.VaultId

/** What this device has already pulled. One row per vault. */
data class SyncState(
    val vaultId: VaultId,
    /** Opaque cursor, exactly as the server issued it. Null before the first successful page. */
    val cursor: String?,
    /** The `sync_epoch` the cursor belongs to. A mismatch means everything local is stale. */
    val epoch: Long,
    val lastPulledAt: Timestamp? = null,
)

/**
 * The local read cache, from the sync engine's point of view.
 *
 * Implemented over SQLDelight on each platform. Kept as an interface here so the engine's
 * correctness is testable without a database, and so `shared` compiles before the SQLDelight
 * plugin is wired in.
 */
interface LocalStore {

    fun readSyncState(vaultId: VaultId): SyncState?

    /**
     * Runs [body] in a single local transaction, committing on normal return and rolling back if
     * it throws.
     *
     * **This is the only way to reach a [LocalWriter].** Applying a page and persisting its
     * cursor must happen atomically — if the rows commit and the cursor does not, the next pull
     * repeats work (harmless); if the cursor commits and the rows do not, those rows are skipped
     * **forever** (`TECH.md` §5.2 cause 3, and it is silent). Putting `writeSyncState` on the
     * writer rather than the store makes persisting a cursor outside a transaction unexpressible.
     */
    fun <T> transaction(body: LocalWriter.() -> T): T
}

/** The write side, reachable only inside [LocalStore.transaction]. */
interface LocalWriter {

    /**
     * The tenant row, including the flattened surfacing prefs the surfacing engine gates on and
     * does all its local-time maths in. Backed by `upsertVault` in `Vault.sq`.
     */
    fun upsertVault(vault: Vault)

    fun upsertItem(item: Item)

    fun upsertPerson(person: Person)

    fun upsertRelationship(relationship: Relationship)

    fun upsertCollection(collection: VaultCollection)

    fun upsertMedia(media: MediaObject)

    fun upsertSurfacingRule(rule: SurfacingRule)

    /**
     * Real removal. Deletes the row and records the tombstone so a later page cannot resurrect
     * it out of order. Never called for archive or hide.
     */
    fun applyTombstone(tombstone: Tombstone)

    /**
     * Drops every cached row for the vault. Only after a `sync_epoch` bump or a purge horizon —
     * and only in the same transaction that writes the complete replacement: [SyncSession] holds
     * every page of a resync until the last one has arrived, so a reader sees the old vault or
     * the new one and never the gap between.
     *
     * The `vault` row goes too (`clearVaultRow` in `Vault.sq`), and the resync re-delivers it.
     * Between the two, `prefs_unprompted_enabled` is back at its `0` default — nothing surfaces
     * unprompted until the owner's real preference has arrived again, which is the only safe
     * direction for that column to fail in.
     *
     * **What must survive:** anything the server has never held. The outbox — the owner's own
     * unsent intent — and any media row this device created for a photo that has not been
     * uploaded (`r2_key` under the `local:` prefix). A resync rebuilds the cache *from the
     * server*; it must not take with it the only copy of something the server does not have.
     */
    fun clearVault(vaultId: VaultId)

    fun writeSyncState(state: SyncState)
}
