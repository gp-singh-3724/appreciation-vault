package com.example.vault

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.unit.Density
import com.example.vault.shared.design.generated.AvMode
import com.example.vault.android.auth.AccountRecoveryScreen
import com.example.vault.android.auth.AuthFailure
import com.example.vault.android.auth.ClaimFailure
import com.example.vault.android.auth.RecoveryActions
import com.example.vault.android.auth.SignInActions
import com.example.vault.android.auth.SignInScreen
import com.example.vault.android.auth.SignInState
import com.example.vault.android.auth.SignInStep
import com.example.vault.android.design.AvTheme
import com.example.vault.android.ui.add.AddYourOwnScreen
import com.example.vault.android.ui.add.ComposeItemScreen
import com.example.vault.android.ui.empty.EmptyStateScreen
import com.example.vault.android.ui.model.AddKind
import com.example.vault.android.ui.model.ReaderThread
import com.example.vault.android.ui.moment.CrisisResourcesScreen
import com.example.vault.android.ui.moment.MomentOfNeedScreen
import com.example.vault.android.ui.people.PeopleScreen
import com.example.vault.android.ui.people.PersonControlsScreen
import com.example.vault.android.ui.preview.Fixtures
import com.example.vault.android.ui.reader.ReaderScreen
import com.example.vault.android.ui.reveal.RevealMessage
import com.example.vault.android.ui.reveal.RevealPayload
import com.example.vault.android.ui.reveal.RevealScreen
import com.example.vault.android.ui.unavailable.VaultUnavailableScreen
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.LanguageTag

/**
 * One rendering of one screen, named, so a failure says which screen it was.
 *
 * The two suite-wide rules — no counts anywhere (`DESIGN.md` §13) and nothing clipped at 200%
 * (§11) — are properties of *every* screen, not of a screen someone remembered to check. So they
 * are asserted against this list, and a new screen joins the list rather than getting its own
 * bespoke test.
 */
class Surface(val name: String, val content: @Composable () -> Unit)

/**
 * Every screen this build actually ships, in its most loaded state.
 *
 * The **reveal** is here now that `VaultScreens.Reveal` renders it, at its sealed step — three
 * names and "three others" in words, the artboard's own line — and so is the **vault-unavailable**
 * face, which is the one screen that has to hold up on the night the vault would not open.
 *
 * **Most loaded on purpose.** A count appears where there is something to count and a layout
 * clips where there is something to clip, so the empty renderings prove nothing: the fixtures
 * used here are the populated ones — six voices, a four-card thread including the Devanagari card
 * (`DESIGN.md` §4.1: Indic line boxes are taller and a card sized against English clips), three
 * people including one who has died, and the full crisis directory.
 *
 * **What is not here, and why.** Three things, named rather than left for a reader to discover,
 * because a list that claims to be complete is worth nothing if its gaps are invisible:
 *
 *  - **`ExportScreen`**, which is written and translated but which nothing navigates to yet:
 *    `AppScreens` has no export destination and `grep` finds no caller. It belongs here the day
 *    a route reaches it, and not before — a screen no build can reach is not a screen this build
 *    ships.
 *  - The recovery screen's **export row**, for the same reason one layer down. `AppSignIn` is
 *    the only way to that screen and passes `hasLocalVault = false`: recovery is only reachable
 *    from a device with no vault on it, so there is nothing to take a copy of. The row itself is
 *    the same `RecoveryRow` as the two above it, which are rendered.
 *
 * Everything the app can actually put on the glass is here. In particular the auth screens are:
 * `MainActivity` renders `AppSignIn` instead of the vault on any device that has never held one,
 * so sign-in is the literal first screen of a fresh install — and the screen whose copy moved
 * into `res/values` and `res/values-hi` most recently, which is the change most likely to break
 * a line at 200%.
 */
fun builtSurfaces(): List<Surface> = listOf(
    // The first screen of a fresh install — `MainActivity` renders `AppSignIn` before the vault
    // whenever `AppSession.neverHadAVault`. In the build that has a Google client id, since the
    // affordance is config-gated rather than unbuilt (`AuthConfig.googleAvailable`), and carrying
    // a failure, since that quiet line is a real state and one more sentence to fit.
    Surface("SignIn") {
        SignInScreen(
            state = SignInState(
                step = SignInStep.CHOOSE,
                googleAvailable = true,
                failure = AuthFailure.NoGoogleAccount,
            ),
            actions = SignInActions(),
        )
    },
    // The second step, as it is entered: the code field empty, so the field is rendering its
    // placeholder. That placeholder is "000000" — see `NoBareCountAnywhereTest.offenceIn`, which
    // carves out what a text input draws rather than pretending this screen does not ship.
    Surface("SignIn (code step)") {
        SignInScreen(
            state = SignInState(
                step = SignInStep.CODE,
                email = "grandmother@example.com",
                failure = AuthFailure.BadCode,
            ),
            actions = SignInActions(),
        )
    },
    // The claim step as a refused claim leaves it: signed in, over a vault no server issued,
    // with the refusal's sentence, the body saying where writing lives meanwhile, and both exits
    // ("I did not receive a link", "Not now"). `MainActivity` re-opens on this every launch until
    // the account holds a server vault, so it is a screen that is actually read.
    Surface("SignIn (claim, signed in)") {
        SignInScreen(
            state = SignInState(
                step = SignInStep.CLAIM,
                signedIn = true,
                claimInput = "https://example.test/r/not-a-real-token",
                claimFailure = ClaimFailure.ALREADY_CLAIMED,
            ),
            actions = SignInActions(),
        )
    },
    // Where "I cannot get in" goes. `TECH.md` §7 calls this the worst support case in the
    // product, and it is the screen a frightened person reads at the largest text size they own.
    Surface("AccountRecovery") {
        AccountRecoveryScreen(
            actions = RecoveryActions(),
            googleAvailable = true,
            hasLocalVault = false,
        )
    },
    // The most important screen in the app (`DESIGN.md` §8.1).
    Surface("EmptyState") {
        EmptyStateScreen(onSeed = {}, onWriteForSomeoneElse = null)
    },
    // …and the same screen in the build that has somewhere for the fourth route to go, since
    // that row is the one carrying a chevron and an accent.
    Surface("EmptyState + write-for-someone-else") {
        EmptyStateScreen(onSeed = {}, onWriteForSomeoneElse = {})
    },
    // The moment of need. `Voices(6)` is the fixture that would print "6" if anything ever
    // decided a magnitude was a number.
    Surface("MomentOfNeed") {
        MomentOfNeedScreen(
            voices = Fixtures.seeded.voices,
            onAskForOne = {},
            onOpenCrisis = {},
            onAdd = {},
            onOpenPeople = {},
            crisisText = Fixtures.seeded.crisisText,
        )
    },
    Surface("MomentOfNeed (nothing written yet)") {
        MomentOfNeedScreen(
            voices = Fixtures.empty.voices,
            onAskForOne = {},
            onOpenCrisis = {},
            onAdd = {},
            onOpenPeople = {},
        )
    },
    // The reader, four cards deep — where a "3 of 17" would live if this product had one.
    Surface("Reader") {
        ReaderScreen(thread = Fixtures.thread, onBack = {})
    },
    // The same reader in the build whose shell can take the ground's route to the author's
    // controls — the row that is NOT drawn above, because `onOpenAuthorControls` defaults to null.
    // It is the one sentence on the reader that is about a person rather than about words, and it
    // has to hold at 200% on the same screen as a Devanagari card.
    Surface("Reader + the author's controls") {
        ReaderScreen(
            thread = Fixtures.thread,
            onBack = {},
            onOpenAuthorControls = {},
        )
    },
    Surface("Reader (end of the thread)") {
        ReaderScreen(thread = ReaderThread(title = null, cards = emptyList()), onBack = {})
    },
    Surface("People") {
        PeopleScreen(people = Fixtures.people, onOpenPerson = {}, onBack = {})
    },
    Surface("PersonControls") {
        PersonControlsScreen(
            person = Fixtures.bereaved,
            onSetVisibility = { _, _ -> },
            onSetSurfaceable = { _, _ -> },
            onReadTheirWords = {},
            onBlock = {},
            onBack = {},
        )
    },
    Surface("CrisisResources") {
        CrisisResourcesScreen(resources = Fixtures.crisis, onUse = {}, onClose = {})
    },
    Surface("AddYourOwn") {
        AddYourOwnScreen(onChoose = {}, onClose = {})
    },
    // The one place expressive design is correct (`DESIGN.md` §7) — and the one screen most
    // tempted to say "6 messages". Sealed, with the contributors named in words.
    Surface("Reveal") {
        RevealScreen(payload = revealPayload)
    },
    // The vault would not open. Still reaches the crisis resources; still offers a copy.
    Surface("VaultUnavailable") {
        VaultUnavailableScreen(
            failure = VaultOpenFailure.KEY_UNAVAILABLE,
            onTryAgain = {},
            onOpenCrisis = {},
            onExport = {},
        )
    },
) + AddKind.entries.map { kind ->
    // All four composers. They are one composable with four label sets, and the label sets are
    // exactly what a 200% scale has to fit.
    Surface("Composer/${kind.name}") {
        ComposeItemScreen(
            kind = kind,
            pickedPhoto = null,
            onChoosePhoto = {},
            onRemovePhoto = {},
            onSave = {},
            onClose = {},
        )
    }
} + listOf(
    // The composer carrying the sentence a failed keep leaves under the button: one more line
    // to fit at 200%, and the one the owner reads at the worst moment.
    Surface("Composer/NOTE (not kept)") {
        ComposeItemScreen(
            kind = AddKind.NOTE,
            pickedPhoto = null,
            onChoosePhoto = {},
            onRemovePhoto = {},
            onSave = {},
            onClose = {},
            failure = AddFailure.NOT_WRITTEN,
        )
    },
)

/** The reveal's sealed step, as `design/Main.dc.html` draws it. Names, and a word for the rest. */
private val revealPayload = RevealPayload(
    recipientName = "Ananya",
    occasion = "birthday",
    occasionDateLabel = "March",
    namedContributors = listOf("Priya", "Arjun", "your mother"),
    otherContributors = 3,
    messages = listOf(
        RevealMessage(
            itemId = ItemId("reveal-preview-1"),
            whatHappened = "When my dad was in hospital you drove four hours and sat with me and " +
                "didn't say anything.",
            whyItMattered = "That was the right thing, and I have never told you so.",
            bodyLang = LanguageTag.EN,
            authorName = "Priya",
            dateLabel = "March",
        ),
    ),
)

/**
 * Render a surface in the mode `DESIGN.md` §5.1 calls the primary one.
 *
 * Dark is not a variant of this product: *"this app's most important hour is 2–4am."* It is also
 * the authored palette rather than an inversion, so it has its own contrast and its own type
 * colours, and a layout check run only in light has checked the secondary mode.
 *
 * `reduceMotion` is on so a screen settles the moment it is composed. That is not a shortcut past
 * the animation: `AvTheme` reads it from the device otherwise, and an assertion made while a
 * spring is still running would be an assertion about a frame nobody looks at.
 */
@Composable
fun Surface.Render(mode: AvMode = AvMode.DARK) {
    AvTheme(mode = mode, reduceMotion = true) { content() }
}

/**
 * Show each built surface in turn, and run [inspect] against it.
 *
 * One `setContent`, deliberately — a `ComposeTestRule` allows exactly one for the life of the
 * rule, and calling it a second time throws. So the surface being shown is composition *state*
 * and the loop advances it, which is also closer to what the app does: the same window, a
 * different screen in it.
 *
 * @param modes which palettes to render each surface in. Both, by default: `DESIGN.md` §5.1
 *   makes dark the authored primary rather than an inversion of light, so the two are different
 *   renderings and checking one is not checking the other.
 */
fun ComposeContentTestRule.eachSurface(
    modes: List<AvMode> = listOf(AvMode.DARK, AvMode.LIGHT),
    fontScale: Float? = null,
    inspect: (Surface) -> Unit,
) {
    val surfaces = builtSurfaces()
    val shown = mutableStateOf(0)

    setContent {
        val index = shown.value
        val surface = surfaces[index % surfaces.size]
        val mode = modes[index / surfaces.size]
        if (fontScale == null) {
            surface.Render(mode = mode)
        } else {
            // The reader's text size, as the platform delivers it: the same `Density` with a
            // different `fontScale`, which is what Android does when someone drags the slider —
            // and which `MainActivity` handles rather than being recreated for, since
            // `fontScale` is in its `configChanges`.
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
            ) {
                surface.Render(mode = mode)
            }
        }
    }

    for (index in 0 until surfaces.size * modes.size) {
        runOnUiThread { shown.value = index }
        waitForIdle()
        val surface = surfaces[index % surfaces.size]
        val mode = modes[index / surfaces.size]
        inspect(Surface("${surface.name} [$mode]", surface.content))
    }
}
