package com.example.vault

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.vault.android.design.AvTheme
import com.example.vault.android.ui.model.ReaderCard
import com.example.vault.android.ui.model.ReaderThread
import com.example.vault.android.ui.preview.Fixtures
import com.example.vault.android.ui.reader.ReaderScreen
import com.example.vault.shared.design.generated.AvMode
import com.example.vault.shared.model.ItemBody
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.ItemType
import com.example.vault.shared.model.LanguageTag
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **One message. Never a wall.**
 *
 * `DESIGN.md` §8.3 and §13:
 *
 * > a wall of praise reads as noise and invites dismissal
 *
 * and a feed is forbidden outright. `ReaderScreen`'s KDoc restates it as a structural claim —
 * *"exactly one card exists on this screen"* — and that claim is the thing checked here, because
 * it is the one an ordinary refactor breaks by accident. A `LazyColumn` over `thread.cards` is
 * what every instinct and every code assistant reaches for; it renders beautifully, it passes
 * every JVM test in this repository, and it is the end of the product.
 *
 * ## Why this cannot be a JVM test
 *
 * The question is *how many cards are composed*, which is a fact about a real composition on a
 * real screen with a real layout pass behind it. The screen is a pure function of a
 * `ReaderThread`, so a JVM test can call it — and would then be asking the same function the same
 * question it already answers by construction. What is asserted below is the rendered semantics
 * tree: what a person sees and what TalkBack reads out.
 *
 * ## What counts as "a card"
 *
 * [aMessageCard] — a node carrying a state description. `MessageCard` is the only thing in this
 * app that sets one (the reader's position, in words), so the count is exact and involves no copy
 * at all. A wall would raise it; so would an off-screen second card composed and waiting to be
 * scrolled to, which `fetchSemanticsNodes` sees whether or not it is displayed.
 */
@RunWith(AndroidJUnit4::class)
class ReaderShowsOneMessageAtATimeTest {

    @get:Rule
    val compose = createComposeRule()

    /**
     * A thread far longer than a screen, so that a wall would have somewhere to be.
     *
     * Twenty-six cards, each with a marker no other card shares. `Fixtures.thread` is four, which
     * is enough to advance through and not enough to be a wall: a `LazyColumn` of four cards on a
     * tall phone is a page that happens to fit.
     */
    private val longThread = ReaderThread(
        title = "Priya",
        fromPerson = "Priya",
        cards = MARKERS.mapIndexed { index, marker ->
            ReaderCard(
                itemId = ItemId("bulk-$marker"),
                type = ItemType.APPRECIATION,
                body = ItemBody(
                    whatHappened = "The one about $marker.",
                    whyItMattered = "It is still true.",
                ),
                bodyLang = LanguageTag.EN,
                authoredByOwner = false,
                attribution = "Priya",
                occurredOn = null,
                photo = null,
            )
        },
    )

    /**
     * Render the reader.
     *
     * `reduceMotion = false` on purpose, unlike [Surface.Render]. The reduced path advances with
     * a wall-clock `delay` between two cross-fades; the authored path runs entirely on the
     * composition's frame clock, which the test clock owns — so the whole advance is deterministic
     * rather than raced against real milliseconds. Nothing being asserted here is about motion.
     */
    private fun show(thread: ReaderThread) {
        compose.setContent {
            AvTheme(mode = AvMode.DARK, reduceMotion = false) {
                ReaderScreen(thread = thread, onBack = {})
            }
        }
    }

    @Test
    fun aThreadFarLongerThanTheScreenPutsExactlyOneCardOnIt() {
        show(longThread)
        compose.waitForIdle()

        assertEquals(
            "DESIGN.md §13 forbids a feed and ReaderScreen promises exactly one card. A " +
                "twenty-six card thread put ${compose.messageCardsOnScreen()} on screen.",
            1,
            compose.messageCardsOnScreen(),
        )

        // The count alone would be satisfied by a wall that merged into one semantics node, so
        // the words are checked too: the first card's marker is on screen and no other card's is,
        // anywhere in the tree — drawn or merely spoken.
        compose.onNode(saying(MARKERS.first())).assertExists()
        for (marker in MARKERS.drop(1)) {
            if (compose.isSaying(marker)) {
                throw AssertionError(
                    "\"$marker\" is a later card in the thread and it is already composed. The " +
                        "reader is holding more than one message.",
                )
            }
        }
    }

    /**
     * Advancing **replaces** the message rather than adding to it.
     *
     * This is the other half of the same rule, and the half a lazily-scrolling implementation
     * would still get wrong while showing one card at a time on arrival.
     */
    @Test
    fun advancingReplacesTheMessageAndNeverStacksThem() {
        show(Fixtures.thread)
        compose.waitForIdle()

        val first = requireNotNull(Fixtures.thread.cards[0].body).whatHappened
        val second = requireNotNull(Fixtures.thread.cards[1].body).whatHappened

        compose.onNode(saying(first)).assertExists()

        compose.tap(Words.theNextOne)
        compose.waitUntil(ADVANCE_TIMEOUT_MS) { compose.isSaying(second) }

        assertEquals(
            "Advancing the reader left ${compose.messageCardsOnScreen()} cards composed. The " +
                "next message replaces the last one; it does not join it.",
            1,
            compose.messageCardsOnScreen(),
        )
        if (compose.isSaying(first)) {
            throw AssertionError(
                "The message that was on screen before is still composed after advancing. Two " +
                    "messages are readable at once, which is the wall DESIGN.md §8.3 forbids.",
            )
        }

        // …and back, because a reader you cannot return through is not one message at a time
        // either; it is one message once.
        compose.tap(Words.theOneBefore)
        compose.waitUntil(ADVANCE_TIMEOUT_MS) { compose.isSaying(first) }
        assertEquals(
            "Going back left ${compose.messageCardsOnScreen()} cards composed.",
            1,
            compose.messageCardsOnScreen(),
        )
    }

    /**
     * The Devanagari card is one card too.
     *
     * `DESIGN.md` §4.1 — a card sized against English clips on Indic text, and the failure mode
     * that hides is a layout that "fixes" itself by letting the content scroll into a second
     * card's worth of space. `TwoHundredPercentTextDoesNotClipTest` owns the clipping half; this
     * owns the count.
     */
    @Test
    fun theDevanagariCardIsStillExactlyOneCard() {
        show(ReaderThread(title = "माँ", fromPerson = "माँ", cards = listOf(Fixtures.maa)))
        compose.waitForIdle()

        compose.onNode(saying(requireNotNull(Fixtures.maa.body).whatHappened)).assertExists()
        assertEquals(
            "A Devanagari thread rendered ${compose.messageCardsOnScreen()} cards.",
            1,
            compose.messageCardsOnScreen(),
        )
    }

    /**
     * Neither of the reader's two wordless faces puts a card on the screen.
     *
     * `ReaderScreen` has three faces — nothing answered yet, the end of the thread, and a message
     * — and only the last of them is a card. A waiting reader that composed an empty card would
     * satisfy every count above while showing a person a blank message, and the end of a thread
     * that did the same would show them one after there was nothing left.
     *
     * Both faces keep the one affordance they cannot do without: a screen that says nothing still
     * has to be leaveable by tapping, not only by the system gesture.
     */
    @Test
    fun neitherWaitingNorTheEndOfAThreadRendersACard() {
        // One `setContent` for the life of a rule, so the face being shown is state — the same
        // shape `eachSurface` uses.
        val waiting = mutableStateOf(true)
        compose.setContent {
            AvTheme(mode = AvMode.DARK, reduceMotion = false) {
                ReaderScreen(
                    thread = if (waiting.value) null else ReaderThread(null, cards = emptyList()),
                    onBack = {},
                )
            }
        }

        for (face in listOf(true, false)) {
            compose.runOnUiThread { waiting.value = face }
            compose.waitForIdle()
            val name = if (face) "A reader with nothing answered yet" else "The end of a thread"

            assertEquals(
                "$name composed ${compose.messageCardsOnScreen()} message cards.",
                0,
                compose.messageCardsOnScreen(),
            )
            compose.onNode(hasContentDescription(Words.back)).assertExists()
            compose.onNode(hasContentDescription(Words.theNextOne)).assertDoesNotExist()
        }
    }

    private companion object {
        const val ADVANCE_TIMEOUT_MS = 10_000L

        /**
         * Twenty-six distinct, digitless markers — one per card.
         *
         * Words rather than indices so that nothing in this thread could ever read as a counter
         * if it found its way onto a surface (`DESIGN.md` §13).
         */
        val MARKERS = listOf(
            "the hospital car park", "the burnt rice", "the long walk back",
            "the borrowed coat", "the wrong train", "the kitchen table",
            "the second interview", "the letter you kept", "the broken gate",
            "the early bus", "the last summer", "the quiet ward",
            "the new flat", "the old dog", "the corner shop",
            "the sea in October", "the phone box", "the wedding rain",
            "the empty office", "the first day", "the night shift",
            "the found ring", "the bad map", "the shared umbrella",
            "the cold hands", "the way home",
        )
    }
}
