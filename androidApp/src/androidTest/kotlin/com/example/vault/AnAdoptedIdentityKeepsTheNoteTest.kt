package com.example.vault

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.vault.android.auth.SessionStore
import com.example.vault.android.auth.VaultIdentity
import com.example.vault.android.data.VaultDataGraph
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.VaultId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * **A note written before signing in is still there after the server names a different vault.**
 *
 * A phone with no account writes into a vault it minted itself. Signing in — or claiming the
 * collection made for you — resolves the server's vault, which has a different id. Until the
 * reconciliation existed, that left the note on disk under a `vault_id` nothing would query
 * again: written, "kept", and gone from every screen. The JVM tests hold the migration over an
 * in-memory database; this one holds it over the real SQLCipher file, through the real
 * `AuthController`, with the real graph swapped underneath a live composition — none of which a
 * unit test can see.
 *
 * No server is involved. `AuthController.adoptIdentity` is the last step of every path that
 * learns an identity from the server, and it is called here with one made up for the purpose;
 * what it does from that point on is exactly what a claim or a sign-in would do.
 */
@RunWith(AndroidJUnit4::class)
class AnAdoptedIdentityKeepsTheNoteTest {

    /** Empty rule: the device is arranged before the Activity is launched. */
    @get:Rule
    val compose = createEmptyComposeRule()

    /**
     * Leave the device the way this test found it.
     *
     * This is the one method in the suite that ends with a state no real phone is ever in: a
     * vault holding a note under a `vault_id` **no server ever issued**, written into
     * `SessionStore` on purpose, with sync work queued to push it somewhere. Every other test
     * establishes its own precondition and so would survive finding that — but a device left
     * holding an invented identity is residue, and the next method to read it would be reading a
     * lie this test told.
     *
     * The wipe runs after [OnDevice.wipeVault]'s "before the Activity, never after" rule has
     * stopped mattering: the scenario is closed and this process is about to end. `runCatching`
     * because tidying must never fail a test that passed.
     */
    @After
    fun leaveNoInventedIdentityBehind() {
        runCatching { OnDevice.wipeVault() }
    }

    @Test
    fun aNoteSurvivesTheVaultBeingAdopted() {
        aWipedVaultWithAnIdentity()
        val before = SessionStore(OnDevice.app).readIdentity()
            ?: error("the wipe should have left a local identity behind")

        // The identity a claim or a sign-in would resolve: a different person, a different vault.
        val adopted = VaultIdentity(
            personId = PersonId(UUID.randomUUID().toString()),
            vaultId = VaultId(UUID.randomUUID().toString()),
        )
        assertNotEquals(before.vaultId, adopted.vaultId)

        ActivityScenario.launch(MainActivity::class.java).use {
            // A person writes a note, the ordinary way, into the device-local vault.
            compose.writeSomethingYouDid(NOTE)
            compose.keepIt()
            compose.awaitNode(hasContentDescription(Words.readOne), "the vault to hold the note")
            OnDevice.awaitTrue(describe = { "the note to reach the vault database" }) { vaultHolds(NOTE) }
            val localGraph = VaultDataGraph.peek() ?: error("no graph after a note was kept")
            assertEquals(before.vaultId, localGraph.vault)

            // Then the server says the account owns a different vault.
            runBlocking { AppBootstrap.auth(OnDevice.app).adoptIdentity(adopted) }

            // The process now holds the adopted vault, over the same database, and the note is in it.
            OnDevice.awaitTrue(describe = { "the graph to be rebound to the adopted vault" }) {
                VaultDataGraph.peek()?.vault == adopted.vaultId
            }
            assertTrue(
                "The note must still be readable through the adopted vault: ${vaultItems().size} item(s) found.",
                vaultHolds(NOTE),
            )
            val item = vaultItems().single()
            assertEquals(adopted.vaultId, item.vaultId)
            assertEquals(adopted.personId, item.authorPersonId)

            // On disk, so the next launch opens the adopted vault and not the old one.
            assertEquals(adopted, SessionStore(OnDevice.app).readIdentity())

            // And in front of the person: the composition followed the swap and still offers the
            // note rather than the empty state.
            compose.awaitNode(
                hasContentDescription(Words.readOne),
                "the moment of need, still, after the vault was adopted",
            )
            compose.tap(Words.readOne)
            compose.awaitNode(saying(NOTE), "the note itself, in the reader, after the adoption")
        }
    }

    private companion object {
        /** Wordy and digit-free, for the same reasons as `ANoteSurvivesAProcessRestartTest`. */
        const val NOTE = "the morning you drove across town with soup because I said I was fine"
    }
}
