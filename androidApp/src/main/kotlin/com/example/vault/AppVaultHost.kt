package com.example.vault

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.example.vault.android.data.db.VaultItem
import com.example.vault.android.data.db.VaultPhoto
import com.example.vault.android.data.repo.Contributor
import com.example.vault.android.data.repo.VaultRepository
import com.example.vault.android.ui.model.NewItem
import com.example.vault.android.ui.model.OccurredOn
import com.example.vault.android.ui.model.PersonRow
import com.example.vault.android.ui.model.PhotoRef
import com.example.vault.android.ui.model.ReaderCard
import com.example.vault.android.ui.model.ReaderThread
import com.example.vault.android.ui.model.VaultActions
import com.example.vault.android.ui.model.VaultContent
import com.example.vault.android.ui.model.Voices
import com.example.vault.shared.model.Consent
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.ItemBody
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.MediaId
import com.example.vault.shared.model.ModerationState
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.RelationshipKind
import com.example.vault.shared.model.SurfacingChannel
import com.example.vault.shared.model.SurfacingOutcome
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.UuidGenerator
import com.example.vault.shared.platform.systemClock
import com.example.vault.shared.platform.systemUuidGenerator
import com.example.vault.shared.surfacing.SurfacingCandidate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The host: the vault as the screens want it.
 *
 * `ui.VaultScreens` renders `VaultContent` and calls `VaultActions`, and says plainly that
 * filling both is the host's job. This is the host. It is the only place in the app where a
 * database row becomes something a screen can draw, and it holds no navigation state at all —
 * that is [AppNavigator]'s, and the two must not have opinions about each other.
 *
 * ### Everything here is a local read
 *
 * `TECH.md` C1: nothing on this class waits for the network. Every value comes from
 * [VaultRepository], which is a Flow over an indexed local query, and every write lands locally
 * in the same transaction as the outbox row that will eventually carry it up.
 *
 * ### No counts, anywhere
 *
 * [Voices] carries a magnitude that cannot be rendered as a numeral (`DESIGN.md` §13), and it is
 * built from the list of people who have written rather than from a `COUNT(*)`, because the
 * repository deliberately offers no tally to build it from.
 */
@Stable
class AppVaultHost internal constructor(
    private val repository: VaultRepository?,
    private val vaultId: VaultId?,
    private val ownerPersonId: PersonId?,
    private val bodyLang: LanguageTag,
    private val scope: CoroutineScope,
    private val clock: Clock = systemClock(),
    private val uuids: UuidGenerator = systemUuidGenerator(),
) {

    private var hasAnything by mutableStateOf(false)
    private var contributors by mutableStateOf<List<Contributor>>(emptyList())
    private var archivedAuthors by mutableStateOf<Set<String>>(emptySet())
    private var thread by mutableStateOf<ReaderThread?>(null)
    private var picked by mutableStateOf<PhotoRef?>(null)

    /**
     * What the owner has just changed, before the query it changes has come back around.
     *
     * Not a cache: the flows below are still the source of truth. These two maps exist because
     * `hidden` has no read path — `selectByAuthor` and `selectArchived` are both filtered — so a
     * person the owner has just hidden would otherwise show as unchanged until the next sync.
     */
    private val placements = mutableStateMapOf<String, Visibility>()
    private val surfaceable = mutableStateMapOf<String, Boolean>()

    /** What the screens render. Recomposes when any of the state above moves. */
    val content: VaultContent
        get() = VaultContent(
            hasAnything = hasAnything,
            voices = Voices(contributors.size),
            thread = thread,
            people = contributors.map { it.toRow() },
            // Deliberately left empty: `ui.vaultScreens` resolves the device's own
            // `safety.CrisisBinding` when the host supplies none, which keeps the one screen with
            // a duty of care independent of whether this plumbing finished. Filling it here would
            // put a second copy of a helpline directory in the app.
            crisisResources = emptyList(),
            pickedPhoto = picked,
        )

    /** Collects the vault. Cancels with the composition; every query is local and indexed. */
    suspend fun observe() {
        val repo = repository ?: return
        coroutineScope {
            launch { repo.hasContent.collect { hasAnything = it } }
            launch { repo.contributors.collect { contributors = it } }
            launch {
                repo.archived.collect { items ->
                    archivedAuthors = items.mapNotNull { it.authorPersonId?.value }.toSet()
                }
            }
        }
    }

    /** The clock moved, or the app came back. Reveals fire by the clock, not by a sync. */
    fun refresh() {
        repository?.refreshNow()
    }

    // ---------------------------------------------------------------------------------------
    // Reading
    // ---------------------------------------------------------------------------------------

    /**
     * "Serve me one" (`FEATURES.md` §4.4). Exactly one item, never a list.
     *
     * **This is a prompted request, so it does not go through `SurfacingEngine.select`.** That
     * engine answers the *unprompted* question and starts by refusing when `unpromptedEnabled` is
     * off, when it is quiet hours, and when the date is blacked out — all of which are correct
     * for a widget and all of which are wrong for an owner who has just tapped a button asking to
     * hear something. What the engine's ranking *does* encode and this must not lose is the tier:
     * others' words outrank the owner's own material, as a hard tier rather than a weight
     * (`FEATURES.md` §1.1). That rule is applied below, in the same shape and for the same reason.
     */
    fun askForOne() {
        val repo = repository ?: return
        scope.launch {
            val at = clock.now()
            val candidates = repo.surfacingCandidates(at)
            val chosen = pickOne(candidates)
                // Nothing is marked surfaceable — every item's author asked not to be shown
                // unprompted, or this vault predates the flag. The owner still asked, so the
                // reader gets the most recent readable item rather than an empty card.
                ?: repo.readingOrder.first().firstOrNull()
            val card = chosen?.let { cardFor(it) }
            thread = ReaderThread(
                title = card?.attribution,
                fromPerson = card?.attribution,
                cards = listOfNotNull(card),
            )
        }
    }

    /**
     * One person's words, newest first — the order `selectByAuthor` reads them in. Still one card
     * on screen at a time: a thread of several is a person read end to end, not a feed.
     */
    fun readPerson(personId: PersonId) {
        val repo = repository ?: return
        scope.launch {
            val name = contributors.firstOrNull { it.id == personId }?.displayName
            val cards = repo.itemsByAuthor(personId).first().mapNotNull { cardFor(it) }
            thread = ReaderThread(title = name, fromPerson = name, cards = cards)
        }
    }

    /** IDs and an outcome. No content crosses this call (`FEATURES.md` §3). */
    fun recordOutcome(itemId: ItemId, outcome: SurfacingOutcome) {
        val repo = repository ?: return
        scope.launch { repo.recordSurfaced(itemId, SurfacingChannel.IN_APP, outcome) }
    }

    // ---------------------------------------------------------------------------------------
    // The owner's own material
    // ---------------------------------------------------------------------------------------

    /**
     * Keep something the owner wrote.
     *
     * `authored_by_owner` and `provenance` are carried straight off [NewItem] and never derived
     * from who is holding the phone: a screenshot of a sister's message is the sister's words and
     * keeps its right to outrank the owner's own (`FEATURES.md` §3.1).
     */
    fun add(item: NewItem) {
        val repo = repository ?: return
        val vault = vaultId ?: return
        scope.launch {
            repo.addOwnItem(newItem(item, vault))
            picked = null
        }
    }

    fun clearPickedPhoto() {
        picked = null
    }

    /**
     * Turn a picked image into something the composer can show.
     *
     * The bitmap is decoded off the main thread and downsampled — a modern phone photo is 12
     * megapixels and the composer shows it at card width.
     *
     * **The bytes stop here.** Persisting an owner-added photo needs a `media_object` row and an
     * upload, and [VaultRepository] exposes neither: it keeps message rows and the outbox, and
     * `TECH.md` §5's blob path is prefetch-down, not upload-up. Writing the row from this file
     * would reach around the repository into SQLDelight, which is exactly the boundary its KDoc
     * draws ("no raw query escapes"). So the photo is real in the composer and the item keeps the
     * words written about it; the picture itself waits for the upload path. Nothing is silently
     * mangled, and no endpoint is invented to pretend otherwise.
     */
    fun photoPicked(context: Context, uri: Uri?) {
        if (uri == null) return
        val app = context.applicationContext
        scope.launch {
            picked = withContext(Dispatchers.IO) {
                val bounds = decodeBounds(app, uri)
                val bitmap = decodeSampled(app, uri, bounds)
                PhotoRef(
                    mediaId = MediaId(uuids.newUuid()),
                    aspectRatio = bounds.ratio(bitmap),
                    bitmap = bitmap,
                    description = PHOTO_DESCRIPTION,
                )
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // The owner's control over a person
    // ---------------------------------------------------------------------------------------

    /**
     * Archive, hide or restore everything one person wrote.
     *
     * Applied per item because visibility is a column on `item` — there is no per-person
     * visibility anywhere in the schema, and inventing one here would be a second source of truth
     * for the same fact. Restoring reads the archive drawer, because the readable query has by
     * then stopped returning those rows.
     */
    fun setPersonVisibility(personId: PersonId, visibility: Visibility) {
        val repo = repository ?: return
        scope.launch {
            val ids = if (visibility == Visibility.NORMAL) {
                repo.archived.first().filter { it.authorPersonId == personId }.map(VaultItem::id)
            } else {
                repo.itemsByAuthor(personId).first()
            }
            ids.forEach { repo.setVisibility(it, visibility) }
            placements[personId.value] = visibility
        }
    }

    /** The bereavement and estrangement control, per item, for one person's items. */
    fun setPersonSurfaceable(personId: PersonId, value: Boolean) {
        val repo = repository ?: return
        scope.launch {
            repo.itemsByAuthor(personId).first().forEach {
                repo.setSurfaceableUnprompted(it, value)
            }
            surfaceable[personId.value] = value
        }
    }

    // ---------------------------------------------------------------------------------------

    private fun Contributor.toRow(): PersonRow = PersonRow(
        personId = id,
        displayName = displayName,
        // `selectContributors` reads `relationship.kind`, but `Contributor` does not carry it
        // across. Everyone in that query is a contributor by definition of the query, and no
        // screen reads this field today, so it is stated rather than guessed at.
        kind = RelationshipKind.CONTRIBUTOR,
        state = state,
        surfaceableUnprompted = surfaceable[id.value] ?: surfaceableUnpromptedDefault,
        visibility = placements[id.value]
            ?: if (id.value in archivedAuthors) Visibility.ARCHIVED else Visibility.NORMAL,
    )

    /**
     * The tier, then the rotation.
     *
     * Others' words first — and only if there are none does the owner's own material become
     * reachable at all. Within the tier, the item this device has left alone longest wins, which
     * is what stops the same three messages cycling forever.
     */
    private fun pickOne(candidates: List<SurfacingCandidate>): ItemId? {
        if (candidates.isEmpty()) return null
        val fromOthers = candidates.filterNot { it.authoredByOwner }
        val tier = fromOthers.ifEmpty { candidates }
        return tier.minByOrNull { it.lastSurfacedAt?.epochMillis ?: 0L }?.itemId
    }

    private suspend fun cardFor(id: ItemId): ReaderCard? {
        val repo = repository ?: return null
        val item = repo.item(id).first() ?: return null
        val photo = repo.photos(id).first().firstOrNull()
        return ReaderCard(
            itemId = item.id,
            type = item.type,
            body = if (item.hasBody) {
                ItemBody(item.whatHappened.orEmpty(), item.whyItMattered.orEmpty())
            } else {
                null
            },
            bodyLang = item.bodyLang,
            authoredByOwner = item.authoredByOwner,
            attribution = item.authorDisplayName,
            occurredOn = item.eventDate?.let { OccurredOn(it, item.eventDatePrecision) },
            photo = photo?.let { photoRef(it) },
        )
    }

    private suspend fun photoRef(photo: VaultPhoto): PhotoRef {
        val path = photo.localPath
        val bitmap = if (path == null) null else withContext(Dispatchers.IO) { decodeFile(path) }
        val ratio = photo.widthPx?.toFloat()?.div(photo.heightPx?.takeIf { it > 0 } ?: 1)
        return PhotoRef(
            mediaId = photo.id,
            aspectRatio = ratio ?: bitmap?.let { it.width.toFloat() / it.height } ?: 1f,
            bitmap = bitmap,
            description = PHOTO_DESCRIPTION,
        )
    }

    private fun newItem(draft: NewItem, vault: VaultId): Item {
        val at = clock.now()
        return Item(
            id = ItemId(uuids.newUuid()),
            vaultId = vault,
            type = draft.type,
            // A saved message is somebody else's words with no `person` row behind them —
            // `NewItem.attributedTo` is a name the owner typed, and there is deliberately no
            // column on `item` that carries free text about a person. It is not written anywhere
            // rather than being smuggled into the body.
            authorPersonId = if (draft.authoredByOwner) ownerPersonId else null,
            authoredByOwner = draft.authoredByOwner,
            provenance = draft.provenance,
            body = draft.body,
            bodyLang = bodyLang,
            collectionId = null,
            promptId = draft.promptId,
            promptVersion = SENTINEL_PROMPT_VERSION,
            createdAt = at,
            eventDate = draft.eventDate,
            eventDatePrecision = draft.eventDatePrecision,
            visibility = Visibility.NORMAL,
            // Approved and revealed immediately: there is no organizer and no clock standing
            // between the owner and something they wrote themselves.
            moderationState = ModerationState.APPROVED,
            revealedAt = at,
            consent = Consent.OWN_MATERIAL_DEFAULT,
            media = emptyList(),
            updatedAt = at,
        )
    }

    private companion object {
        /**
         * A description for a photograph, said the only honest way this app can say it.
         *
         * `DESIGN.md` §11 wants a real description for TalkBack and forbids inferring one from
         * the image. Nothing in the schema stores one yet, so this states what the object is and
         * claims nothing about what is in it.
         */
        const val PHOTO_DESCRIPTION = "A photograph kept in this vault"

        /** Self-authored material is written against a sentinel prompt, which has one version. */
        const val SENTINEL_PROMPT_VERSION = 1
    }
}

// ── Bitmaps ──────────────────────────────────────────────────────────────────────────────────
//
// Hand-rolled rather than an image-loading library. This decodes exactly two things — a file the
// prefetcher wrote and a `content://` URI the photo picker returned — and both are one shot into
// a Compose ImageBitmap with no cache, no disk layer and no lifecycle of their own. That is a
// dozen lines against a dependency the rest of the app does not need.

private const val MAX_EDGE_PX = 2048

private class Bounds(val width: Int, val height: Int) {
    fun ratio(fallback: ImageBitmap?): Float = when {
        width > 0 && height > 0 -> width.toFloat() / height
        fallback != null -> fallback.width.toFloat() / fallback.height
        else -> 1f
    }
}

private fun sampleSize(width: Int, height: Int): Int {
    var sample = 1
    while (width / sample > MAX_EDGE_PX || height / sample > MAX_EDGE_PX) sample *= 2
    return sample
}

private fun decodeBounds(context: Context, uri: Uri): Bounds {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }
    return Bounds(options.outWidth, options.outHeight)
}

private fun decodeSampled(context: Context, uri: Uri, bounds: Bounds): ImageBitmap? {
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize(bounds.width, bounds.height)
    }
    return runCatching {
        context.contentResolver.openInputStream(uri)
            ?.use { BitmapFactory.decodeStream(it, null, options) }
            ?.asImageBitmap()
    }.getOrNull()
}

private fun decodeFile(path: String): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { BitmapFactory.decodeFile(path, bounds) }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
    }
    return runCatching { BitmapFactory.decodeFile(path, options)?.asImageBitmap() }.getOrNull()
}

/**
 * The host for this composition, rebuilt when the vault behind it opens.
 *
 * Before that it holds a null repository: every read is empty and every write is a no-op, which
 * renders as the empty state — the correct screen for a device that has nothing in it yet, and
 * the most important screen in the app (`DESIGN.md` §8.1).
 */
@Composable
fun rememberAppVaultHost(session: AppSession): AppVaultHost {
    val scope = rememberCoroutineScope()
    val graph = session.vault
    val identity = session.identity
    val language = LanguageTag(java.util.Locale.getDefault().toLanguageTag())

    val host = remember(graph, identity) {
        AppVaultHost(
            repository = graph?.repository,
            vaultId = graph?.vault,
            ownerPersonId = identity?.personId,
            bodyLang = language,
            scope = scope,
        )
    }

    LaunchedEffect(host) { host.observe() }
    return host
}

/**
 * What the screens ask the host to do.
 *
 * The photo picker is here rather than on the host because it is an Activity result contract and
 * has to be registered from the composition. It is `PickVisualMedia`, which grants access to the
 * one chosen image and needs **no permission** — the manifest asks for no media access at all,
 * and asking a grieving person for their whole camera roll to add one photo is precisely the kind
 * of thing `DESIGN.md` §1.2 says subtracts from the product.
 */
@Composable
fun rememberAppVaultActions(host: AppVaultHost): VaultActions {
    val context = LocalContext.current
    val contract = ActivityResultContracts.PickVisualMedia()
    val picker = rememberLauncherForActivityResult(contract) { uri ->
        host.photoPicked(context, uri)
    }
    return remember(host, picker) {
        VaultActions(
            onAdd = host::add,
            onChoosePhoto = {
                val images = ActivityResultContracts.PickVisualMedia.ImageOnly
                picker.launch(PickVisualMediaRequest(images))
            },
            onClearPickedPhoto = host::clearPickedPhoto,
            // The quiet route out of the empty state is collecting *for somebody else*, which is
            // the web flow (`FEATURES.md` §4.1) and has no screen in this app. Left doing nothing
            // rather than sent to a URL this build does not have.
            onWriteForSomeoneElse = {},
            onAskForOne = host::askForOne,
            onReadPerson = host::readPerson,
            onSetPersonVisibility = host::setPersonVisibility,
            onSetPersonSurfaceable = host::setPersonSurfaceable,
            // Dialling is `safety.CrisisBinding`'s, wired by `ui.vaultScreens` whenever the host
            // supplies no resources of its own — which it does not, on purpose.
            onCrisisResource = {},
            onSurfacingOutcome = host::recordOutcome,
        )
    }
}
