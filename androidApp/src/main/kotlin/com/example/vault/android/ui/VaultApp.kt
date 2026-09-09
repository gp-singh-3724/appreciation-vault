package com.example.vault.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.vault.android.ui.add.AddYourOwnScreen
import com.example.vault.android.ui.add.ComposeItemScreen
import com.example.vault.android.ui.empty.EmptyStateScreen
import com.example.vault.android.ui.model.AddKind
import com.example.vault.android.ui.model.ReaderThread
import com.example.vault.android.ui.model.VaultActions
import com.example.vault.android.ui.model.VaultContent
import com.example.vault.android.ui.moment.CrisisResourcesScreen
import com.example.vault.android.ui.moment.MomentOfNeedScreen
import com.example.vault.android.ui.people.PeopleScreen
import com.example.vault.android.ui.people.PersonControlsScreen
import com.example.vault.android.ui.reader.ReaderScreen
import com.example.vault.android.ui.support.reducedCrossFadeMs

/**
 * Where the screens live, in the order `DESIGN.md` §8 puts them.
 *
 * Navigation is deliberately *inside* this package. Which screen is showing is presentation: it
 * is not vault state, it never syncs, and it must not become a row anywhere. The host supplies
 * [VaultContent] and [VaultActions] and nothing else, which is exactly what makes every screen
 * here renderable from a preview and testable without a database.
 *
 * There are no tabs and no bottom bar. This app does one thing at a time, and the screen it
 * chooses to be when opened is the whole product decision: an empty vault opens on the seeding
 * flow, a vault with something in it opens on the moment of need.
 */
@Composable
fun VaultApp(
    content: VaultContent,
    actions: VaultActions,
    modifier: Modifier = Modifier,
) {
    // Strings rather than a sealed type so `rememberSaveable` needs no custom Saver and the back
    // stack survives process death.
    var route by rememberSaveable { mutableStateOf(Route.HOME) }
    var composerKind by rememberSaveable { mutableStateOf("") }
    var openPersonId by rememberSaveable { mutableStateOf("") }

    fun goHome() {
        route = Route.HOME
        composerKind = ""
        openPersonId = ""
        actions.onClearPickedPhoto()
    }

    fun openComposer(kind: AddKind) {
        composerKind = kind.name
        route = Route.COMPOSER
        // The picker is the whole flow for these two; making the owner tap a second button to
        // reach their camera roll is a step that earns nothing.
        if (kind == AddKind.PHOTO || kind == AddKind.SAVED_MESSAGE) actions.onChoosePhoto(kind)
    }

    // The Android system back gesture is honoured, always (`DESIGN.md` §2). It is muscle memory,
    // and breaking it gets noticed hardest at exactly the hour this product exists for.
    BackHandler(enabled = route != Route.HOME) {
        when (route) {
            Route.COMPOSER -> {
                composerKind = ""
                actions.onClearPickedPhoto()
                route = Route.ADD
            }
            Route.PERSON -> {
                openPersonId = ""
                route = Route.PEOPLE
            }
            else -> goHome()
        }
    }

    // A cross-fade between screens, at the reduced-motion duration in every case. Screens are
    // not cards: sliding them would be the "screens sliding" that `DESIGN.md` §3 rules out, and
    // it would spend the app's one moving metaphor on navigation instead of on the message.
    AnimatedContent(
        targetState = route,
        modifier = modifier,
        transitionSpec = {
            fadeIn(tween(reducedCrossFadeMs)) togetherWith fadeOut(tween(reducedCrossFadeMs))
        },
        label = "screen",
    ) { current ->
        when (current) {
            Route.HOME ->
                if (content.hasAnything) {
                    MomentOfNeedScreen(
                        voices = content.voices,
                        onAskForOne = {
                            actions.onAskForOne()
                            route = Route.READER
                        },
                        onOpenCrisis = { route = Route.CRISIS },
                        onAdd = { route = Route.ADD },
                        onOpenPeople = { route = Route.PEOPLE },
                        crisisText = content.crisisText,
                    )
                } else {
                    EmptyStateScreen(
                        onSeed = ::openComposer,
                        onWriteForSomeoneElse = actions.onWriteForSomeoneElse,
                    )
                }

            Route.READER ->
                ReaderScreen(
                    thread = content.thread ?: ReaderThread(title = null, cards = emptyList()),
                    onBack = ::goHome,
                    onSurfacingOutcome = actions.onSurfacingOutcome,
                )

            Route.ADD ->
                AddYourOwnScreen(onChoose = ::openComposer, onClose = ::goHome)

            Route.COMPOSER -> {
                val kind = AddKind.entries.firstOrNull { it.name == composerKind } ?: AddKind.NOTE
                ComposeItemScreen(
                    kind = kind,
                    pickedPhoto = content.pickedPhoto,
                    onChoosePhoto = { actions.onChoosePhoto(kind) },
                    onRemovePhoto = actions.onClearPickedPhoto,
                    onSave = { item ->
                        actions.onAdd(item)
                        goHome()
                    },
                    onClose = ::goHome,
                )
            }

            Route.CRISIS ->
                CrisisResourcesScreen(
                    resources = content.crisisResources,
                    onUse = actions.onCrisisResource,
                    onClose = { route = Route.HOME },
                    text = content.crisisText,
                )

            Route.PEOPLE ->
                PeopleScreen(
                    people = content.people,
                    onOpenPerson = { personId ->
                        openPersonId = personId.value
                        route = Route.PERSON
                    },
                    onBack = ::goHome,
                )

            Route.PERSON -> {
                val person = content.people.firstOrNull { it.personId.value == openPersonId }
                if (person == null) {
                    // The person went away underneath us — a block, or a sync that removed the
                    // relationship. Falling back to the list is the only safe answer.
                    PeopleScreen(
                        people = content.people,
                        onOpenPerson = { personId ->
                            openPersonId = personId.value
                            route = Route.PERSON
                        },
                        onBack = ::goHome,
                    )
                } else {
                    PersonControlsScreen(
                        person = person,
                        onSetVisibility = actions.onSetPersonVisibility,
                        onSetSurfaceable = actions.onSetPersonSurfaceable,
                        onReadTheirWords = { personId ->
                            actions.onReadPerson(personId)
                            route = Route.READER
                        },
                        onBack = {
                            openPersonId = ""
                            route = Route.PEOPLE
                        },
                    )
                }
            }

            else -> Unit
        }
    }
}

private object Route {
    const val HOME = "home"
    const val READER = "reader"
    const val ADD = "add"
    const val COMPOSER = "composer"
    const val CRISIS = "crisis"
    const val PEOPLE = "people"
    const val PERSON = "person"
}

// The crisis list itself is NOT built here. `safety.CrisisBinding.forDevice()` resolves the
// region, the language and the numbers, and the host puts the result on
// `VaultContent.crisisResources` / `VaultContent.crisisText`. Duplicating a directory of
// helpline numbers in the UI layer is how one of the two copies quietly goes stale.
