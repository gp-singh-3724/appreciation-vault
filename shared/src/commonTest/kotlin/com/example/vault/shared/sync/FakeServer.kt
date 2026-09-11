package com.example.vault.shared.sync

import com.example.vault.shared.VAULT
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Tombstone
import com.example.vault.shared.stampMicros

/**
 * A server good enough to test the cursor against, and configurably wrong in the one way
 * `TECH.md` §5.1 warns about.
 *
 * **Every clock here is in microseconds**, because that is what the real server stamps at.
 * `app.stamp()` allocates `change_clock + 1µs` under the vault row lock, and a reveal restamps
 * every approved item one microsecond apart — so a fake that stamped at the client's millisecond
 * would be blind to the exact failure that loses a revealed message: a page boundary cutting
 * inside a millisecond. The stamp goes onto the row as the wire would carry it (six fractional
 * digits, verbatim), and onto the row's [Item.updatedAt] truncated to the millisecond, exactly as
 * the client's `Wire` decodes it.
 *
 * Every row carries two clocks:
 *
 * - **`visibleAt`** — when the transaction committed. Before that instant no reader can see the
 *   row, which is the whole reason out-of-order commits are dangerous.
 * - **`stamp`** — the value of `updated_at`, i.e. the cursor key.
 *
 * With [commitOrderedStamps] the stamp is allocated at commit time under the vault row lock, so
 * it is strictly increasing in commit order. With it false the stamp is `now()` — transaction
 * *start* time — which is what a naive schema does and what silently loses messages.
 */
internal class FakeServer(private val commitOrderedStamps: Boolean = true) {

    private class Row(
        val stamp: ServerStamp,
        val visibleAt: Long,
        val item: Item?,
        val tombstone: Tombstone?,
    )

    private val rows = mutableListOf<Row>()

    /** `vault.change_clock`, in microseconds. */
    private var changeClock = 0L

    var epoch: Long = 1L
    var purgedBefore: Timestamp? = null

    /** Wall clock, microseconds. A pull only sees rows whose transaction had committed by then. */
    var now: Long = Long.MAX_VALUE

    /** How many pages have been served. A test can assert a quiet vault costs one round trip. */
    var pulls: Int = 0
        private set

    /**
     * Records a write. Call these in **commit order** — that is the order the vault row lock
     * serialises them in, and it is the ordering `change_clock` is defined against.
     */
    fun write(item: Item, startedAt: Long, committedAt: Long) {
        rows.removeAll { it.item?.id == item.id }
        val stamp = stampFor(startedAt, committedAt)
        rows += Row(stamp, committedAt, item.copy(updatedAt = stamp.toTimestamp()), null)
    }

    fun remove(tombstone: Tombstone, startedAt: Long, committedAt: Long) {
        rows.removeAll { it.item?.id == tombstone.id }
        val stamp = stampFor(startedAt, committedAt)
        rows += Row(stamp, committedAt, null, tombstone.copy(updatedAt = stamp.toTimestamp()))
    }

    private fun stampFor(startedAt: Long, committedAt: Long): ServerStamp =
        if (commitOrderedStamps) {
            // update vault set change_clock = greatest(clock_timestamp(),
            //                                          change_clock + interval '1 microsecond')
            changeClock = maxOf(committedAt, changeClock + 1)
            stampMicros(changeClock)
        } else {
            stampMicros(startedAt)
        }

    /**
     * One page.
     *
     * **There is no predicate here beyond the cursor.** Hidden rows, archived rows and tombstones
     * are all returned (`TECH.md` §5.2 rule 1); a `where visibility = 'normal'` in this function
     * is exactly the bug that makes a hidden item come back on another device.
     *
     * The comparison is the server's: the full-precision stamp, then the id. The cursor the
     * client sends back is compared against the stamp the server issued, character for character.
     */
    fun pull(request: PullRequest): PullPage {
        pulls += 1
        val cursor = SyncCursorCodec.decode(request.cursor)
        val visible = rows
            .filter { it.visibleAt <= now }
            .filter { row -> cursor == null || cursor.isAfter(row.stamp, rowId(row)) }
            .sortedWith(compareBy({ it.stamp }, { rowId(it) }))

        val page = visible.take(request.limit)
        val nextCursor = page.lastOrNull()
            ?.let { SyncCursor(epoch, it.stamp, rowId(it)).encode() }
            ?: request.cursor

        return PullPage(
            vaultId = VAULT,
            epoch = epoch,
            items = page.mapNotNull { it.item },
            tombstones = page.mapNotNull { it.tombstone },
            nextCursor = nextCursor,
            hasMore = visible.size > page.size,
            purgedBefore = purgedBefore,
        )
    }

    private fun rowId(row: Row): String = row.item?.id?.value ?: row.tombstone!!.id.value
}

/** Runs a whole pull to completion, returning the pages the server served. */
internal fun drain(session: SyncSession, server: FakeServer, maxPages: Int = 50): List<PullPage> {
    val pages = mutableListOf<PullPage>()
    var request = session.start()
    repeat(maxPages) {
        val page = server.pull(request)
        pages += page
        when (val step = session.apply(page)) {
            is PullStep.Continue -> request = step.next
            is PullStep.Done -> return pages
        }
    }
    error("pull did not terminate within $maxPages pages")
}
