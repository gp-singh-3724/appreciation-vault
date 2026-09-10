package com.example.vault

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.vault.android.data.VaultDataGraph
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/**
 * **With nothing to reach, the vault still opens and still reads.**
 *
 * `TECH.md` C1 does not hedge about this:
 *
 * > The local database is the read source of truth. A spinner on the moment-of-need screen is
 * > total product failure.
 *
 * The audience for this product is somebody on a night train, in a hospital corridor, on an
 * aeroplane, or simply out of data — and the one thing they came for is the one thing a
 * network-gated read would take away. Offline is not a degraded mode here; it is the ordinary
 * one, and the online path is the extra.
 *
 * ## What a JVM test cannot say about this
 *
 * The unit suite can prove `VaultRepository` reads from SQLite without a network — it already
 * does, over an in-memory driver and a Ktor `MockEngine`. What it cannot see is the composition:
 * whether the shell renders the vault before or after `AppSession.start` has heard from anything,
 * whether `MainActivity` waits on a session it does not have, whether a screen sits on
 * [VaultLoad.UNKNOWN] because a failing sync never lets the local query answer. Every one of those
 * is a wiring fact on a device, and the failure they produce is exactly the spinner C1 names.
 *
 * ## Two phases, and what each one is for
 *
 * The vault has to hold something before "it still reads" means anything, and a vault seeded in
 * the same process would be one whose SQLCipher connection was already open — which is precisely
 * the thing under test. So the note is written in [step1_aNoteIsWrittenWhileTheAppIsOrdinary] and
 * read back by [step2_theVaultOpensAndReadsWithNothingToReach] in the fresh process the
 * Orchestrator gives it.
 *
 * ## What "offline" means here, exactly
 *
 * This test does **not** turn the radio off. Toggling airplane mode from instrumentation leaves a
 * device offline for everything that runs after it if the process dies mid-test, which is not a
 * cost this suite should impose on the machine it runs on.
 *
 * What it does instead is assert the app's server is genuinely unreachable while the vault is
 * opened and read — `BuildConfig.API_BASE_URL` is `10.0.2.2:54321`, the host loopback where a
 * local Supabase would be listening, and it is stopped. That is a *refused connection* rather than
 * a black hole, so this catches the read path being gated on a sync **result** and would not catch
 * one gated on a sync that hangs. Naming the difference is the point; a test that quietly claimed
 * the stronger thing would be worse than this one.
 *
 * The precondition is checked and **fails loudly** rather than passing without meaning: if the
 * local Supabase happens to be running, this test has proved nothing and says so.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class OfflineVaultOpensAndReadsTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    /** Seed a real vault, through the composer, the way a person would. */
    @Test
    fun step1_aNoteIsWrittenWhileTheAppIsOrdinary() {
        val handoff = OnDevice.handoffFile(HANDOFF)
        handoff.delete()

        aWipedVaultWithAnIdentity()

        ActivityScenario.launch(MainActivity::class.java).use {
            compose.writeSomethingYouDid(NOTE)
            compose.keepIt()
            OnDevice.awaitTrue(describe = { "the note to reach the vault database" }) {
                vaultHolds(NOTE)
            }
        }

        handoff.writeText(NOTE)
    }

    @Test
    fun step2_theVaultOpensAndReadsWithNothingToReach() {
        val handoff = OnDevice.handoffFile(HANDOFF)
        assertTrue(
            "No handoff at $handoff. step1 has to run first and in the same suite.",
            handoff.exists(),
        )
        val note = handoff.readText().trim()

        val api = URI(BuildConfig.API_BASE_URL)
        val port = if (api.port != -1) api.port else DEFAULT_HTTP_PORT
        assertFalse(
            "${api.host}:$port answered, so the app was NOT offline while this test ran and " +
                "nothing below proves what it claims to. Stop the local Supabase (`make " +
                "db-down`) and run this again.",
            reachable(api.host, port),
        )

        val startedAt = System.currentTimeMillis()

        ActivityScenario.launch(MainActivity::class.java).use {
            // The vault opens: the moment of need, not the empty state and not a held ground.
            compose.awaitNode(
                hasContentDescription(Words.readOne),
                "the vault to open with no server to reach",
                timeoutMs = OPEN_BUDGET_MS,
            )
            val openedIn = System.currentTimeMillis() - startedAt

            // And it reads: one tap, one message, still no server.
            compose.tap(Words.readOne)
            compose.awaitNode(
                saying(note),
                "the note, served from the local vault with the server unreachable",
                timeoutMs = OPEN_BUDGET_MS,
            )

            val graph = requireNotNull(VaultDataGraph.peek()) {
                "The vault was rendered but no VaultDataGraph is installed, so what was on " +
                    "screen did not come from the encrypted database."
            }

            // The file it read really is the encrypted one. An offline read out of a plain
            // SQLite file would be the same screen and a different product (`TECH.md` §6.3).
            val file = OnDevice.databaseFile()
            assertFalse(
                "The vault at $file is a plain SQLite file. First bytes: ${OnDevice.header(file)}",
                OnDevice.looksUnencrypted(file),
            )

            // The strongest offline signal available without touching the radio: what was just
            // read has never been anywhere. The note is still sitting in the outbox waiting for a
            // server that is not there, and the read path did not care.
            assertTrue(
                "The note read back offline has no pending outbox change, so it had already " +
                    "reached a server — this run was not offline and proved nothing.",
                runBlocking { graph.repository.pendingChanges() },
            )

            assertTrue(
                "The vault took ${openedIn}ms to open with nothing to reach. TECH.md C1 calls a " +
                    "wait here total product failure; this budget is a guard against a hang, " +
                    "not a performance target.",
                openedIn < OPEN_BUDGET_MS,
            )
        }
    }

    private fun reachable(host: String, port: Int): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), PROBE_TIMEOUT_MS)
            true
        }
    }.getOrDefault(false)

    private companion object {
        const val HANDOFF = "offline-opens-and-reads"

        /** Digitless, for the reason [ANoteSurvivesAProcessRestartTest.NOTE] gives. */
        const val NOTE = "the walk to the station in the rain when neither of us said anything"

        /**
         * Generous on purpose. A cold start here is a native library load and a Keystore unseal
         * on an emulator, and the failure this guards against is an *unbounded* wait, not a slow
         * one — a read gated on a sync would never finish, whatever the budget.
         */
        const val OPEN_BUDGET_MS = 30_000L

        const val PROBE_TIMEOUT_MS = 2_000
        const val DEFAULT_HTTP_PORT = 80
    }
}
