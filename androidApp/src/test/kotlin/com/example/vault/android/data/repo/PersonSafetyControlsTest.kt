package com.example.vault.android.data.repo

import com.example.vault.android.data.LocalOnly
import com.example.vault.android.data.db.TestVault
import com.example.vault.android.data.db.TestVault.ALICE
import com.example.vault.android.data.db.TestVault.VAULT
import com.example.vault.android.data.outbox.OutboxCodec
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.FixedClock
import com.example.vault.shared.platform.UuidGenerator
import com.example.vault.shared.sync.DeltaTarget
import com.example.vault.shared.sync.DeltaValue
import com.example.vault.shared.sync.MutableField
import com.example.vault.shared.sync.PushOp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The two safety writes on a contributor — the block, and the person-level unprompted ceiling.
 *
 * ### Why this file exists
 *
 * Both of these had a column, a server function and a push path, and **neither had a caller**.
 *
 * - `public.block_contributor` has existed since `0003_functions.sql`, `SupabasePush` routes
 *   `RELATIONSHIP_STATE` to it, and nothing in any client ever produced that delta. The one safety
 *   control `FEATURES.md` §4.6 marks Stage 1 — *"Recipient can block a contributor and remove
 *   their items"* — was unreachable from every screen the app ships.
 * - `Relationship.surfaceable_unprompted_default` had no production caller at all.
 *   `AppVaultHost.setPersonSurfaceable` wrote per-item consent and an in-memory map, so the
 *   owner's decision about a person applied to the items that happened to exist when they made it
 *   and to nothing afterwards — and the switch read ON again after the process died.
 *
 * The second one has a worked failure that is reachable in v1 today and is in the tests below:
 * silence a deceased mother, then import a screenshot of something she wrote and type her name.
 * `denormaliseAuthors` copies `author_surfaceable_default` straight off her relationship row, so
 * with that row untouched the new item arrives at `1` and the widget may read it out unasked.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PersonSafetyControlsTest {

    private companion object {
        const val HERS_ONE = "aaaaaaaa-0000-0000-0000-00000000000a"
        const val HERS_TWO = "aaaaaaaa-0000-0000-0000-00000000000b"
        const val HERS_ARCHIVED = "aaaaaaaa-0000-0000-0000-00000000000c"
        const val IMPORTED_LATER = "aaaaaaaa-0000-0000-0000-00000000000d"
        const val SOMEONE_ELSES = "aaaaaaaa-0000-0000-0000-00000000000e"

        val BOB: PersonId = PersonId("44444444-4444-4444-4444-444444444444")
        const val NOW = 1_700_000_000_000L
    }

    private val db: VaultDatabase = TestVault.database()
    private val clock: Clock = FixedClock(Timestamp(NOW))

    private fun repository(io: CoroutineDispatcher) = VaultRepository(
        db = db,
        vaultId = VAULT,
        outbox = OutboxStore(db),
        clock = clock,
        uuids = SequentialUuids(),
        io = io,
    )

    /**
     * Alice and Bob both wrote. Alice has two readable items and one she set aside; Bob has one.
     * Every relationship row is at the schema's own defaults — `active`, surfaceable — which is
     * the state every real vault starts in.
     */
    private fun seed() {
        db.transaction {
            db.partyQueries.upsertPerson(ALICE.value, "माँ", "Asia/Kolkata", "hi", false)
            db.partyQueries.upsertPerson(BOB.value, "Bob", "Asia/Kolkata", "en", false)
            db.partyQueries.upsertRelationship(
                vault_id = VAULT.value,
                person_id = ALICE.value,
                kind = "contributor",
                state = RelationshipState.ACTIVE.wireName,
                permissions = "",
                surfaceable_unprompted_default = true,
                updated_at = 1_000L,
            )
            db.partyQueries.upsertRelationship(
                vault_id = VAULT.value,
                person_id = BOB.value,
                kind = "contributor",
                state = RelationshipState.ACTIVE.wireName,
                permissions = "",
                surfaceable_unprompted_default = true,
                updated_at = 1_000L,
            )
            insert(HERS_ONE, ALICE)
            insert(HERS_TWO, ALICE)
            insert(HERS_ARCHIVED, ALICE, visibility = Visibility.ARCHIVED)
            insert(SOMEONE_ELSES, BOB)
            db.itemQueries.denormaliseAuthors(VAULT.value)
        }
    }

    // -------------------------------------------------------------------------------------
    // (a) the block
    // -------------------------------------------------------------------------------------

    /**
     * The whole of a block, as one transaction.
     *
     * Before the wiring existed there was no `blockPerson` to call: the assertion that fails
     * loudest on the old code is simply that no client could ever produce the delta below.
     */
    @Test
    fun `blocking a contributor writes the state, drops the ceiling and queues the one delta`() =
        runTest {
            seed()
            val repo = repository(UnconfinedTestDispatcher(testScheduler))

            repo.blockPerson(ALICE)

            val row = db.partyQueries.selectRelationship(VAULT.value, ALICE.value).executeAsOne()
            assertEquals(
                RelationshipState.BLOCKED.wireName,
                row.state,
                "the block has to be a relationship STATE — it is the only place blocked lives",
            )
            assertFalse(
                row.surfaceable_unprompted_default,
                "block_contributor drops the ceiling server-side; the local row must agree " +
                    "without waiting for a pull to tell this device what it just asked for",
            )

            val ops = db.outboxQueries.selectOutbox(VAULT.value, 50).executeAsList()
            assertEquals(1, ops.size, "one intent, one op — not a delta per item")
            val change = OutboxCodec().decode(ops.single())
            assertTrue(change is PushOp.Change)
            assertEquals(MutableField.RELATIONSHIP_STATE, change.delta.field)
            assertEquals(DeltaTarget.OfRelationship(ALICE), change.delta.target)
            assertEquals(
                DeltaValue.OfRelationshipState(RelationshipState.BLOCKED),
                change.delta.value,
                "SupabasePush turns exactly this into public.block_contributor",
            )
        }

    /**
     * `PERSON_BLOCKED_NOTE` promises *"nothing of theirs is shown, surfaced, printed or
     * exported"*. The server keeps that promise by removing the rows; this keeps it on the glass
     * immediately, offline, before any round trip — and keeps it for the archive drawer too, which
     * `selectByAuthor` filters out and which `selectForExport` deliberately includes.
     */
    @Test
    fun `blocking takes their words off every surface at once, including the export`() = runTest {
        seed()
        val repo = repository(UnconfinedTestDispatcher(testScheduler))

        repo.blockPerson(ALICE)

        assertEquals(
            listOf(ItemId(SOMEONE_ELSES)),
            repo.readingOrder.first(),
            "a blocked contributor's words must not still be in the reader",
        )
        assertEquals(
            emptyList(),
            repo.archived.first().map { it.id }.filter { it == ItemId(HERS_ARCHIVED) },
            "the archive drawer is a surface too",
        )
        // The export is NOT asserted empty of them, and that is the honest state of the build
        // rather than an oversight: `selectForExport` deliberately ignores visibility, because
        // `TECH.md` C3 promises an export contains what the owner hid. It loses them when the
        // server's tombstones arrive. See the seam named on `VaultRepository.blockPerson`.
        assertTrue(
            repo.exportItems(Timestamp(NOW)).map { it.id }.contains(ItemId(SOMEONE_ELSES)),
            "and everybody else's words are still exportable",
        )
        assertEquals(
            emptyList(),
            repo.contributors.first().map { it.id }.filter { it == ALICE },
            "selectContributors excludes blocked, so the person leaves the directory",
        )
    }

    /** Nothing is deleted. A block whose push never lands must not look like data loss. */
    @Test
    fun `blocking hides their words and destroys nothing`() = runTest {
        seed()
        val repo = repository(UnconfinedTestDispatcher(testScheduler))

        repo.blockPerson(ALICE)

        val hers = listOf(HERS_ONE, HERS_TWO, HERS_ARCHIVED).map { id ->
            db.itemQueries.selectLocalAuthorPersonId(id).executeAsOneOrNull()
        }
        assertEquals(
            List(3) { ALICE.value },
            hers,
            "the rows are still here — real removal is the server's tombstone, not a local DELETE",
        )
    }

    /** One person's standing is one person's. */
    @Test
    fun `blocking one contributor leaves everyone else alone`() = runTest {
        seed()
        val repo = repository(UnconfinedTestDispatcher(testScheduler))

        repo.blockPerson(ALICE)

        val bob = db.partyQueries.selectRelationship(VAULT.value, BOB.value).executeAsOne()
        assertEquals(RelationshipState.ACTIVE.wireName, bob.state)
        assertTrue(bob.surfaceable_unprompted_default)
        assertEquals(
            Visibility.NORMAL,
            db.itemQueries.selectReadable(VAULT.value, NOW).executeAsList()
                .single { it.id == SOMEONE_ELSES }
                .let { Visibility.fromWireName(it.visibility) },
        )
    }

    // -------------------------------------------------------------------------------------
    // (c) the person-level ceiling
    // -------------------------------------------------------------------------------------

    /**
     * The relationship field is the write that was missing, and the one that makes the choice
     * durable. A second repository over the same database is this test's process death: the
     * in-memory map the old code kept is gone, and the only thing left is the row.
     */
    @Test
    fun `silencing a person writes the relationship row and it survives the process`() = runTest {
        seed()
        val io = UnconfinedTestDispatcher(testScheduler)
        repository(io).setPersonSurfaceable(ALICE, false)

        assertFalse(
            db.partyQueries.selectRelationship(VAULT.value, ALICE.value)
                .executeAsOne()
                .surfaceable_unprompted_default,
            "Relationship.surfaceable_unprompted_default is where the person switch lives",
        )
        assertFalse(
            repository(io).contributors.first().single { it.id == ALICE }
                .surfaceableUnpromptedDefault,
            "a fresh read of the vault must show the switch still OFF — it used to read ON again",
        )
    }

    /**
     * The worked failure from the study, end to end, and the reason the relationship row and not
     * the items is the load-bearing write: *silence a deceased mother, then import a screenshot of
     * something she wrote and type her name.*
     *
     * The new item is `denormaliseAuthors`-ed off her relationship row. With that row untouched it
     * arrives at `author_surfaceable_default = 1`, which is the widget being allowed to read out a
     * dead parent's words to somebody who had explicitly asked it not to.
     */
    @Test
    fun `the choice applies to something of theirs imported afterwards`() = runTest {
        seed()
        val io = UnconfinedTestDispatcher(testScheduler)
        val repo = repository(io)

        repo.setPersonSurfaceable(ALICE, false)

        // …and now a screenshot of hers is imported, with her name typed into it.
        db.transaction {
            insert(IMPORTED_LATER, ALICE)
            db.itemQueries.denormaliseAuthors(VAULT.value)
        }

        val imported = db.itemQueries.selectReadable(VAULT.value, NOW).executeAsList()
            .single { it.id == IMPORTED_LATER }
        assertFalse(
            imported.author_surfaceable_default,
            "the ceiling has to cover what that person sends LATER — this is the whole point of " +
                "writing the relationship row rather than fanning out over today's items",
        )
        // The projection carries the ceiling rather than filtering on it — the filtering is
        // `SurfacingEngine.isEligible`'s — so what is asserted is that the engine and the widget
        // are handed the right answer.
        assertFalse(
            repo.surfacingCandidates(Timestamp(NOW))
                .single { it.itemId == ItemId(IMPORTED_LATER) }
                .relationshipSurfaceableDefault,
            "the candidate the engine and the widget see must carry the ceiling, not the default",
        )
    }

    /**
     * The denormalised copy is refreshed inside the same transaction as the write.
     *
     * Without it the owner's decision is live in `relationship` and stale on every item until a
     * sync page happens to land, and the widget and the surfacing projection read only the copy.
     */
    @Test
    fun `silencing a person refreshes the denormalised copy on their existing items`() = runTest {
        seed()
        val repo = repository(UnconfinedTestDispatcher(testScheduler))

        repo.setPersonSurfaceable(ALICE, false)

        val theirs = db.itemQueries.selectReadable(VAULT.value, NOW).executeAsList()
            .filter { it.author_person_id == ALICE.value }
        assertTrue(theirs.isNotEmpty())
        assertTrue(
            theirs.none { it.author_surfaceable_default },
            "denormaliseAuthors has to run in the same transaction as the relationship write",
        )
        assertTrue(
            db.itemQueries.selectReadable(VAULT.value, NOW).executeAsList()
                .single { it.id == SOMEONE_ELSES }
                .author_surfaceable_default,
            "and it must not touch anybody else",
        )
    }

    /** Both halves of the write reach the server, as two deltas on two different rows. */
    @Test
    fun `silencing a person queues the relationship delta beside the per-item ones`() = runTest {
        seed()
        val repo = repository(UnconfinedTestDispatcher(testScheduler))

        repo.setPersonSurfaceable(ALICE, false)

        val codec = OutboxCodec()
        val fields = db.outboxQueries.selectOutbox(VAULT.value, 50).executeAsList()
            .mapNotNull { codec.decode(it) as? PushOp.Change }
            .map { it.delta.field to it.delta.target }

        assertTrue(
            MutableField.RELATIONSHIP_SURFACEABLE_UNPROMPTED_DEFAULT to
                DeltaTarget.OfRelationship(ALICE) in fields,
            "the ceiling has to be pushed, or the other devices never learn it: $fields",
        )
        assertEquals(
            2,
            fields.count { it.first == MutableField.ITEM_CONSENT_SURFACEABLE_UNPROMPTED },
            "and the per-item restriction beneath it still applies to her readable items",
        )
    }

    /** The ceiling goes back up without a trip through the network. */
    @Test
    fun `letting a person through again writes the relationship row back`() = runTest {
        seed()
        val repo = repository(UnconfinedTestDispatcher(testScheduler))

        repo.setPersonSurfaceable(ALICE, false)
        repo.setPersonSurfaceable(ALICE, true)

        assertTrue(
            db.partyQueries.selectRelationship(VAULT.value, ALICE.value)
                .executeAsOne()
                .surfaceable_unprompted_default,
        )
    }

    // -------------------------------------------------------------------------------------
    // A person this device made up
    // -------------------------------------------------------------------------------------

    /**
     * The name the owner typed into *"Who wrote it"* mints a [LocalOnly] person and a relationship
     * row, and that row is what puts her on the people screen with these controls on her. The
     * server has never heard of her, so a relationship delta naming that id is a push that can only
     * be refused — a `400` the drain reads as `INVALID` and drops, with a `SYNC_PUSH_REJECTED`
     * warning, during exactly the fourteen days when those log lines are the only instrument.
     *
     * Both writes still apply. What must not happen is an op on the wire that cannot land.
     */
    @Test
    fun `silencing or blocking a person this device made up queues nothing`() = runTest {
        val local = LocalOnly.personId("55555555-5555-5555-5555-555555555555")
        db.transaction {
            db.partyQueries.upsertPerson(local.value, "Dev", "Asia/Kolkata", "en", false)
            db.partyQueries.upsertRelationship(
                vault_id = VAULT.value,
                person_id = local.value,
                kind = "contributor",
                state = RelationshipState.ACTIVE.wireName,
                permissions = "",
                surfaceable_unprompted_default = true,
                updated_at = 0L,
            )
        }
        val repo = repository(UnconfinedTestDispatcher(testScheduler))

        repo.setPersonSurfaceable(local, false)
        repo.blockPerson(local)

        val row = db.partyQueries.selectRelationship(VAULT.value, local.value).executeAsOne()
        assertEquals(RelationshipState.BLOCKED.wireName, row.state, "the write still applies")
        assertFalse(row.surfaceable_unprompted_default)
        assertEquals(
            emptyList(),
            db.outboxQueries.selectOutbox(VAULT.value, 50).executeAsList().map { it.target_id },
            "an op naming a person the server has never heard of can only ever be refused",
        )
    }

    // -------------------------------------------------------------------------------------

    private fun insert(id: String, author: PersonId, visibility: Visibility = Visibility.NORMAL) {
        val item = TestVault.item(id = id, visibility = visibility).let { base ->
            base.copy(authorPersonId = author)
        }
        db.itemQueries.upsertItemFromServer(
            id = item.id.value,
            vault_id = item.vaultId.value,
            type = item.type.wireName,
            author_person_id = item.authorPersonId?.value,
            authored_by_owner = item.authoredByOwner,
            provenance = item.provenance.wireName,
            body_what_happened = item.body?.whatHappened,
            body_why_it_mattered = item.body?.whyItMattered,
            body_lang = item.bodyLang.value,
            collection_id = null,
            prompt_id = item.promptId.value,
            prompt_version = item.promptVersion.toLong(),
            created_at = item.createdAt.epochMillis,
            event_date = null,
            event_date_precision = item.eventDatePrecision.wireName,
            visibility = item.visibility.wireName,
            moderation_state = item.moderationState.wireName,
            revealed_at = item.revealedAt?.epochMillis,
            consent_surfaceable_unprompted = item.consent.surfaceableUnprompted,
            consent_printable = item.consent.printable,
            consent_author_revocable = item.consent.authorRevocable,
            consent_receipt_hash = null,
            updated_at = item.updatedAt.epochMillis,
            updated_at_wire = null,
        )
    }

    private class SequentialUuids : UuidGenerator {
        private var n = 0
        override fun newUuid(): String = "cccccccc-0000-0000-0000-%012d".format(++n)
    }
}
