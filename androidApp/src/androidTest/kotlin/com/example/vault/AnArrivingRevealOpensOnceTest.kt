package com.example.vault

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.hasText
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.example.vault.android.data.db.SqlDelightLocalStore
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.android.data.repo.VaultRepository
import com.example.vault.android.ui.LocalVaultActions
import com.example.vault.android.ui.LocalVaultContent
import com.example.vault.android.ui.reveal.RevealCopy
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.CollectionId
import com.example.vault.shared.model.CollectionState
import com.example.vault.shared.model.Consent
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.ItemBody
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.ItemType
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.ModerationState
import com.example.vault.shared.model.Person
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.PromptId
import com.example.vault.shared.model.Provenance
import com.example.vault.shared.model.Relationship
import com.example.vault.shared.model.RelationshipKind
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.SurfacingPrefs
import com.example.vault.shared.model.TimeOfDay
import com.example.vault.shared.model.TimeZoneId
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Vault
import com.example.vault.shared.model.VaultCollection
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.platform.systemClock
import com.example.vault.shared.platform.systemUuidGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **Items arriving with a fresh `revealed_at` open the ceremony — once.**
 *
 * The reveal screen, its choreography and its state machine were built and tested, and the
 * `Reveal` destination rendered "Not built yet": nothing assembled a payload and nothing navigated
 * there. This drives the real shell with a real host over a real database on this device and
 * asserts the whole path — rows land, the vault's home face goes to the ceremony, the seal is
 * broken, the reader leaves, and a later item in the same collection does **not** open it again.
 *
 * `RevealDetectionTest` holds the host's rules on the JVM; this is the wiring a JVM cannot see.
 */
@RunWith(AndroidJUnit4::class)
class AnArrivingRevealOpensOnceTest {

    @get:Rule
    // The Android rule rather than the plain one: leaving the ceremony below is the system back
    // gesture, and that needs the Activity's dispatcher.
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun itemsArrivingWithAFreshRevealedAtOpenTheCeremonyOnce() {
        val driver = AndroidSqliteDriver(VaultDatabase.Schema, OnDevice.app, null)
        val db = VaultDatabase(driver)
        val store = SqlDelightLocalStore(db, VAULT)
        val repository = VaultRepository(
            db = db,
            vaultId = VAULT,
            outbox = OutboxStore(db),
            clock = systemClock(),
            uuids = systemUuidGenerator(),
            io = Dispatchers.IO,
        )
        val ledger = InMemoryRevealLedger()
        val host = AppVaultHost(
            repository = repository,
            photos = null,
            vaultId = VAULT,
            ownerPersonId = OWNER,
            bodyLang = LanguageTag.EN,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            reveals = DbRevealSource(db),
            revealLedger = ledger,
        )

        compose.setContent {
            LaunchedEffect(host) { host.observe() }
            CompositionLocalProvider(
                LocalVaultContent provides host.content,
                LocalVaultActions provides rememberAppVaultActions(host),
            ) {
                AppRoot()
            }
        }
        compose.waitForIdle()
        assertFalse("Nothing has arrived; nothing may be offered.", sealOnScreen())

        // A sync page lands: the people, the collection, and one approved, revealed message.
        val now = System.currentTimeMillis()
        store.transaction {
            upsertVault(
                Vault(
                    id = VAULT,
                    ownerPersonId = OWNER,
                    surfacingPrefs = SurfacingPrefs.DEFAULT,
                    syncEpoch = 1L,
                    updatedAt = Timestamp(now),
                ),
            )
            upsertPerson(Person(id = OWNER, displayName = "Ananya", timezone = TimeZoneId("UTC")))
            upsertPerson(Person(id = PRIYA, displayName = "Priya", timezone = TimeZoneId("UTC")))
            upsertRelationship(
                Relationship(
                    vaultId = VAULT,
                    personId = PRIYA,
                    kind = RelationshipKind.CONTRIBUTOR,
                    state = RelationshipState.ACTIVE,
                    updatedAt = Timestamp(now),
                ),
            )
            upsertCollection(collection(now))
            upsertItem(message("aaaaaaaa-0000-0000-0000-00000000000a", FIRST, now))
        }
        // The reveal fires by the clock; this is the pulse `MainActivity.onResume` and the sync
        // worker both give.
        repository.refreshNow()

        compose.waitUntil(TIMEOUT_MS) { sealOnScreen() }
        assertEquals(
            "One ceremony, one seal.",
            1,
            compose.onAllNodes(hasText(RevealCopy.open())).fetchSemanticsNodes().size,
        )
        assertTrue("The words are still sealed.", !compose.isSaying(FIRST))

        // The seal breaks. From this moment the collection is ceremonied, whatever happens next.
        compose.onNode(hasText(RevealCopy.open())).performClick()
        compose.waitUntil(TIMEOUT_MS) { ledger.seen(COLLECTION) }

        // The reader leaves — the back gesture, mid-ceremony. The stack settles into the vault.
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(TIMEOUT_MS) { compose.isSaying(Words.readOne) }

        // A late message in the same collection arrives.
        store.transaction { upsertItem(message("aaaaaaaa-0000-0000-0000-00000000000b", SECOND, now)) }
        repository.refreshNow()
        compose.waitForIdle()
        // Give a wrong navigation every chance to happen before asserting it did not.
        Thread.sleep(SETTLE_MS)
        compose.waitForIdle()

        assertFalse(
            "The ceremony opened a second time for a collection this device has already had it for.",
            sealOnScreen(),
        )
        assertTrue("The vault is still where the reader left it.", compose.isSaying(Words.readOne))
    }

    /** The sealed pile's one affordance, by its exact label. */
    private fun sealOnScreen(): Boolean = runCatching {
        compose.onAllNodes(hasText(RevealCopy.open())).fetchSemanticsNodes().isNotEmpty()
    }.getOrDefault(false)

    private fun collection(now: Long) = VaultCollection(
        id = CollectionId(COLLECTION),
        organizerPersonId = PRIYA,
        recipientPersonId = OWNER,
        recipientVaultId = VAULT,
        occasion = "birthday",
        revealLocalDate = CalendarDate(2024, 3, 14),
        revealLocalTime = TimeOfDay(9, 0),
        revealTimezone = TimeZoneId("UTC"),
        revealAt = Timestamp(now - 60_000L),
        state = CollectionState.REVEALED,
        updatedAt = Timestamp(now),
    )

    private fun message(id: String, words: String, now: Long) = Item(
        id = ItemId(id),
        vaultId = VAULT,
        type = ItemType.APPRECIATION,
        authorPersonId = PRIYA,
        authoredByOwner = false,
        provenance = Provenance.COLLECTED,
        body = ItemBody(words, ""),
        bodyLang = LanguageTag.EN,
        collectionId = CollectionId(COLLECTION),
        promptId = PromptId("anchor.showed_up"),
        promptVersion = 1,
        createdAt = Timestamp(now - 120_000L),
        visibility = Visibility.NORMAL,
        moderationState = ModerationState.APPROVED,
        revealedAt = Timestamp(now - 60_000L),
        consent = Consent.COLLECTED_DEFAULT,
        media = emptyList(),
        updatedAt = Timestamp(now),
    )

    private companion object {
        val VAULT = VaultId("11111111-1111-1111-1111-111111111111")
        val OWNER = PersonId("33333333-3333-3333-3333-333333333333")
        val PRIYA = PersonId("22222222-2222-2222-2222-222222222222")
        const val COLLECTION = "cccccccc-0000-0000-0000-000000000001"

        /** Digitless, so `NoBareCountAnywhereTest`'s rule holds here too. */
        const val FIRST = "you drove four hours and sat with me and did not say anything"
        const val SECOND = "you told me to apply for it anyway and I did"

        const val TIMEOUT_MS = 15_000L
        const val SETTLE_MS = 1_500L
    }
}
