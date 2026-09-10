package com.example.vault

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.vault.android.ui.LocalVaultActions
import com.example.vault.android.ui.LocalVaultContent
import com.example.vault.android.ui.model.CrisisResource
import com.example.vault.android.ui.model.CrisisText
import com.example.vault.android.ui.model.ReaderThread
import com.example.vault.android.ui.model.VaultActions
import com.example.vault.android.ui.model.VaultContent
import com.example.vault.android.ui.model.Voices
import com.example.vault.android.ui.preview.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **The screen for 3am: one decision on it, and help one tap away.**
 *
 * `DESIGN.md` §8.4 and `MomentOfNeedScreen`'s own KDoc:
 *
 * > Someone opening this at 3am has approximately one decision in them, so the screen offers one:
 * > *read one*.
 *
 * and, of the crisis line:
 *
 * > **one tap from the moment-of-need screen**, and one tap from here to a ringing phone. Two taps
 * > total, from a person who may have very little left.
 *
 * Both of those are claims about a **wired app**, not about a screen. `MomentOfNeedScreen` is a
 * pure function of six parameters and a JVM test can hand it six lambdas and watch them fire; what
 * that cannot see is whether the shell puts the reader behind the circle, whether the reader is
 * served one item or a list, whether the crisis sheet is one destination away or behind a screen
 * that does not exist yet, and whether the resource row reaches a handler at all — which is the
 * exact class of defect that shipped twice in this codebase (`VaultScreens.COLLECTION_WEB_ORIGIN`
 * and `EmptyStateScreen`'s fourth row: fully styled tap targets wired to `{}`).
 *
 * So this drives `AppRoot` — the real shell, the real navigator, the real `vaultScreens()` wiring
 * point — with a vault handed to it through the two composition locals `MainActivity` uses. The
 * only thing that is not real is the database behind them, which is [ANoteSurvivesAProcessRestartTest]'s
 * subject rather than this one's.
 *
 * ## Why the crisis resources are supplied rather than resolved
 *
 * `vaultScreens()` falls back to the device's own `CrisisBinding` when the host supplies none, and
 * that binding is resolved from the SIM's country and the device locale — so the words on the
 * screen, and therefore any matcher pinned to them, differ between one emulator and the next.
 * Supplying a list makes `hostSuppliedCrisis` true, which is the path a finished host takes
 * anyway, and makes both the offer and the row's name test data this file owns instead of copy it
 * has to guess.
 */
@RunWith(AndroidJUnit4::class)
class MomentOfNeedServesOneAndReachesHelpTest {

    @get:Rule
    val compose = createComposeRule()

    /** What "read one" is answered with. One card — never a list (`FEATURES.md` §4.4). */
    private val served = ReaderThread(title = null, cards = listOf(Fixtures.priya))

    private val content = mutableStateOf(
        VaultContent(
            load = VaultLoad.HAS_ITEMS,
            voices = Voices(6),
            crisisResources = Fixtures.crisis,
            crisisText = CrisisText(
                entryLead = OFFER_LEAD,
                entryLink = OFFER_LINK,
                title = "Who to call",
                intro = "These are free, confidential, and answered by people.",
                reassurance = "You do not have to be in crisis to call one.",
                privacyNote = "Opening this page is not recorded in your vault.",
            ),
        ),
    )

    private var asks = 0
    private val used = mutableListOf<CrisisResource>()

    /**
     * Stable for the life of the composition — [LocalVaultActions] is a *static* composition
     * local, so handing it a new object on every recomposition would blow the whole subtree away
     * and take the back stack with it.
     */
    private val actions = VaultActions(
        onAskForOne = {
            asks++
            content.value = content.value.copy(thread = served)
        },
        onCrisisResource = { used += it },
    )

    private fun showTheApp() {
        compose.setContent {
            CompositionLocalProvider(
                LocalVaultContent provides content.value,
                LocalVaultActions provides actions,
            ) {
                AppRoot()
            }
        }
    }

    /**
     * One affordance, and it serves exactly one message.
     */
    @Test
    fun theVaultOffersOneThingAndOneTapServesASingleMessage() {
        showTheApp()
        compose.waitForIdle()

        val offered = compose.onAllNodes(hasContentDescription(Words.readOne))
            .fetchSemanticsNodes().size
        assertEquals(
            "The moment of need is one decision. Found $offered controls offering to read one.",
            1,
            offered,
        )
        assertEquals(
            "The moment of need composed a message card. It is not a place to read from — it " +
                "is the one decision that leads to reading (DESIGN.md §8.4).",
            0,
            compose.messageCardsOnScreen(),
        )

        compose.tap(Words.readOne)

        val words = requireNotNull(Fixtures.priya.body).whatHappened
        compose.waitUntil(TIMEOUT_MS) { compose.isSaying(words) }

        assertEquals(
            "One tap on the one affordance must serve one message and not a list.",
            1,
            compose.messageCardsOnScreen(),
        )
        assertEquals(
            "The reader asked the host for an item $asks times on one arrival. Asking twice is " +
                "how a double tap serves somebody a message they did not get to read.",
            1,
            asks,
        )
    }

    /**
     * Help is one tap from the vault, and one more from a ringing phone.
     *
     * And it can be put back down: `AvPresentation.Sheet` is a spec, not a decoration — the whole
     * point of the crisis resources rising as a sheet is that reaching for them must never feel
     * like leaving the vault.
     */
    @Test
    fun crisisResourcesAreOneTapAwayAndOneTapFromBeingReached() {
        showTheApp()
        compose.waitForIdle()

        val offer = "$OFFER_LEAD $OFFER_LINK"
        compose.onNode(hasContentDescription(offer)).assertExists()

        // ONE tap. Not a menu, not a settings screen, not a confirmation.
        compose.tap(offer)

        val first = Fixtures.crisis.first()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasContentDescription(first.name, substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }

        // …and one more tap reaches the handler that dials. `CrisisAction` decides ACTION_DIAL
        // versus a browser; what is asserted here is that the row is connected to anything at all.
        compose.onAllNodes(hasContentDescription(first.name, substring = true))
            .onFirst()
            .performScrollTo()
            .performClick()
        compose.waitForIdle()

        assertEquals(
            "The crisis row was drawn but its handler was never called. On the one screen in " +
                "this app that carries a duty of care, rendered is not the same as works.",
            listOf(first),
            used.toList(),
        )

        // Put it down again: back to the vault, with the vault still behind it.
        compose.tap(Words.CLOSE)
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasContentDescription(Words.readOne)).fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L

        /**
         * The offer, supplied as test data rather than read out of the app.
         *
         * The sentence is the design here (`MomentOfNeedScreen.CrisisLine`), and it is announced
         * whole because it is the only thing a screen-reader user hears on that control. What
         * this file needs is a string it can find the control by; what it must not do is assert
         * that the product's own wording is one particular sentence, which is a review's job and
         * not a test's.
         */
        const val OFFER_LEAD = "If you want to talk to someone tonight —"
        const val OFFER_LINK = "here is who to call"
    }
}
