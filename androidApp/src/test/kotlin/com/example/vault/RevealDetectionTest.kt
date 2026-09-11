package com.example.vault

import com.example.vault.android.data.db.SqlDelightLocalStore
import com.example.vault.android.data.db.TestVault
import com.example.vault.android.data.db.TestVault.VAULT
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.android.data.repo.VaultRepository
import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.CollectionId
import com.example.vault.shared.model.CollectionState
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.TimeOfDay
import com.example.vault.shared.model.TimeZoneId
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.VaultCollection
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.FixedClock
import com.example.vault.shared.platform.UuidGenerator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Synced items whose reveal has fired open the ceremony — once.
 *
 * The reveal screen and its choreography were built and nothing navigated to them: the
 * destination rendered "Not built yet". This is the host's half of the wiring — turning readable
 * rows from a collection this device has not ceremonied into a `PendingReveal`, and never doing
 * so twice. `AnArrivingRevealOpensOnceTest` holds the on-device half, where the shell navigates.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RevealDetectionTest {

    private val now = 1_700_000_000_000L
    private val clock: Clock = FixedClock(Timestamp(now))
    private val db = TestVault.database()
    private val store = SqlDelightLocalStore(db, VAULT)

    private val recipient = TestVault.OWNER
    private val birthday = collection("cccccccc-0000-0000-0000-000000000001")

    private fun collection(id: String, occasion: String = "birthday") = VaultCollection(
        id = CollectionId(id),
        organizerPersonId = TestVault.ALICE,
        recipientPersonId = recipient,
        recipientVaultId = VAULT,
        occasion = occasion,
        revealLocalDate = CalendarDate(2024, 3, 14),
        revealLocalTime = TimeOfDay(9, 0),
        revealTimezone = TimeZoneId("Asia/Kolkata"),
        revealAt = Timestamp(now - 1_000L),
        state = CollectionState.REVEALED,
        updatedAt = Timestamp(now),
    )

    /** The rows a sync page lands, without the sync: the people, the vault, and the collection. */
    private fun seed(vararg collections: VaultCollection = arrayOf(birthday)) {
        store.transaction {
            upsertVault(TestVault.vault())
            upsertPerson(TestVault.person(id = recipient, name = "Ananya"))
            upsertPerson(TestVault.person(id = TestVault.ALICE, name = "Alice"))
            upsertRelationship(TestVault.relationship())
            collections.forEach { upsertCollection(it) }
        }
    }

    /** One approved, revealed item from Alice, in [collection]. */
    private fun arrive(id: String, collection: VaultCollection = birthday, revealedAt: Long? = now - 500L) {
        store.transaction {
            upsertItem(
                TestVault.item(
                    id = id,
                    revealedAt = revealedAt,
                    createdAt = now - 10_000L,
                    stamp = now,
                ).copy(collectionId = collection.id),
            )
        }
    }

    private fun repository(io: CoroutineDispatcher) = VaultRepository(
        db = db,
        vaultId = VAULT,
        outbox = OutboxStore(db),
        clock = clock,
        uuids = FixedUuids,
        io = io,
    )

    private fun host(
        scope: CoroutineScope,
        repository: VaultRepository,
        ledger: RevealLedger,
        source: RevealSource = FakeSource(),
    ) = AppVaultHost(
        repository = repository,
        photos = null,
        vaultId = VAULT,
        ownerPersonId = recipient,
        bodyLang = LanguageTag.EN,
        scope = scope,
        clock = clock,
        uuids = FixedUuids,
        reveals = source,
        revealLedger = ledger,
    )

    /** The collection and person rows, read from the same database the items are in, but synchronously. */
    private inner class FakeSource(private val withhold: MutableSet<String> = mutableSetOf()) : RevealSource {
        fun withhold(id: String) = withhold.add(id)
        fun release(id: String) = withhold.remove(id)
        override suspend fun collection(id: String): RevealCollection? {
            if (id in withhold) return null
            return db.collectionQueries.selectCollection(id).executeAsOneOrNull()?.let {
                RevealCollection(it.id, it.occasion, PersonId(it.recipient_person_id), it.reveal_local_date)
            }
        }
        override suspend fun personName(id: PersonId): String? =
            db.partyQueries.selectPerson(id.value).executeAsOneOrNull()?.display_name
    }

    // ---------------------------------------------------------------------------------------

    @Test
    fun `items arriving with a fired revealed_at become a pending reveal with the ceremony's payload`() =
        runTest {
            val io = UnconfinedTestDispatcher(testScheduler)
            seed()
            arrive("aaaaaaaa-0000-0000-0000-00000000000a")
            val host = host(backgroundScope, repository(io), InMemoryRevealLedger())

            backgroundScope.launch(io) { host.observe() }

            val pending = assertNotNull(host.pendingReveal, "the ceremony is offered")
            assertEquals(birthday.id.value, pending.collectionId)
            val payload = pending.payload
            assertEquals("birthday", payload.occasion, "intensity comes from the occasion, via the tokens")
            assertEquals("Ananya", payload.recipientName)
            assertEquals("14 March", payload.occasionDateLabel)
            assertEquals(listOf("Alice"), payload.namedContributors)
            assertEquals(0, payload.otherContributors)
            assertEquals(1, payload.messages.size)
            assertEquals("what happened", payload.messages.single().whatHappened)
            assertEquals("Alice", payload.messages.single().authorName)
            assertEquals(false, payload.alreadyOpened)
            assertTrue(host.content.reveal === pending, "and it is what the screens see")
        }

    @Test
    fun `an item whose reveal has not fired offers nothing`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        seed()
        arrive("aaaaaaaa-0000-0000-0000-00000000000a", revealedAt = now + 60_000L)
        val host = host(backgroundScope, repository(io), InMemoryRevealLedger())

        backgroundScope.launch(io) { host.observe() }

        assertNull(host.pendingReveal)
    }

    @Test
    fun `the owner's own material never opens a ceremony`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        seed()
        val repo = repository(io)
        repo.addOwnItem(
            TestVault.item(
                id = "aaaaaaaa-0000-0000-0000-00000000000a",
                authoredByOwner = true,
                revealedAt = now,
                createdAt = now,
                stamp = now,
            ),
        )
        val host = host(backgroundScope, repo, InMemoryRevealLedger())

        backgroundScope.launch(io) { host.observe() }

        assertNull(host.pendingReveal, "no collection, no ceremony")
    }

    /** The finding, verbatim: once. */
    @Test
    fun `a collection is ceremonied once, and more of its items arriving do not reopen it`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        seed()
        arrive("aaaaaaaa-0000-0000-0000-00000000000a")
        val ledger = InMemoryRevealLedger()
        val repo = repository(io)
        val host = host(backgroundScope, repo, ledger)
        backgroundScope.launch(io) { host.observe() }
        val first = assertNotNull(host.pendingReveal)

        host.revealOpened(first.collectionId)
        assertTrue(ledger.seen(first.collectionId), "recorded the moment the seal breaks")
        assertNotNull(host.pendingReveal, "and the ceremony in progress is not pulled from under the reader")

        host.revealDone(first.collectionId)
        runCurrent()
        assertNull(host.pendingReveal, "the invitation is spent")

        // A late message in the same collection — approved after the reveal, say.
        arrive("aaaaaaaa-0000-0000-0000-00000000000b")
        repo.refreshNow()
        assertNull(host.pendingReveal, "the same collection is never offered twice")

        // Nor by a new host in a new process, with the ledger persisted.
        val again = host(backgroundScope, repo, ledger)
        backgroundScope.launch(io) { again.observe() }
        assertNull(again.pendingReveal)
    }

    @Test
    fun `leaving the ceremony without opening it still spends it`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        seed()
        arrive("aaaaaaaa-0000-0000-0000-00000000000a")
        val ledger = InMemoryRevealLedger()
        val host = host(backgroundScope, repository(io), ledger)
        backgroundScope.launch(io) { host.observe() }
        val pending = assertNotNull(host.pendingReveal)

        host.revealDone(pending.collectionId)
        runCurrent()

        assertNull(host.pendingReveal)
        assertTrue(ledger.seen(pending.collectionId), "or the home face would go straight back to it")
    }

    @Test
    fun `a second collection is offered after the first is done`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val anniversary = collection("cccccccc-0000-0000-0000-000000000002", occasion = "anytime")
        seed(birthday, anniversary)
        arrive("aaaaaaaa-0000-0000-0000-00000000000a", birthday)
        arrive("aaaaaaaa-0000-0000-0000-00000000000b", anniversary)
        val host = host(backgroundScope, repository(io), InMemoryRevealLedger())
        backgroundScope.launch(io) { host.observe() }

        val first = assertNotNull(host.pendingReveal)
        host.revealDone(first.collectionId)
        runCurrent()

        val second = assertNotNull(host.pendingReveal, "one ceremony at a time, not none")
        assertTrue(second.collectionId != first.collectionId)
        // Which comes first follows the reading order (newest first, then id); each gets its own
        // intensity from its own occasion, and neither is skipped.
        assertEquals(setOf("birthday", "anytime"), setOf(first.payload.occasion, second.payload.occasion))
    }

    /**
     * The collection row lands on a later page than its items. An item marked "seen" before its
     * row arrived would be a ceremony that never happens; it is left alone until the row is there.
     */
    @Test
    fun `items whose collection row has not arrived wait for it`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        seed()
        arrive("aaaaaaaa-0000-0000-0000-00000000000a")
        val source = FakeSource().apply { withhold(birthday.id.value) }
        val repo = repository(io)
        val host = host(backgroundScope, repo, InMemoryRevealLedger(), source)
        backgroundScope.launch(io) { host.observe() }
        assertNull(host.pendingReveal, "nothing to build a ceremony from yet")

        source.release(birthday.id.value)
        // The next page — any change to the readable set — re-runs the detection.
        arrive("aaaaaaaa-0000-0000-0000-00000000000b")
        repo.refreshNow()

        val pending = assertNotNull(host.pendingReveal)
        assertEquals(2, pending.payload.messages.size, "both items, not just the one that arrived last")
    }

    @Test
    fun `contributors are named up to three and the rest are a magnitude`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        seed()
        val names = listOf("Alice", "Bea", "Cal", "Dev", "Esha")
        store.transaction {
            names.forEachIndexed { i, name ->
                val person = PersonId("dddddddd-0000-0000-0000-%012d".format(i + 1))
                upsertPerson(TestVault.person(id = person, name = name))
                upsertRelationship(TestVault.relationship(personId = person))
                upsertItem(
                    TestVault.item(
                        id = "aaaaaaaa-0000-0000-0000-%012d".format(i + 1),
                        revealedAt = now - 500L,
                        createdAt = now - 10_000L + i,
                        stamp = now,
                    ).copy(authorPersonId = person, collectionId = birthday.id),
                )
            }
        }
        val host = host(backgroundScope, repository(io), InMemoryRevealLedger())
        backgroundScope.launch(io) { host.observe() }

        val payload = assertNotNull(host.pendingReveal).payload
        assertEquals(3, payload.namedContributors.size)
        assertEquals(2, payload.otherContributors)
        assertEquals(5, payload.messages.size)
    }

    /** The real source over the real tables, so the mapping the fake stands in for is checked too. */
    @Test
    fun `the database source reads the collection and the recipient's name`() = runBlocking {
        seed()
        val source = DbRevealSource(db)

        val collection = assertNotNull(source.collection(birthday.id.value))
        assertEquals("birthday", collection.occasion)
        assertEquals(recipient, collection.recipientPersonId)
        assertEquals("2024-03-14", collection.revealLocalDate)
        assertEquals("Ananya", source.personName(recipient))
        assertNull(source.collection("not-a-collection"))
    }

    private object FixedUuids : UuidGenerator {
        private var n = 0
        override fun newUuid(): String = "eeeeeeee-0000-0000-0000-%012d".format(++n)
    }
}
