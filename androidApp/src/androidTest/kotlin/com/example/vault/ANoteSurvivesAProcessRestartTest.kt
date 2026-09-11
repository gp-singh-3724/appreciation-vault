package com.example.vault

import android.os.Process
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.vault.android.auth.SessionStore
import com.example.vault.android.data.VaultDataGraph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * **A note written into the vault is still there after the process that wrote it is gone.**
 *
 * This is the product. Everything else in this app is an argument for why somebody should type
 * something into it, and the argument is void if the typing does not survive.
 *
 * ## The bug this exists for, and why nothing else could have caught it
 *
 * A note could be written, "kept" — the composer closed, the vault said there was something in it
 * — and silently lost. `AppSession.adopt` read `next.identity ?: return`, so a device with no
 * session installed no [VaultDataGraph], every `VaultActions` fell back to the no-op default, and
 * SQLCipher never opened a file at all. The 180 JVM tests were green throughout, and they could
 * not have been anything else: they call `AppVaultHost.add` directly and watch a row appear. That
 * proves the *function* writes. It says nothing about whether the button on the glass is wired to
 * it, whether the row went into the vault this phone will open next time, or whether it is on the
 * disk at all once the process holding it dies.
 *
 * So this test does not call anything. It taps what a person taps, types what a person types, and
 * then reads the vault back **in a different process**.
 *
 * ## How the restart happens
 *
 * Instrumentation runs *inside* the app process, so a test cannot restart the app it lives in.
 * The Orchestrator can: `testOptions.execution = "ANDROIDX_TEST_ORCHESTRATOR"` in
 * `androidApp/build.gradle.kts` drives every `@Test` from a fresh process, and
 * `clearPackageData` is deliberately left at its default so `/data/data` — the vault — survives
 * between them. That makes the two methods below one test in two halves, in order
 * ([MethodSorters.NAME_ASCENDING] over the `step1_`/`step2_` names), with the fact they share
 * carried through a file because a field on this class cannot outlive the process.
 *
 * [step2_theNoteIsStillThereInAFreshProcess] asserts the **pid actually changed**. Without that
 * check this test would keep passing, meaninglessly, the day somebody drops the Orchestrator: a
 * second read in the same process would find the note in the same open connection it was written
 * through, which is precisely the state the shipped bug was in.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ANoteSurvivesAProcessRestartTest {

    /**
     * `createEmptyComposeRule`, not `createAndroidComposeRule<MainActivity>()` — the same reason
     * [ColdStartOpensAnEncryptedVaultTest] gives: the Activity-launching rule starts the Activity
     * before `@Before`, and this test has to arrange the device *first*.
     */
    @get:Rule
    val compose = createEmptyComposeRule()

    /**
     * Write it.
     *
     * No word of this is a call into the app's own API. The empty state's seeding route, the
     * composer's first field, "Keep this" — the three things a person actually touches on the
     * fastest route from a fresh install to a non-empty vault.
     */
    @Test
    fun step1_aNoteIsWrittenThroughTheComposer() {
        val handoff = OnDevice.handoffFile(HANDOFF)
        // A stale claim from an earlier run must not be readable as this run's, or step 2 would
        // "prove" the survival of a note this run never wrote.
        handoff.delete()

        // Nothing has opened a vault in this process yet, so the wipe below is the whole truth
        // about this device rather than a deletion underneath a live connection. `VaultDataGraph`
        // is first-caller-wins for the life of a process; a graph here would mean the note was
        // about to be written into a file this method had already removed.
        assertNull(
            "A vault was already open before this test arranged the device.",
            VaultDataGraph.peek(),
        )

        aWipedVaultWithAnIdentity()
        assertTrue(
            "The wipe left a vault database behind, so this is not a first note.",
            !OnDevice.databaseFile().exists() || OnDevice.databaseFile().length() == 0L,
        )
        // And no identity from an earlier class survived it: the vault this method writes into is
        // one minted a moment ago by [aWipedVaultWithAnIdentity], not one somebody else adopted.
        assertNotNull(
            "The wipe left no identity behind, so the empty state will sit behind sign-in.",
            SessionStore(OnDevice.app).readIdentity(),
        )
        assertNull(
            "A session survived the wipe. Reading is not gated on one, but a stale session is " +
                "residue from another test and this method must not run on top of it.",
            SessionStore(OnDevice.app).readSession(),
        )

        ActivityScenario.launch(MainActivity::class.java).use {
            compose.writeSomethingYouDid(NOTE)
            compose.keepIt()

            // What the person is told: the composer closes and the vault stops saying it is
            // empty. This is the half that was true while the note was being lost, and it is
            // asserted first so a failure below reads as "it said it kept it, and it had not".
            compose.awaitNode(
                hasContentDescription(Words.readOne),
                "the vault to say it has something in it after Keep this",
            )

            // And what is actually on disk, in this process, before it dies. Not the assertion
            // this test is for — that is step 2 — but the one that separates "never written" from
            // "written and did not survive", which are different bugs in different files.
            OnDevice.awaitTrue(describe = { "the note to reach the vault database" }) {
                vaultHolds(NOTE)
            }

            assertEquals(
                "The vault should hold exactly the one item this test wrote.",
                1,
                vaultItems().size,
            )
        }

        // pid, the note, and which vault it went into. The third one is diagnostic: if
        // anything wipes this device between the two halves — every other end-to-end test in
        // this suite starts by doing exactly that — the note is legitimately gone and the
        // failure should say so rather than reading as lost data.
        val vault = SessionStore(OnDevice.app).readIdentity()?.vaultId?.value.orEmpty()
        handoff.writeText("${Process.myPid()}\n$NOTE\n$vault")
    }

    /**
     * Read it back, in a process that has never seen it.
     *
     * Two separate claims, and both are needed. The vault *file* still holds the note — that is
     * durability. And the *app* still shows it — that is the promise, and it is the one that
     * would have gone on failing while a row sat unreachable in a vault bound to a second,
     * later-minted `vault_id`.
     */
    @Test
    fun step2_theNoteIsStillThereInAFreshProcess() {
        val handoff = OnDevice.handoffFile(HANDOFF)
        assertTrue(
            "No handoff at $handoff. step1 has to run first and in the same suite — this half " +
                "asserts nothing on its own.",
            handoff.exists(),
        )

        val lines = handoff.readLines()
        val writerPid = lines[0].toInt()
        val note = lines[1]
        val writerVault = lines.getOrElse(2) { "" }

        assertNotEquals(
            "This method is running in the SAME process that wrote the note, so nothing has " +
                "been restarted and this test proves nothing. The Orchestrator is what gives " +
                "each method its own process — check testOptions.execution in " +
                "androidApp/build.gradle.kts and that androidTestUtil carries the orchestrator.",
            writerPid,
            Process.myPid(),
        )
        assertNull(
            "A vault was already open in this process before the Activity launched, so the " +
                "read below would not be a cold one.",
            VaultDataGraph.peek(),
        )

        ActivityScenario.launch(MainActivity::class.java).use {
            // On disk, through a connection opened from cold by this process.
            OnDevice.awaitTrue(
                describe = {
                    val nowVault = SessionStore(OnDevice.app).readIdentity()?.vaultId?.value
                    val wiped = nowVault != writerVault
                    "the note written before the restart. The vault now holds " +
                        "${vaultItems().size} item(s), and this device is holding " +
                        (if (wiped) "a DIFFERENT vault than the one written to — something " +
                            "wiped this device between the two halves of this test, which no " +
                            "test in this suite may do to another" else "the same vault")
                },
            ) { vaultHolds(note) }

            // And reachable: the vault opens on the moment of need rather than on the empty
            // state, one tap serves the note, and the words on the card are the words typed.
            compose.awaitNode(
                hasContentDescription(Words.readOne),
                "the moment of need — a vault holding a note must not open on the empty state",
            )
            compose.tap(Words.readOne)
            compose.awaitNode(
                saying(note),
                "the note itself, in the reader, after a process restart",
            )
        }
    }

    private companion object {

        /** Named after this class so no other two-phase test can overwrite the claim. */
        const val HANDOFF = "note-survives-restart"

        /**
         * Deliberately wordy, deliberately without a digit in it.
         *
         * Digits would collide with `NoBareCountAnywhereTest`'s rule if this text ever found its
         * way onto a built surface, and a short marker could plausibly appear in the app's own
         * copy — which would turn a lost note into a passing test.
         */
        const val NOTE =
            "the night the lights went out and you brought candles up the stairs without asking"
    }
}
