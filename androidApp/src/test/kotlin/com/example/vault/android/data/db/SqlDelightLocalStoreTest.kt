package com.example.vault.android.data.db

import com.example.vault.android.data.LocalOnly
import com.example.vault.android.data.db.TestVault.VAULT
import com.example.vault.shared.model.MediaRef
import com.example.vault.shared.model.MediaId
import com.example.vault.shared.model.ModerationState
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Tombstone
import com.example.vault.shared.model.TombstoneReason
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.sync.SyncState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SqlDelightLocalStoreTest {

    private val db = TestVault.database()
    private val store = SqlDelightLocalStore(db, VAULT)

    // ---------------------------------------------------------------------------------------
    // The one property that matters most
    // ---------------------------------------------------------------------------------------

    /**
     * `TECH.md` §5.2 cause 3. If a cursor commits without the rows it belongs to, those rows are
     * skipped **forever**, and nothing anywhere reports it. This is the test for that.
     */
    @Test
    fun `a failed page commits neither its rows nor its cursor`() {
        store.transaction {
            upsertVault(TestVault.vault())
            writeSyncState(SyncState(VAULT, cursor = "page-1", epoch = 1L))
        }

        assertFailsWith<IllegalStateException> {
            store.transaction {
                upsertItem(TestVault.item("aaaaaaaa-0000-0000-0000-000000000001"))
                writeSyncState(SyncState(VAULT, cursor = "page-2", epoch = 1L))
                error("the page blew up after writing both")
            }
        }

        assertEquals("page-1", store.readSyncState(VAULT)?.cursor, "cursor must not have advanced")
        assertEquals(
            0,
            db.itemQueries.selectArchived(VAULT.value).executeAsList().size +
                readableIds().size,
            "no row from the failed page may survive",
        )
    }

    @Test
    fun `a successful page commits rows and cursor together`() {
        store.transaction {
            upsertVault(TestVault.vault())
            upsertPerson(TestVault.person())
            upsertRelationship(TestVault.relationship())
            upsertItem(TestVault.item("aaaaaaaa-0000-0000-0000-000000000001"))
            writeSyncState(
                SyncState(VAULT, cursor = "page-1", epoch = 1L, lastPulledAt = Timestamp(9_000L)),
            )
        }

        val state = assertNotNull(store.readSyncState(VAULT))
        assertEquals("page-1", state.cursor)
        assertEquals(Timestamp(9_000L), state.lastPulledAt)
        assertEquals(listOf("aaaaaaaa-0000-0000-0000-000000000001"), readableIds())
    }

    // ---------------------------------------------------------------------------------------
    // Rule 1 — the stream is not filtered; the read queries are
    // ---------------------------------------------------------------------------------------

    /**
     * A hidden item must still be **stored**. If the client dropped it, hiding on device A would
     * never become visible-as-hidden on device B, which is the failure `TECH.md` §5.2 exists for.
     */
    @Test
    fun `hidden and archived rows are cached but not readable`() {
        store.transaction {
            upsertVault(TestVault.vault())
            upsertItem(TestVault.item("aaaaaaaa-0000-0000-0000-000000000001"))
            upsertItem(
                TestVault.item(
                    "aaaaaaaa-0000-0000-0000-000000000002",
                    visibility = Visibility.HIDDEN,
                ),
            )
            upsertItem(
                TestVault.item(
                    "aaaaaaaa-0000-0000-0000-000000000003",
                    visibility = Visibility.ARCHIVED,
                ),
            )
            upsertItem(
                TestVault.item(
                    "aaaaaaaa-0000-0000-0000-000000000004",
                    moderation = ModerationState.REJECTED,
                ),
            )
            upsertItem(
                TestVault.item("aaaaaaaa-0000-0000-0000-000000000005", revealedAt = null),
            )
        }

        assertEquals(listOf("aaaaaaaa-0000-0000-0000-000000000001"), readableIds())

        // All five are in the cache. The read query is the only filter.
        val cached = db.itemQueries.selectForExport(VAULT.value, Long.MAX_VALUE).executeAsList()
        assertEquals(3, cached.size, "export sees normal, hidden and archived — not rejected/unrevealed")
        assertTrue(
            db.itemQueries.selectArchived(VAULT.value).executeAsList()
                .any { it.id == "aaaaaaaa-0000-0000-0000-000000000003" },
        )
    }

    // ---------------------------------------------------------------------------------------
    // The upsert column list
    // ---------------------------------------------------------------------------------------

    /**
     * `INSERT OR REPLACE` would null `last_surfaced_at` and the same three messages would cycle
     * forever after every sync. The `.sq` uses `ON CONFLICT DO UPDATE` over a named list for
     * exactly this; the test proves the named list still excludes the device-local column.
     */
    @Test
    fun `a sync upsert never resets device-local rotation state`() {
        val id = "aaaaaaaa-0000-0000-0000-000000000001"
        store.transaction {
            upsertVault(TestVault.vault())
            upsertItem(TestVault.item(id))
        }
        db.itemQueries.markSurfaced(7_777L, id)

        store.transaction { upsertItem(TestVault.item(id, stamp = 2_000L)) }

        val row = db.itemQueries.selectArchived(VAULT.value).executeAsList()
        assertTrue(row.isEmpty())
        val surfaced = db.itemQueries
            .selectSurfacingCandidates(VAULT.value, Long.MAX_VALUE)
            .executeAsList()
            .single()
        assertEquals(7_777L, surfaced.last_surfaced_at)
    }

    // ---------------------------------------------------------------------------------------
    // Denormalisation happens inside the page's transaction
    // ---------------------------------------------------------------------------------------

    @Test
    fun `author name and standing land on the item in the same transaction`() {
        store.transaction {
            upsertVault(TestVault.vault())
            upsertPerson(TestVault.person(name = "Alice"))
            upsertRelationship(TestVault.relationship())
            upsertItem(TestVault.item("aaaaaaaa-0000-0000-0000-000000000001"))
        }

        val candidate = db.itemQueries
            .selectSurfacingCandidates(VAULT.value, Long.MAX_VALUE)
            .executeAsList()
            .single()
        assertEquals("active", candidate.author_relationship_state)

        // A block on device A must reach every one of that person's items here, because the
        // surfacing engine reads standing from the denormalised column and nowhere else.
        store.transaction {
            upsertRelationship(
                TestVault.relationship(state = RelationshipState.BLOCKED, stamp = 2_000L),
            )
        }
        assertTrue(
            db.itemQueries.selectSurfacingCandidates(VAULT.value, Long.MAX_VALUE)
                .executeAsList()
                .isEmpty(),
            "a blocked author's items are not surfacing candidates",
        )
    }

    /**
     * The pull that would have undone the attribution the owner typed.
     *
     * A name typed into "Who wrote it" becomes a local-only `person` row, because
     * `person_insert_self` in `0002_rls.sql` means the owner cannot create an accountless
     * contributor server-side. `SupabasePush.createItem` therefore omits the id — sending it would
     * be a foreign-key violation, a `400`, an `INVALID`, and a **dropped create**, losing the item
     * server-side altogether. The server consequently holds `author_person_id = null` for that
     * item and hands it straight back on the next pull.
     *
     * Written back over the local id, that null would take the name with it: `denormaliseAuthors`
     * runs in the same transaction and resolves `author_display_name` **from**
     * `author_person_id`. The owner would have seen the attribution until the next sync, and then
     * not — silently, with the item still there.
     */
    @Test
    fun `a pull cannot null out a person only this device knows`() {
        val itemId = "aaaaaaaa-0000-0000-0000-000000000009"
        val local = LocalOnly.personId("77777777-7777-7777-7777-777777777777")

        // What the composer wrote: a local person, a relationship, and the item pointing at her.
        db.partyQueries.upsertPerson(local.value, "Aunt Rina", "UTC", "en", false)
        db.partyQueries.upsertRelationship(
            VAULT.value, local.value, "contributor", "active", "", true, 0L,
        )
        store.transaction {
            upsertVault(TestVault.vault())
            upsertItem(TestVault.item(itemId).copy(authorPersonId = local))
        }
        assertEquals(local.value to "Aunt Rina", author())

        // The same item coming back off the wire, as the server actually holds it.
        store.transaction {
            upsertItem(TestVault.item(itemId).copy(authorPersonId = null, updatedAt = Timestamp(2_000L)))
        }

        assertEquals(
            local.value to "Aunt Rina",
            author(),
            "the server has nothing to say about a person it has never heard of",
        )
    }

    /** A server row that genuinely un-attributes an item still applies. */
    @Test
    fun `a pull does clear an author the server itself issued`() {
        val itemId = "aaaaaaaa-0000-0000-0000-00000000000a"
        store.transaction {
            upsertVault(TestVault.vault())
            upsertPerson(TestVault.person(name = "Alice"))
            upsertRelationship(TestVault.relationship())
            upsertItem(TestVault.item(itemId))
        }
        assertEquals(TestVault.ALICE.value to "Alice", author())

        store.transaction {
            upsertItem(TestVault.item(itemId).copy(authorPersonId = null, updatedAt = Timestamp(2_000L)))
        }

        assertEquals(null to null, author())
    }

    /** `author_person_id` and `author_display_name` off the one readable row. */
    private fun author(): Pair<String?, String?> =
        db.itemQueries.selectReadable(VAULT.value, Long.MAX_VALUE) { _, _, _, authorId, _, _, _, _,
            _, _, _, _, _, _, _, _, _, _, _, _, _, _, name, _, _, _, _, _, _ ->
            authorId to name
        }.executeAsOne()

    @Test
    fun `media counts and cover land on the item`() {
        val itemId = "aaaaaaaa-0000-0000-0000-000000000001"
        store.transaction {
            upsertVault(TestVault.vault())
            upsertMedia(TestVault.media("bbbbbbbb-0000-0000-0000-000000000001"))
            upsertMedia(TestVault.media("bbbbbbbb-0000-0000-0000-000000000002"))
            upsertItem(
                TestVault.item(
                    itemId,
                    media = listOf(
                        MediaRef(MediaId("bbbbbbbb-0000-0000-0000-000000000002"), ordinal = 1),
                        MediaRef(MediaId("bbbbbbbb-0000-0000-0000-000000000001"), ordinal = 0),
                    ),
                ),
            )
        }

        val row = db.itemQueries
            .selectReadable(VAULT.value, Long.MAX_VALUE, ::vaultItemOf)
            .executeAsList()
            .single()
        assertEquals(2, row.mediaCount)
        assertEquals(MediaId("bbbbbbbb-0000-0000-0000-000000000001"), row.coverMediaId)
        assertTrue(row.hasPhoto)
    }

    // ---------------------------------------------------------------------------------------
    // Tombstones
    // ---------------------------------------------------------------------------------------

    @Test
    fun `a tombstone removes the row and discards anything queued about it`() {
        val id = "aaaaaaaa-0000-0000-0000-000000000001"
        store.transaction {
            upsertVault(TestVault.vault())
            upsertItem(TestVault.item(id))
        }
        db.outboxQueries.enqueueChange(
            client_event_id = "event-1",
            vault_id = VAULT.value,
            target_kind = "item",
            target_id = id,
            field_ = "item_visibility",
            value_json = "\"hidden\"",
            observed_at = 1_000L,
        )

        store.transaction {
            applyTombstone(
                Tombstone(
                    id = ItemId(id),
                    vaultId = VAULT,
                    deletedAt = Timestamp(2_000L),
                    updatedAt = Timestamp(2_000L),
                    reason = TombstoneReason.CONTRIBUTOR_BLOCKED,
                ),
            )
        }

        assertTrue(readableIds().isEmpty())
        assertTrue(db.tombstoneQueries.isTombstoned(id).executeAsOne())
        assertEquals(
            0L,
            db.outboxQueries.countOutbox(VAULT.value).executeAsOne(),
            "an op the server will only answer NOT_FOUND to must not wedge the outbox",
        )
    }

    // ---------------------------------------------------------------------------------------
    // Epoch bump
    // ---------------------------------------------------------------------------------------

    /**
     * After a clear, `prefs_unprompted_enabled` is back at its `0` default until the resync
     * re-delivers the owner's real preference. That is the only safe direction: nothing surfaces
     * unprompted while the owner's actual choice is unknown.
     */
    @Test
    fun `clearing a vault drops the cache but keeps the owner's unsent intent`() {
        val id = "aaaaaaaa-0000-0000-0000-000000000001"
        store.transaction {
            upsertVault(
                TestVault.vault(
                    prefs = com.example.vault.shared.model.SurfacingPrefs(unpromptedEnabled = true),
                ),
            )
            upsertItem(TestVault.item(id))
        }
        db.outboxQueries.enqueueCreate(
            client_event_id = "event-1",
            vault_id = VAULT.value,
            target_id = "aaaaaaaa-0000-0000-0000-000000000009",
            value_json = "{}",
            observed_at = 1_000L,
        )

        store.transaction {
            clearVault(VAULT)
            writeSyncState(SyncState(VAULT, cursor = null, epoch = 2L))
        }

        assertTrue(readableIds().isEmpty())
        assertNull(db.vaultQueries.selectVault(VAULT.value).executeAsOneOrNull())
        assertEquals(2L, store.readSyncState(VAULT)?.epoch)
        assertEquals(
            1L,
            db.outboxQueries.countOutbox(VAULT.value).executeAsOne(),
            "an epoch bump is a server-side fact and does not invalidate local intent",
        )
    }

    @Test
    fun `an unknown vault has no sync state rather than a fabricated one`() {
        assertNull(store.readSyncState(VAULT))
        assertFalse(db.tombstoneQueries.isTombstoned("nope").executeAsOne())
    }

    // ---------------------------------------------------------------------------------------

    private fun readableIds(): List<String> = db.itemQueries
        .selectReadable(VAULT.value, Long.MAX_VALUE) { id, _, _, _, _, _, _, _, _, _, _, _, _, _,
            _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ ->
            id
        }
        .executeAsList()
}
