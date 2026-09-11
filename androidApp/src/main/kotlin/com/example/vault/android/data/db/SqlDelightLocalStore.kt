package com.example.vault.android.data.db

import com.example.vault.android.data.LocalOnly
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.MediaObject
import com.example.vault.shared.model.Person
import com.example.vault.shared.model.Relationship
import com.example.vault.shared.model.SurfacingRule
import com.example.vault.shared.model.Tombstone
import com.example.vault.shared.model.Vault
import com.example.vault.shared.model.VaultCollection
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.model.Item
import com.example.vault.shared.sync.LocalStore
import com.example.vault.shared.sync.LocalWriter
import com.example.vault.shared.sync.SyncState
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The shared sync engine's [LocalStore], over SQLDelight.
 *
 * ### The one property this class exists to guarantee
 *
 * **A page and its cursor commit together or not at all.** [transaction] is a single SQLite
 * transaction, and `SyncSession` writes the rows and calls `writeSyncState` inside it. If the
 * cursor committed without the rows, those rows would be skipped **forever**, and silently
 * (`TECH.md` §5.2 cause 3). If the rows commit without the cursor, the next pull re-fetches them,
 * which the upserts absorb. One of those is free and the other is a message lost, so the
 * transaction boundary is drawn where it is.
 *
 * The denormalisation passes run inside the same transaction for the same reason: an item row
 * whose `author_display_name` was refreshed but whose page rolled back would be a reader showing a
 * name for a message that is not there.
 */
class SqlDelightLocalStore(
    private val db: VaultDatabase,
    /**
     * The owner's vault. One row in practice (`Vault.sq`), and it is the denormalisation scope for
     * a `person` change — `person` is not vault-scoped, so a renamed contributor carries no vault
     * id of its own to re-author against.
     */
    private val vaultId: VaultId,
    private val json: Json = Json { encodeDefaults = true; ignoreUnknownKeys = true },
) : LocalStore {

    override fun readSyncState(vaultId: VaultId): SyncState? =
        db.vaultQueries.selectSyncState(vaultId.value).executeAsOneOrNull()?.let { row ->
            SyncState(
                vaultId = VaultId(row.vault_id),
                cursor = row.cursor,
                epoch = row.epoch,
                lastPulledAt = row.last_pulled_at.timestamp(),
            )
        }

    override fun <T> transaction(body: LocalWriter.() -> T): T =
        db.transactionWithResult {
            val writer = Writer(db, vaultId, json)
            val result = writer.body()
            writer.settle()
            result
        }

    /**
     * The write side. Reachable only from inside [transaction], which is what makes persisting a
     * cursor outside a transaction unexpressible.
     */
    private class Writer(
        private val db: VaultDatabase,
        private val ownerVaultId: VaultId,
        private val json: Json,
    ) : LocalWriter {

        /**
         * Which vaults this transaction touched, and how. The denormalisation statements are a
         * scan each, so they run once at the end of the transaction rather than once per row — a
         * 200-row page costs two scans, not four hundred.
         */
        private val authorsDirty = LinkedHashSet<String>()
        private val mediaDirty = LinkedHashSet<String>()

        override fun upsertVault(vault: Vault) {
            db.vaultQueries.upsertVault(
                id = vault.id.value,
                owner_person_id = vault.ownerPersonId.value,
                prefs_unprompted_enabled = vault.surfacingPrefs.unpromptedEnabled,
                prefs_include_own = vault.surfacingPrefs.includeOwnMaterial,
                prefs_timezone = vault.surfacingPrefs.timezone.value,
                sync_epoch = vault.syncEpoch,
                purged_before = vault.purgedBefore.millis(),
                updated_at = vault.updatedAt.epochMillis,
            )
        }

        /**
         * Every item in the page, unconditionally — hidden, archived and rejected included.
         *
         * `TECH.md` §5.2 rule 1: the stream is never filtered on a mutable predicate, and neither
         * is this. A hidden item stays hidden because `selectReadable` filters it, not because it
         * was withheld from the cache. Withholding it is how a hide made on another device fails
         * to reach this one.
         *
         * `upsertItemFromServer` is `ON CONFLICT DO UPDATE` over a named list, never
         * `INSERT OR REPLACE`: replace would null `last_surfaced_at` and the same three messages
         * would cycle forever after every sync.
         */
        override fun upsertItem(item: Item) {
            db.itemQueries.upsertItemFromServer(
                id = item.id.value,
                vault_id = item.vaultId.value,
                type = item.type.wireName,
                author_person_id = item.authorPersonId?.value ?: keptLocalAuthor(item),
                authored_by_owner = item.authoredByOwner,
                provenance = item.provenance.wireName,
                body_what_happened = item.body?.whatHappened,
                body_why_it_mattered = item.body?.whyItMattered,
                body_lang = item.bodyLang.value,
                collection_id = item.collectionId?.value,
                prompt_id = item.promptId.value,
                prompt_version = item.promptVersion.toLong(),
                created_at = item.createdAt.epochMillis,
                event_date = item.eventDate.iso(),
                event_date_precision = item.eventDatePrecision.wireName,
                visibility = item.visibility.wireName,
                moderation_state = item.moderationState.wireName,
                revealed_at = item.revealedAt.millis(),
                consent_surfaceable_unprompted = item.consent.surfaceableUnprompted,
                consent_printable = item.consent.printable,
                consent_author_revocable = item.consent.authorRevocable,
                consent_receipt_hash = item.consent.revocationReceiptHash,
                updated_at = item.updatedAt.epochMillis,
                // The server's string, untouched: what the next field delta on this row will say
                // it was made against. See `updated_at_wire` in `Item.sq`.
                updated_at_wire = item.updatedAtWire,
            )

            // The join rows. The API layer resolves the COMPLETE ordered ref set for any item it
            // puts in a page (see SupabaseSyncApi), so replacing the set here is correct and is
            // what makes a photo detached server-side actually disappear locally. An item that
            // arrived with no refs resolved is left alone rather than stripped, because "I did not
            // look" and "there are none" are different facts and only one of them is a deletion.
            if (item.media.isNotEmpty()) {
                db.mediaQueries.deleteItemMediaFor(item.id.value)
                item.orderedMedia().forEach { ref ->
                    db.mediaQueries.upsertItemMedia(
                        item_id = item.id.value,
                        media_id = ref.mediaId.value,
                        ordinal = ref.ordinal.toLong(),
                    )
                }
                mediaDirty += item.vaultId.value
            }

            authorsDirty += item.vaultId.value
        }

        /**
         * The one column a pull may not null out, and the reason it would try.
         *
         * When the owner keeps somebody else's message they type a name into "Who wrote it", and
         * `VaultRepository.localContributorNamed` turns it into a `person` row —
         * `FEATURES.md` §3's accountless contributor. That row **cannot** exist server-side:
         * `0002_rls.sql`'s `person_insert_self` policy lets an owner insert only themself, and an
         * accountless contributor reaches `public.person` exclusively through
         * `submit_contribution`, the web path. So `SupabasePush.createItem` deliberately omits the
         * id (sending it would be a foreign-key violation, a `400`, an `INVALID`, and a **dropped
         * create** — the item lost server-side entirely), and the server therefore stores
         * `author_person_id = null` for that item.
         *
         * That null comes straight back on the next pull. Written back over the local id it would
         * take the name with it: [settle] runs `denormaliseAuthors` in this same transaction, and
         * that statement resolves `author_display_name` **from** `author_person_id`. The owner
         * would see the attribution for as long as it took the next sync to run, and then not.
         *
         * So a null from the server is read as *"the server has nothing to say about this"* rather
         * than as *"there is no author"* — but **only** when what the row already holds is a
         * local-only id. A server row that genuinely un-attributes an item still applies, because
         * the value it would overwrite is one the server itself issued.
         */
        private fun keptLocalAuthor(item: Item): String? =
            db.itemQueries.selectLocalAuthorPersonId(item.id.value)
                .executeAsOneOrNull()
                ?.takeIf { LocalOnly.isLocalPersonId(it) }

        override fun upsertPerson(person: Person) {
            db.partyQueries.upsertPerson(
                id = person.id.value,
                display_name = person.displayName,
                timezone = person.timezone.value,
                locale = person.locale.value,
                has_account = person.hasAccount,
            )
            // A renamed contributor must show their new name on every item they wrote, and
            // `person` carries no vault id to scope that by. The owner's vault is the scope; it is
            // the only one this device caches (`Vault.sq`: "one row in practice").
            authorsDirty += ownerVaultId.value
        }

        override fun upsertRelationship(relationship: Relationship) {
            db.partyQueries.upsertRelationship(
                vault_id = relationship.vaultId.value,
                person_id = relationship.personId.value,
                kind = relationship.kind.wireName,
                state = relationship.state.wireName,
                permissions = relationship.permissions.joinToString(",") { it.wireName },
                surfaceable_unprompted_default = relationship.surfaceableUnpromptedDefault,
                updated_at = relationship.updatedAt.epochMillis,
            )
            // `blocked` and `surfaceable_unprompted_default` are copied onto every item this
            // person wrote; the surfacing engine reads them from there and nowhere else.
            authorsDirty += relationship.vaultId.value
        }

        override fun upsertCollection(collection: VaultCollection) {
            db.collectionQueries.upsertCollection(
                id = collection.id.value,
                organizer_person_id = collection.organizerPersonId.value,
                recipient_person_id = collection.recipientPersonId.value,
                recipient_vault_id = collection.recipientVaultId.value,
                occasion = collection.occasion,
                deadline_at = collection.deadlineAt.millis(),
                reveal_local_date = collection.revealLocalDate.toIso8601(),
                reveal_local_time = collection.revealLocalTime.toIso8601(),
                reveal_timezone = collection.revealTimezone.value,
                reveal_at = collection.revealAt.millis(),
                state = collection.state.wireName,
                paid = collection.paid,
                currency = collection.currency,
                payment_provider = collection.paymentProvider,
                payment_ref = collection.paymentRef,
                updated_at = collection.updatedAt.epochMillis,
            )
        }

        override fun upsertMedia(media: MediaObject) {
            db.mediaQueries.upsertMedia(
                id = media.id.value,
                vault_id = media.vaultId.value,
                r2_key = media.r2Key,
                content_hash = media.contentHash,
                byte_size = media.byteSize,
                mime = media.mime,
                width = media.width?.toLong(),
                height = media.height?.toLong(),
                state = media.state.wireName,
                wrapped_object_key = media.wrappedObjectKey,
                key_version = media.keyVersion.toLong(),
                purge_after = media.purgeAfter.millis(),
                updated_at = media.updatedAt.epochMillis,
            )
            mediaDirty += media.vaultId.value
        }

        override fun upsertSurfacingRule(rule: SurfacingRule) {
            db.surfacingQueries.upsertRule(
                id = rule.id.value,
                vault_id = rule.vaultId.value,
                channel = rule.channel.wireName,
                enabled = rule.enabled,
                filter_json = json.encodeToString(
                    com.example.vault.shared.model.SurfacingFilter.serializer(),
                    rule.filter,
                ),
                weights_json = json.encodeToString(
                    ListSerializer(com.example.vault.shared.model.SurfacingWeight.serializer()),
                    rule.weights,
                ),
                quiet_start = rule.quietHours?.start?.toIso8601(),
                quiet_end = rule.quietHours?.end?.toIso8601(),
                blackouts_json = json.encodeToString(
                    ListSerializer(com.example.vault.shared.model.BlackoutDate.serializer()),
                    rule.blackoutDates,
                ),
                min_gap_hours = rule.minGapHours.toLong(),
                updated_at = rule.updatedAt.epochMillis,
            )
        }

        /**
         * Real removal only. Never called for archive or hide — those arrive in `items` as live
         * rows with a changed `visibility`, and a [Tombstone] has no field that could carry one.
         *
         * The tombstone row outlives the item so a page that arrives out of order cannot
         * resurrect it, and any outbox op still queued about the row is discarded so the outbox
         * cannot wedge on ops the server will only ever answer `NOT_FOUND` to.
         */
        override fun applyTombstone(tombstone: Tombstone) {
            db.tombstoneQueries.recordTombstone(
                id = tombstone.id.value,
                vault_id = tombstone.vaultId.value,
                deleted_at = tombstone.deletedAt.epochMillis,
                updated_at = tombstone.updatedAt.epochMillis,
                reason = tombstone.reason.wireName,
            )
            db.mediaQueries.deleteItemMediaFor(tombstone.id.value)
            db.itemQueries.deleteItem(tombstone.id.value)
            db.tombstoneQueries.discardOutboxFor(tombstone.id.value)
            mediaDirty += tombstone.vaultId.value
        }

        /**
         * A `sync_epoch` bump or a purge horizon. Everything cached goes, the vault row included —
         * which takes the surfacing prefs with it, so `prefs_unprompted_enabled` falls back to its
         * `0` default until the resync re-delivers the owner's real preference. That is the only
         * safe direction for that column to fail in: nothing surfaces unprompted while the owner's
         * actual choice is unknown.
         *
         * Everything cached — and nothing that only this device holds. The outbox is deliberately
         * **not** cleared: it is the owner's own unsent intent, which no server-side epoch bump
         * invalidates. Neither is a `media_object` row whose `r2_key` carries the `local:` prefix,
         * nor its `item_media` link: that is a photo the owner kept here that has not been
         * uploaded, the server has never heard of it, and the row is the only thing that names
         * the bytes on disk. `clearMedia` and `clearItemMedia` in `Media.sq` carry that predicate
         * so a resync rebuilds the cache from the server without taking the one thing the server
         * does not have.
         */
        override fun clearVault(vaultId: VaultId) {
            val id = vaultId.value
            db.itemQueries.clearItems(id)
            db.mediaQueries.clearMedia(id)
            db.mediaQueries.clearItemMedia()
            db.partyQueries.clearRelationships(id)
            db.partyQueries.clearPeople()
            db.collectionQueries.clearCollections(id)
            db.surfacingQueries.clearRules(id)
            db.tombstoneQueries.clearTombstones(id)
            db.vaultQueries.clearVaultRow(id)
            authorsDirty -= id
            mediaDirty -= id
        }

        override fun writeSyncState(state: SyncState) {
            db.vaultQueries.writeSyncState(
                vault_id = state.vaultId.value,
                cursor = state.cursor,
                epoch = state.epoch,
                last_pulled_at = state.lastPulledAt.millis(),
            )
        }

        /**
         * The denormalisation, once, at the end of the transaction and inside it.
         *
         * `denormaliseAuthors` copies the author's current name and standing onto their items and
         * `refreshMediaCounts` copies the photo count and cover. Both are what let the reader
         * render one message from one indexed row read with no join (`TECH.md` C1).
         */
        fun settle() {
            authorsDirty.forEach { db.itemQueries.denormaliseAuthors(it) }
            mediaDirty.forEach { db.itemQueries.refreshMediaCounts(it) }
            authorsDirty.clear()
            mediaDirty.clear()
        }
    }
}
