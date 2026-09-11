package com.example.vault.android.data.adopt

import com.example.vault.android.auth.VaultIdentity
import com.example.vault.android.data.db.LocalVaultRow
import com.example.vault.android.data.outbox.OutboxCodec
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.sync.PushOp

/**
 * Moving everything a device wrote into one vault onto another — the reconciliation
 * `AuthController.identityOrCreateLocal`'s own note asked for.
 *
 * ## The two vaults
 *
 * A phone that has never signed in opens a vault whose id it minted itself. That is what makes
 * `TECH.md` C1 true: the vault works with no account, and a note kept at 3am lands in a real
 * SQLCipher row rather than in a no-op. When the owner later signs in — or claims the collection
 * that was made for them — the server names a **different** vault. The local one is now a vault
 * the server has never heard of and never will; the server's is the one every device and every
 * export will read from now on.
 *
 * Two things can be true of the local vault at that moment, and they are handled differently:
 *
 * - **It is empty.** Nothing was ever kept in it. It is simply replaced: the local vault row and
 *   its cursor go, and the server's vault opens in its place. [Outcome.Replaced].
 * - **It is not.** Somebody wrote something into it before they signed in. Every one of those
 *   rows is re-parented onto the server's vault and every outbox op still owed for them is
 *   rewritten to name it, so the next sync pushes them where the server can keep them.
 *   [Outcome.Migrated]. Nothing is dropped. Losing a note somebody wrote before signing in is
 *   the one failure this product cannot have, and a row left under a vault id nothing will ever
 *   query again is exactly that failure, silently.
 *
 * ## What "re-parent" has to mean here
 *
 * More than one column. `vault_id` on seven tables is the obvious part; two are not:
 *
 * - **The owner's person id changes too.** The local identity's `personId` is a bare UUID this
 *   device made up — not a `local:` id, so `SupabasePush.createItem` would send it, and
 *   `item.author_person_id references person(id)` would reject it with a `400` that
 *   `SupabasePush.classify` reads as `INVALID` and the drain settles as **dropped**. Every item
 *   the owner authored is therefore re-attributed to the claimed person id, and so is every
 *   relationship row that named the old one.
 * - **The outbox carries ids inside its payloads.** A `create` op's `value_json` is the whole
 *   [com.example.vault.shared.model.Item], vault id and author included; an `event` op carries
 *   its vault id the same way; a `change` on the vault itself names it in `target_id`. Updating
 *   the `vault_id` column alone would push a row that still says the old vault. So every op is
 *   decoded, rewritten and re-encoded through the same [OutboxCodec] the drain uses.
 *
 * ## One transaction
 *
 * All of it commits or none of it does. A process killed halfway leaves the old vault exactly as
 * it was — every row still under the old id, the cached identity still the old one — and the
 * next sign-in or identity refresh runs this again from the start. The alternative, a half-moved
 * vault with the new identity persisted, is a vault that opens empty with the rows still on
 * disk; that is the shape of failure the instrumentation suite was created to catch.
 *
 * Idempotent: running it a second time for the same pair updates zero rows and reports
 * [Outcome.Replaced], because there is nothing left under the old id to move.
 */
object VaultMigration {

    /** What happened. The counts are for a log line and are never rendered (`DESIGN.md` §13). */
    sealed interface Outcome {
        /** The local vault held nothing; the server's simply takes its place. */
        data object Replaced : Outcome

        /** Rows were moved. Every one of them is now under the server's vault id. */
        data class Migrated(val items: Long, val outboxOps: Long) : Outcome
    }

    /**
     * True when nothing was ever kept in [vaultId] on this device: no item, no photo the server
     * has not got, and nothing still owed to the server.
     *
     * Checked, not assumed. An empty vault is the common case and the cheap one, but deciding it
     * from "the owner never signed in" would be wrong precisely on the device this exists for.
     */
    fun isEmpty(db: VaultDatabase, vaultId: VaultId): Boolean {
        val id = vaultId.value
        if (db.itemQueries.hasItems(id).executeAsOne()) return false
        if (db.mediaQueries.hasLocalMedia(id).executeAsOne()) return false
        return db.outboxQueries.countOutbox(id).executeAsOne() == 0L
    }

    /**
     * Move everything under [from] onto [to], in one transaction, and give [to] a `vault` row.
     *
     * @param timezone the device zone, for the vault row [LocalVaultRow.ensure] writes when the
     *   adopted vault has none yet. The first pull replaces it with the server's value.
     */
    fun adopt(
        db: VaultDatabase,
        from: VaultIdentity,
        to: VaultIdentity,
        timezone: String,
        codec: OutboxCodec = OutboxCodec(),
    ): Outcome {
        require(from.vaultId != to.vaultId) { "nothing to adopt: same vault" }
        val oldVault = from.vaultId.value
        val newVault = to.vaultId.value

        return db.transactionWithResult {
            val empty = isEmpty(db, from.vaultId)

            // The payloads first, while the rows still carry the old id: `selectAllOutbox` is
            // keyed on the vault id about to change.
            val ops = if (empty) 0L else rewriteOutbox(db, from, to, codec)
            val items = if (empty) 0L else countItems(db, from.vaultId)

            db.itemQueries.reparentItems(to = newVault, from = oldVault)
            db.itemQueries.reattributeAuthor(to = to.personId.value, from = from.personId.value)
            db.mediaQueries.reparentMedia(to = newVault, from = oldVault)
            db.outboxQueries.reparentOutbox(to = newVault, from = oldVault)
            db.outboxQueries.retargetOutbox(to = newVault, from = oldVault)
            db.partyQueries.dropRelationshipsAlreadyIn(from = oldVault, to = newVault)
            db.partyQueries.reparentRelationships(to = newVault, from = oldVault)
            db.partyQueries.reattributeRelationships(
                to = to.personId.value,
                from = from.personId.value,
            )
            db.collectionQueries.reparentCollections(to = newVault, from = oldVault)
            db.surfacingQueries.dropRulesAlreadyIn(from = oldVault, to = newVault)
            db.surfacingQueries.reparentRules(to = newVault, from = oldVault)
            db.surfacingQueries.reparentSurfacingEvents(to = newVault, from = oldVault)
            db.tombstoneQueries.reparentTombstones(to = newVault, from = oldVault)

            // The old vault's row and cursor describe a vault that no longer exists anywhere. The
            // cursor in particular must not survive: it was issued for a different stream.
            db.vaultQueries.clearSyncState(oldVault)
            db.vaultQueries.clearVaultRow(oldVault)

            // Written only when the adopted vault has no row yet; a row the sync has delivered
            // is never overwritten. Same rule as `AppBootstrap.installGraph`.
            LocalVaultRow.ensure(db, to.vaultId, to.personId, timezone)

            // The denormalised author columns were resolved against the old owner id and now
            // point at a person row that, until the first pull delivers it, does not exist
            // locally. Re-running the pass is what `SqlDelightLocalStore.settle` does after any
            // page for the same reason.
            db.itemQueries.denormaliseAuthors(newVault)

            if (empty) Outcome.Replaced else Outcome.Migrated(items = items, outboxOps = ops)
        }
    }

    /**
     * Rewrite every payload that names the old vault or the old owner. Returns how many ops were
     * touched. A row the codec cannot decode is left exactly as it is — the drain drops it on its
     * own terms (`OutboxStore.nextBatch`), and it is not this pass's job to decide that.
     */
    private fun rewriteOutbox(
        db: VaultDatabase,
        from: VaultIdentity,
        to: VaultIdentity,
        codec: OutboxCodec,
    ): Long {
        var touched = 0L
        db.outboxQueries.selectAllOutbox(from.vaultId.value).executeAsList().forEach { row ->
            val rewritten = when (val op = codec.decode(row)) {
                is PushOp.Create -> codec.encodeItem(
                    op.item.copy(
                        vaultId = to.vaultId,
                        authorPersonId = op.item.authorPersonId?.reattributed(from.personId, to.personId),
                    ),
                )

                is PushOp.Event -> codec.encodeEvent(op.event.copy(vaultId = to.vaultId))

                // A field delta's vault id lives in the `vault_id` column, which `reparentOutbox`
                // moves, and a delta on the vault row itself in `target_id`, which `retargetOutbox`
                // moves. Nothing in value_json names either. A removal carries only a reason.
                is PushOp.Change, is PushOp.Remove, null -> null
            }
            if (rewritten != null) {
                db.outboxQueries.rewriteOutboxValue(rewritten, row.client_event_id)
            }
            touched += 1
        }
        return touched
    }

    private fun countItems(db: VaultDatabase, vaultId: VaultId): Long =
        db.itemQueries.countItems(vaultId.value).executeAsOne()

    private fun PersonId.reattributed(from: PersonId, to: PersonId): PersonId =
        if (this == from) to else this
}
