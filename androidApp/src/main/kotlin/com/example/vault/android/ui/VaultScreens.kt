package com.example.vault.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.example.vault.AppNavigator
import com.example.vault.AppScreens
import com.example.vault.AvDestination
import com.example.vault.AvPresentation
import com.example.vault.VaultLoad
import com.example.vault.android.safety.CrisisBinding
import com.example.vault.android.safety.CrisisRegion
import com.example.vault.android.ui.add.AddYourOwnScreen
import com.example.vault.android.ui.add.ComposeItemScreen
import com.example.vault.android.ui.empty.EmptyStateScreen
import com.example.vault.android.ui.model.AddKind
import com.example.vault.android.ui.model.AddOutcome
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
import com.example.vault.android.ui.reveal.RevealScreen
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.compose
import com.example.vault.android.ui.support.palette
import com.example.vault.android.ui.support.settleSpring
import com.example.vault.shared.model.PersonId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
    /**
     * Where a composer's half-written draft lives while the composer is not on screen.
     *
     * Held here rather than inside [AddYourOwn] so that it outlives the whole add flow, not just
     * the composer step: put down at the four types, popped back to the vault, come back an hour
     * later — the words are still there. See the KDoc on [AddYourOwn].
     */
    private val drafts: SaveableStateHolder,
    private val onCrisisResource: (CrisisResource) -> Unit,
    /** Null when nothing in this build can take the tap anywhere — see [vaultScreens]. */
    private val onWriteForSomeoneElse: (() -> Unit)?,
) : AppScreens {

    /**
     * The vault: **three faces, not two**, decided against the content rather than by the route
     * (see the KDoc on [AvDestination.Home]).
     *
     * ### Why this is a `when` over [VaultLoad] and not an `if` over a boolean
     *
     * It used to be `if (content.hasAnything)`, and that `else` was reached by two entirely
     * different facts: *the database answered and this vault is empty*, and *nothing has asked
     * the database yet*. Only the first is the empty state. The second is the first second or
     * three of every cold start — `AppSession.start` is still reading the session file and
     * `AppBootstrap.openVault` is still loading SQLCipher's native library and unsealing a
     * Keystore key — and rendering "There is nothing here yet." into it tells a returning owner
     * their vault is gone. Measured on a device at 0.3s on a clean install and 3.2s on a
     * populated one; both showed the seeding flow first and then flipped.
     *
     * So [VaultLoad.UNKNOWN] gets its own face, and it is the **quiet ground**: nothing, in the
     * ground colour, saying nothing about a vault nothing has looked at. That is one of the two
     * renderings [VaultLoad.UNKNOWN]'s own KDoc names; the other is holding the splash, which
     * belongs to the Activity rather than to a screen.
     *
     * The change between faces is a cross-fade on the authored settle spring — the same physics
     * `AppRoot` gives an [AvPresentation.Root] arrival, because that is exactly what this is: the
     * vault arriving, once, when the database finally answers. Without it the answer lands as a
     * hard cut in the middle of a cold start, which reads as a flicker rather than as a screen.
     *
     * ### The reveal leaves from here
     *
     * A ceremony waiting to happen — synced items whose `revealed_at` has fired, from a
     * collection this device has not shown — arrives on `VaultContent.reveal`, and the vault is
     * where it is answered: the moment the owner is on the home face, the shell goes to the
     * reveal. Not from the reader, not from a sheet: a person mid-message is not interrupted by
     * a birthday, they meet it on the way back.
     */
    @Composable
    override fun Home(navigator: AppNavigator) {
        val pending = content.reveal
        LaunchedEffect(pending?.collectionId) {
            if (pending != null) navigator.go(AvDestination.Reveal(pending.collectionId))
        }

        Crossfade(
            targetState = content.load,
            animationSpec = settleSpring.compose(),
            label = "vault",
        ) { load ->
            when (load) {
                // Nothing has looked yet. Say nothing.
                VaultLoad.UNKNOWN -> QuietGround()

                VaultLoad.EMPTY -> EmptyStateScreen(
                    onSeed = { kind ->
                        // Straight into the composer for that type: the empty state's whole job
                        // is getting something real into the vault in the next thirty seconds,
                        // and a menu in the middle of that is a step that earns nothing.
                        openComposer(kind)
                        navigator.go(AvDestination.AddYourOwn)
                    },
                    // Resolved in `vaultScreens`, not taken off `actions`: null there means the
                    // row is not drawn at all, because there is nowhere for the tap to go.
                    onWriteForSomeoneElse = onWriteForSomeoneElse,
                )

                VaultLoad.HAS_ITEMS -> MomentOfNeedScreen(
                    voices = content.voices,
                    // Asking for one is a navigation; the *request* for the item is made once, on
                    // arrival in the reader, so a double tap cannot ask the engine twice.
                    onAskForOne = { navigator.go(AvDestination.Reader()) },
                    onOpenCrisis = { navigator.go(AvDestination.Crisis) },
                    onAdd = { navigator.go(AvDestination.AddYourOwn) },
                    onOpenPeople = { navigator.go(AvDestination.People) },
                    crisisText = content.crisisText,
                )
            }
        }
    }

    /**
     * One message at a time.
     *
     * The thread is served by the host; this asks for it exactly once per arrival, keyed on the
     * destination's two arguments. `Reader(personId)` is one person's words in order,
     * `Reader(itemId)` is the single item the surfacing engine chose, and a bare `Reader()` is
     * "serve me one".
     *
     * ### The arrival waits for its own answer
     *
     * Asking is not answering. `AppVaultHost.askForOne` runs a local query and a second query for
     * the photo before it puts anything on `VaultContent.thread`, and until it does, that field
     * holds whatever the *last* visit left there — or null on the first one. Rendering it
     * regardless is the [VaultLoad.UNKNOWN] mistake again in a second place: a first arrival read
     * as "That is all of them." and a second arrival answered a fresh "read one" with the card it
     * had already shown.
     *
     * So the request is remembered as [ReaderRequest] — *what the host was holding when we asked*
     * — and [answeredThread] hands the screen null until the host puts something else there. The
     * comparison is by **identity**: the host builds a new `ReaderThread` for every answer, and
     * two answers that are equal (the same card served twice, which the rotation can legitimately
     * do) are still two answers. The remembered state is keyed on the destination's arguments and
     * lives in this composition, so it resets when the reader is popped and entered again, which
     * is exactly when a new request happens.
     */
    @Composable
    override fun Reader(destination: AvDestination.Reader, navigator: AppNavigator) {
        // Null until this arrival's effect has run — i.e. before the first frame's effects, which
        // is also a moment where nothing has been asked and nothing may be shown.
        var request by remember(destination.personId, destination.itemId) {
            mutableStateOf<ReaderRequest?>(null)
        }

        LaunchedEffect(destination.personId, destination.itemId) {
            val alreadyHolding = destination.itemId?.let { wanted ->
                content.thread?.cards?.any { it.itemId.value == wanted }
            } == true
            if (alreadyHolding) {
                // The item the surfacing engine chose is already in hand: nothing to wait for.
                request = ReaderRequest(against = null)
                return@LaunchedEffect
            }
            // Recorded BEFORE the ask, so a host that answers synchronously still counts as an
            // answer rather than as the thread we were told to ignore.
            request = ReaderRequest(against = content.thread)
            val personId = destination.personId
            if (personId != null) {
                actions.onReadPerson(PersonId(personId))
            } else {
                actions.onAskForOne()
            }
        }

        ReaderScreen(
            thread = answeredThread(content.thread, request),
            onBack = { navigator.pop() },
            onSurfacingOutcome = actions.onSurfacingOutcome,
            // A wrong card is acted on where it landed. The person is opened as the People
            // destination's first face rather than through the directory, so the owner never sees
            // a list they did not ask for — and `personOpenedDirectly` is what makes back from
            // there return to the card rather than to that list.
            onOpenAuthorControls = { personId ->
                flow.openPersonId = personId.value
                flow.personOpenedDirectly = true
                navigator.go(AvDestination.People)
            },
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

        /**
         * Put this person down — and leave the destination too when it was only ever opened to
         * show them.
         *
         * Back has to mean the same thing at every depth. Reached from the directory, back puts
         * the person down and the list is still there behind them. Reached from the reader's
         * ground, there is no list behind them: the owner went from a card to one person's
         * controls, so back returns them to the card.
         */
        fun closePerson() {
            val direct = flow.personOpenedDirectly
            flow.openPersonId = null
            flow.personOpenedDirectly = false
            if (direct) navigator.pop()
        }

        /**
         * The person went away underneath us — a block, or a sync that removed the relationship.
         *
         * A block is the case that matters, and it is why this is not [closePerson]. After one,
         * `selectContributors` stops returning them and the row this screen was rendering is gone;
         * popping back to the reader would put the owner in front of the very card they just acted
         * on, still drawn from the thread the host was holding when they left it. So the direct
         * route goes to the vault instead. From the directory it stays on the directory, which has
         * lost the row too.
         */
        LaunchedEffect(openId, person) {
            if (openId == null || person != null) return@LaunchedEffect
            val direct = flow.personOpenedDirectly
            flow.openPersonId = null
            flow.personOpenedDirectly = false
            if (direct) navigator.popToHome()
        }

        BackHandler(enabled = person != null) { closePerson() }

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
                onBlock = actions.onBlockPerson,
                onBack = { closePerson() },
            )
        }
    }

    /**
     * The reveal ceremony (`DESIGN.md` §7), on the messages the host assembled for it.
     *
     * The payload is `VaultContent.reveal` — the host builds it from the local database when
     * synced items arrive carrying a `revealed_at` this device has not yet ceremonied, and the
     * vault's home face navigates here. The ceremony's intensity comes from the collection's
     * occasion through the tokens, inside `RevealScreen`; nothing here knows what a birthday is.
     *
     * Three things end the invitation, and each tells the host so the ceremony is not offered
     * twice: breaking the seal (`onRevealOpened`, recorded at once so a process death mid-stack
     * does not replay it), the quiet way onward into the vault, and the back gesture. The last
     * two go to the vault and **forget the reveal** — `DESIGN.md` §7: *"the stack settles into
     * the vault"*, and backing out of the vault into the ceremony you just had would undo that.
     *
     * With nothing pending for this id — a saved back stack restored after the ceremony was seen —
     * the destination goes to the vault rather than showing a sealed pile with nothing under it.
     */
    @Composable
    override fun Reveal(destination: AvDestination.Reveal, navigator: AppNavigator) {
        val pending = content.reveal?.takeIf { it.collectionId == destination.collectionId }
        if (pending == null) {
            LaunchedEffect(destination.collectionId) { navigator.replaceAll(AvDestination.Home) }
            QuietGround()
            return
        }

        val leave = {
            actions.onRevealDone(pending.collectionId)
            navigator.replaceAll(AvDestination.Home)
        }
        BackHandler(onBack = leave)

        RevealScreen(
            payload = pending.payload,
            onOpened = { actions.onRevealOpened(pending.collectionId) },
            onOpenVault = leave,
        )
    }

    /**
     * Add your own: four types, then the composer for the one chosen. Both are the same sheet,
     * which is why closing the composer puts you back on the four rather than on the vault.
     *
     * ### The draft outlives the composer
     *
     * Closing the composer used to throw away everything typed into it, with no confirmation and
     * nothing kept. The words survived rotation, survived being backgrounded, and survived
     * `am kill` — because [ComposeItemScreen] holds them in `rememberSaveable` — and were lost
     * only on the one path the app itself offers: the Close affordance and the back gesture, both
     * of which set `composerKind = null` and take the composable out of the composition, which
     * takes its saved state with it. In a product whose entire promise is that things written
     * down are not lost, the app's own X was the only way to lose them.
     *
     * [drafts] fixes that at the mechanism rather than by asking "discard?". A
     * `SaveableStateHolder` **keeps** a subtree's saved state after the subtree leaves the
     * composition, keyed — here, by the kind being written, so the four composers hold four
     * independent drafts and reopening "A note" is reopening *your* note. Nothing new is written
     * to disk: these are the same `rememberSaveable` slots, saved through the same registry, so
     * the rule that saved instance state must not gain a new class of content still holds — which
     * is also why the draft is not moved onto [VaultFlowState], whose saver is opaque ids only.
     *
     * ### The draft is dropped only once the row has landed
     *
     * "Keep this" used to remove the draft and pop to the vault in the same tap that handed the
     * item to the host — *before* the SQLCipher transaction had run. When that transaction failed
     * (a full disk is the ordinary case) the host recorded `AddFailure.NOT_WRITTEN` in a field no
     * screen read, and the words were gone from the only place they had ever been. For "something
     * someone sent you" that can be the one copy of a dead person's words.
     *
     * Now the tap only *asks*. The host answers on `VaultContent.add`: `Keeping` holds the button
     * and keeps the composer on screen; `Kept` is the one and only event that drops the draft and
     * leaves; `NotKept` leaves the draft exactly where it was, with a sentence under the button
     * saying so. The draft-drop for `Kept` lives in [vaultScreens], above the back stack, so it
     * happens even when this sheet has already been put down.
     *
     * What Close still does discard is a **picked photo**: `pickedPhoto` is a single slot on
     * `VaultContent` shared by all four flows, so keeping it across a close would show the photo
     * from an abandoned "A photo" draft inside a later "Something someone sent you". The bytes
     * are re-pickable from the camera roll in two taps; the words are not recoverable from
     * anywhere, and they are what this keeps.
     */
    @Composable
    override fun AddYourOwn(navigator: AppNavigator) {
        val kind = flow.composerKind
        val outcome = content.add

        // Kept: the row is committed and the draft has been dropped by `vaultScreens`. Now — and
        // only now — the sheet leaves. The outcome object is what was captured at launch, so
        // acknowledging it (which nulls `content.add`) cannot turn this into a stale pop later.
        LaunchedEffect(outcome) {
            if (outcome is AddOutcome.Kept) {
                closeComposer()
                navigator.popToHome()
                actions.onAcknowledgeAdd()
            }
        }

        BackHandler(enabled = kind != null) { closeComposer() }

        if (kind == null) {
            AddYourOwnScreen(
                onChoose = ::openComposer,
                onClose = { navigator.pop() },
            )
        } else {
            val mine = outcome?.takeIf { it.kind == kind }
            drafts.SaveableStateProvider(kind.name) {
                ComposeItemScreen(
                    kind = kind,
                    pickedPhoto = content.pickedPhoto,
                    onChoosePhoto = { actions.onChoosePhoto(kind) },
                    onRemovePhoto = actions.onClearPickedPhoto,
                    // Ask. The draft stays until the host says `Kept`.
                    onSave = { item -> actions.onAdd(item) },
                    onClose = ::closeComposer,
                    busy = mine is AddOutcome.Keeping,
                    failure = (mine as? AddOutcome.NotKept)?.failure,
                )
            }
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
        // A failure the composer was showing belongs to the composer that was closed. The next
        // one opens clean; a `Keeping` in flight is left alone, its answer still matters.
        if (content.add is AddOutcome.NotKept) actions.onAcknowledgeAdd()
    }
}

/**
 * One arrival in the reader, and what the host was holding when it asked.
 *
 * Not saved and deliberately not saveable: it is a fact about a request made in this composition,
 * and a process death cancels the request along with the coroutine that carried it. The arrival
 * that follows a restore asks again, and asks against whatever is there then.
 */
@Immutable
internal class ReaderRequest(val against: ReaderThread?)

/**
 * The thread an arrival may render: null until the host has answered *that* arrival.
 *
 * Three cases, and the first two are the ones the reader used to get wrong:
 *
 * - no [request] yet — the arrival's effect has not run, so nothing has been asked;
 * - the host still holds the object we asked against — the answer has not landed;
 * - anything else — an answer, including an empty thread, which is a real answer meaning
 *   *there is nothing to read* and is what [com.example.vault.android.ui.reader.ReaderScreen]
 *   renders as the end of the thread.
 *
 * Identity, never equality. `ReaderThread` is a data class, so a rotation that serves the same
 * card again produces an *equal* thread — and that is an answer, not a wait.
 */
internal fun answeredThread(current: ReaderThread?, request: ReaderRequest?): ReaderThread? = when {
    request == null -> null
    current === request.against -> null
    else -> current
}

/**
 * The face of the vault before anything has looked at it.
 *
 * Deliberately nothing: the authored ground, and not one word. `DESIGN.md` §13 leaves this app no
 * alarm states and no progress chrome, and the honest rendering of "nothing has checked yet" is
 * silence — a spinner would be the container talking about itself (§1.2), and any sentence at all
 * would be a claim about a vault nobody has read. It is also unlabelled for TalkBack on purpose:
 * there is nothing here to announce, and announcing "loading" would be the spinner said out loud.
 *
 * It lasts as long as it takes `AppBootstrap.openVault` to load SQLCipher and unseal the Keystore
 * key, then cross-fades into whichever face the database actually justifies.
 */
@Composable
private fun QuietGround() {
    Box(Modifier.fillMaxSize().background(palette().ground.c()))
}

/**
 * The two steps that live inside a destination.
 *
 * Saved as an enum name and an opaque person id — the same rule the back stack's codec states:
 * saved instance state is written to disk by the system, so nothing here may ever become a
 * message body.
 */
@Stable
class VaultFlowState internal constructor(
    composerKind: AddKind?,
    openPersonId: String?,
    personOpenedDirectly: Boolean = false,
) {

    /** Which of the four types is being written, if any. */
    var composerKind: AddKind? by mutableStateOf(composerKind)

    /** Whose controls are open, if any. An id, never a name. */
    var openPersonId: String? by mutableStateOf(openPersonId)

    /**
     * Whether [openPersonId] was set on the way IN to [AvDestination.People] rather than by
     * tapping a row on the list.
     *
     * It exists so back means the same thing at every depth. Reached from the directory, back from
     * a person's controls puts the person down and leaves the list showing. Reached from the
     * reader's ground — where the owner never saw a list — back has to return to the card they
     * were holding, because a list of everybody who ever wrote is not a place they asked to be.
     */
    var personOpenedDirectly: Boolean by mutableStateOf(personOpenedDirectly)

    internal companion object {
        val Saver = listSaver<VaultFlowState, String>(
            save = {
                listOf(
                    it.composerKind?.name.orEmpty(),
                    it.openPersonId.orEmpty(),
                    it.personOpenedDirectly.toString(),
                )
            },
            restore = { saved ->
                VaultFlowState(
                    composerKind = saved.getOrNull(0)
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { name -> AddKind.entries.firstOrNull { it.name == name } },
                    openPersonId = saved.getOrNull(1)?.takeIf { it.isNotEmpty() },
                    personOpenedDirectly = saved.getOrNull(2).toBoolean(),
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
 *
 * Resolving *which country's* list that is touches the disk and the telephony service, so it
 * happens off the main thread; the worldwide list stands in until it lands. See the comments
 * inside — this function is evaluated in the first composition, before the first frame.
 *
 * ## The draft is dropped here
 *
 * `VaultContent.add` becoming `Kept` is the one event that may discard a composer's draft, and
 * it is handled at this level — above the back stack — rather than inside `AddYourOwn`, so it
 * still happens when the owner put the sheet down while the write was in flight. Otherwise the
 * next "A note" would open on the words of a note already in the vault, and be kept twice.
 */
@Composable
fun vaultScreens(
    content: VaultContent = LocalVaultContent.current,
    actions: VaultActions = LocalVaultActions.current,
): AppScreens {
    val context = LocalContext.current
    val flow = rememberSaveable(saver = VaultFlowState.Saver) { VaultFlowState(null, null) }

    // Remembered HERE — inside `AppRoot`, above the back stack — rather than inside the add
    // destination, so a half-written note survives the composer being closed, the add sheet being
    // popped, and the app being killed. See the KDoc on `VaultScreens.AddYourOwn`.
    val drafts = rememberSaveableStateHolder()

    val outcome = content.add
    LaunchedEffect(outcome) {
        if (outcome is AddOutcome.Kept) {
            drafts.removeState(outcome.kind.name)
            // Acknowledged here as well as in `AddYourOwn`, because that sheet may already have
            // been put down: a `Kept` nobody cleared would meet the next composer as it opened
            // and close it on the spot. `AddYourOwn`'s own effect captured this same object at
            // launch, so clearing it here cannot stop that sheet from leaving.
            actions.onAcknowledgeAdd()
        }
    }

    val hostSuppliedCrisis = content.crisisResources.isNotEmpty()

    // The worldwide list, built with no I/O whatsoever: passing an explicit region short-circuits
    // `CrisisPreferences.regionOverride`, and `CrisisDirectory` is pure Kotlin with no Android in
    // it. This is what the screen holds until the device's own region is known — a real list of
    // worldwide directories (`CrisisRegion.INTERNATIONAL` is a genuine fallback, not an empty
    // state), so the duty-of-care screen is answerable from the very first frame.
    val universal = remember(context) {
        CrisisBinding.forDevice(context, CrisisRegion.INTERNATIONAL)
    }

    // Detecting the device's *own* region is not free, whatever `CrisisBinding.forDevice`'s KDoc
    // says about being safe to call on composition: `CrisisPreferences` opens SharedPreferences
    // (a synchronous disk read on first touch) and `CrisisLocale` asks TelephonyManager (two
    // binder round-trips). `vaultScreens()` is evaluated inside `AppRoot`'s *first* composition,
    // on the main thread, before the first frame — which is exactly the hold `TECH.md` C1 says
    // must not be there. So it is resolved on Dispatchers.IO and swapped in when it lands.
    var detected by remember(context) { mutableStateOf<CrisisBinding?>(null) }
    LaunchedEffect(context, hostSuppliedCrisis) {
        if (!hostSuppliedCrisis && detected == null) {
            detected = withContext(Dispatchers.IO) { CrisisBinding.forDevice(context) }
        }
    }

    // One binding at a time, and the rows and the tap handler below are both derived from it, so
    // a swap can never leave a row on screen whose resource the handler no longer recognises.
    val fallback = if (hostSuppliedCrisis) null else detected ?: universal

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

    val writeForSomeoneElse = remember(actions) {
        // Null unless there is a destination, and there is not one yet — so the empty state
        // draws three seeding routes and no fourth row. See [COLLECTION_WEB_ORIGIN].
        COLLECTION_WEB_ORIGIN?.let { actions.onWriteForSomeoneElse }
    }

    return remember(resolved, actions, flow, drafts, onCrisisResource, writeForSomeoneElse) {
        VaultScreens(
            content = resolved,
            actions = actions,
            flow = flow,
            drafts = drafts,
            onCrisisResource = onCrisisResource,
            onWriteForSomeoneElse = writeForSomeoneElse,
        )
    }
}

/**
 * Where "write for someone else" would go, and why nothing goes there yet.
 *
 * Collecting for somebody else is `FEATURES.md` §4.1's organizer-led collection. It is a **web**
 * flow — `web/src/routes/o/(signed-in)/new` — and this module carries no origin for it: the only
 * URL in `BuildConfig` is `API_BASE_URL`, which is the Supabase API, and no screen in this app
 * can create a `Collection` either. So there is genuinely nowhere for the tap to go, and the
 * honest rendering of a route with no destination is no row.
 *
 * This is decided here rather than in the host for the same reason the crisis binding is:
 * reaching a destination outside this app is the shell's business. It is also the only place it
 * *can* be decided correctly — a host hands over a `() -> Unit`, and an empty lambda is
 * indistinguishable from a working one. That is exactly how this shipped: the empty state's most
 * prominent secondary affordance was a fully styled, tappable card with a chevron wired to `{}`,
 * on the screen `DESIGN.md` §8 calls the most important in the app.
 *
 * Nothing here invents an endpoint to make the symptom go away. To bring the row back, give the
 * module a `buildConfigField` for the deployed web origin, set this from it, and have the host
 * supply a handler that opens `Intent(ACTION_VIEW, "<origin>/o/new")`. The screen renders the row
 * again the moment both are non-null; no change to `EmptyStateScreen` is needed.
 */
private val COLLECTION_WEB_ORIGIN: String? = null
