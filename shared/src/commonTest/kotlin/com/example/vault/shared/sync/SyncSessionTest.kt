package com.example.vault.shared.sync

import com.example.vault.shared.FRIEND
import com.example.vault.shared.FakeLocalStore
import com.example.vault.shared.OWNER
import com.example.vault.shared.VAULT
import com.example.vault.shared.at
import com.example.vault.shared.item
import com.example.vault.shared.model.ClientEventId
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.ModerationState
import com.example.vault.shared.model.SurfacingPrefs
import com.example.vault.shared.model.TimeZoneId
import com.example.vault.shared.model.Tombstone
import com.example.vault.shared.model.TombstoneReason
import com.example.vault.shared.model.Vault
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.stampAt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncSessionTest {

    // -----------------------------------------------------------------------------------------
    // TECH.md §5.1 — the cursor stamp must be commit-ordered
    // -----------------------------------------------------------------------------------------

    /**
     * The scenario from `TECH.md` §5.1, exactly: transaction A starts at `.100` and commits at
     * `.400`; B starts at `.200` and commits at `.300`; a client pulls at `.350`.
     *
     * With the stamp allocated under the vault row lock, A's `updated_at` is `.400` — after the
     * cursor the client committed at `.350` — so the next pull delivers it.
     */
    @Test
    fun a_commit_ordered_cursor_does_not_skip_a_row() {
        val server = FakeServer(commitOrderedStamps = true)
        val store = FakeLocalStore()

        // Called in commit order: B commits first even though A started first.
        server.write(item("item-b", updatedAt = 0), startedAt = 200, committedAt = 300)
        server.write(item("item-a", updatedAt = 0), startedAt = 100, committedAt = 400)

        server.now = 350
        drain(SyncSession(VAULT, store), server)
        assertEquals(setOf(ItemId("item-b")), store.items.keys)

        server.now = 500
        drain(SyncSession(VAULT, store), server)
        assertEquals(
            setOf(ItemId("item-a"), ItemId("item-b")),
            store.items.keys,
            "the late-committing row must still be delivered",
        )
    }

    /**
     * The same sequence with `updated_at = now()`. This test asserts the **bug**, so that the
     * test above is known to be discriminating rather than vacuous.
     *
     * A is stamped `.100`, commits at `.400`. The client pulls at `.350`, sees only B (`.200`),
     * and advances its cursor to `.200`. A's stamp is behind that cursor forever: the message is
     * lost, silently, and no error is raised anywhere. This is why §5.1 is a correctness
     * requirement and not a style preference.
     */
    @Test
    fun transaction_start_stamps_lose_a_row_permanently() {
        val server = FakeServer(commitOrderedStamps = false)
        val store = FakeLocalStore()

        server.write(item("item-b", updatedAt = 0), startedAt = 200, committedAt = 300)
        server.write(item("item-a", updatedAt = 0), startedAt = 100, committedAt = 400)

        server.now = 350
        drain(SyncSession(VAULT, store), server)

        server.now = 500
        drain(SyncSession(VAULT, store), server)

        assertEquals(
            setOf(ItemId("item-b")),
            store.items.keys,
            "documents the failure a start-time stamp causes; item-a is unreachable",
        )
    }

    /**
     * Rows that share an `updated_at` must survive a page boundary. This is what the row
     * constructor buys: `where updated_at > $1 and id > $2` would drop `item-3`, because its id
     * sorts after the cursor's but its timestamp does not.
     */
    @Test
    fun rows_sharing_a_stamp_survive_a_page_boundary() {
        val server = FakeServer()
        val store = FakeLocalStore()

        // One transaction, one stamp, three rows.
        server.write(item("item-1", updatedAt = 0), startedAt = 100, committedAt = 100)
        server.write(item("item-2", updatedAt = 0), startedAt = 100, committedAt = 100)
        server.write(item("item-3", updatedAt = 0), startedAt = 100, committedAt = 100)

        val pages = drain(SyncSession(VAULT, store, pageSize = 2), server)

        assertTrue(pages.size >= 2, "the page size should have forced a boundary")
        assertEquals(
            setOf(ItemId("item-1"), ItemId("item-2"), ItemId("item-3")),
            store.items.keys,
        )
    }

    // -----------------------------------------------------------------------------------------
    // TECH.md §5.2 rule 1 — the stream is never filtered on a mutable predicate
    // -----------------------------------------------------------------------------------------

    @Test
    fun hidden_archived_and_unapproved_rows_all_flow_through_the_stream() {
        val server = FakeServer()
        val store = FakeLocalStore()

        server.write(item("item-normal", 0), 100, 100)
        server.write(item("item-hidden", 0, visibility = Visibility.HIDDEN), 101, 101)
        server.write(item("item-archived", 0, visibility = Visibility.ARCHIVED), 102, 102)
        server.write(
            item("item-pending", 0, moderationState = ModerationState.PENDING), 103, 103,
        )
        server.write(item("item-unrevealed", 0, revealedAt = null), 104, 104)

        drain(SyncSession(VAULT, store), server)

        assertEquals(5, store.items.size, "no row may be dropped on the way into the cache")
        assertEquals(Visibility.HIDDEN, store.items[ItemId("item-hidden")]?.visibility)
        assertEquals(Visibility.ARCHIVED, store.items[ItemId("item-archived")]?.visibility)
    }

    // -----------------------------------------------------------------------------------------
    // TECH.md §5.2 rules 2 and 3 — a hidden item stays hidden
    // -----------------------------------------------------------------------------------------

    /**
     * The failure this guards against: an item the owner hid on one device coming back on
     * another. It has three causes and this exercises all three.
     *
     * 1. A filtered pull stream — the server here returns the hidden row rather than withholding
     *    it, so the second device learns about the hide at all.
     * 2. A whole-row push — the change is expressed as a [FieldDelta] naming one field, which is
     *    the only shape [MutableField] can hold. Replaying an old [PushOp.Create] for the same
     *    item is insert-only and cannot resurrect `visibility = normal`.
     * 3. Cursor skew — covered by the commit-ordering tests above.
     */
    @Test
    fun a_hidden_item_never_reappears() {
        val server = FakeServer()
        val deviceA = FakeLocalStore()
        val deviceB = FakeLocalStore()

        val original = item("item-1", updatedAt = 0)
        server.write(original, 100, 100)

        drain(SyncSession(VAULT, deviceA), server)
        drain(SyncSession(VAULT, deviceB), server)
        assertEquals(Visibility.NORMAL, deviceA.items[ItemId("item-1")]?.visibility)

        // Device A hides it. What goes into the outbox names exactly one field.
        val delta = FieldDelta(
            clientEventId = ClientEventId("evt-1"),
            vaultId = VAULT,
            target = DeltaTarget.OfItem(ItemId("item-1")),
            field = MutableField.ITEM_VISIBILITY,
            value = DeltaValue.OfVisibility(Visibility.HIDDEN),
            observedAt = at(200),
        )
        assertEquals(MutableField.ITEM_VISIBILITY, delta.field)

        // The server applies it and the row stays live — a hide is not a removal.
        server.write(original.copy(visibility = Visibility.HIDDEN), 200, 200)

        // Device B, which never saw the hide happen, pulls and learns about it because the
        // stream carries the hidden row rather than filtering it away.
        server.now = 1_000
        drain(SyncSession(VAULT, deviceB), server)
        assertEquals(Visibility.HIDDEN, deviceB.items[ItemId("item-1")]?.visibility)

        // Now the dangerous part: device A has been offline and replays its original create.
        // A create is insert-only, so the server's row is untouched.
        val replayed = PushOp.Create(ClientEventId("evt-0"), original)
        assertEquals(ItemId("item-1"), replayed.item.id)
        // (server-side ON CONFLICT DO NOTHING — modelled by simply not writing)

        server.now = 2_000
        drain(SyncSession(VAULT, deviceA), server)
        drain(SyncSession(VAULT, deviceB), server)

        assertEquals(Visibility.HIDDEN, deviceA.items[ItemId("item-1")]?.visibility)
        assertEquals(Visibility.HIDDEN, deviceB.items[ItemId("item-1")]?.visibility)
        assertTrue(deviceA.tombstones.isEmpty(), "hiding must never produce a tombstone")
    }

    @Test
    fun a_field_delta_cannot_carry_a_value_of_the_wrong_shape() {
        assertFailsWith<IllegalArgumentException> {
            FieldDelta(
                clientEventId = ClientEventId("evt-2"),
                vaultId = VAULT,
                target = DeltaTarget.OfItem(ItemId("item-1")),
                field = MutableField.ITEM_VISIBILITY,
                value = DeltaValue.OfBoolean(true),
                observedAt = at(1),
            )
        }
    }

    @Test
    fun a_tombstone_removes_the_row_and_carries_no_content() {
        val server = FakeServer()
        val store = FakeLocalStore()

        server.write(item("item-1", 0), 100, 100)
        drain(SyncSession(VAULT, store), server)
        assertTrue(store.items.containsKey(ItemId("item-1")))

        server.remove(
            Tombstone(
                id = ItemId("item-1"),
                vaultId = VAULT,
                deletedAt = at(200),
                updatedAt = at(200),
                reason = TombstoneReason.CONTRIBUTOR_BLOCKED,
            ),
            startedAt = 200,
            committedAt = 200,
        )
        drain(SyncSession(VAULT, store), server)

        assertFalse(store.items.containsKey(ItemId("item-1")))
        assertEquals(TombstoneReason.CONTRIBUTOR_BLOCKED, store.tombstones[ItemId("item-1")]?.reason)
    }

    // -----------------------------------------------------------------------------------------
    // Transactional cursor advance
    // -----------------------------------------------------------------------------------------

    /**
     * If the rows do not commit, the cursor must not either. The reverse ordering — cursor
     * committed, rows lost — skips those rows forever and does it without an error.
     */
    @Test
    fun a_failed_page_advances_nothing() {
        val server = FakeServer()
        val store = FakeLocalStore()

        server.write(item("item-1", 0), 100, 100)
        server.write(item("item-2", 0), 101, 101)

        store.failOnWriteNumber = 2
        val session = SyncSession(VAULT, store)
        val request = session.start()
        val page = server.pull(request)

        assertFailsWith<IllegalStateException> { session.apply(page) }

        assertTrue(store.items.isEmpty(), "no row may be left half-applied")
        assertNull(store.syncState, "the cursor must not move past rows that were not stored")
        assertEquals(1, store.rollbacks)
        assertEquals(0, store.commits)

        // And the next attempt re-fetches the same page rather than skipping it.
        store.failOnWriteNumber = null
        drain(SyncSession(VAULT, store), server)
        assertEquals(setOf(ItemId("item-1"), ItemId("item-2")), store.items.keys)
    }

    @Test
    fun the_cursor_is_persisted_with_the_rows_that_produced_it() {
        val server = FakeServer()
        val store = FakeLocalStore()
        server.write(item("item-1", 0), 100, 100)

        drain(SyncSession(VAULT, store), server)

        val state = store.syncState
        assertTrue(state != null)
        val cursor = SyncCursorCodec.decode(state.cursor)
        assertTrue(cursor != null)
        assertEquals("item-1", cursor.id)
        assertEquals(
            "1970-01-01T00:00:00.000100+00:00",
            cursor.updatedAt.wire,
            "the cursor carries the server's stamp character for character, not a rounding of it",
        )
        assertEquals(1, store.commits, "the page and its cursor are one transaction, not two")
    }

    @Test
    fun resuming_from_a_stored_cursor_does_not_refetch_what_is_already_local() {
        val server = FakeServer()
        val store = FakeLocalStore()

        server.write(item("item-1", 0), 100, 100)
        drain(SyncSession(VAULT, store), server)

        server.write(item("item-2", 0), 200, 200)
        val pages = drain(SyncSession(VAULT, store), server)

        assertEquals(listOf(ItemId("item-2")), pages.flatMap { page -> page.items.map { it.id } })
    }

    // -----------------------------------------------------------------------------------------
    // Epoch and purge horizon
    // -----------------------------------------------------------------------------------------

    @Test
    fun an_epoch_bump_clears_the_cache_and_restarts_the_stream() {
        val server = FakeServer()
        val store = FakeLocalStore()

        server.write(item("item-1", 0), 100, 100)
        drain(SyncSession(VAULT, store), server)
        assertEquals(1, store.items.size)

        server.epoch = 2
        server.write(item("item-2", 0), 200, 200)
        drain(SyncSession(VAULT, store), server)

        assertEquals(2, store.syncState?.epoch)
        assertEquals(
            setOf(ItemId("item-1"), ItemId("item-2")),
            store.items.keys,
            "after a full resync the cache is rebuilt from the beginning of the new epoch",
        )
    }

    @Test
    fun a_cursor_that_does_not_advance_is_refused_rather_than_looped_on() {
        val store = FakeLocalStore()
        val session = SyncSession(VAULT, store)
        session.start()

        val stuck = SyncCursor(1, stampAt(100), "item-1").encode()
        val first = PullPage(
            vaultId = VAULT,
            epoch = 1,
            items = listOf(item("item-1", 100)),
            nextCursor = stuck,
            hasMore = true,
        )
        assertTrue(session.apply(first) is PullStep.Continue)

        // The server hands back the same cursor again while still claiming there is more.
        val repeated = first.copy(items = listOf(item("item-1", 100, visibility = Visibility.HIDDEN)))
        val step = session.apply(repeated)
        assertTrue(step is PullStep.Done, "a non-advancing cursor must end the run, not loop")

        // The cursor is refused; the page is not. Its rows are idempotent upserts, and a page
        // that was fetched and then thrown away is a message that never lands.
        assertEquals(
            Visibility.HIDDEN,
            store.items[ItemId("item-1")]?.visibility,
            "the refused page's rows must still be applied",
        )
        assertEquals(stuck, store.syncState?.cursor, "only the cursor stays where it was")
        assertEquals(2, store.commits)
    }

    /**
     * The exact shape of the reveal-day loss. A reveal restamps every approved item one
     * microsecond apart, so a page boundary routinely falls inside a millisecond. A client that
     * rounded the cursor to the millisecond sent back `.500000`, the server re-delivered the whole
     * group, the client saw its own cursor come back and stopped — with the last rows of the
     * reveal never written, and every later run stalling in the same place on a quiet vault.
     *
     * 201 rows, the last 30 in one millisecond, page size 200: the cut lands inside the group.
     */
    @Test
    fun a_page_boundary_inside_a_millisecond_loses_nothing() {
        val server = FakeServer()
        val store = FakeLocalStore()

        repeat(171) { i ->
            val t = 1_000L * (i + 1)
            server.write(item("item-${i.toString().padStart(3, '0')}", 0), t, t)
        }
        // The reveal: thirty items restamped +1µs apart inside the millisecond at 500ms.
        repeat(30) { i ->
            val t = 500_000L + i
            server.write(item("reveal-${i.toString().padStart(2, '0')}", 0), t, t)
        }

        val pages = drain(SyncSession(VAULT, store, pageSize = 200), server)

        assertEquals(2, pages.size, "200 then 1 — the boundary is inside the reveal group")
        assertEquals(201, store.items.size, "every revealed item must land")
        val boundary = assertNotNull(SyncCursorCodec.decode(pages[0].nextCursor))
        assertEquals(
            "1970-01-01T00:00:00.500028+00:00",
            boundary.updatedAt.wire,
            "the cursor names the exact microsecond the page ended at",
        )
        assertEquals(listOf(ItemId("reveal-29")), pages[1].items.map { it.id })

        // A quiet vault afterwards is one empty round trip, not a stall.
        val before = server.pulls
        val again = drain(SyncSession(VAULT, store), server)
        assertEquals(1, server.pulls - before)
        assertEquals(0, again.sumOf { it.rowCount })
        assertEquals(pages[1].nextCursor, store.syncState?.cursor)
    }

    @Test
    fun no_relationship_row_still_syncs_the_item() {
        // A contributor with no relationship row yet is the common case on a first pull. The item
        // must not be withheld waiting for one.
        val server = FakeServer()
        val store = FakeLocalStore()
        server.write(item("item-1", 0, author = FRIEND), 100, 100)

        drain(SyncSession(VAULT, store), server)

        assertEquals(FRIEND, store.items[ItemId("item-1")]?.authorPersonId)
        assertTrue(store.relationships.isEmpty())
    }

    // -----------------------------------------------------------------------------------------
    // The vault row travels the stream like any other row
    // -----------------------------------------------------------------------------------------

    /**
     * The owner turns unprompted surfacing on — and corrects the timezone — on device A. That is
     * a `VAULT_SURFACING_PREFS` delta, and device B can only learn about it by pulling the vault
     * row back down. If the page could not carry it, device B would gate on
     * `unpromptedEnabled = false` forever and do every quiet-hours and blackout calculation in
     * the `'UTC'` default — five and a half hours out for the primary market, and silently.
     */
    @Test
    fun a_vault_row_in_the_page_reaches_the_local_cache() {
        val store = FakeLocalStore()
        val session = SyncSession(VAULT, store)
        session.start()

        val prefs = SurfacingPrefs(
            unpromptedEnabled = true,
            includeOwnMaterial = false,
            timezone = TimeZoneId("Asia/Kolkata"),
        )
        val page = PullPage(
            vaultId = VAULT,
            epoch = 1,
            vault = Vault(
                id = VAULT,
                ownerPersonId = OWNER,
                surfacingPrefs = prefs,
                updatedAt = at(100),
            ),
            nextCursor = SyncCursor(1, stampAt(100), "vault-1").encode(),
            hasMore = false,
        )

        assertTrue(session.apply(page) is PullStep.Done)

        assertEquals(prefs, store.vault?.surfacingPrefs)
        assertEquals(1, page.rowCount, "the vault row is a row and must be counted as one")
        assertEquals(
            at(100),
            store.syncState?.lastPulledAt,
            "the vault row's stamp counts towards the purge-horizon watermark like any other",
        )
    }

    /**
     * An epoch bump replaces the cache, and the vault row goes with it. Stale prefs surviving a
     * resync is the wrong failure: until the real value arrives again the default is
     * unprompted-off, which is the only safe direction for that column.
     *
     * But the replacement happens when the new epoch has *fully arrived*, not when the bump is
     * detected — between the two the owner keeps reading what they had.
     */
    @Test
    fun an_epoch_bump_drops_the_cached_vault_row_too() {
        val store = FakeLocalStore()
        val first = SyncSession(VAULT, store)
        first.start()
        first.apply(
            PullPage(
                vaultId = VAULT,
                epoch = 1,
                vault = Vault(
                    id = VAULT,
                    ownerPersonId = OWNER,
                    surfacingPrefs = SurfacingPrefs(unpromptedEnabled = true),
                    updatedAt = at(100),
                ),
                nextCursor = SyncCursor(1, stampAt(100), "vault-1").encode(),
                hasMore = false,
            ),
        )
        assertTrue(store.vault != null)

        val second = SyncSession(VAULT, store)
        second.start()
        val restart = second.apply(
            PullPage(vaultId = VAULT, epoch = 2, nextCursor = null, hasMore = false),
        )
        assertTrue(restart is PullStep.Continue, "a new epoch restarts the stream from the beginning")
        assertNull(restart.next.cursor)
        assertTrue(store.vault != null, "nothing is cleared until the new epoch has fully arrived")

        val done = second.apply(
            PullPage(vaultId = VAULT, epoch = 2, nextCursor = null, hasMore = false),
        )
        assertTrue(done is PullStep.Done)
        assertNull(store.vault, "prefs from a dead epoch must not survive the resync")
        assertEquals(2L, store.syncState?.epoch)
    }

    // -----------------------------------------------------------------------------------------
    // A full resync replaces the cache; it never empties it first
    // -----------------------------------------------------------------------------------------

    /**
     * The 3am case. A resync that clears first and refetches second leaves the vault empty for
     * exactly as long as the network takes — or forever, if it never comes back. The pages of the
     * new epoch are held until the last one, then swapped in as one transaction.
     */
    @Test
    fun a_full_resync_keeps_the_old_vault_readable_until_the_new_one_has_fully_arrived() {
        val server = FakeServer()
        val store = FakeLocalStore()

        server.write(item("old-1", 0), 100, 100)
        drain(SyncSession(VAULT, store), server)
        assertEquals(setOf(ItemId("old-1")), store.items.keys)
        val commitsBefore = store.commits

        server.epoch = 2
        server.write(item("new-1", 0), 200, 200)
        server.write(item("new-2", 0), 300, 300)

        val session = SyncSession(VAULT, store, pageSize = 1)
        var request = session.start()

        // The bump is detected. Nothing is cleared.
        var step = session.apply(server.pull(request))
        assertTrue(step is PullStep.Continue)
        request = step.next
        assertEquals(setOf(ItemId("old-1")), store.items.keys)

        // Two of three pages of the new epoch arrive. Still nothing is cleared, and nothing is
        // persisted: the sync state still names the old epoch and the old cursor.
        step = session.apply(server.pull(request))
        assertTrue(step is PullStep.Continue)
        request = step.next
        step = session.apply(server.pull(request))
        assertTrue(step is PullStep.Continue)
        assertEquals(setOf(ItemId("old-1")), store.items.keys, "mid-rebuild the owner reads the old vault")
        assertEquals(1L, store.syncState?.epoch)
        assertEquals(commitsBefore, store.commits, "a partial rebuild commits nothing")

        // The network dies here. The next run starts the rebuild over from the persisted state,
        // and this time it completes: one transaction swaps the whole cache.
        val pages = drain(SyncSession(VAULT, store, pageSize = 1), server)
        assertTrue(pages.size >= 3)
        assertEquals(
            setOf(ItemId("old-1"), ItemId("new-1"), ItemId("new-2")),
            store.items.keys,
            "the new epoch's full stream, and only it, is what the cache now holds",
        )
        assertEquals(2L, store.syncState?.epoch)
        assertEquals(commitsBefore + 1, store.commits, "the swap is exactly one transaction")
        assertEquals(pages.last().nextCursor, store.syncState?.cursor)
    }

    @Test
    fun a_rebuild_that_will_not_advance_leaves_the_old_vault_untouched() {
        val store = FakeLocalStore()
        val first = SyncSession(VAULT, store)
        first.start()
        val stamp = SyncCursor(1, stampAt(100), "item-1").encode()
        first.apply(
            PullPage(
                vaultId = VAULT,
                epoch = 1,
                items = listOf(item("item-1", 100)),
                nextCursor = stamp,
                hasMore = false,
            ),
        )
        val commits = store.commits

        val second = SyncSession(VAULT, store)
        second.start()
        assertTrue(second.apply(PullPage(VAULT, epoch = 2, nextCursor = null, hasMore = false)) is PullStep.Continue)
        val stuck = SyncCursor(2, stampAt(50), "x").encode()
        assertTrue(
            second.apply(
                PullPage(VAULT, epoch = 2, items = listOf(item("item-2", 50)), nextCursor = stuck, hasMore = true),
            ) is PullStep.Continue,
        )
        val step = second.apply(
            PullPage(VAULT, epoch = 2, items = listOf(item("item-2", 50)), nextCursor = stuck, hasMore = true),
        )

        assertTrue(step is PullStep.Done, "a stream that will not advance cannot complete a rebuild")
        assertEquals(setOf(ItemId("item-1")), store.items.keys, "a partial set never replaces a whole cache")
        assertEquals(1L, store.syncState?.epoch)
        assertEquals(stamp, store.syncState?.cursor)
        assertEquals(commits, store.commits)
    }
}
