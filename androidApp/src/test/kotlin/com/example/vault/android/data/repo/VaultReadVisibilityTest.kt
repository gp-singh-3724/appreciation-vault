package com.example.vault.android.data.repo

import com.example.vault.android.data.db.TestVault
import com.example.vault.android.data.db.TestVault.VAULT
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.UuidGenerator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The reveal instant the reader is bound to.
 *
 * ### Why this file exists
 *
 * Every readable query — `selectReadable`, `selectReadableItem`, `selectByAuthor` — filters on
 * `revealed_at <= ?`, and the value bound there is [VaultRepository]'s captured `now`, not a live
 * clock read. That capture is load-bearing (a reveal fires by the clock, so the predicate has to
 * be re-evaluated on a pulse rather than only when a table changes) and it is also a trap: a row
 * the repository *itself* writes is stamped `revealed_at` from the clock as it reads at write
 * time, which is by construction **later** than the instant the queries are still bound to.
 *
 * On a device that showed up as the worst bug in the app. A note written in the composer and
 * kept was durably on disk — `exportItems` returned it — and completely invisible: `hasContent`
 * stayed false, `readingOrder` did not contain it, and the vault still said "There is nothing
 * here yet" until `MainActivity.onResume` or a sync happened to pulse the clock. On a fresh
 * install, where the kept note is the only thing in the vault, that reads as total loss.
 *
 * A SQLDelight table-change notification does not fix it, which is why nothing here caught it
 * before: the notification re-runs the query, but it re-runs it with the **same stale bound
 * value**, so the row is filtered out again every single time.
 *
 * These tests hold the reader to "a note kept is a note readable" without an emulator, and they
 * pin the two things the fix must not do in the process: reveal something early, or un-reveal
 * something already shown.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VaultReadVisibilityTest {

    private companion object {
        /** The vault opens. Everything below happens after this instant. */
        const val OPENED_AT = 1_000_000L

        const val KEPT = "aaaaaaaa-0000-0000-0000-00000000000a"
        const val LATER = "aaaaaaaa-0000-0000-0000-00000000000b"
        const val ONE_DAY = 86_400_000L
    }

    private val db: VaultDatabase = TestVault.database()
    private val clock = MutableClock(OPENED_AT)

    /**
     * Constructed at [OPENED_AT], exactly as the real graph constructs it when the vault opens —
     * which is the whole point: the capture happens here, and every write below happens later.
     */
    private fun repository(io: CoroutineDispatcher) = VaultRepository(
        db = db,
        vaultId = VAULT,
        outbox = OutboxStore(db),
        clock = clock,
        uuids = CountingUuids(),
        io = io,
    )

    /**
     * The device bug, end to end: the owner spends five seconds writing, keeps the note, and the
     * vault must have it. Before the fix all three of these assertions failed.
     */
    @Test
    fun `a note kept after the vault opened is readable immediately`() = runTest {
        val repo = repository(UnconfinedTestDispatcher(testScheduler))
        clock.advanceBy(5_000L)
        repo.addOwnItem(ownNote(KEPT))

        assertTrue(
            repo.hasContent.first(),
            "the vault must not still say 'There is nothing here yet' after a note is kept",
        )
        assertEquals(
            listOf(ItemId(KEPT)),
            repo.readingOrder.first(),
            "the kept note must be in the reading order",
        )
        assertNotNull(
            repo.item(ItemId(KEPT)).first(),
            "the reader must be able to resolve the note it just accepted",
        )
    }

    /**
     * The same thing for a subscriber that was already collecting, which is what the app actually
     * does: `AppVaultHost.observe` collects `hasContent` for the life of the composition, so the
     * empty state was live on screen while the note was written.
     */
    @Test
    fun `a live hasContent subscriber sees the note the owner just kept`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repo = repository(dispatcher)
        val seen = mutableListOf<Boolean>()
        val watching = launch(dispatcher) { repo.hasContent.collect { seen += it } }
        assertEquals(listOf(false), seen, "the vault starts empty")

        clock.advanceBy(5_000L)
        repo.addOwnItem(ownNote(KEPT))
        testScheduler.advanceUntilIdle()

        assertEquals(
            listOf(false, true),
            seen,
            "the empty state must flip without an onResume or a sync to pulse the clock",
        )
        watching.cancelAndJoin()
    }

    /**
     * The guardrail on the fix. Moving the reveal instant so a just-written row is visible must
     * not move it to that row's `revealed_at` — a reveal deliberately set in the future is the
     * clock's decision to make, and firing it early would show a birthday message on the wrong
     * day (`FEATURES.md` §3.1, three state columns, three actors).
     */
    @Test
    fun `keeping a note does not fire a reveal that has not happened yet`() = runTest {
        val repo = repository(UnconfinedTestDispatcher(testScheduler))
        clock.advanceBy(5_000L)
        repo.addOwnItem(ownNote(LATER, revealedAt = clock.now().epochMillis + ONE_DAY))

        assertFalse(repo.hasContent.first(), "a reveal a day out has not fired")
        assertEquals(emptyList<ItemId>(), repo.readingOrder.first())
        assertNull(repo.item(ItemId(LATER)).first())
    }

    /**
     * The other guardrail. Wall clocks move backwards — NTP correction, a manual change, a
     * timezone database update — and a message the owner has already been shown must not vanish
     * out of the reading order because of it.
     */
    @Test
    fun `a backwards clock does not un-reveal what has already been read`() = runTest {
        val repo = repository(UnconfinedTestDispatcher(testScheduler))
        clock.advanceBy(5_000L)
        repo.addOwnItem(ownNote(KEPT))
        assertEquals(listOf(ItemId(KEPT)), repo.readingOrder.first())

        clock.advanceBy(-60_000L)
        repo.refreshNow()

        assertEquals(
            listOf(ItemId(KEPT)),
            repo.readingOrder.first(),
            "a clock correction must not take a message back off the reader",
        )
        assertTrue(repo.hasContent.first())
    }

    // -------------------------------------------------------------------------------------

    /** What `AppVaultHost.newItem` builds: approved, and revealed at the clock as it reads now. */
    private fun ownNote(id: String, revealedAt: Long = clock.now().epochMillis) =
        TestVault.item(
            id = id,
            authoredByOwner = true,
            revealedAt = revealedAt,
            createdAt = clock.now().epochMillis,
            stamp = clock.now().epochMillis,
        )

    private class MutableClock(private var millis: Long) : Clock {
        override fun now(): Timestamp = Timestamp(millis)
        fun advanceBy(delta: Long) {
            millis += delta
        }
    }

    private class CountingUuids : UuidGenerator {
        private var n = 0
        override fun newUuid(): String = "cccccccc-0000-0000-0000-%012d".format(++n)
    }
}
