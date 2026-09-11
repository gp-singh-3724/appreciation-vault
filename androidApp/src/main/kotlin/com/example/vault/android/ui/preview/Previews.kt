package com.example.vault.android.ui.preview

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.example.vault.android.ui.add.AddYourOwnScreen
import com.example.vault.android.ui.add.ComposeItemScreen
import com.example.vault.android.ui.empty.EmptyStateScreen
import com.example.vault.android.ui.model.AddKind
import com.example.vault.android.ui.moment.CrisisResourcesScreen
import com.example.vault.android.ui.moment.MomentOfNeedScreen
import com.example.vault.android.ui.model.Voices
import com.example.vault.android.ui.people.PeopleScreen
import com.example.vault.android.ui.people.PersonControlsScreen
import com.example.vault.android.ui.reader.ReaderScreen
import com.example.vault.android.ui.support.VaultTheme

/**
 * Every screen, at 100% and at 200% text scale, in both modes.
 *
 * The 200% previews are not a nicety. `DESIGN.md` §11: contributors skew old, large type is a
 * core case rather than an edge case, and a fixed-height card clips silently — it looks fine on
 * the developer's device and breaks on the user's. Rendering both scales side by side is the
 * cheapest way to keep that honest, so **every screen has both variants and they are expected to
 * stay.**
 *
 * `@Preview` is annotated once per state rather than via a MultiPreview container so that a
 * failure names the exact screen and scale.
 */

private const val PHONE_WIDTH = 390
private const val PHONE_HEIGHT = 844
private const val NIGHT = Configuration.UI_MODE_NIGHT_YES
private const val DAY = Configuration.UI_MODE_NIGHT_NO

// ── 1. the empty state — the most important screen in the app ───────────────────────────────

@Preview(name = "Empty · dark", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = NIGHT)
@Composable
private fun EmptyDark() = VaultTheme {
    EmptyStateScreen(onSeed = {}, onWriteForSomeoneElse = null)
}

@Preview(name = "Empty · light", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = DAY)
@Composable
private fun EmptyLight() = VaultTheme {
    EmptyStateScreen(onSeed = {}, onWriteForSomeoneElse = null)
}

@Preview(
    name = "Empty · 200% type",
    widthDp = PHONE_WIDTH,
    heightDp = PHONE_HEIGHT,
    uiMode = NIGHT,
    fontScale = 2.0f,
)
@Composable
private fun EmptyHuge() = VaultTheme {
    EmptyStateScreen(onSeed = {}, onWriteForSomeoneElse = null)
}

/**
 * The same screen once the gift route has a destination — the four-row layout, at the scale
 * that breaks first.
 *
 * The three previews above pass `null` because that is what the app actually renders today: the
 * collection flow lives on the web and this build carries no origin for it, so the row and its
 * rule are not drawn (`ui.vaultScreens`). This one keeps the fuller layout under a 200% check so
 * that the row's return is not the moment the screen is first measured at large type.
 */
@Preview(
    name = "Empty · gift route · 200% type",
    widthDp = PHONE_WIDTH,
    heightDp = PHONE_HEIGHT,
    uiMode = NIGHT,
    fontScale = 2.0f,
)
@Composable
private fun EmptyWithGiftRouteHuge() = VaultTheme {
    EmptyStateScreen(onSeed = {}, onWriteForSomeoneElse = {})
}

// ── 2. the reader — one message at a time ───────────────────────────────────────────────────

@Preview(name = "Reader · dark", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = NIGHT)
@Composable
private fun ReaderDark() = VaultTheme {
    ReaderScreen(thread = Fixtures.thread, onBack = {})
}

@Preview(name = "Reader · light", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = DAY)
@Composable
private fun ReaderLight() = VaultTheme {
    ReaderScreen(thread = Fixtures.thread, onBack = {})
}

@Preview(
    name = "Reader · 200% type",
    widthDp = PHONE_WIDTH,
    heightDp = PHONE_HEIGHT,
    uiMode = NIGHT,
    fontScale = 2.0f,
)
@Composable
private fun ReaderHuge() = VaultTheme {
    ReaderScreen(thread = Fixtures.thread, onBack = {})
}

/** The Devanagari card, which is where a Latin-sized card clips (`DESIGN.md` §4.1). */
@Preview(
    name = "Reader · Devanagari",
    widthDp = PHONE_WIDTH,
    heightDp = PHONE_HEIGHT,
    uiMode = NIGHT,
    fontScale = 1.3f,
)
@Composable
private fun ReaderIndic() = VaultTheme {
    ReaderScreen(
        thread = Fixtures.thread.copy(cards = listOf(Fixtures.maa), title = "माँ", fromPerson = "माँ"),
        onBack = {},
    )
}

/** One item, which is what the moment of need actually serves. */
@Preview(name = "Reader · one item", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = NIGHT)
@Composable
private fun ReaderSingle() = VaultTheme {
    ReaderScreen(thread = Fixtures.singleCardThread, onBack = {})
}

// ── 3. the moment of need ───────────────────────────────────────────────────────────────────

@Preview(name = "Moment · dark", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = NIGHT)
@Composable
private fun MomentDark() = VaultTheme {
    MomentOfNeedScreen(
        voices = Voices(6),
        onAskForOne = {},
        onOpenCrisis = {},
        onAdd = {},
        onOpenPeople = {},
    )
}

@Preview(name = "Moment · light", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = DAY)
@Composable
private fun MomentLight() = VaultTheme {
    MomentOfNeedScreen(
        voices = Voices(6),
        onAskForOne = {},
        onOpenCrisis = {},
        onAdd = {},
        onOpenPeople = {},
    )
}

@Preview(
    name = "Moment · 200% type",
    widthDp = PHONE_WIDTH,
    heightDp = PHONE_HEIGHT,
    uiMode = NIGHT,
    fontScale = 2.0f,
)
@Composable
private fun MomentHuge() = VaultTheme {
    MomentOfNeedScreen(
        voices = Voices(1),
        onAskForOne = {},
        onOpenCrisis = {},
        onAdd = {},
        onOpenPeople = {},
    )
}

/**
 * The vault somebody seeded alone: items, and nobody has written.
 *
 * `FEATURES.md` §1.1's second front door, and the state every other preview on this screen
 * skipped — all three above pass a non-zero [Voices], which is why the top bar shipped drawing a
 * route to "The people who wrote" underneath the sentence *"Nothing has been written for you
 * yet."* The people affordance must be **absent** here; the add affordance stays.
 */
@Preview(name = "Moment · nobody has written", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = NIGHT)
@Composable
private fun MomentOwnMaterialOnly() = VaultTheme {
    MomentOfNeedScreen(
        voices = Voices(0),
        onAskForOne = {},
        onOpenCrisis = {},
        onAdd = {},
        onOpenPeople = {},
    )
}

@Preview(name = "Crisis · dark", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = NIGHT)
@Composable
private fun CrisisDark() = VaultTheme {
    CrisisResourcesScreen(resources = Fixtures.crisis, onUse = {}, onClose = {})
}

@Preview(
    name = "Crisis · 200% type",
    widthDp = PHONE_WIDTH,
    heightDp = PHONE_HEIGHT,
    uiMode = NIGHT,
    fontScale = 2.0f,
)
@Composable
private fun CrisisHuge() = VaultTheme {
    CrisisResourcesScreen(resources = Fixtures.crisis, onUse = {}, onClose = {})
}

// ── 4. add your own ─────────────────────────────────────────────────────────────────────────

@Preview(name = "Add · dark", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = NIGHT)
@Composable
private fun AddDark() = VaultTheme {
    AddYourOwnScreen(onChoose = {}, onClose = {})
}

@Preview(
    name = "Add · 200% type",
    widthDp = PHONE_WIDTH,
    heightDp = PHONE_HEIGHT,
    uiMode = NIGHT,
    fontScale = 2.0f,
)
@Composable
private fun AddHuge() = VaultTheme {
    AddYourOwnScreen(onChoose = {}, onClose = {})
}

@Preview(name = "Composer · note", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = NIGHT)
@Composable
private fun ComposerNote() = VaultTheme {
    ComposeItemScreen(
        kind = AddKind.NOTE,
        pickedPhoto = null,
        onChoosePhoto = {},
        onRemovePhoto = {},
        onSave = {},
        onClose = {},
    )
}

/** A tall chat screenshot in the frame — the shape `DESIGN.md` §10 says to decide deliberately. */
@Preview(
    name = "Composer · saved screenshot",
    widthDp = PHONE_WIDTH,
    heightDp = PHONE_HEIGHT,
    uiMode = NIGHT,
)
@Composable
private fun ComposerSaved() = VaultTheme {
    ComposeItemScreen(
        kind = AddKind.SAVED_MESSAGE,
        pickedPhoto = Fixtures.tallScreenshot,
        onChoosePhoto = {},
        onRemovePhoto = {},
        onSave = {},
        onClose = {},
    )
}

@Preview(
    name = "Composer · 200% type",
    widthDp = PHONE_WIDTH,
    heightDp = PHONE_HEIGHT,
    uiMode = NIGHT,
    fontScale = 2.0f,
)
@Composable
private fun ComposerHuge() = VaultTheme {
    ComposeItemScreen(
        kind = AddKind.MILESTONE,
        pickedPhoto = null,
        onChoosePhoto = {},
        onRemovePhoto = {},
        onSave = {},
        onClose = {},
    )
}

// ── 5. per-contributor controls ─────────────────────────────────────────────────────────────

@Preview(name = "People · dark", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = NIGHT)
@Composable
private fun PeopleDark() = VaultTheme {
    PeopleScreen(people = Fixtures.people, onOpenPerson = {}, onBack = {})
}

/**
 * The list emptied underneath somebody standing on it — a sync that removed the last
 * relationship. The lead sentence is a promise about words that are no longer there, so it is
 * replaced rather than printed above nothing.
 */
@Preview(name = "People · nobody", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = NIGHT)
@Composable
private fun PeopleNobody() = VaultTheme {
    PeopleScreen(people = emptyList(), onOpenPerson = {}, onBack = {})
}

/** The case the whole screen exists for: a contributor who has died. */
@Preview(name = "Person · bereavement", widthDp = PHONE_WIDTH, heightDp = PHONE_HEIGHT, uiMode = NIGHT)
@Composable
private fun PersonBereaved() = VaultTheme {
    PersonControlsScreen(
        person = Fixtures.bereaved,
        onSetVisibility = { _, _ -> },
        onSetSurfaceable = { _, _ -> },
        onReadTheirWords = {},
        onBlock = {},
        onBack = {},
    )
}

@Preview(
    name = "Person · 200% type",
    widthDp = PHONE_WIDTH,
    heightDp = PHONE_HEIGHT,
    uiMode = NIGHT,
    fontScale = 2.0f,
)
@Composable
private fun PersonHuge() = VaultTheme {
    PersonControlsScreen(
        person = Fixtures.bereaved,
        onSetVisibility = { _, _ -> },
        onSetSurfaceable = { _, _ -> },
        onReadTheirWords = {},
        onBlock = {},
        onBack = {},
    )
}
