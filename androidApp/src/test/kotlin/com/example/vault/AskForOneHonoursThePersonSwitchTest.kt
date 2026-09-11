package com.example.vault

import com.example.vault.android.data.db.TestVault
import com.example.vault.android.data.db.TestVault.ALICE
import com.example.vault.android.data.db.TestVault.VAULT
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.android.data.repo.VaultRepository
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.FixedClock
import com.example.vault.shared.platform.UuidGenerator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * "Read one", with somebody silenced.
 *
 * `AppVaultHost.askForOne` has two paths and, before this, **neither of them honoured the person
 * switch**:
 *
 *  1. the surfacing projection, which filters per-item consent and the blocked state but carries
 *     `author_surfaceable_default` without filtering on it (the filtering is
 *     `SurfacingEngine.isEligible`'s, and this path deliberately does not go through the engine);
 *  2. and a fallback — *"the most recent readable item"* — which filtered nothing at all.
 *
 * So the fallback that exists to avoid an empty card served the most recent readable message in the
 * vault, and the most recent message in the vault is routinely the one from the person the owner
 * silenced. The spelling of that on a device is a deceased mother's words arriving at 3am for
 * somebody who had gone to the trouble of choosing not to be shown them, out of the one button on
 * the one screen `IDEA.md` §6.1 is written for.
 *
 * The switch's own copy is what settles whether a *prompted* ask should honour it:
 * *"their words only ever appear because you opened them."* Opening **them** is `readPerson`,
 * reached from their name on the people screen. "Serve me one" is not opening them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AskForOneHonoursThePersonSwitchTest {

    private companion object {
        /** Hers, and the newest thing in the vault — so it is what any unfiltered fallback picks. */
        const val HERS_NEWEST = "aaaaaaaa-0000-0000-0000-00000000000a"
        const val SOMEONE_ELSES = "aaaaaaaa-0000-0000-0000-00000000000b"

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

    private fun host(scope: CoroutineScope, repository: VaultRepository) = AppVaultHost(
        repository = repository,
        photos = null,
        vaultId = VAULT,
        ownerPersonId = TestVault.OWNER,
        bodyLang = LanguageTag.EN,
        scope = scope,
        clock = clock,
        uuids = SequentialUuids(),
    )

    /**
     * Both items are readable and both have per-item consent at the column default, which is the
     * state a collected message actually arrives in.
     */
    private fun seed() {
        db.transaction {
            db.partyQueries.upsertPerson(ALICE.value, "माँ", "Asia/Kolkata", "hi", false)
            db.partyQueries.upsertPerson(BOB.value, "Bob", "Asia/Kolkata", "en", false)
            listOf(ALICE, BOB).forEach { person ->
                db.partyQueries.upsertRelationship(
                    vault_id = VAULT.value,
                    person_id = person.value,
                    kind = "contributor",
                    state = RelationshipState.ACTIVE.wireName,
                    permissions = "",
                    surfaceable_unprompted_default = true,
                    updated_at = 1_000L,
                )
            }
            insert(SOMEONE_ELSES, BOB, createdAt = 1_000L)
            insert(HERS_NEWEST, ALICE, createdAt = 2_000L)
            db.itemQueries.denormaliseAuthors(VAULT.value)
        }
    }

    /** The fallback's own case: nothing is marked surfaceable, so the projection is empty. */
    private fun silenceEveryItem() {
        db.transaction {
            listOf(HERS_NEWEST, SOMEONE_ELSES).forEach {
                db.itemQueries.setConsentSurfaceable(false, it)
            }
        }
    }

    @Test
    fun `the fallback does not serve a silenced person when somebody else is available`() =
        runTest {
            val io = UnconfinedTestDispatcher(testScheduler)
            seed()
            val repo = repository(io)
            repo.setPersonSurfaceable(ALICE, false)
            silenceEveryItem()
            val host = host(this, repo)

            host.askForOne()
            advanceUntilIdle()

            assertEquals(
                listOf(ItemId(SOMEONE_ELSES)),
                host.content.thread?.cards?.map { it.itemId },
                "the fallback used to take the newest readable item, which is hers",
            )
        }

    /**
     * The same on the primary path: the projection still contains her items when the silencing
     * happened before they arrived, because per-item consent is at its default on anything
     * imported afterwards.
     */
    @Test
    fun `read one does not serve a person silenced before their words arrived`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        db.transaction {
            db.partyQueries.upsertPerson(ALICE.value, "माँ", "Asia/Kolkata", "hi", false)
            db.partyQueries.upsertRelationship(
                vault_id = VAULT.value,
                person_id = ALICE.value,
                kind = "contributor",
                state = RelationshipState.ACTIVE.wireName,
                permissions = "",
                surfaceable_unprompted_default = true,
                updated_at = 1_000L,
            )
        }
        val repo = repository(io)
        repo.setPersonSurfaceable(ALICE, false)

        // …and only now does a screenshot of hers get imported, with her name typed into it.
        db.transaction {
            insert(HERS_NEWEST, ALICE, createdAt = 2_000L)
            db.itemQueries.denormaliseAuthors(VAULT.value)
        }
        val host = host(this, repo)

        host.askForOne()
        advanceUntilIdle()

        assertEquals(
            emptyList(),
            host.content.thread?.cards?.map { it.itemId },
            "hers is the only thing in the vault and she is silenced, so there is nothing to serve",
        )
    }

    /** An empty card is the honest answer in exactly one state, and this is it. */
    @Test
    fun `an empty card appears only when every author is silenced`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        seed()
        val repo = repository(io)
        repo.setPersonSurfaceable(ALICE, false)
        repo.setPersonSurfaceable(BOB, false)
        silenceEveryItem()
        val host = host(this, repo)

        host.askForOne()
        advanceUntilIdle()

        assertEquals(emptyList(), host.content.thread?.cards?.map { it.itemId })
    }

    /** And with nobody silenced the fallback still answers, which is the reason it exists. */
    @Test
    fun `the fallback still answers when nobody is silenced`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        seed()
        silenceEveryItem()
        val host = host(this, repository(io))

        host.askForOne()
        advanceUntilIdle()

        assertEquals(
            listOf(ItemId(HERS_NEWEST)),
            host.content.thread?.cards?.map { it.itemId },
            "every item's author declined to be shown unasked, but the owner has asked",
        )
    }

    /** Reaching the person on purpose is untouched — that is the sentence the switch promises. */
    @Test
    fun `reading a silenced person on purpose still serves their words`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        seed()
        val repo = repository(io)
        repo.setPersonSurfaceable(ALICE, false)
        val host = host(this, repo)

        host.readPerson(ALICE)
        advanceUntilIdle()

        assertTrue(
            host.content.thread?.cards?.map { it.itemId } == listOf(ItemId(HERS_NEWEST)),
            "silencing somebody must never put their words out of the owner's own reach",
        )
    }

    // -------------------------------------------------------------------------------------

    private fun insert(id: String, author: PersonId, createdAt: Long) {
        val item = TestVault.item(id = id, createdAt = createdAt)
            .copy(authorPersonId = author)
        db.itemQueries.upsertItemFromServer(
            id = item.id.value,
            vault_id = item.vaultId.value,
            type = item.type.wireName,
            author_person_id = item.authorPersonId?.value,
            authored_by_owner = false,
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
            visibility = Visibility.NORMAL.wireName,
            moderation_state = item.moderationState.wireName,
            revealed_at = item.revealedAt?.epochMillis,
            consent_surfaceable_unprompted = true,
            consent_printable = true,
            consent_author_revocable = true,
            consent_receipt_hash = null,
            updated_at = item.updatedAt.epochMillis,
            updated_at_wire = null,
        )
    }

    private class SequentialUuids : UuidGenerator {
        private var n = 0
        override fun newUuid(): String = "dddddddd-0000-0000-0000-%012d".format(++n)
    }
}
