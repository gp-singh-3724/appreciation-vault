package com.example.vault.android.data.db

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.example.vault.android.data.LocalOnly
import com.example.vault.android.data.db.TestVault.VAULT
import com.example.vault.android.data.media.MediaIngest
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.MediaRef
import com.example.vault.shared.model.MediaId
import com.example.vault.shared.model.MediaState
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
            _, _, _, _, _, _, _, _, _, _, _, _, _, _, name, _, _, _, _, _, _, _ ->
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
            observed_stamp = null,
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

    /**
     * `IDEA.md` §6: the one unforgivable failure is silently losing something. A photo the owner
     * kept on this device and has not uploaded exists as a `media_object` row whose `r2_key`
     * carries the `local:` prefix, plus its `item_media` link, plus bytes on disk that only that
     * row names. A full resync rebuilds the cache *from the server* — which has never heard of
     * that photo — so the clear must leave it exactly where it is. Before this test the clear was
     * `DELETE FROM media_object WHERE vault_id = ?` and every resync took the only copy.
     */
    @Test
    fun `clearing a vault keeps a photo the server has never been given`() {
        val itemId = "aaaaaaaa-0000-0000-0000-000000000001"
        val uploaded = "bbbbbbbb-0000-0000-0000-000000000001"
        val localOnly = "bbbbbbbb-0000-0000-0000-000000000002"
        store.transaction {
            upsertVault(TestVault.vault())
            upsertItem(TestVault.item(itemId))
            upsertMedia(TestVault.media(uploaded))
            upsertMedia(
                TestVault.media(localOnly).copy(
                    r2Key = MediaIngest.LOCAL_KEY_PREFIX + localOnly,
                    state = MediaState.PENDING,
                ),
            )
        }
        db.mediaQueries.upsertItemMedia(itemId, uploaded, 0L)
        db.mediaQueries.upsertItemMedia(itemId, localOnly, 1L)
        db.mediaQueries.markPrefetched("/data/photos/$localOnly.jpg", 5_000L, localOnly)

        store.transaction {
            clearVault(VAULT)
            writeSyncState(SyncState(VAULT, cursor = null, epoch = 2L))
        }

        val survivors = db.mediaQueries.selectMediaForItem(itemId).executeAsList()
        assertEquals(
            listOf(localOnly),
            survivors.map { it.id },
            "the un-uploaded photo and its link survive; the server's own row is rebuilt from the server",
        )
        assertEquals("/data/photos/$localOnly.jpg", survivors.single().local_path)
        assertTrue(survivors.single().r2_key.startsWith(MediaIngest.LOCAL_KEY_PREFIX))
    }

    // ---------------------------------------------------------------------------------------
    // The server's stamp, carried verbatim
    // ---------------------------------------------------------------------------------------

    /**
     * `push_item_fields(p_observed_at)` compares at microsecond precision. The row's `updated_at`
     * is milliseconds, so a delta measured against it is stale against its own row. The pull
     * therefore keeps the server's string next to it, untouched, and that is what a field delta
     * reads back.
     */
    @Test
    fun `a pull keeps the server's stamp character for character`() {
        val id = "aaaaaaaa-0000-0000-0000-000000000001"
        val stamp = "2026-02-01T10:00:00.123456+00:00"
        store.transaction {
            upsertVault(TestVault.vault())
            upsertItem(TestVault.item(id, stamp = 1_769_940_000_123L).copy(updatedAtWire = stamp))
        }

        assertEquals(stamp, db.itemQueries.selectObservedStamp(id).executeAsOneOrNull())

        // A later pull replaces it; the ON CONFLICT list carries the column.
        store.transaction {
            upsertItem(
                TestVault.item(id, stamp = 1_769_940_005_000L)
                    .copy(updatedAtWire = "2026-02-01T10:00:05.000001+00:00"),
            )
        }
        assertEquals(
            "2026-02-01T10:00:05.000001+00:00",
            db.itemQueries.selectObservedStamp(id).executeAsOneOrNull(),
        )

        // A row the server has never stamped has nothing to say.
        store.transaction { upsertItem(TestVault.item("aaaaaaaa-0000-0000-0000-000000000002")) }
        assertNull(db.itemQueries.selectObservedStamp("aaaaaaaa-0000-0000-0000-000000000002").executeAsOneOrNull())
    }

    /**
     * The columns above are added by `migrations/1.sqm`. An installed vault is schema 1; it must
     * open at the current schema with every row it had and the positional `SELECT *` mappers
     * still lined up — `ALTER TABLE … ADD COLUMN` appends, and the `.sq` declares the columns
     * last for exactly that reason. The schema-1 shape is produced by dropping the two columns
     * from a fresh database (and putting back the payment columns `collection` carried until
     * schema 3), which is the same table SQLite would have on disk.
     */
    @Test
    fun `an installed schema-1 vault migrates to the current schema with its rows intact`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        VaultDatabase.Schema.create(driver)
        // Schema 1 is the current schema minus the two appended columns, plus the payment
        // columns 2.sqm removes. Both are rebuilt from the DDL SQLite holds rather than typed
        // out again, so they cannot drift from the `.sq`. The regexes require the column to be
        // the LAST one declared: if it is ever moved, this fails here rather than as a
        // mis-mapped row on an upgraded phone.
        withoutLastColumn(driver, "item", "updated_at_wire")
        withoutLastColumn(driver, "outbox", "observed_stamp")
        withSchema2PaymentColumns(driver)
        val id = "aaaaaaaa-0000-0000-0000-000000000001"
        driver.execute(
            null,
            """INSERT INTO item (id, vault_id, type, authored_by_owner, provenance, prompt_id, created_at,
                 visibility, moderation_state, revealed_at, updated_at)
               VALUES ('$id', '${VAULT.value}', 'appreciation', 0, 'collected', 'anchor.showed_up', 1000,
                 'normal', 'approved', 500, 1000)""",
            0,
        )
        driver.execute(
            null,
            """INSERT INTO outbox (client_event_id, vault_id, op, target_kind, target_id, field, value_json, observed_at)
               VALUES ('e1', '${VAULT.value}', 'change', 'item', '$id', 'item_visibility', '"hidden"', 1000)""",
            0,
        )

        assertEquals(3L, VaultDatabase.Schema.version, "1.sqm and 2.sqm are the only migrations")
        VaultDatabase.Schema.migrate(driver, 1L, 3L)
        val migrated = VaultDatabase(driver)

        val row = migrated.itemQueries.selectReadable(VAULT.value, Long.MAX_VALUE, ::vaultItemOf)
            .executeAsList()
            .single()
        assertEquals(id, row.id.value, "the row the owner had is still readable")
        assertNull(migrated.itemQueries.selectObservedStamp(id).executeAsOneOrNull())
        val queued = migrated.outboxQueries.selectOutbox(VAULT.value, 10L).executeAsList().single()
        assertEquals("e1", queued.client_event_id)
        assertNull(queued.observed_stamp)

        // And the new columns are live on the migrated file.
        SqlDelightLocalStore(migrated, VAULT).transaction {
            upsertItem(TestVault.item(id, stamp = 2_000L).copy(updatedAtWire = "2026-02-01T10:00:00.123456+00:00"))
        }
        assertEquals(
            "2026-02-01T10:00:00.123456+00:00",
            migrated.itemQueries.selectObservedStamp(id).executeAsOneOrNull(),
        )
    }

    /**
     * `migrations/2.sqm`. Schema 2 carried `paid`, `currency`, `payment_provider` and
     * `payment_ref` on `collection`, BETWEEN `state` and `updated_at`. The product is free and
     * the columns are gone from `Collection.sq`; an installed vault must come up at schema 3 with
     * every collection row it had, `updated_at` read from the right position (the positional
     * `SELECT *` mapper would otherwise be handed `paid`), no trace of the payment columns, and
     * the index back in place.
     */
    @Test
    fun `an installed schema-2 vault migrates to schema 3 with its collections intact and payment columns gone`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        VaultDatabase.Schema.create(driver)
        withSchema2PaymentColumns(driver)
        val id = "cccccccc-0000-0000-0000-000000000001"
        driver.execute(
            null,
            """INSERT INTO collection (id, organizer_person_id, recipient_person_id, recipient_vault_id, occasion,
                 deadline_at, reveal_local_date, reveal_local_time, reveal_timezone, reveal_at, state,
                 paid, currency, payment_provider, payment_ref, updated_at)
               VALUES ('$id', 'p-organizer', 'p-recipient', '${VAULT.value}', 'birthday',
                 900, '2024-03-14', '09:00', 'Asia/Kolkata', 1_710_387_000_000, 'revealed',
                 1, 'INR', 'razorpay', 'pay_ref', 4242)""",
            0,
        )

        VaultDatabase.Schema.migrate(driver, 2L, 3L)
        val migrated = VaultDatabase(driver)

        val row = migrated.collectionQueries.selectCollection(id).executeAsOne()
        assertEquals("birthday", row.occasion)
        assertEquals("p-recipient", row.recipient_person_id)
        assertEquals(900L, row.deadline_at)
        assertEquals("2024-03-14", row.reveal_local_date)
        assertEquals("09:00", row.reveal_local_time)
        assertEquals("Asia/Kolkata", row.reveal_timezone)
        assertEquals(1_710_387_000_000L, row.reveal_at)
        assertEquals("revealed", row.state)
        assertEquals(4242L, row.updated_at, "updated_at must be read from its own column, not paid's")

        val columns = columnsOf(driver, "collection")
        assertEquals(
            listOf(
                "id", "organizer_person_id", "recipient_person_id", "recipient_vault_id", "occasion",
                "deadline_at", "reveal_local_date", "reveal_local_time", "reveal_timezone", "reveal_at",
                "state", "updated_at",
            ),
            columns,
            "no payment column survives, and the order matches Collection.sq",
        )
        val indexes = driver.executeQuery(
            null,
            "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'collection' AND name = 'collection_by_vault'",
            { cursor -> QueryResult.Value(cursor.next().value) },
            0,
        ).value
        assertTrue(indexes, "collection_by_vault is recreated on the rebuilt table")
        assertEquals(
            listOf(id),
            migrated.collectionQueries.selectRevealedCollections(VAULT.value).executeAsList().map { it.id },
        )

        // And the rebuilt table takes the current upsert.
        SqlDelightLocalStore(migrated, VAULT).transaction {
            upsertCollection(TestVault.collection(id, updatedAt = 5_000L))
        }
        assertEquals(5_000L, migrated.collectionQueries.selectCollection(id).executeAsOne().updated_at)
    }

    /**
     * Recreates `collection` from its own stored DDL with schema 2's four payment columns put
     * back in the position they had: between `state` and `updated_at`. Position is the point —
     * the mapper is positional, and a rebuild that only appended them would not prove anything.
     */
    private fun withSchema2PaymentColumns(driver: JdbcSqliteDriver) {
        val ddl = driver.executeQuery(
            null,
            "SELECT sql FROM sqlite_master WHERE type = 'table' AND name = 'collection'",
            { cursor -> cursor.next(); QueryResult.Value(cursor.getString(0)) },
            0,
        ).value
        assertNotNull(ddl, "no DDL for collection")
        val stripped = ddl.replace(Regex("--[^\n]*"), "")
        val pattern = Regex(",\\s*updated_at\\s+INTEGER NOT NULL DEFAULT 0\\s*\\)\\s*$")
        assertTrue(pattern.containsMatchIn(stripped), "updated_at must be the last column of collection")
        val schema2 = pattern.replace(
            stripped,
            ",\n    paid INTEGER NOT NULL DEFAULT 0,\n    currency TEXT,\n    payment_provider TEXT," +
                "\n    payment_ref TEXT,\n    updated_at INTEGER NOT NULL DEFAULT 0\n)",
        )
        driver.execute(null, "DROP TABLE collection", 0)
        driver.execute(null, schema2, 0)
        driver.execute(null, "CREATE INDEX collection_by_vault ON collection (recipient_vault_id, reveal_at)", 0)
        assertTrue("paid" in columnsOf(driver, "collection"), "the schema-2 shape carries paid")
    }

    private fun columnsOf(driver: JdbcSqliteDriver, table: String): List<String> = driver.executeQuery(
        null,
        "PRAGMA table_info($table)",
        { cursor ->
            val names = mutableListOf<String>()
            while (cursor.next().value) names += cursor.getString(1)!!
            QueryResult.Value(names.toList())
        },
        0,
    ).value

    /** Recreates [table] from its own stored DDL with the trailing TEXT [column] removed. */
    private fun withoutLastColumn(driver: JdbcSqliteDriver, table: String, column: String) {
        val ddl = driver.executeQuery(
            null,
            "SELECT sql FROM sqlite_master WHERE type = 'table' AND name = '$table'",
            { cursor -> cursor.next(); QueryResult.Value(cursor.getString(0)) },
            0,
        ).value
        assertNotNull(ddl, "no DDL for $table")
        val stripped = ddl.replace(Regex("--[^\n]*"), "")
        val pattern = Regex(",\\s*${Regex.escape(column)}\\s+TEXT\\s*\\)\\s*$")
        assertTrue(pattern.containsMatchIn(stripped), "$column must be the last column of $table")
        driver.execute(null, "DROP TABLE $table", 0)
        driver.execute(null, pattern.replace(stripped, "\n)"), 0)
    }

    @Test
    fun `an unknown vault has no sync state rather than a fabricated one`() {
        assertNull(store.readSyncState(VAULT))
        assertFalse(db.tombstoneQueries.isTombstoned("nope").executeAsOne())
    }

    // ---------------------------------------------------------------------------------------

    private fun readableIds(): List<String> = db.itemQueries
        .selectReadable(VAULT.value, Long.MAX_VALUE) { id, _, _, _, _, _, _, _, _, _, _, _, _, _,
            _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ ->
            id
        }
        .executeAsList()
}
