package com.example.vault.android.data.repo

import com.example.vault.android.data.db.TestVault
import com.example.vault.android.data.db.TestVault.ALICE
import com.example.vault.android.data.db.TestVault.VAULT
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.SurfacingChannel
import com.example.vault.shared.model.SurfacingPrefs
import com.example.vault.shared.model.SurfacingRule
import com.example.vault.shared.model.SurfacingRuleId
import com.example.vault.shared.model.TimeZoneId
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.FixedClock
import com.example.vault.shared.platform.UuidGenerator
import com.example.vault.shared.surfacing.SurfacingDecision
import com.example.vault.shared.surfacing.SurfacingEngine
import com.example.vault.shared.surfacing.SurfacingRequest
import com.example.vault.shared.surfacing.SuppressionReason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `RelationshipState.DECEASED`, from the row a pull writes to the decision a widget would make.
 *
 * ### The trap this closes
 *
 * `DECEASED` was modelled, named in the copy the owner reads (*"No longer with us"*), settable by
 * nobody — and **treated by the engine exactly like `ACTIVE`**. The only thing standing between a
 * dead parent's words and an unasked arrival was
 * `Relationship.surfaceable_unprompted_default`, whose schema default is `true`. So
 * `FEATURES.md` §4.6's *"Deceased-contributor handling — never surprise, always opt-in"* was
 * implemented as opt-**out**, against a flag nobody had ever been asked about.
 *
 * It is tested from the database rather than only against the engine because the trap is made of
 * two pieces that are easy to hold correctly one at a time: a relationship row at its defaults,
 * and a denormalised copy that faithfully carries those defaults onto every item. Both are right.
 * Together they are an ambush.
 *
 * `SurfacingEngineTest` holds the pure-function half in `:shared`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DeceasedNeverArrivesUnaskedTest {

    private companion object {
        const val HERS = "aaaaaaaa-0000-0000-0000-00000000000a"
        const val NOW = 1_700_000_000_000L
    }

    private val db: VaultDatabase = TestVault.database()
    private val clock: Clock = FixedClock(Timestamp(NOW))

    private fun repository() = VaultRepository(
        db = db,
        vaultId = VAULT,
        outbox = OutboxStore(db),
        clock = clock,
        uuids = object : UuidGenerator {
            private var n = 0
            override fun newUuid(): String = "eeeeeeee-0000-0000-0000-%012d".format(++n)
        },
        io = UnconfinedTestDispatcher(),
    )

    /** Exactly what a pull writes: her standing, and every consent flag at its column default. */
    private fun seed(state: RelationshipState) {
        db.transaction {
            db.partyQueries.upsertPerson(ALICE.value, "माँ", "Asia/Kolkata", "hi", false)
            db.partyQueries.upsertRelationship(
                vault_id = VAULT.value,
                person_id = ALICE.value,
                kind = "contributor",
                state = state.wireName,
                permissions = "",
                // The DEFAULT. Nobody has touched this, which is the whole point.
                surfaceable_unprompted_default = true,
                updated_at = 1_000L,
            )
            val item = TestVault.item(id = HERS).copy(authorPersonId = ALICE)
            db.itemQueries.upsertItemFromServer(
                id = item.id.value,
                vault_id = item.vaultId.value,
                type = item.type.wireName,
                author_person_id = ALICE.value,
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
            db.itemQueries.denormaliseAuthors(VAULT.value)
        }
    }

    private val widget = SurfacingRule(
        id = SurfacingRuleId("rule-widget"),
        vaultId = VAULT,
        channel = SurfacingChannel.WIDGET,
        enabled = true,
    )

    private val prefs = SurfacingPrefs(
        unpromptedEnabled = true,
        includeOwnMaterial = true,
        timezone = TimeZoneId("Asia/Kolkata"),
    )

    private suspend fun decide(): SurfacingDecision = SurfacingEngine.select(
        SurfacingRequest(
            rule = widget,
            prefs = prefs,
            now = Timestamp(NOW),
            candidates = repository().surfacingCandidates(Timestamp(NOW)),
            seed = 1L,
        ),
    )

    /**
     * The ambush, as the widget would have performed it: her row says `deceased`, nobody has
     * answered any question, and the old engine served her words.
     */
    @Test
    fun `a deceased contributors words are not served unasked at the column defaults`() = runTest {
        seed(RelationshipState.DECEASED)

        assertEquals(
            SurfacingDecision.Suppressed(SuppressionReason.NO_ELIGIBLE_ITEMS),
            decide(),
            "nothing about this row records a choice, so it cannot be read as one",
        )
    }

    /**
     * The same row with the standing left alone still surfaces. What is gated is the standing, and
     * the gate is not quietly a broader one.
     */
    @Test
    fun `the same row from a living contributor still surfaces`() = runTest {
        seed(RelationshipState.ACTIVE)

        assertEquals(SurfacingDecision.Serve(ItemId(HERS)), decide())
    }

    /**
     * And it costs the owner nothing they can see. `selectReadable` is the reader, and gating the
     * unprompted path must not take a dead parent's words out of the vault — that would be the
     * opposite failure and a far worse one.
     */
    @Test
    fun `a deceased contributors words stay readable in the vault`() = runTest {
        seed(RelationshipState.DECEASED)

        assertEquals(
            listOf(HERS),
            db.itemQueries.selectReadable(VAULT.value, NOW).executeAsList().map { it.id },
        )
        assertEquals(
            listOf(ItemId(HERS)),
            repository().exportItems(Timestamp(NOW)).map { it.id },
            "and they are still in the copy the owner keeps",
        )
    }
}
