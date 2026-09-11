package com.example.vault.android.ui.model

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.ImageBitmap
import com.example.vault.VaultLoad
import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.EventDatePrecision
import com.example.vault.shared.model.ItemBody
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.ItemType
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.MediaId
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.PromptId
import com.example.vault.shared.model.PromptIds
import com.example.vault.shared.model.Provenance
import com.example.vault.shared.model.RelationshipKind
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.SurfacingOutcome
import com.example.vault.shared.model.Visibility

/**
 * The screens' own view of the vault.
 *
 * Everything here is data the host already has; nothing in this file reads a database, a clock
 * or the network. The screens are pure functions of [VaultContent] plus [VaultActions], which is
 * what makes the previews at the bottom of this package real tests of the layouts.
 */

/**
 * How many people have written, in a form that **cannot be rendered as a numeral**.
 *
 * `DESIGN.md` §13: a number turns love into a score. The constitution is enforced here
 * structurally rather than by review — the only way out of this type is
 * [com.example.vault.android.ui.copy.VaultCopy], and every accessor it offers returns a word.
 */
@JvmInline
value class Voices(val magnitude: Int) {
    init { require(magnitude >= 0) { "Voices cannot be negative" } }
    val isNone: Boolean get() = magnitude == 0
    val isOne: Boolean get() = magnitude == 1
}

/**
 * A real photograph from a real phone (`DESIGN.md` §10). Bad crops, low resolution, tall thin
 * chat screenshots.
 *
 * The bitmap is supplied by the host so this package needs no image-loading dependency, and
 * [aspectRatio] is carried separately so the frame can reserve the right shape *before* the
 * bytes arrive — a warm placeholder in the correct box, never a grey rectangle and never a
 * spinner.
 */
@Immutable
data class PhotoRef(
    val mediaId: MediaId,
    /** width / height, from `MediaObject.dimensions`. */
    val aspectRatio: Float,
    /**
     * An already-decoded bitmap, when the host has one in hand. Null is the normal case: the
     * reader decodes from [localPath] lazily, at the width it will draw at, for the card on
     * screen and its neighbours only. Holding every photo of a thread here as a full-resolution
     * ARGB bitmap was two hundred megabytes for twenty items, which is what `lmkd` kills a budget
     * phone's foreground app for — at exactly the 3am read.
     */
    val bitmap: ImageBitmap?,
    /** A real description, not "image". Shown to TalkBack; never inferred from content. */
    val description: String,
    /** The file on disk, when the bytes have arrived. Null renders the warm placeholder. */
    val localPath: String? = null,
)

/** When the remembered thing happened, at the precision it is actually known to. */
@Immutable
data class OccurredOn(
    val date: CalendarDate,
    val precision: EventDatePrecision,
)

/** One item, as the reader needs it. */
@Immutable
data class ReaderCard(
    val itemId: ItemId,
    val type: ItemType,
    val body: ItemBody?,
    val bodyLang: LanguageTag,
    /** `FEATURES.md` §1.1. Drives nothing visual — only what the screens refuse to do with it. */
    val authoredByOwner: Boolean,
    /** The contributor's display name. Null when the author is genuinely unknown. */
    val attribution: String?,
    val occurredOn: OccurredOn?,
    val photo: PhotoRef?,
    /**
     * Who wrote it, as an id — so the reader's **ground** can offer a route to this person's
     * controls (`FEATURES.md` §4.3, §4.6).
     *
     * This is the only reason it exists. A wrong card — an ex, someone who turned out to be
     * cruel, someone whose words landed on a day the owner could not take them — is acted on
     * where it landed, not by remembering a name and finding it in a directory two screens away.
     *
     * Null for the owner's own material and for an item whose author this device cannot name
     * (`author_person_id` is nullable, and a collected item can arrive before its person row).
     * Null means the route is not drawn: a tap that opens nothing is worse than no tap.
     */
    val authorPersonId: PersonId? = null,
)

/**
 * What the reader is currently holding. One thread, read one card at a time.
 *
 * A thread of one is the normal case for the moment of need; a thread of several is a person's
 * words read end to end. Neither is a feed: there is exactly one card on screen, ever.
 */
@Immutable
data class ReaderThread(
    /** The eyebrow — usually a contributor's name. */
    val title: String?,
    /** Present when every card came from one person; used for the footer line. */
    val fromPerson: String? = null,
    val cards: List<ReaderCard>,
)

/**
 * The words on the crisis surfaces, so the screens stay renderable without the `safety` package
 * and so the host can hand them across already translated.
 *
 * `com.example.vault.android.safety.CrisisCopy` is the authored source — English and Hindi, with
 * a register that is deliberately narrow (no urgency, no diagnosis, no permission-seeking, no
 * numbers). The defaults below are the English strings, duplicated only so a preview and a
 * screen with no host still say something sane; the host overwrites them per language.
 */
@Immutable
data class CrisisText(
    val entryLead: String = VaultDefaults.CRISIS_ENTRY_LEAD,
    val entryLink: String = VaultDefaults.CRISIS_ENTRY_LINK,
    val title: String = VaultDefaults.CRISIS_TITLE,
    val intro: String = VaultDefaults.CRISIS_INTRO,
    val reassurance: String = VaultDefaults.CRISIS_REASSURANCE,
    /** Rendered as a quiet closing line, never as a row and never first. */
    val emergencySentence: String? = null,
    val privacyNote: String = VaultDefaults.CRISIS_PRIVACY,
)

/** One place to reach at 3am. Present from v1 (`IDEA.md` §6.1). */
@Immutable
data class CrisisResource(
    val name: String,
    val description: String,
    val availability: String,
    /** What the dialer is handed. Never rendered — [reachDisplay] is. */
    val dial: String? = null,
    val sms: String? = null,
    val url: String? = null,
    /**
     * How the number reads on screen and to TalkBack — "1-866-488-7386", not "18664887386".
     *
     * A dial string and a display string are two different things and this type used to carry
     * only the first, so the row rendered the raw `tel:` payload. Eleven undelimited digits are
     * hard to read on paper and unusable by ear: TalkBack announces the run as one number, which
     * is the wrong shape entirely for somebody writing it down at 3am. On the one screen in this
     * app that carries a duty of care, that is not a cosmetic defect.
     *
     * Null means there is no separate display form and the raw reach string is shown as-is, which
     * is right for a short code ("988", "741741") and for a URL.
     *
     * **The authored forms live with the numbers, in `safety.CrisisDirectory`**, because grouping
     * is per-country convention — `1-866-488-7386`, `1800-599-0019`, `+91 98204 66726`,
     * `1300 22 4636` — and no formatter derives that from digits alone without occasionally
     * getting it wrong. `safety.CrisisBinding.toSurface` passes it across into this field.
     */
    val reachDisplay: String? = null,
)

/**
 * A person who has written, and the three controls the owner has over them
 * (`FEATURES.md` §4.3, `IDEA.md` §6.2).
 */
@Immutable
data class PersonRow(
    val personId: PersonId,
    val displayName: String,
    val kind: RelationshipKind,
    val state: RelationshipState,
    /** `Relationship.surfaceable_unprompted_default` — the bereavement/estrangement switch. */
    val surfaceableUnprompted: Boolean,
    /** The owner's column, applied across this person's items. */
    val visibility: Visibility,
)

/** Which of the four add flows the owner chose. */
enum class AddKind {
    /** A photo from the camera roll. Owner's own material. */
    PHOTO,

    /** A screenshot of something *someone else* wrote. Not the owner's words. */
    SAVED_MESSAGE,

    /** A note to self. */
    NOTE,

    /** Something the owner did. */
    MILESTONE,
    ;

    val itemType: ItemType
        get() = when (this) {
            PHOTO -> ItemType.PHOTO
            SAVED_MESSAGE -> ItemType.SAVED_MESSAGE
            NOTE -> ItemType.NOTE
            MILESTONE -> ItemType.MILESTONE
        }

    /**
     * A saved screenshot arrives by import, not by self-authorship.
     * `FEATURES.md` §3.1: *"an imported screenshot is authored by someone else but added by the
     * owner"* — so it is `IMPORTED`, and [authoredByOwner] below is false for it.
     */
    val provenance: Provenance
        get() = if (this == SAVED_MESSAGE) Provenance.IMPORTED else Provenance.SELF

    /**
     * The single most important flag in the schema. It is **not** derived from who is holding
     * the phone: the owner adding a screenshot of their sister's message is adding their
     * sister's words, and those words must keep their right to outrank the owner's own.
     */
    val authoredByOwner: Boolean get() = this != SAVED_MESSAGE

    val promptId: PromptId get() = PromptIds.sentinelFor(itemType, provenance)
}

/** A finished draft, handed to the host to persist and push. */
@Immutable
data class NewItem(
    val kind: AddKind,
    val body: ItemBody?,
    val photo: PhotoRef?,
    val eventDate: CalendarDate? = null,
    val eventDatePrecision: EventDatePrecision = EventDatePrecision.UNKNOWN,
    /** Only ever set for [AddKind.SAVED_MESSAGE]: who the words actually came from. */
    val attributedTo: String? = null,
) {
    val type: ItemType get() = kind.itemType
    val provenance: Provenance get() = kind.provenance
    val authoredByOwner: Boolean get() = kind.authoredByOwner
    val promptId: PromptId get() = kind.promptId
}

/**
 * What became of the last "Keep this".
 *
 * The composer used to drop its draft and pop to the vault the moment the button was tapped —
 * before the SQLCipher transaction had run — and the host recorded a failed write in a field no
 * screen read. For *something someone sent you*, the draft can be the only copy of a dead
 * person's words. So the outcome is now a value the screens render: the draft is dropped only on
 * [Kept], and a [NotKept] leaves the words exactly where they were, with a sentence underneath.
 */
@Immutable
sealed interface AddOutcome {
    val kind: AddKind

    /** The transaction is running. The button is held; the draft stays. */
    data class Keeping(override val kind: AddKind) : AddOutcome

    /** The row is committed. Only now may the draft go. */
    data class Kept(override val kind: AddKind, val photoLost: Boolean = false) : AddOutcome

    /** Nothing was written. The draft is still the only copy, and the screen must say why. */
    data class NotKept(override val kind: AddKind, val failure: com.example.vault.AddFailure) : AddOutcome
}

/**
 * A reveal this device has not yet ceremonied: synced items whose `revealed_at` has fired, from
 * a collection the owner has not been shown. The host assembles it; the shell navigates to it.
 */
@Immutable
data class PendingReveal(
    val collectionId: String,
    val payload: com.example.vault.android.ui.reveal.RevealPayload,
)

/** Everything the screens render. Assembled by the host from the local database. */
@Immutable
data class VaultContent(
    /**
     * Whether the local database has answered yet, and what it said. **Three values, not two.**
     *
     * This used to be a `hasAnything: Boolean`, and that boolean is why every cold start of a
     * populated vault rendered "There is nothing here yet." for a second to three: `false` meant
     * both *"I looked and there is nothing"* and *"nothing has looked"*, and `Home` branched
     * straight into the empty state on it. The host has carried the three-valued
     * [com.example.vault.VaultLoad] since that was found; what was missing is that it never
     * reached a screen. It does now, and the flattening happens nowhere — [hasAnything] below is
     * derived, so it cannot be constructed with the distinction already thrown away.
     *
     * The default is [VaultLoad.UNKNOWN], which is what a composition with no host holds: no
     * vault is open, so nothing has been read. That is the honest default, and it is **not** the
     * empty state.
     */
    val load: VaultLoad = VaultLoad.UNKNOWN,
    /** Never rendered as a numeral — see [Voices]. */
    val voices: Voices = Voices(0),
    /** Null until the host has chosen one item to serve. */
    val thread: ReaderThread? = null,
    val people: List<PersonRow> = emptyList(),
    val crisisResources: List<CrisisResource> = emptyList(),
    /** Set by the host after the system photo picker returns. */
    val pickedPhoto: PhotoRef? = null,
    /** Supplied by the host from `CrisisBinding`, already in the reader's language. */
    val crisisText: CrisisText = CrisisText(),
    /** The last "Keep this", until the screens have acted on it. See [AddOutcome]. */
    val add: AddOutcome? = null,
    /** A ceremony waiting to happen. Null when every reveal on this device has been seen. */
    val reveal: PendingReveal? = null,
) {
    /**
     * There is something to read. Derived from [load], never stored.
     *
     * Kept because it is the one question most of the app actually has, and because reading it
     * off [load] here is the only place the flattening can happen — a screen that needs to tell
     * *"empty"* from *"not looked yet"* has [load] and cannot accidentally get this instead.
     */
    val hasAnything: Boolean get() = load == VaultLoad.HAS_ITEMS
}

/**
 * Everything the screens ask the host to do. No screen performs a side effect itself, so a
 * preview is a complete rendering of a real state.
 */
@Stable
class VaultActions(
    val onAdd: (NewItem) -> Unit = {},
    /** Launches the system photo picker. The result comes back as [VaultContent.pickedPhoto]. */
    val onChoosePhoto: (AddKind) -> Unit = {},
    val onClearPickedPhoto: () -> Unit = {},
    /**
     * The quiet route out of the empty state: start collecting for somebody else.
     *
     * **Nullable, and null by default, because "there is nowhere to go" is a state this app is
     * actually in.** Collecting for somebody else is `FEATURES.md` §4.1's organizer flow, which
     * lives on the web and has no screen here; a build with no destination for it must not draw
     * the row at all. A plain `() -> Unit` could not express that, and the app shipped with `{}`
     * behind it — a fully styled, tappable card with a chevron that did nothing when tapped.
     *
     * Whether the row is drawn is decided in `ui.vaultScreens`, next to the crisis binding and
     * for the same reason: reaching a destination outside this app is the shell's business, not
     * the vault's. This callback is what the shell invokes once such a destination exists.
     */
    val onWriteForSomeoneElse: (() -> Unit)? = null,
    /**
     * "Serve me one." The host runs `SurfacingEngine.select` and puts a single-card thread on
     * [VaultContent.thread]. Never a list — `FEATURES.md` §4.4.
     */
    val onAskForOne: () -> Unit = {},
    /** Read one person's words, in order, one at a time. */
    val onReadPerson: (PersonId) -> Unit = {},
    val onSetPersonVisibility: (PersonId, Visibility) -> Unit = { _, _ -> },
    val onSetPersonSurfaceable: (PersonId, Boolean) -> Unit = { _, _ -> },
    /**
     * Block a contributor and take their words out of the vault (`FEATURES.md` §4.6, Stage 1).
     *
     * The screen confirms first. This is the one action in the app the owner cannot undo from the
     * screen that offers it, because the server half of it — `public.block_contributor` — issues
     * real tombstones rather than flipping a column.
     */
    val onBlockPerson: (PersonId) -> Unit = {},
    /** Dial, text or open. The screens never do this themselves. */
    val onCrisisResource: (CrisisResource) -> Unit = {},
    /** IDs only, never content (`FEATURES.md` §3). */
    val onSurfacingOutcome: (ItemId, SurfacingOutcome) -> Unit = { _, _ -> },
    /** The screens have acted on [VaultContent.add] — dropped the draft, or shown the failure. */
    val onAcknowledgeAdd: () -> Unit = {},
    /** The reader broke the seal. Recorded at once, so the ceremony happens once. */
    val onRevealOpened: (collectionId: String) -> Unit = {},
    /** The reader left the ceremony, settled or not. The invitation is spent. */
    val onRevealDone: (collectionId: String) -> Unit = {},
)


/**
 * The English fallbacks for [CrisisText].
 *
 * They live here rather than in `VaultCopy` because they are the one piece of copy in this
 * package that has a second, authoritative home — `safety.CrisisCopy` — and keeping them
 * adjacent to the type that carries them makes the duplication visible instead of hidden.
 */
internal object VaultDefaults {
    const val CRISIS_ENTRY_LEAD = "If you want to talk to someone tonight —"
    const val CRISIS_ENTRY_LINK = "here is who to call"
    const val CRISIS_TITLE = "Who to call"
    const val CRISIS_INTRO = "These are free, confidential, and answered by people."
    const val CRISIS_REASSURANCE =
        "You do not have to be in crisis to call one. Most of the people who ring are having " +
            "an ordinary bad night."
    const val CRISIS_PRIVACY =
        "Opening this page is not recorded in your vault and nobody is told about it."
}
