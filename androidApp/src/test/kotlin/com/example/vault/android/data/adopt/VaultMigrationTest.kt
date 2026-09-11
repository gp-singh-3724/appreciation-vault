package com.example.vault.android.data.adopt

import com.example.vault.android.auth.VaultIdentity
import com.example.vault.android.data.LocalOnly
import com.example.vault.android.data.db.LocalVaultRow
import com.example.vault.android.data.db.TestVault
import com.example.vault.android.data.outbox.OutboxCodec
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.android.data.repo.VaultRepository
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.Consent
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.ItemBody
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.ItemType
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.MediaRef
import com.example.vault.shared.model.MediaId
import com.example.vault.shared.model.MediaState
import com.example.vault.shared.model.ModerationState
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.PromptId
import com.example.vault.shared.model.Provenance
import com.example.vault.shared.model.SurfacingChannel
import com.example.vault.shared.model.SurfacingOutcome
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.platform.FixedClock
import com.example.vault.shared.platform.UuidGenerator
import com.example.vault.shared.sync.PushOp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A device-local vault, taken onto the vault the server issued.
 *
 * `AuthController.identityOrCreateLocal` mints a vault so a phone with no account still has one
 * to write into. The moment the server names a different vault — a sign-in, a claim — everything
 * under the local id has to move onto the server's, or it sits on disk under a `vault_id` nothing
 * will ever query again: the same shape as the note that was "kept" and lost, one layer down.
 *
 * Two cases, and they are the two the product needs to be true: an **empty** local vault is
 * simply replaced, and a **non-empty** one is migrated — every row, every outbox op, and the ids
 * *inside* the outbox payloads — never dropped.
 */
class VaultMigrationTest {

    private val db: VaultDatabase = TestVault.database()
    private val clock = FixedClock(Timestamp(1_700_000_000_000L))
    private val codec = OutboxCodec()

    /** What `identityOrCreateLocal` minted: two bare UUIDs the device made up. */
    private val local = VaultIdentity(
        personId = PersonId("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"),
        vaultId = VaultId("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"),
    )

    /** What the server resolved — the collection's recipient row and the vault it owns. */
    private val claimed = VaultIdentity(
        personId = PersonId("cccccccc-cccc-4ccc-8ccc-cccccccccccc"),
        vaultId = VaultId("dddddddd-dddd-4ddd-8ddd-dddddddddddd"),
    )

    private fun repository(identity: VaultIdentity) = VaultRepository(
        db = db,
        vaultId = identity.vaultId,
        outbox = OutboxStore(db),
        clock = clock,
        uuids = SequentialUuids(),
        io = Dispatchers.Unconfined,
    )

    private fun openLocalVault() {
        // What `AppBootstrap.installGraph` writes on a device that has never synced.
        LocalVaultRow.ensure(db, local.vaultId, local.personId, timezone = "Asia/Kolkata")
    }

    // ---------------------------------------------------------------------------------------
    // Empty: replaced
    // ---------------------------------------------------------------------------------------

    @Test
    fun `an empty local vault is simply replaced`() {
        openLocalVault()
        db.vaultQueries.writeSyncState(local.vaultId.value, cursor = null, epoch = 1L, last_pulled_at = null)

        val outcome = VaultMigration.adopt(db, from = local, to = claimed, timezone = "Asia/Kolkata")

        assertEquals(VaultMigration.Outcome.Replaced, outcome)
        assertNull(db.vaultQueries.selectVault(local.vaultId.value).executeAsOneOrNull(), "old vault row gone")
        assertNull(db.vaultQueries.selectSyncState(local.vaultId.value).executeAsOneOrNull(), "old cursor gone")
        val row = assertNotNull(db.vaultQueries.selectVault(claimed.vaultId.value).executeAsOneOrNull())
        assertEquals(claimed.personId.value, row.owner_person_id, "the adopted vault belongs to the claimed person")
        assertEquals(0L, row.updated_at, "never stamped: the first pull wins the upsert outright")
    }

    @Test
    fun `isEmpty is decided by looking, not by assuming`() = runTest {
        openLocalVault()
        assertTrue(VaultMigration.isEmpty(db, local.vaultId))

        repository(local).addOwnItem(ownItem("eeeeeeee-0000-4000-8000-000000000001"))
        assertFalse(VaultMigration.isEmpty(db, local.vaultId), "an item makes it non-empty")
    }

    // ---------------------------------------------------------------------------------------
    // Non-empty: migrated, never dropped
    // ---------------------------------------------------------------------------------------

    @Test
    fun `a non-empty local vault is migrated onto the claimed one, ids inside the outbox included`() = runTest {
        openLocalVault()
        val repo = repository(local)

        // The owner's own note, before signing in. `author_person_id` is the LOCAL owner id — a
        // bare UUID the server has never issued, which a push would be refused for.
        val note = ownItem("eeeeeeee-0000-4000-8000-000000000001")
        repo.addOwnItem(note)

        // Somebody else's words, kept from a screenshot and attributed to a name the owner typed:
        // a `local:` person, which must NOT be re-attributed — she is not the owner.
        val aunt = assertNotNull(repo.localContributorNamed("Aunt Rina"))
        val kept = ownItem("eeeeeeee-0000-4000-8000-000000000002").copy(
            authorPersonId = aunt,
            authoredByOwner = false,
            provenance = Provenance.IMPORTED,
        )
        repo.addOwnItem(kept)

        // A photo the owner kept here that has never been uploaded: the only copy there is.
        val photo = MediaId("ffffffff-0000-4000-8000-000000000001")
        db.mediaQueries.upsertMedia(
            id = photo.value, vault_id = local.vaultId.value, r2_key = "local:" + photo.value,
            content_hash = "abc", byte_size = 10L, mime = "image/jpeg", width = 1L, height = 1L,
            state = MediaState.PENDING.wireName, wrapped_object_key = null, key_version = 1L,
            purge_after = null, updated_at = 0L,
        )
        db.mediaQueries.upsertItemMedia(note.id.value, photo.value, 0L)

        // A decision and a telemetry event, both queued for the local vault.
        repo.setVisibility(kept.id, Visibility.ARCHIVED)
        repo.recordSurfaced(note.id, SurfacingChannel.WIDGET, SurfacingOutcome.OPENED)

        val outcome = VaultMigration.adopt(db, from = local, to = claimed, timezone = "Asia/Kolkata")

        val migrated = assertIs<VaultMigration.Outcome.Migrated>(outcome)
        assertEquals(2L, migrated.items)
        assertEquals(4L, migrated.outboxOps, "two creates, one change, one event")

        // Every item is under the claimed vault now, and readable through a repository bound to it.
        assertFalse(db.itemQueries.hasItems(local.vaultId.value).executeAsOne(), "nothing left under the old id")
        val moved = repository(claimed).exportItems(clock.now())
        assertEquals(setOf(note.id, kept.id), moved.map { it.id }.toSet(), "both items survived, under the claimed vault")
        assertEquals(claimed.personId, moved.first { it.id == note.id }.authorPersonId, "the owner's note is the claimed person's")
        assertEquals(aunt, moved.first { it.id == kept.id }.authorPersonId, "a local contributor is still herself")

        // The photo and its link moved with the item.
        val media = db.mediaQueries.selectMediaForItem(note.id.value).executeAsList()
        assertEquals(listOf(photo.value), media.map { it.id })
        assertEquals(claimed.vaultId.value, media.single().vault_id)
        assertTrue(LocalOnly.isLocalPersonId(aunt.value))

        // The outbox: every row re-parented, and the payloads rewritten — not only the column.
        assertEquals(0L, db.outboxQueries.countOutbox(local.vaultId.value).executeAsOne())
        val ops = OutboxStore(db).nextBatch(claimed.vaultId).ops
        assertEquals(4, ops.size)
        ops.forEach { op ->
            when (op) {
                is PushOp.Create -> {
                    assertEquals(claimed.vaultId, op.item.vaultId, "create payload names the claimed vault")
                    if (op.item.id == note.id) {
                        assertEquals(claimed.personId, op.item.authorPersonId, "create payload names the claimed author")
                    } else {
                        assertEquals(aunt, op.item.authorPersonId)
                    }
                }

                is PushOp.Change -> assertEquals(claimed.vaultId, op.delta.vaultId)
                is PushOp.Event -> assertEquals(claimed.vaultId, op.event.vaultId)
                is PushOp.Remove -> error("nothing was removed")
            }
        }

        // The vault rows: old gone, new present and owned by the claimed person.
        assertNull(db.vaultQueries.selectVault(local.vaultId.value).executeAsOneOrNull())
        assertEquals(
            claimed.personId.value,
            db.vaultQueries.selectVault(claimed.vaultId.value).executeAsOne().owner_person_id,
        )

        // And the name the owner typed is still on the row after the denormalisation re-ran.
        val keptRow = db.itemQueries.selectArchived(claimed.vaultId.value).executeAsList().single()
        assertEquals("Aunt Rina", keptRow.author_display_name)
    }

    @Test
    fun `running the adoption twice moves nothing the second time and loses nothing`() = runTest {
        openLocalVault()
        repository(local).addOwnItem(ownItem("eeeeeeee-0000-4000-8000-000000000001"))

        assertIs<VaultMigration.Outcome.Migrated>(
            VaultMigration.adopt(db, from = local, to = claimed, timezone = "UTC"),
        )
        assertEquals(
            VaultMigration.Outcome.Replaced,
            VaultMigration.adopt(db, from = local, to = claimed, timezone = "UTC"),
            "nothing left under the old id: the second run is a no-op",
        )
        assertEquals(1, repository(claimed).exportItems(clock.now()).size)
    }

    @Test
    fun `a synced relationship for the claimed vault wins over the local one for the same person`() = runTest {
        openLocalVault()
        val repo = repository(local)
        val aunt = assertNotNull(repo.localContributorNamed("Aunt Rina"))
        // The same person already known to the claimed vault, blocked there.
        db.partyQueries.upsertRelationship(
            vault_id = claimed.vaultId.value, person_id = aunt.value, kind = "contributor",
            state = "blocked", permissions = "", surfaceable_unprompted_default = false, updated_at = 5L,
        )

        VaultMigration.adopt(db, from = local, to = claimed, timezone = "UTC")

        val row = db.partyQueries.selectRelationship(claimed.vaultId.value, aunt.value).executeAsOne()
        assertEquals("blocked", row.state, "the server's standing for her is kept")
        assertNull(db.partyQueries.selectRelationship(local.vaultId.value, aunt.value).executeAsOneOrNull())
    }

    // ---------------------------------------------------------------------------------------

    private fun ownItem(id: String): Item = Item(
        id = ItemId(id),
        vaultId = local.vaultId,
        type = ItemType.MILESTONE,
        authorPersonId = local.personId,
        authoredByOwner = true,
        provenance = Provenance.SELF,
        body = ItemBody("what happened", "why it mattered"),
        bodyLang = LanguageTag.EN,
        collectionId = null,
        promptId = PromptId("self.milestone"),
        promptVersion = 1,
        createdAt = clock.now(),
        visibility = Visibility.NORMAL,
        moderationState = ModerationState.APPROVED,
        revealedAt = clock.now(),
        consent = Consent.OWN_MATERIAL_DEFAULT,
        media = emptyList<MediaRef>(),
        updatedAt = clock.now(),
    )

    private class SequentialUuids : UuidGenerator {
        private var next = 0
        override fun newUuid(): String = "12345678-1234-4123-8123-%012d".format(next++)
    }
}
