package com.example.vault

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.vault.android.ui.LocalVaultActions
import com.example.vault.android.ui.LocalVaultContent
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.android.ui.model.PersonRow
import com.example.vault.android.ui.model.ReaderThread
import com.example.vault.android.ui.model.VaultActions
import com.example.vault.android.ui.model.VaultContent
import com.example.vault.android.ui.model.Voices
import com.example.vault.android.ui.preview.Fixtures
import com.example.vault.shared.model.PersonId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **A wrong card is acted on where it landed, and the irreversible part of it asks first.**
 *
 * `FEATURES.md` §4.6 marks *"Recipient can block a contributor and remove their items"* Stage 1.
 * `public.block_contributor` has existed since `0003_functions.sql` and `SupabasePush` routes
 * `RELATIONSHIP_STATE` straight to it — and **no screen in the shipped app produced that delta**.
 * The one thing a person can do about a message from somebody who turned out to be cruel was
 * unreachable from every surface.
 *
 * That is not a fact a JVM test can see. `PersonControlsScreen` is a pure function and a unit test
 * can hand it a lambda and watch it fire; what a unit test cannot see is whether the shell puts
 * that screen anywhere a person holding a card can get to, whether its callback reaches the host,
 * and whether back out of it lands somewhere sane. This codebase has shipped a fully styled,
 * tappable row wired to `{}` twice (`EmptyStateScreen`'s fourth route,
 * `VaultScreens.COLLECTION_WEB_ORIGIN`), which is exactly this class of defect.
 *
 * So this drives `AppRoot` — the real shell, the real navigator, the real `vaultScreens()` wiring
 * — the same way [MomentOfNeedServesOneAndReachesHelpTest] does.
 *
 * ## The two claims
 *
 * 1. **The route exists, on the ground.** One tap from the card the owner is holding to the
 *    controls for whoever wrote it. `DESIGN.md` §3 puts it *below* the card and never on it, so
 *    the assertion is that the route is reachable from the reader — not that anything on the card
 *    became tappable.
 * 2. **The block asks, and the first tap does nothing.** It is the only act in the app the owner
 *    cannot undo from the screen that offers it, sitting at the bottom of a screen whose other
 *    three choices are all reversible radio buttons. A one-tap block there is a mis-tap that
 *    destroys a dead relative's words.
 */
@RunWith(AndroidJUnit4::class)
class AWrongCardCanBeActedOnWhereItLandedTest {

    @get:Rule
    val compose = createComposeRule()

    /** Priya wrote the card, and Priya is `Fixtures.people[0]` — the same id, on purpose. */
    private val priya: PersonRow = Fixtures.people[0]

    /**
     * What this host hands back when the reader asks for one — the only card it ever serves.
     *
     * A `var` on purpose. The Reader destination asks for a card the moment it is entered, and
     * [actions] answers every ask, so a thread poked into [content] *before* the tap is overwritten
     * by that answer one frame later — a test that set one up that way would be asserting against
     * this field's card rather than against its own fixture. A test that wants a different card in
     * hand sets this, and then reads one.
     */
    private var served = ReaderThread(title = null, cards = listOf(Fixtures.priya))

    private val content = mutableStateOf(
        VaultContent(
            load = VaultLoad.HAS_ITEMS,
            voices = Voices(6),
            people = Fixtures.people,
            crisisResources = Fixtures.crisis,
        ),
    )

    private val blocked = mutableListOf<PersonId>()

    /** Stable for the life of the composition — [LocalVaultActions] is a *static* local. */
    private val actions = VaultActions(
        onAskForOne = { content.value = content.value.copy(thread = served) },
        onBlockPerson = { blocked += it },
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

    /** Into the reader, holding the one card this host is [served]. */
    private fun readOneCard() {
        showTheApp()
        compose.waitForIdle()
        compose.tap(Words.readOne)
        compose.waitUntil(TIMEOUT_MS) { compose.messageCardsOnScreen() == 1 }
    }

    @Test
    fun theReadersGroundReachesTheControlsForWhoeverWroteTheCard() {
        readOneCard()

        compose.onNode(hasContentDescription(Words.theAuthorsControls)).assertExists()

        compose.tap(Words.theAuthorsControls)

        // The person's own controls, identified by the one row that is only ever on them.
        compose.waitUntil(TIMEOUT_MS) { compose.isSaying(VaultCopy.PERSON_PLACEMENT_TITLE) }
        assertTrue(
            "The route from a card reached a screen that is not that person's controls.",
            compose.isNaming(priya.displayName),
        )
        assertEquals(
            "Opening somebody's controls from a card must not be a read of the card.",
            0,
            compose.messageCardsOnScreen(),
        )
    }

    /**
     * The owner's own material has nobody to decide about, so the row is not drawn over it.
     *
     * A route that opens nothing is worse than no route — `VaultActions.onWriteForSomeoneElse`'s
     * KDoc is the same rule in the empty state.
     */
    @Test
    fun theOwnersOwnWordsOfferNoSuchRoute() {
        // Through the host's answer, not around it: see [served].
        served = ReaderThread(title = null, cards = listOf(Fixtures.ownNote))
        readOneCard()

        assertEquals(
            "The reader offered the author's controls over the owner's own note.",
            0,
            compose.onAllNodes(hasContentDescription(Words.theAuthorsControls))
                .fetchSemanticsNodes().size,
        )
    }

    @Test
    fun blockingAsksFirstAndTheFirstTapBlocksNobody() {
        readOneCard()
        compose.tap(Words.theAuthorsControls)
        compose.waitUntil(TIMEOUT_MS) { compose.isSaying(VaultCopy.PERSON_PLACEMENT_TITLE) }

        compose.tap(Words.blockThisPerson)
        compose.waitForIdle()

        assertEquals(
            "Tapping the block row blocked somebody outright. It is the one act in this app " +
                "that cannot be undone from the screen that offers it.",
            emptyList<PersonId>(),
            blocked.toList(),
        )
        assertTrue(
            "The confirmation has to name the person, because the answer is irreversible.",
            compose.isSaying(VaultCopy.personBlockConfirm(priya.displayName)),
        )

        // And the way out of the question leaves nothing changed.
        compose.tap(Words.leaveThingsAsTheyAre)
        compose.waitUntil(TIMEOUT_MS) { compose.isSaying(VaultCopy.PERSON_BLOCK) }
        assertEquals(emptyList<PersonId>(), blocked.toList())
    }

    @Test
    fun confirmingABlockReachesTheHost() {
        readOneCard()
        compose.tap(Words.theAuthorsControls)
        compose.waitUntil(TIMEOUT_MS) { compose.isSaying(VaultCopy.PERSON_PLACEMENT_TITLE) }

        compose.tap(Words.blockThisPerson)
        compose.waitUntil(TIMEOUT_MS) { compose.isSaying(Words.blockAndRemove) }
        compose.tap(Words.blockAndRemove)
        compose.waitForIdle()

        assertEquals(
            "The block row was drawn and confirmed and the host was never asked. This is the " +
                "delta that becomes public.block_contributor, and nothing used to produce it.",
            listOf(priya.personId),
            blocked.toList(),
        )
    }

    /**
     * After a block the person leaves `content.people`, and the screen that was rendering them has
     * nothing left to render. Reached from a card there is no directory behind it, so the shell
     * must not answer an irreversible decision by dropping the owner onto a list of everybody who
     * ever wrote — or back onto the very card they just acted on.
     */
    @Test
    fun aBlockFromACardLandsInTheVaultRatherThanOnAList() {
        readOneCard()
        compose.tap(Words.theAuthorsControls)
        compose.waitUntil(TIMEOUT_MS) { compose.isSaying(VaultCopy.PERSON_PLACEMENT_TITLE) }
        compose.tap(Words.blockThisPerson)
        compose.waitUntil(TIMEOUT_MS) { compose.isSaying(Words.blockAndRemove) }
        compose.tap(Words.blockAndRemove)

        // What a real host does one moment later: the relationship is blocked, so
        // `selectContributors` stops returning them and the row goes.
        content.value = content.value.copy(
            people = Fixtures.people.filterNot { it.personId == priya.personId },
            thread = null,
        )

        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasContentDescription(Words.readOne)).fetchSemanticsNodes()
                .isNotEmpty()
        }
        assertEquals(
            "After blocking from a card the shell left a message card on screen.",
            0,
            compose.messageCardsOnScreen(),
        )
        assertTrue(
            "The directory is not where an irreversible decision should land somebody.",
            // NOT `PEOPLE_EYEBROW`: it is character-for-character `MOMENT_PEOPLE`, which the
            // vault's own top bar announces, so it cannot tell the two screens apart. The lead is
            // on the directory and on a person's controls and nowhere else.
            !compose.isSaying(VaultCopy.PEOPLE_LEAD),
        )
    }

    /** Reached from the directory, back still means "put this person down". */
    @Test
    fun fromTheDirectoryBackStillLeavesTheListShowing() {
        showTheApp()
        compose.waitForIdle()
        compose.tap(VaultCopy.MOMENT_PEOPLE)
        // A second name is what says "the list", rather than one person's controls: the eyebrow is
        // the same string the vault's top bar uses, and the lead is on both screens.
        val somebodyElse = Fixtures.people.last().displayName
        compose.waitUntil(TIMEOUT_MS) { compose.isSaying(somebodyElse) }

        compose.tap(priya.displayName)
        compose.waitUntil(TIMEOUT_MS) { compose.isSaying(VaultCopy.PERSON_PLACEMENT_TITLE) }

        compose.tap(Words.back)
        compose.waitUntil(TIMEOUT_MS) { compose.isSaying(somebodyElse) }
        assertTrue(
            "Back from a person reached through the directory must leave the directory showing.",
            compose.isSaying(priya.displayName),
        )
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
