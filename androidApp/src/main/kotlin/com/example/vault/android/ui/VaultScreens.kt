package com.example.vault.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.example.vault.AppNavigator
import com.example.vault.AppScreens
import com.example.vault.AvDestination
import com.example.vault.UnwiredScreens
import com.example.vault.android.safety.CrisisBinding
import com.example.vault.android.ui.add.AddYourOwnScreen
import com.example.vault.android.ui.add.ComposeItemScreen
import com.example.vault.android.ui.empty.EmptyStateScreen
import com.example.vault.android.ui.model.AddKind
import com.example.vault.android.ui.model.CrisisResource
import com.example.vault.android.ui.model.CrisisText
import com.example.vault.android.ui.model.ReaderThread
import com.example.vault.android.ui.model.VaultActions
import com.example.vault.android.ui.model.VaultContent
import com.example.vault.android.ui.moment.CrisisResourcesScreen
import com.example.vault.android.ui.moment.MomentOfNeedScreen
import com.example.vault.android.ui.people.PeopleScreen
import com.example.vault.android.ui.people.PersonControlsScreen
import com.example.vault.android.ui.reader.ReaderScreen
import com.example.vault.shared.model.PersonId

/**
 * Where the screens meet the shell.
 *
 * The app module owns navigation — [AvDestination], [AppNavigator], and `AppRoot`'s authored
 * transitions, including the two that are a *spec*: `AddYourOwn` and `Crisis` rise as sheets,
 * because they are things you reach for and then put down. This file does not have a second
 * opinion about any of that. It implements [AppScreens], so every screen here is a **leaf**: it
 * renders, and it asks the navigator to go somewhere.
 *
 * Two flows have a step the six destinations do not name — choosing which of the four types to
 * add before writing it, and opening one person's controls from the list of people. Those are
 * steps *inside* one destination rather than destinations of their own (a sheet you are still
 * holding; a row you tapped), so they live in [VaultFlowState], which saves the same way the
 * back stack does: opaque ids and enum names, never content.
 *
 * The vault's own state arrives through [LocalVaultContent] / [LocalVaultActions]. Until a host
 * provides them the defaults are an empty vault, which is exactly the empty state — the most
 * important screen in the app (`DESIGN.md` §8.1) and the correct thing to show a person who has
 * not signed in or synced yet.
 */
@Stable
class VaultScreens internal constructor(
    private val content: VaultContent,
    private val actions: VaultActions,
    private val flow: VaultFlowState,
    private val onCrisisResource: (CrisisResource) -> Unit,
) : AppScreens {

    /**
     * The vault: empty state or moment of need, decided against the content rather than by the
     * route (see the KDoc on [AvDestination.Home]).
     */
    @Composable
    override fun Home(navigator: AppNavigator) {
        if (content.hasAnything) {
            MomentOfNeedScreen(
                voices = content.voices,
                // Asking for one is a navigation; the *request* for the item is made once, on
                // arrival in the reader, so a double tap cannot ask the surfacing engine twice.
                onAskForOne = { navigator.go(AvDestination.Reader()) },
                onOpenCrisis = { navigator.go(AvDestination.Crisis) },
                onAdd = { navigator.go(AvDestination.AddYourOwn) },
                onOpenPeople = { navigator.go(AvDestination.People) },
                crisisText = content.crisisText,
            )
        } else {
            EmptyStateScreen(
                onSeed = { kind ->
                    // Straight into the composer for that type: the empty state's whole job is
                    // getting something real into the vault in the next thirty seconds, and a
                    // menu in the middle of that is a step that earns nothing.
                    openComposer(kind)
                    navigator.go(AvDestination.AddYourOwn)
                },
                onWriteForSomeoneElse = actions.onWriteForSomeoneElse,
            )
        }
    }

    /**
     * One message at a time.
     *
     * The thread is served by the host; this asks for it exactly once per arrival, keyed on the
     * destination's two arguments. `Reader(personId)` is one person's words in order,
     * `Reader(itemId)` is the single item the surfacing engine chose, and a bare `Reader()` is
     * "serve me one".
     */
    @Composable
    override fun Reader(destination: AvDestination.Reader, navigator: AppNavigator) {
        LaunchedEffect(destination.personId, destination.itemId) {
            val alreadyHolding = destination.itemId?.let { wanted ->
                content.thread?.cards?.any { it.itemId.value == wanted }
            } == true
            if (!alreadyHolding) {
                val personId = destination.personId
                if (personId != null) {
                    actions.onReadPerson(PersonId(personId))
                } else {
                    actions.onAskForOne()
                }
            }
        }

        ReaderScreen(
            thread = content.thread ?: EMPTY_THREAD,
            onBack = { navigator.pop() },
            onSurfacingOutcome = actions.onSurfacingOutcome,
        )
    }

    /**
     * The people who have written, and one person's controls one tap in.
     *
     * The controls are a step inside this destination, so the system back gesture closes them
     * before it pops the destination — the nested handler wins over the shell's while it is
     * enabled, which is what makes back mean "put this down" at every depth.
     */
    @Composable
    override fun People(navigator: AppNavigator) {
        val openId = flow.openPersonId
        val person = openId?.let { id -> content.people.firstOrNull { it.personId.value == id } }

        // The person went away underneath us — a block, or a sync that removed the relationship.
        LaunchedEffect(openId, person) {
            if (openId != null && person == null) flow.openPersonId = null
        }

        BackHandler(enabled = person != null) { flow.openPersonId = null }

        if (person == null) {
            PeopleScreen(
                people = content.people,
                onOpenPerson = { flow.openPersonId = it.value },
                onBack = { navigator.pop() },
            )
        } else {
            PersonControlsScreen(
                person = person,
                onSetVisibility = actions.onSetPersonVisibility,
                onSetSurfaceable = actions.onSetPersonSurfaceable,
                onReadTheirWords = { personId ->
                    navigator.go(AvDestination.Reader(personId = personId.value))
                },
                onBack = { flow.openPersonId = null },
            )
        }
    }

    /**
     * The reveal ceremony is not built yet, and says so in the shell's own words rather than
     * pretending. It is the one destination with no screen behind it.
     */
    @Composable
    override fun Reveal(destination: AvDestination.Reveal, navigator: AppNavigator) {
        UnwiredScreens.Reveal(destination, navigator)
    }

    /**
     * Add your own: four types, then the composer for the one chosen. Both are the same sheet,
     * which is why closing the composer puts you back on the four rather than on the vault.
     */
    @Composable
    override fun AddYourOwn(navigator: AppNavigator) {
        val kind = flow.composerKind

        BackHandler(enabled = kind != null) { closeComposer() }

        if (kind == null) {
            AddYourOwnScreen(
                onChoose = ::openComposer,
                onClose = { navigator.pop() },
            )
        } else {
            ComposeItemScreen(
                kind = kind,
                pickedPhoto = content.pickedPhoto,
                onChoosePhoto = { actions.onChoosePhoto(kind) },
                onRemovePhoto = actions.onClearPickedPhoto,
                onSave = { item ->
                    actions.onAdd(item)
                    closeComposer()
                    navigator.popToHome()
                },
                onClose = ::closeComposer,
            )
        }
    }

    /** Quiet, unalarming, one tap away — and one tap from here to a ringing phone. */
    @Composable
    override fun Crisis(navigator: AppNavigator) {
        CrisisResourcesScreen(
            resources = content.crisisResources,
            onUse = onCrisisResource,
            onClose = { navigator.pop() },
            text = content.crisisText,
        )
    }

    private fun openComposer(kind: AddKind) {
        flow.composerKind = kind
        // The picker is the whole flow for these two; making the owner tap a second button to
        // reach their camera roll is a step that earns nothing.
        if (kind == AddKind.PHOTO || kind == AddKind.SAVED_MESSAGE) actions.onChoosePhoto(kind)
    }

    private fun closeComposer() {
        flow.composerKind = null
        actions.onClearPickedPhoto()
    }

    private companion object {
        /** What the reader holds while the host is still choosing. It renders as the end card. */
        val EMPTY_THREAD = ReaderThread(title = null, cards = emptyList())
    }
}

/**
 * The two steps that live inside a destination.
 *
 * Saved as an enum name and an opaque person id — the same rule the back stack's codec states:
 * saved instance state is written to disk by the system, so nothing here may ever become a
 * message body.
 */
@Stable
class VaultFlowState internal constructor(composerKind: AddKind?, openPersonId: String?) {

    /** Which of the four types is being written, if any. */
    var composerKind: AddKind? by mutableStateOf(composerKind)

    /** Whose controls are open, if any. An id, never a name. */
    var openPersonId: String? by mutableStateOf(openPersonId)

    internal companion object {
        val Saver = listSaver<VaultFlowState, String>(
            save = { listOf(it.composerKind?.name.orEmpty(), it.openPersonId.orEmpty()) },
            restore = { saved ->
                VaultFlowState(
                    composerKind = saved.getOrNull(0)
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { name -> AddKind.entries.firstOrNull { it.name == name } },
                    openPersonId = saved.getOrNull(1)?.takeIf { it.isNotEmpty() },
                )
            },
        )
    }
}

/** The vault's contents, put in front of the screens by the host. Default: an empty vault. */
val LocalVaultContent = compositionLocalOf { VaultContent() }

/** What the screens ask the host to do. Default: nothing happens, and nothing crashes. */
val LocalVaultActions = staticCompositionLocalOf { VaultActions() }

/**
 * The screens, ready for the shell. `appScreens()` returns this.
 *
 * ## The crisis fallback
 *
 * `VaultContent.crisisResources` is the host's to fill, from `safety.CrisisBinding`. Until it
 * does, this resolves the device's own binding here instead of showing an empty page: the one
 * screen in this app that carries a duty of care is the one screen that must not depend on
 * whether the rest of the plumbing is finished. When the host supplies resources of its own,
 * these are not consulted at all.
 */
@Composable
fun vaultScreens(
    content: VaultContent = LocalVaultContent.current,
    actions: VaultActions = LocalVaultActions.current,
): AppScreens {
    val context = LocalContext.current
    val flow = rememberSaveable(saver = VaultFlowState.Saver) { VaultFlowState(null, null) }

    val hostSuppliedCrisis = content.crisisResources.isNotEmpty()
    val fallback = remember(context, hostSuppliedCrisis) {
        if (hostSuppliedCrisis) null else CrisisBinding.forDevice(context)
    }

    val resolved = remember(content, fallback) {
        if (fallback == null) {
            content
        } else {
            content.copy(
                crisisResources = fallback.resources,
                crisisText = CrisisText(
                    entryLead = fallback.copy.entryLead,
                    entryLink = fallback.copy.entryLink,
                    title = fallback.copy.title,
                    intro = fallback.copy.intro,
                    reassurance = fallback.copy.reassurance,
                    emergencySentence = fallback.emergencySentence,
                ),
            )
        }
    }

    val onCrisisResource: (CrisisResource) -> Unit = remember(fallback, context, actions) {
        val handler: (CrisisResource) -> Unit = if (fallback == null) {
            actions.onCrisisResource
        } else {
            // The binding's own `open` — ACTION_DIAL, never ACTION_CALL, and the outcome is
            // deliberately dropped: a tablet with no dialer is a real device and this screen
            // says nothing about it. `safety.CrisisAction` owns that decision.
            { resource -> fallback.open(context, resource) }
        }
        handler
    }

    return remember(resolved, actions, flow, onCrisisResource) {
        VaultScreens(
            content = resolved,
            actions = actions,
            flow = flow,
            onCrisisResource = onCrisisResource,
        )
    }
}
