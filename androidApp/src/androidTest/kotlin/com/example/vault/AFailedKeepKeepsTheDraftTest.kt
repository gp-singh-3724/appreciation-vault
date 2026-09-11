package com.example.vault

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.android.data.repo.VaultRepository
import com.example.vault.android.ui.LocalVaultActions
import com.example.vault.android.ui.LocalVaultContent
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.android.ui.model.AddKind
import com.example.vault.android.ui.model.AddOutcome
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.platform.systemClock
import com.example.vault.shared.platform.systemUuidGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **A failed "Keep this" does not lose the words.**
 *
 * The composer used to remove its draft and pop to the vault on the tap — before the SQLCipher
 * transaction had run. When that transaction failed, the host recorded `AddFailure.NOT_WRITTEN` in
 * a field no screen read, and the words were gone from the only place they had ever been. For
 * "something someone sent you", the draft can be the one copy of a dead person's words.
 *
 * ## Why this is an on-device test
 *
 * `AppVaultHostAddTest` proves the host reports `NotKept`. What it cannot see is whether the
 * screen *acts* on that — whether `VaultScreens.AddYourOwn` still pops, whether the draft in
 * `rememberSaveable` survives, whether the sentence under the button is composed. Those are
 * composition-local wiring facts, and the last shipped bug of this shape was exactly one of those.
 *
 * ## What is real here
 *
 * The shell (`AppRoot`, the navigator, `vaultScreens()`), the host, the repository, and the
 * database — a real SQLDelight database on this device whose `item` table is dropped from under
 * the app before the tap, which is what a damaged vault file looks like to the write path. The
 * only thing not real is SQLCipher itself, which `ColdStartOpensAnEncryptedVaultTest` covers.
 */
@RunWith(AndroidJUnit4::class)
class AFailedKeepKeepsTheDraftTest {

    @get:Rule
    val compose = createComposeRule()

    /**
     * Put the keyboard down before this method's process ends.
     *
     * This test finishes on purpose with a composer open, a field focused and a draft in it —
     * that *is* the assertion. What it must not do is hand the device on in that state. The
     * Orchestrator gives every method its own process, but the soft keyboard is the system's, not
     * this process's: a run that ends with it up leaves the **next** test's first screen laid out
     * against a keyboard it never asked for, and the next test in this suite is the composer
     * flow in [ANoteSurvivesAProcessRestartTest]. An `@After` is the earliest point at which the
     * rule's Activity is still alive and the assertions are already made.
     *
     * `runCatching` because this is tidying, not a claim: a torn-down window here must not turn a
     * passing test red.
     */
    @After
    fun leaveTheKeyboardDown() {
        runCatching { Espresso.closeSoftKeyboard() }
    }

    @Test
    fun aFailingStoreKeepsTheDraftOnScreen() {
        val driver = AndroidSqliteDriver(VaultDatabase.Schema, OnDevice.app, null)
        val db = VaultDatabase(driver)
        val repository = VaultRepository(
            db = db,
            vaultId = VAULT,
            outbox = OutboxStore(db),
            clock = systemClock(),
            uuids = systemUuidGenerator(),
            io = Dispatchers.IO,
        )
        val host = AppVaultHost(
            repository = repository,
            photos = null,
            vaultId = VAULT,
            ownerPersonId = OWNER,
            bodyLang = LanguageTag.EN,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        )

        compose.setContent {
            CompositionLocalProvider(
                LocalVaultContent provides host.content,
                LocalVaultActions provides rememberAppVaultActions(host),
            ) {
                AppRoot(navigator = rememberAppNavigator(AvDestination.AddYourOwn))
            }
        }

        compose.tap(Words.addSomethingYouDid)
        compose.awaitNode(hasSetTextAction(), "a writable field in the composer")
        compose.onAllNodes(hasSetTextAction())[0].performTextInput(DRAFT)
        compose.waitUntil(TIMEOUT_MS) { compose.isSaying(DRAFT) }

        // The vault goes out from under the app. Every write from here on throws.
        driver.execute(null, "DROP TABLE item", 0)

        compose.keepIt()

        compose.waitUntil(TIMEOUT_MS) { host.addOutcome is AddOutcome.NotKept }
        compose.waitForIdle()

        assertEquals(
            "The host must report the loss for the composer's own kind.",
            AddOutcome.NotKept(AddKind.MILESTONE, AddFailure.NOT_WRITTEN),
            host.addOutcome,
        )
        assertTrue(
            "The draft left the screen. Those words were the only copy.",
            compose.isSaying(DRAFT),
        )
        compose.onNode(hasContentDescription(Words.keepThis)).assertExists()
        assertTrue(
            "Nothing told the owner. A silent failure is a lost item reported as kept.",
            compose.isSaying(VaultCopy.COMPOSE_NOT_WRITTEN),
        )
    }

    private companion object {
        val VAULT = VaultId("11111111-1111-1111-1111-111111111111")
        val OWNER = PersonId("33333333-3333-3333-3333-333333333333")

        /** Digitless, and never kept — see `HalfWrittenWordsAreNotLostTest.DRAFT`. */
        const val DRAFT = "the last thing she said to me at the door before the taxi came"

        const val TIMEOUT_MS = 15_000L
    }
}
