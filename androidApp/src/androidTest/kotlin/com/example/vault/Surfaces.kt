package com.example.vault

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.unit.Density
import com.example.vault.shared.design.generated.AvMode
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
 * **Most loaded on purpose.** A count appears where there is something to count and a layout
 * clips where there is something to clip, so the empty renderings prove nothing: the fixtures
 * used here are the populated ones — six voices, a four-card thread including the Devanagari card
 * (`DESIGN.md` §4.1: Indic line boxes are taller and a card sized against English clips), three
 * people including one who has died, and the full crisis directory.
 *
 * The reveal is absent because it is not built — `VaultScreens.Reveal` delegates to
 * `UnwiredScreens`. Listing a placeholder here would be asserting the constitution against a
 * screen that says "Not built yet".
 */
fun builtSurfaces(): List<Surface> = listOf(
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
            onBack = {},
        )
    },
    Surface("CrisisResources") {
        CrisisResourcesScreen(resources = Fixtures.crisis, onUse = {}, onClose = {})
    },
    Surface("AddYourOwn") {
        AddYourOwnScreen(onChoose = {}, onClose = {})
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
}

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
