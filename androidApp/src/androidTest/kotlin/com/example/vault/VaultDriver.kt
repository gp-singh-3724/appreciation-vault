package com.example.vault

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.vault.android.data.VaultDataGraph
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.shared.model.Item
import kotlinx.coroutines.runBlocking

/**
 * Driving the real app from a test, and the two facts every end-to-end test here needs.
 *
 * Everything in this file is deliberately *structural or named*, never a typed-out English
 * sentence. Copy moves — the strings the screens say are being lifted into resources — and a test
 * pinned to a literal fails for a reason that has nothing to do with the product being broken. So
 * a control is found either by a semantics property that has no words in it at all
 * ([hasSetTextAction], [aMessageCard]) or by a `contentDescription` read back out of the one
 * object the screens themselves read it from ([Words]).
 */

/**
 * The strings this suite has to hand to a matcher, resolved from the app's own copy.
 *
 * One indirection, on purpose: when `VaultCopy` changes shape — a `const val` becoming a
 * resource lookup, say — this is the single file that has to follow it, rather than five test
 * classes each holding their own copy of the same sentence.
 */
object Words {

    /**
     * The empty state's third seeding route, as `ActionRow` announces it: `"$label. $sub"`.
     *
     * The third one specifically, and never the first two. `VaultScreens.openComposer` fires the
     * system photo picker for `PHOTO` and `SAVED_MESSAGE`, which puts a system UI this suite
     * cannot drive in front of the composer. `MILESTONE` opens straight into the two fields.
     */
    val seedSomethingYouDid: String
        get() = "${VaultCopy.EMPTY_MILESTONE_LABEL}. ${VaultCopy.EMPTY_MILESTONE_SUB}"

    /**
     * The same kind again, from the four-types sheet rather than from the empty state.
     *
     * The draft a composer holds is keyed by kind, so reopening *this* row is what proves the
     * words came back rather than that a fresh composer happened to look the same.
     */
    val addSomethingYouDid: String
        get() = "${VaultCopy.ADD_MILESTONE_LABEL}. ${VaultCopy.ADD_MILESTONE_SUB}"

    /** The composer's one filled control. */
    val keepThis: String get() = VaultCopy.COMPOSE_SAVE

    /** The single affordance on the moment-of-need screen. */
    val readOne: String get() = VaultCopy.MOMENT_READ_ONE

    val theNextOne: String get() = VaultCopy.READER_NEXT

    val theOneBefore: String get() = VaultCopy.READER_PREVIOUS

    /** The way out of a screen that pushed. Not the same affordance as [theOneBefore]. */
    val back: String get() = VaultCopy.READER_BACK

    /** The moment-of-need top bar's route into the add flow. */
    val addToYourVault: String get() = VaultCopy.MOMENT_ADD

    /** The reader's ground route to the controls for whoever wrote the card on screen. */
    val theAuthorsControls: String get() = VaultCopy.READER_AUTHOR_CONTROLS

    /** The block row on a person's controls, as `ActionRow` announces it: `"$label. $sub"`. */
    val blockThisPerson: String
        get() = "${VaultCopy.PERSON_BLOCK}. ${VaultCopy.PERSON_BLOCK_SUB}"

    /** The irreversible half of the confirmation, and the way out of it. */
    val blockAndRemove: String get() = VaultCopy.PERSON_BLOCK_DO

    val leaveThingsAsTheyAre: String get() = VaultCopy.PERSON_BLOCK_KEEP

    /**
     * The close affordance every sheet-like screen carries.
     *
     * `support.Scaffold.closeAction` writes this one inline rather than through `VaultCopy`, so
     * there is no constant to point at. If it grows one, point at it here.
     */
    const val CLOSE: String = "Close"
}

// ── what the semantics tree says, without any words in it ────────────────────────────────────

/**
 * A message card in the reader.
 *
 * `ReaderScreen.MessageCard` is the only node in this app that carries a
 * [SemanticsProperties.StateDescription] — it announces the reader's position there, in words —
 * so "how many messages are on screen" is answerable without knowing a single sentence of copy.
 * That is what makes `DESIGN.md` §13's *one message at a time* checkable rather than merely
 * stated.
 */
val aMessageCard = SemanticsMatcher("a message card") {
    it.config.getOrNull(SemanticsProperties.StateDescription) != null
}

/** How many message cards are on screen right now. */
fun ComposeTestRule.messageCardsOnScreen(): Int =
    onAllNodes(aMessageCard).fetchSemanticsNodes().size

/**
 * A node that puts [fragment] in front of a person — printed, or spoken.
 *
 * Deliberately not `hasText(…, substring = true)`. Two of these tests are about words a person
 * **typed**, which live in `EditableText` rather than in `Text`, and one is about a message that
 * must not be composed anywhere — including in a `contentDescription` that TalkBack would read
 * out. [spokenAndPrinted] is the same four properties `NoBareCountAnywhereTest` walks, for the
 * same reason: `DESIGN.md` §13 is not a rule about pixels.
 */
fun saying(fragment: String) = SemanticsMatcher("a node saying \"$fragment\"") { node ->
    node.spokenAndPrinted().any { it.contains(fragment) }
}

/** Whether anything on screen is saying [fragment] right now. */
fun ComposeTestRule.isSaying(fragment: String): Boolean =
    runCatching { onAllNodes(saying(fragment)).fetchSemanticsNodes().isNotEmpty() }
        .getOrDefault(false)

/**
 * Whether the screen is putting [name] in front of a person — in either of the two spellings a
 * screen in this app writes a name in.
 *
 * A screen that is about one person carries their name in the top bar's eyebrow, and
 * `support/Scaffold.kt`'s `VaultTopBar` draws that slot `uppercase()`d — the eyebrow is a
 * typographic register (`AvType.eyebrow`), not a string the screen invented. `PersonControlsScreen`
 * names its person there and nowhere else until the block question is asked, so [isSaying] alone
 * asks whether the screen is about "Priya" and gets told about "PRIYA".
 *
 * Two spellings, and exactly two: this still tells one person's controls from another person's,
 * which is the only thing asking it is for.
 */
fun ComposeTestRule.isNaming(name: String): Boolean =
    isSaying(name) || isSaying(name.uppercase())

// ── the vault on disk, read the way the app reads it ─────────────────────────────────────────

/**
 * Everything in this process's vault, straight off the encrypted file.
 *
 * Empty — never an error — before [VaultDataGraph] has been installed, which is the whole first
 * second of a cold start. Callers poll it through [OnDevice.awaitTrue] for exactly that reason.
 */
fun vaultItems(): List<Item> = runBlocking {
    VaultDataGraph.peek()?.repository?.exportItems() ?: emptyList()
}

/** True when some item in the vault carries [marker] in either half of its body. */
fun vaultHolds(marker: String): Boolean = vaultItems().any { item ->
    val body = item.body ?: return@any false
    body.whatHappened.contains(marker) || body.whyItMattered.contains(marker)
}

/**
 * A device that knows which vault it holds, and holds nothing in it.
 *
 * Two steps, and the second one is not optional. [OnDevice.wipeVault] leaves
 * `AppSession.neverHadAVault` true, and `MainActivity` renders [AppSignIn] rather than the vault
 * on such a device — correctly, and it is not a wall, but a test that wanted the empty state
 * would sit in front of a sign-in screen wondering where the seeding routes went. Minting the
 * local identity up front is the same call `AppSession.adopt` would make one moment later
 * (`AuthController.identityOrCreateLocal`), so this arranges the *ordinary* state of a phone that
 * has opened the app once — not a special one.
 *
 * Call it before the Activity is launched, never after: [VaultDataGraph] is first-caller-wins for
 * the life of a process.
 */
fun aWipedVaultWithAnIdentity() {
    OnDevice.wipeVault()
    runBlocking { AppBootstrap.auth(OnDevice.app).identityOrCreateLocal() }
}

// ── driving the composer ─────────────────────────────────────────────────────────────────────

/**
 * Wait for a control, bring it into view, and tap it.
 *
 * The scroll is not decoration. `performClick` is a **touch gesture** at the node's centre, not a
 * semantics action, so a control below the fold is one this suite cannot press — and every screen
 * in this app is a `VaultScreen`, which is scrollable *by design* (`DESIGN.md` §11: at 200% text
 * scale the choice is between scrolling and clipping, and clipping is forbidden). "Keep this" sits
 * under two fields and above a soft keyboard; the reader's arrows sit under a card that may carry
 * a photograph. Both are off-screen on a small device and neither is a bug.
 */
fun ComposeTestRule.tap(description: String) {
    awaitNode(hasContentDescription(description), "the control described as \"$description\"")
    onNodeWithContentDescription(description).performScrollTo().performClick()
}

/**
 * From the empty state into the composer, with [text] typed into its first field.
 *
 * The field is found by [hasSetTextAction] and by position — `onAllNodes` returns nodes sorted
 * the way they are laid out, so index 0 is the topmost field, which for `MILESTONE` is *what you
 * did*. No sentence of copy is involved in finding it.
 */
fun ComposeTestRule.writeSomethingYouDid(text: String) {
    tap(Words.seedSomethingYouDid)

    awaitNode(hasSetTextAction(), "a writable field in the composer")
    onAllNodes(hasSetTextAction())[0].performTextInput(text)

    // And the words are actually in it before anything acts on them.
    //
    // `performTextInput` goes through the **input session**, not through a semantics action: it
    // needs the field focused and an input connection alive, and on a loaded device those arrive
    // a frame or several after the node does. A field that was not ready takes the keystrokes
    // nowhere and reports nothing — and the composer's "Keep this" is `enabled = hasSomething`,
    // so the next thing this driver does is press a button that is drawn, findable, scrollable,
    // and dead. The failure then surfaces thirty seconds later as "the vault did not say it has
    // something in it", which is a sentence about the product for a fault in the typing.
    //
    // Two other tests already do this by hand after typing (`AFailedKeepKeepsTheDraftTest`,
    // `HalfWrittenWordsAreNotLostTest.assertStillWritten`). It belongs here, once, so that every
    // caller of this driver gets it.
    OnDevice.awaitTrue(
        timeoutMs = TYPED_TIMEOUT_MS,
        describe = { "the words just typed to reach the composer's first field" },
    ) { isSaying(text) }
}

/**
 * Tap "Keep this", having first established that it is a live control.
 *
 * `ComposeItemScreen.KeepButton` writes its `contentDescription` unconditionally and takes its
 * `onClick` through `Modifier.pressable(enabled = hasSomething && !busy)`. So a Keep with nothing
 * to keep is a node [tap] finds, scrolls to and presses — and pressing it does nothing whatsoever,
 * silently, with no log and no state change. Asking whether it carries a click action is the
 * difference between "it was pressed" and "something shaped like a button was pressed", and it is
 * the same question `EmptyStateOffersItsSeedingRoutesTest` asks of the seeding routes.
 */
fun ComposeTestRule.keepIt() {
    awaitNode(hasContentDescription(Words.keepThis), "the composer's \"Keep this\"")
    onNodeWithContentDescription(Words.keepThis).assert(hasClickAction()) {
        "\"Keep this\" is on screen and disabled, so tapping it keeps nothing and says nothing. " +
            "The composer enables it on having something to keep and on not already being " +
            "mid-keep, so either the draft never reached the field or an earlier keep is still " +
            "outstanding."
    }
    tap(Words.keepThis)
}

/** How long a typed line is given to appear. Generous: a cold composer on a loaded emulator. */
private const val TYPED_TIMEOUT_MS = 15_000L
