package com.example.vault

import android.content.Context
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.intl.Locale
import com.example.vault.android.data.db.VaultItem
import com.example.vault.android.data.db.VaultPhoto
import com.example.vault.android.data.media.StagedPhoto
import com.example.vault.android.data.repo.Contributor
import com.example.vault.android.data.repo.VaultRepository
import com.example.vault.android.media.OwnerPhotos
import com.example.vault.android.ui.copy.VaultCopy
import com.example.vault.android.ui.model.AddOutcome
import com.example.vault.android.ui.model.NewItem
import com.example.vault.android.ui.model.OccurredOn
import com.example.vault.android.ui.model.PendingReveal
import com.example.vault.android.ui.model.PersonRow
import com.example.vault.android.ui.model.PhotoRef
import com.example.vault.android.ui.model.ReaderCard
import com.example.vault.android.ui.model.ReaderThread
import com.example.vault.android.ui.model.VaultActions
import com.example.vault.android.ui.model.VaultContent
import com.example.vault.android.ui.model.Voices
import com.example.vault.android.ui.reveal.RevealMessage
import com.example.vault.android.ui.reveal.RevealPayload
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.Consent
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.ItemBody
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.MediaId
import com.example.vault.shared.model.MediaRef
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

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
    private val photos: PickedPhotos?,
    private val vaultId: VaultId?,
    private val ownerPersonId: PersonId?,
    private val bodyLang: LanguageTag,
    private val scope: CoroutineScope,
    private val clock: Clock = systemClock(),
    private val uuids: UuidGenerator = systemUuidGenerator(),
    /** Collection and person rows, for the reveal. Null when there is no vault open. */
    private val reveals: RevealSource? = null,
    /** Which collections this device has already ceremonied. */
    private val revealLedger: RevealLedger = InMemoryRevealLedger(),
) {

    /**
     * Whether the local database has been read yet, as three values rather than two.
     *
     * `TECH.md` C1 makes the **local** database the read source of truth, and a cold start reaches
     * the first frame long before that database is open: `AppSession.start` reads the session file,
     * `AppBootstrap.openVault` loads SQLCipher's native library and unseals a Keystore key, and
     * until all of that lands `rememberAppVaultHost` holds a host with a null repository. A plain
     * boolean cannot tell that apart from a vault that is genuinely empty, so for a second or three
     * every cold start of a populated vault told a returning owner "There is nothing here yet" —
     * measured on a device at 1.0s to 3.5s, offline and online alike.
     *
     * [UNKNOWN] is therefore a state with a name, and it is the **default**. It ends at the first
     * emission of `repo.hasContent`, which is a Flow over an indexed local query and never waits
     * for a network. Nothing may render the empty state from it: "I have not looked yet" and
     * "I looked and there is nothing" are different facts, and only one of them is a thing to say
     * to somebody who has been collecting messages for a year.
     */
    var load: VaultLoad by mutableStateOf(VaultLoad.UNKNOWN)
        private set

    /**
     * What went wrong with the last "Keep this", if anything, in a form a screen can say out loud.
     *
     * **This is a channel that has to exist.** `add` used to reduce a failed photo to
     * `runCatching {}.onFailure { Log.e(...) }` and write the item regardless, on the grounds that
     * `VaultContent` had nowhere to put the news. For an item whose photograph *was* the content
     * that is total loss reported as success — measured at three saves in four on a device — and no
     * amount of care further down can make a silent write honest. So the fact is published here,
     * `add` refuses to write an item the failure has emptied, and [acknowledge] clears it.
     *
     * The screens read it through [addOutcome], which carries the same fact together with the
     * one that matters more: whether the row landed at all.
     */
    var addFailure: AddFailure? by mutableStateOf(null)
        private set

    /**
     * The last "Keep this", from the tap to the commit.
     *
     * Published synchronously as [AddOutcome.Keeping] inside [add], before anything suspends, so
     * the composer that called it sees the button held on its very next frame; then
     * [AddOutcome.Kept] or [AddOutcome.NotKept] when the transaction has actually finished. The
     * composer drops its draft **only** on `Kept`. It used to drop it on the tap.
     */
    var addOutcome: AddOutcome? by mutableStateOf(null)
        private set

    /** The owner has been told. */
    fun acknowledge() {
        addFailure = null
    }

    /** The screens have acted on [addOutcome]. */
    fun acknowledgeAdd() {
        addOutcome = null
    }

    private var contributors by mutableStateOf<List<Contributor>>(emptyList())
    private var archivedAuthors by mutableStateOf<Set<String>>(emptySet())
    private var thread by mutableStateOf<ReaderThread?>(null)
    private var picked by mutableStateOf<PhotoRef?>(null)

    /**
     * A reveal this device has not yet ceremonied, assembled from synced rows.
     *
     * Set by [detectReveal] the first time readable items from a collection arrive whose
     * `revealed_at` has fired and whose id is not in the [revealLedger]. Cleared by [revealDone].
     */
    var pendingReveal: PendingReveal? by mutableStateOf(null)
        private set

    /**
     * The bytes behind [picked], already compressed and already in the staging area.
     *
     * Held beside the [PhotoRef] rather than on it because [PhotoRef] is the screens' type and a
     * file path is not theirs to hold. The pair is kept in step: every write to one writes the
     * other, and [add] only keeps a staged photo whose id matches the one the composer handed
     * back, so a photo removed in the composer is never attached to the item anyway.
     */
    private var staged by mutableStateOf<StagedPhoto?>(null)

    /**
     * What the owner has just changed, before the query it changes has come back around.
     *
     * Not a cache: the flows below are still the source of truth. This map exists because
     * `hidden` has no read path — `selectByAuthor` and `selectArchived` are both filtered — so a
     * person the owner has just hidden would otherwise show as unchanged until the next sync.
     *
     * **There is deliberately no twin for the unprompted switch.** There used to be, and it was
     * the bug: `surfaceable_unprompted_default` was never written, so the only record of the
     * owner's choice was this map, and the switch read ON again after every process death while
     * the items underneath stayed off. That switch now reads the relationship row, which is
     * written (`setPersonSurfaceable`), so a map in front of it could only ever hide a write that
     * failed.
     */
    private val placements = mutableStateMapOf<String, Visibility>()

    /** What the screens render. Recomposes when any of the state above moves. */
    val content: VaultContent
        get() = VaultContent(
            // All three values, handed across whole. This used to flatten to a `hasAnything`
            // boolean right here, and that was the second half of the cold-start bug: [load] was
            // three-valued and correct, and then the one line that put it in front of a screen
            // collapsed UNKNOWN and EMPTY into the same `false` — so `VaultScreens.Home` rendered
            // "There is nothing here yet." for the length of every cold start of a populated
            // vault. `VaultContent.hasAnything` still exists and still answers "is there
            // something to read", but it is now DERIVED from this field rather than passed
            // instead of it, so the distinction cannot be dropped on the way to a screen again.
            load = load,
            voices = Voices(contributors.size),
            thread = thread,
            people = contributors.map { it.toRow() },
            // Deliberately left empty: `ui.vaultScreens` resolves the device's own
            // `safety.CrisisBinding` when the host supplies none, which keeps the one screen with
            // a duty of care independent of whether this plumbing finished. Filling it here would
            // put a second copy of a helpline directory in the app.
            crisisResources = emptyList(),
            pickedPhoto = picked,
            add = addOutcome,
            reveal = pendingReveal,
        )

    /**
     * Collects the vault. Cancels with the composition; every query is local and indexed.
     *
     * Returns with [load] still [VaultLoad.UNKNOWN] when there is no repository, which is the
     * honest answer: no vault is open, so nothing has been read. That is the state a cold start
     * spends its first second or two in.
     *
     * Each collector is guarded on its own: a query that throws — a database closed under the
     * app, a disk that filled between two reads — takes that one stream down and nothing else.
     * Before the guard, the throw escaped the `LaunchedEffect` that runs this and took the
     * composition with it, which on a screen whose job is to still be there is the wrong trade.
     */
    suspend fun observe() {
        val repo = repository ?: return
        coroutineScope {
            // Whatever a composer killed by a process death left behind. Safe here and only here:
            // a staged blob is by definition one no row references, and this runs once when the
            // vault opens — never while a composer is on screen, because a composer cannot be on
            // screen before the vault it writes into is open.
            launch { runCatching { photos?.sweep() } }
            launch {
                guarded(repo.hasContent) {
                    load = if (it) VaultLoad.HAS_ITEMS else VaultLoad.EMPTY
                }
            }
            launch { guarded(repo.contributors) { contributors = it } }
            launch {
                guarded(repo.archived) { items ->
                    archivedAuthors = items.mapNotNull { it.authorPersonId?.value }.toSet()
                }
            }
            launch {
                guarded(repo.readingOrder) { ids ->
                    readable = ids
                    detectReveal()
                }
            }
        }
    }

    private suspend fun <T> guarded(flow: Flow<T>, onEach: suspend (T) -> Unit) {
        try {
            flow.collect { onEach(it) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (@Suppress("TooGenericExceptionCaught") _: Throwable) {
            runCatching { android.util.Log.w(LOG_TAG, "vault_read_failed") }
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
            // The person switch applies here too, and it has to be applied in this class: the
            // candidate projection carries `author_surfaceable_default` but does not filter on it,
            // because the filtering is `SurfacingEngine.isEligible`'s — and this path deliberately
            // does not go through the engine.
            //
            // **Why a prompted ask honours it.** The switch's own copy is *"their words only ever
            // appear because you opened them"*. Opening **them** is `readPerson`, reached from
            // their name; this is "serve me one", which is not opening them. So a silenced author
            // is out of the pool, and their words stay exactly as reachable as the sentence
            // promises: by going to that person on purpose.
            //
            // It also closes the hole the per-item fan-out leaves. Silencing somebody writes
            // per-item consent across the items they have sent *so far*, so without this a
            // screenshot of theirs imported afterwards — consent untouched at the column default —
            // would come straight back into this pool.
            val candidates = repo.surfacingCandidates(at).filter { it.relationshipSurfaceableDefault }
            val chosen = pickOne(candidates)
                // Nothing is marked surfaceable — every item's author asked not to be shown
                // unprompted, or this vault predates the flag. The owner still asked, so the
                // reader gets the most recent readable item rather than an empty card.
                //
                // **With the silenced people left out.** The per-item flag is the contributor's;
                // the person switch is the OWNER's, and falling back past it would serve exactly
                // the person they chose not to be shown — which on this screen, at this hour, is
                // the cruelty `IDEA.md` §6.2 is written about. `readableFromUnsilencedAuthors`
                // comes back empty only when every author is silenced, which is the one state
                // where an empty card is the honest answer.
                ?: repo.readableFromUnsilencedAuthors().firstOrNull()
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
     *
     * **No pixels are decoded here.** A card carries the path to its photograph, and the reader
     * decodes the one on screen and its neighbours at card width (`ui.support.PhotoDecoder`).
     * This used to decode every photograph of the person up front, at up to 2048px, ARGB — twenty
     * items was 150–250MB, which is what `lmkd` kills a budget phone's foreground app for. At the
     * 3am read, of the one person the owner most wanted to hear from.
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
    // The reveal
    // ---------------------------------------------------------------------------------------

    /** The readable ids as of the last emission, kept so [detectReveal] can run again after a done. */
    private var readable: List<ItemId> = emptyList()

    /** Items looked at and found not to be waiting on anything. Never re-read. */
    private val inspected = HashSet<String>()

    /** Collections offered in this process, so a done reveal is not re-offered before the ledger lands. */
    private val offered = HashSet<String>()

    /**
     * Synced items carrying a `revealed_at` this device has not yet ceremonied become a
     * [PendingReveal] — once per collection, ever, on this device.
     *
     * Two facts decide it, and both are already true of every id in [readable]: the organizer
     * approved the item and the clock has passed its `revealed_at` (`selectReadable` filters on
     * exactly those — `FEATURES.md` §4.6 puts moderation before the reveal, and this reads that
     * order rather than re-deciding it). What is added here is the third: the [revealLedger] says
     * this device has not shown the ceremony for the collection yet.
     *
     * An item whose collection row has not arrived is left uninspected rather than skipped: the
     * row comes on a later page, and an item marked "seen" before it did would be a ceremony that
     * never happens.
     */
    private suspend fun detectReveal() {
        val repo = repository ?: return
        val source = reveals ?: return
        if (pendingReveal != null) return

        val candidates = LinkedHashMap<String, MutableList<VaultItem>>()
        for (id in readable) {
            if (id.value in inspected) continue
            val item = repo.item(id).first() ?: continue
            val collectionId = item.collectionId?.value
            if (collectionId == null || item.revealedAt == null) {
                inspected += id.value
                continue
            }
            if (collectionId in offered || revealLedger.seen(collectionId)) {
                inspected += id.value
                continue
            }
            candidates.getOrPut(collectionId) { mutableListOf() } += item
        }

        for ((collectionId, items) in candidates) {
            val collection = source.collection(collectionId) ?: continue
            val payload = payloadFor(collection, items, source)
            items.forEach { inspected += it.id.value }
            offered += collectionId
            pendingReveal = PendingReveal(collectionId = collectionId, payload = payload)
            return
        }
    }

    /** The reader broke the seal. The ceremony has happened; it will not be offered again. */
    fun revealOpened(collectionId: String) {
        offered += collectionId
        revealLedger.markSeen(collectionId)
    }

    /** The reader left the ceremony. The invitation is spent, and the next one may be found. */
    fun revealDone(collectionId: String) {
        offered += collectionId
        revealLedger.markSeen(collectionId)
        if (pendingReveal?.collectionId == collectionId) pendingReveal = null
        scope.launch { detectReveal() }
    }

    private suspend fun payloadFor(
        collection: RevealCollection,
        items: List<VaultItem>,
        source: RevealSource,
    ): RevealPayload {
        val recipient = source.personName(collection.recipientPersonId)
            ?: ownerPersonId?.let { source.personName(it) }
            .orEmpty()

        // Who wrote, in words. A name per author; an author with no name is still one person.
        val authors = LinkedHashMap<String, String?>()
        items.forEach { item ->
            val key = item.authorPersonId?.value ?: "anonymous:${item.id.value}"
            authors.putIfAbsent(key, item.authorDisplayName)
        }
        val named = authors.values.filterNotNull().distinct().take(NAMED_CONTRIBUTORS)
        val others = (authors.size - named.size).coerceAtLeast(0)

        val messages = items.map { item ->
            RevealMessage(
                itemId = item.id,
                whatHappened = item.whatHappened.orEmpty(),
                whyItMattered = item.whyItMattered.orEmpty(),
                bodyLang = item.bodyLang,
                authorName = item.authorDisplayName,
                dateLabel = item.eventDate?.let {
                    VaultCopy.occurredLabel(OccurredOn(it, item.eventDatePrecision))
                },
                photo = repository?.photos(item.id)?.first()?.firstOrNull()?.let { photoRef(it) },
            )
        }

        return RevealPayload(
            recipientName = recipient,
            occasion = collection.occasion,
            occasionDateLabel = occasionLabel(collection.revealLocalDate),
            namedContributors = named,
            otherContributors = others,
            messages = messages,
            alreadyOpened = false,
        )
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
     *
     * ### Three things are kept here, not one
     *
     * The words, **the photo**, and **the name**. Each of the latter two used to be accepted by
     * the composer and then dropped on the floor at exactly this line — the composer previewed a
     * photo, called it "kept", and wrote `media = emptyList()`; it asked "Who wrote it" under the
     * promise *"The vault keeps that difference"* and then stored a null author. Written, "kept",
     * silently lost, twice over, on the empty state's first and most important card.
     *
     * The order is deliberate. `OwnerPhotos.keep` promotes the staged blob and writes
     * `media_object` + `item_media` first, so the [MediaRef] it returns can ride on the [Item] and
     * therefore into the outbox create; `addOwnItem` re-upserts the same link and refreshes the
     * cover, and both statements are idempotent (see `MediaIngest.attach`). The item id is minted
     * here rather than in [newItem] for the same reason: the media rows need it before the item
     * row exists, and `item_media` carries no foreign key that would object.
     *
     * ### The staged blob changes hands here, before anything suspends
     *
     * This is the fix for a race that destroyed three photographs out of four on a real device.
     * The composer's teardown calls [clearPickedPhoto] — synchronously, in the same frame as the
     * tap on "Keep this" — and that used to delete the staged blob while *this* coroutine was
     * suspended inside `MediaBlobStore.promote`, between `from.exists()` and `renameTo`. The
     * promotion then threw `could not promote staged media`, the failure was swallowed into a log
     * line, and the item was written anyway: for a photograph with no words that is a card with
     * nothing in it and an owner told "Three people have written for you".
     *
     * So the three lines that clear the composer's photo are deliberately **outside** the launch:
     * `add` takes the staged photo out of [staged] the moment it is called, a [clearPickedPhoto]
     * arriving one line later finds nothing to drop, and there is no longer a window in which two
     * owners of the same bytes exist.
     *
     * ### The composer waits for this
     *
     * [addOutcome] is `Keeping` from the first line of this method and becomes `Kept` or
     * `NotKept` on the last line of the coroutine. The composer keeps its draft on screen until it
     * sees `Kept`, and the draft is the only copy of the words until then — for "something someone
     * sent you", possibly the only copy anywhere.
     *
     * ### A failure to keep the photo is not swallowed
     *
     * If the photo cannot be kept and it was the whole item, **nothing is written at all** and
     * [addFailure] says so. An empty card is not a lesser version of the item: it is the loss,
     * rendered as though it had succeeded. When there are words as well they are kept — they are
     * worth keeping on their own — and [addFailure] still reports that the picture did not make it.
     *
     * The write itself is guarded the same way. `addOwnItem` is a SQLCipher transaction and can
     * throw; unguarded on a shared scope that throw is worse than the lost item, because it
     * cancels the scope every later action on this host would have run on. See
     * [AddFailure.NOT_WRITTEN] and [VaultWriteScope].
     */
    fun add(item: NewItem) {
        val repo = repository
        val vault = vaultId
        if (repo == null || vault == null) {
            // No vault is open. Nothing can be written, and the composer must be told rather
            // than left holding a draft it believes is on its way.
            addOutcome = AddOutcome.NotKept(item.kind, AddFailure.NOT_WRITTEN)
            publish(AddFailure.NOT_WRITTEN)
            return
        }
        val keeper = photos

        // The photo the composer is actually holding, not merely the last one picked. They differ
        // when the owner tapped "Remove this photo" and then kept the words.
        val holding = staged
        val keeping = holding?.takeIf { it.mediaId == item.photo?.mediaId }
        // Ownership transfers here — see the KDoc. Nothing between this line and the end of the
        // coroutine below may delete these bytes except the coroutine itself.
        staged = null
        picked = null
        addFailure = null
        addOutcome = AddOutcome.Keeping(item.kind)

        scope.launch {
            // Anything staged that this item did not take is bytes nothing references.
            if (keeping == null && holding != null) runCatching { keeper?.forget(holding) }

            val itemId = ItemId(uuids.newUuid())
            val media = if (keeping == null || keeper == null) {
                emptyList()
            } else {
                // A throw here is a full disk or a broken database — `MediaIngest.attach` already
                // undoes its own half and rethrows. Cancellation is deliberately NOT caught: it
                // means this coroutine is being torn down, and treating that as "the photo could
                // not be kept" would go on to write the item without it.
                try {
                    listOf(keeper.keep(vault, itemId, keeping))
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
                    emptyList()
                }
            }

            val keptPhoto = media.isNotEmpty()
            val lostPhoto = keeping != null && !keptPhoto
            val hasWords = item.body?.isEmpty == false

            if (!hasWords && !keptPhoto) {
                // Nothing to write. An item with no words and no photograph renders as an empty
                // card carrying one attribution line, which is what the owner saw when the race
                // above ate the picture. The vault does not keep those, and the composer is told
                // which of the two reasons it was.
                val why = if (lostPhoto) AddFailure.NOTHING_KEPT_PHOTO_LOST else AddFailure.NOTHING_KEPT_EMPTY
                publish(why)
                addOutcome = AddOutcome.NotKept(item.kind, why)
                return@launch
            }
            // Said before the row lands, so nothing can claim the photo was kept.
            if (lostPhoto) publish(AddFailure.PHOTO_NOT_KEPT)

            // Neither half of the write is allowed to escape. Both are SQLCipher transactions —
            // a full disk or a damaged vault file throws — and an escaping throw is worse than the
            // lost item: it reaches the scope every one of this host's actions runs on, and until
            // this guard existed it took the composition down with it. A failed write is a lost
            // item and is reported as one.
            try {
                // The name the owner typed becomes a person, because that is where a name can be
                // read back from — see `VaultRepository.localContributorNamed`. Only for words
                // that are not the owner's own: `NewItem.attributedTo` is only ever set for a
                // saved message, and an owner-authored item is already attributed to
                // `ownerPersonId`.
                val author = if (item.authoredByOwner) {
                    ownerPersonId
                } else {
                    item.attributedTo?.let { repo.localContributorNamed(it) }
                }
                repo.addOwnItem(newItem(item, vault, itemId, media, author))
                // Only now. The row is committed, the outbox entry is beside it, and the draft is
                // no longer the only copy.
                addOutcome = AddOutcome.Kept(item.kind, photoLost = lostPhoto)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
                publish(AddFailure.NOT_WRITTEN)
                addOutcome = AddOutcome.NotKept(item.kind, AddFailure.NOT_WRITTEN)
            }
        }
    }

    /**
     * The owner removed the photo, or closed the composer. The staged bytes go with it.
     *
     * Safe to call at any point, including immediately after [add]: `add` has by then already
     * taken the staged photo, so there is nothing here to drop and the bytes it is promoting
     * cannot be pulled out from under it. See [add]'s KDoc for the failure that rule exists for.
     */
    fun clearPickedPhoto() {
        val dropped = staged
        staged = null
        picked = null
        if (dropped != null) scope.launch { runCatching { photos?.forget(dropped) } }
    }

    /**
     * The owner picked an image. It is compressed, staged on disk, and shown.
     *
     * **The bytes no longer stop here.** `OwnerPhotos.pick` re-encodes to WebP off the main thread
     * — which drops every scrap of EXIF, GPS included — and writes the result into the staging
     * area, so what the composer previews is byte for byte what [add] will store. Staged rather
     * than stored because the item does not exist yet and may never: a `media_object` row for an
     * item that was never written is a row nothing can reach.
     *
     * Null from `pick` means the image could not be decoded or could not be brought under the
     * server's ceiling — a corrupt file, a format with no decoder, a lapsed URI grant. The photo is
     * then **not shown**, which is the honest rendering of "this was not added": the previous
     * behaviour built a [PhotoRef] with a null bitmap, which the composer draws as the warm
     * placeholder and which reads as a photo that is loading and will arrive.
     */
    fun photoPicked(uri: Uri?) {
        if (uri == null) return
        val photos = photos ?: return
        scope.launch {
            adoptStaged(runCatching { photos.pick(MediaId(uuids.newUuid()), uri) }.getOrNull())
        }
    }

    /**
     * Hold [next] as the composer's photo, dropping whatever it was holding before.
     *
     * Split out of [photoPicked] so the composer's half of this class can be exercised on a plain
     * JVM: everything above it is `android.net.Uri` and `android.graphics`, and everything below it
     * — the ownership rules that lost three photographs in four — is ordinary Kotlin. See
     * `AppVaultHostPhotoTest`.
     *
     * The preview is drawn from the staged file by path, at the composer's width, the same way
     * the reader draws a card: no bitmap is decoded here.
     */
    internal suspend fun adoptStaged(next: StagedPhoto?) {
        val previous = staged
        // Replaced or refused: either way the bytes behind the old preview are unreferenced.
        if (previous != null && previous !== next) runCatching { photos?.forget(previous) }
        staged = next
        if (next == null) {
            picked = null
            return
        }
        picked = PhotoRef(
            mediaId = next.mediaId,
            aspectRatio = next.aspectRatio,
            bitmap = null,
            description = PHOTO_DESCRIPTION,
            localPath = next.path,
        )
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

    /**
     * The bereavement and estrangement control, per person.
     *
     * **The person switch is a ceiling**: `Relationship.surfaceable_unprompted_default`. Per-item
     * `Consent.surfaceable_unprompted` is a further restriction *beneath* it, never above — a
     * per-item `true` cannot lift a ceiling that is down, and a ceiling that is up does not lift a
     * per-item `false`. `SurfacingEngine.isEligible` holds both as `&&`-ed gates, so that is
     * structural rather than a convention.
     *
     * The whole write is `VaultRepository.setPersonSurfaceable`, in one transaction, because the
     * relationship row and the items have to move together: the relationship row is the only place
     * the decision applies to what that person sends **later**, and the per-item rows are what the
     * reader and the widget actually read. This used to be a fan-out over today's items plus an
     * in-memory map, which meant the choice did not reach anything imported afterwards and the
     * switch read ON again after every process death.
     *
     * No local map any more. The switch renders off the relationship row, which is the only thing
     * that survives the process — a control whose displayed state can outlive its stored state is
     * the defect, not the latency.
     */
    fun setPersonSurfaceable(personId: PersonId, value: Boolean) {
        val repo = repository ?: return
        scope.launch { repo.setPersonSurfaceable(personId, value) }
    }

    /**
     * Block a contributor, and take their words out of the vault (`FEATURES.md` §4.6, Stage 1).
     *
     * The only irreversible thing the owner can ask for, and until now the only safety control
     * with a schema, an RPC and a push path that **no screen could reach**. The screen confirms
     * before calling this; everything about what it actually does is on
     * `VaultRepository.blockPerson`.
     */
    fun blockPerson(personId: PersonId) {
        val repo = repository ?: return
        scope.launch { repo.blockPerson(personId) }
    }

    // ---------------------------------------------------------------------------------------

    /**
     * Publish a failure, and record that it happened.
     *
     * The log line is an enum name and nothing else — `ExportLog`'s discipline, and `TECH.md` §6's
     * rule that no free text and no exception message may reach a log, because either can carry a
     * file path, a media id or a fragment of what the owner wrote. `runCatching` because
     * `android.util.Log` is a throwing stub on the JVM and this class is unit-tested there.
     */
    private fun publish(failure: AddFailure) {
        addFailure = failure
        runCatching { android.util.Log.w(LOG_TAG, failure.name.lowercase()) }
    }

    private fun Contributor.toRow(): PersonRow = PersonRow(
        personId = id,
        displayName = displayName,
        // `selectContributors` reads `relationship.kind`, but `Contributor` does not carry it
        // across. Everyone in that query is a contributor by definition of the query, and no
        // screen reads this field today, so it is stated rather than guessed at.
        kind = RelationshipKind.CONTRIBUTOR,
        state = state,
        surfaceableUnprompted = surfaceableUnpromptedDefault,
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
            // Carried so the reader's GROUND can route to this author's controls. Never rendered,
            // and never on the card itself — see `ReaderScreen`.
            authorPersonId = item.authorPersonId,
            occurredOn = item.eventDate?.let { OccurredOn(it, item.eventDatePrecision) },
            photo = photo?.let { photoRef(it) },
        )
    }

    /**
     * A photograph as a reference: its shape now, its pixels when a frame asks.
     *
     * The ratio comes from the stored dimensions so the frame reserves the right box before a
     * byte is read. A row with no dimensions falls back to the widest frame the reader allows;
     * the bitmap, once decoded, is fitted rather than cropped, so a wrong guess costs some
     * placeholder, never a face.
     */
    private fun photoRef(photo: VaultPhoto): PhotoRef {
        val ratio = photo.widthPx?.toFloat()?.div(photo.heightPx?.takeIf { it > 0 } ?: 1)
        return PhotoRef(
            mediaId = photo.id,
            aspectRatio = ratio ?: 1f,
            bitmap = null,
            description = PHOTO_DESCRIPTION,
            localPath = photo.localPath,
        )
    }

    private fun newItem(
        draft: NewItem,
        vault: VaultId,
        id: ItemId,
        media: List<MediaRef>,
        author: PersonId?,
    ): Item {
        val at = clock.now()
        return Item(
            id = id,
            vaultId = vault,
            type = draft.type,
            // Resolved by the caller. For a saved message this is the person minted from the name
            // the owner typed — `FEATURES.md` §3's accountless contributor, not a smuggled string
            // in the body and not a null that throws the name away.
            authorPersonId = author,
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
            media = media,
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

        /** The app's one log tag, as `ExportLog` uses it. Never carries free text. */
        const val LOG_TAG = "vault"

        /** `RevealCopy.sealedLine` names up to three; the rest are a word. */
        const val NAMED_CONTRIBUTORS = 3

        /** "14 March" — the day and the month, in the reader's language. Never a year. */
        fun occasionLabel(isoDate: String): String? = runCatching {
            LocalDate.parse(isoDate).format(DateTimeFormatter.ofPattern("d MMMM"))
        }.getOrNull()
    }
}

/**
 * Why a "Keep this" did not do what it said.
 *
 * Three values because the difference between them is the difference between an apology and a
 * disaster. [PHOTO_NOT_KEPT] means the words are safe; the other two mean nothing at all was
 * written, which is the honest outcome when the photograph *was* the item — better than the empty
 * card that used to be written in its place, but only if somebody says so.
 */
enum class AddFailure {
    /** The words are in the vault. The photograph is not, and can be picked again. */
    PHOTO_NOT_KEPT,

    /** The photograph was the whole item and could not be kept, so nothing was written. */
    NOTHING_KEPT_PHOTO_LOST,

    /** There were no words and no photograph. Nothing was written. */
    NOTHING_KEPT_EMPTY,

    /**
     * There was something to keep and the database would not take it.
     *
     * A full disk or a damaged vault file. Distinct from the two above because nothing the owner
     * did caused it and picking the photo again will not help — but it is still an item they were
     * told was kept and which is not there, so it may not be silent.
     */
    NOT_WRITTEN,
}

/**
 * The owner's photo, from the picker to the vault, as [AppVaultHost] uses it.
 *
 * `media.OwnerPhotos` is the implementation and [OwnerPickedPhotos] adapts it. The interface exists
 * for one reason: every call on it is ordinary Kotlin over a file and two rows, but `OwnerPhotos`
 * itself needs a `Context` and an `android.graphics` decoder, so the host's ownership rules — the
 * ones that decided whether three photographs in four survived — were unreachable from a JVM test.
 * They are reachable now, and `AppVaultHostPhotoTest` holds them.
 */
interface PickedPhotos {

    /** Compress, strip EXIF, and put the bytes in the staging area. Null when it cannot be read. */
    suspend fun pick(mediaId: MediaId, uri: Uri): StagedPhoto?

    /** Promote the staged blob and write its rows. Throws if the photo cannot be kept. */
    suspend fun keep(vaultId: VaultId, itemId: ItemId, staged: StagedPhoto): MediaRef

    /** Replaced, removed, or the composer was closed. */
    suspend fun forget(staged: StagedPhoto)

    /** Drops whatever a composer killed by a process death left behind. */
    suspend fun sweep()
}

/** [OwnerPhotos] as the host wants it. Nothing here decides anything; see [PickedPhotos]. */
internal class OwnerPickedPhotos(private val photos: OwnerPhotos) : PickedPhotos {

    override suspend fun pick(mediaId: MediaId, uri: Uri): StagedPhoto? = photos.pick(mediaId, uri)

    override suspend fun keep(vaultId: VaultId, itemId: ItemId, staged: StagedPhoto): MediaRef =
        photos.keep(vaultId, itemId, staged)

    override suspend fun forget(staged: StagedPhoto) {
        photos.forget(staged)
    }

    override suspend fun sweep() {
        photos.sweep()
    }
}

// ── The reveal's two seams ───────────────────────────────────────────────────────────────────

/** The collection row, as the ceremony needs it. */
data class RevealCollection(
    val id: String,
    val occasion: String,
    val recipientPersonId: PersonId,
    /** ISO `yyyy-MM-dd`, the day the reveal was meant for. */
    val revealLocalDate: String,
)

/**
 * The rows the reveal reads that `VaultRepository` does not expose: the collection and the
 * recipient's name. Suspending, because the implementation is a database read.
 */
interface RevealSource {
    suspend fun collection(id: String): RevealCollection?
    suspend fun personName(id: PersonId): String?
}

/** [RevealSource] over the open vault. */
internal class DbRevealSource(private val db: VaultDatabase) : RevealSource {

    override suspend fun collection(id: String): RevealCollection? = withContext(Dispatchers.IO) {
        db.collectionQueries.selectCollection(id).executeAsOneOrNull()?.let { row ->
            RevealCollection(
                id = row.id,
                occasion = row.occasion,
                recipientPersonId = PersonId(row.recipient_person_id),
                revealLocalDate = row.reveal_local_date,
            )
        }
    }

    override suspend fun personName(id: PersonId): String? = withContext(Dispatchers.IO) {
        db.partyQueries.selectPerson(id.value).executeAsOneOrNull()?.display_name
    }
}

/**
 * Which collections this device has shown the ceremony for.
 *
 * Per device and per collection, persisted: the ceremony happens once (`ceremony.json`'s
 * `occasions.revisit`), and "once" has to survive a process death between the seal breaking and
 * the stack settling. Marked the moment the seal breaks, not when the stack settles — a reader
 * who is interrupted mid-ceremony has still had it.
 */
interface RevealLedger {
    fun seen(collectionId: String): Boolean
    fun markSeen(collectionId: String)
}

/** The ledger on a device: a string set in its own preferences file. Ids only, never content. */
class PrefsRevealLedger(context: Context) : RevealLedger {

    private val app = context.applicationContext

    // Lazy, because this object is made in the first composition and `getSharedPreferences` is a
    // synchronous disk read on first touch (`TECH.md` C1). The first read happens from the
    // detection, after the vault is open and long after the first frame.
    private val prefs by lazy { app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    override fun seen(collectionId: String): Boolean =
        prefs.getStringSet(KEY_SEEN, emptySet())?.contains(collectionId) == true

    override fun markSeen(collectionId: String) {
        val current = prefs.getStringSet(KEY_SEEN, emptySet()).orEmpty()
        if (collectionId in current) return
        prefs.edit().putStringSet(KEY_SEEN, current + collectionId).commit()
    }

    companion object {
        const val PREFS_NAME: String = "vault.reveal"
        private const val KEY_SEEN = "seen"
    }
}

/** The ledger with no disk behind it: a host with no vault, and every JVM test. */
class InMemoryRevealLedger : RevealLedger {
    private val seen = HashSet<String>()
    override fun seen(collectionId: String): Boolean = collectionId in seen
    override fun markSeen(collectionId: String) {
        seen += collectionId
    }
}

/**
 * Whether the vault has been read yet, and what was found. See [AppVaultHost.load].
 *
 * Three values because two are a lie: the boolean this replaced could not distinguish an unopened
 * SQLCipher database from an empty one, and so told a returning owner their vault was gone for the
 * length of every cold start.
 */
enum class VaultLoad {
    /**
     * The local database has not answered yet — it may not even be open.
     *
     * **Never the empty state.** `DESIGN.md` §8's empty state is a seeding flow addressed to
     * somebody who has nothing, and showing it here is a sentence about the owner's vault that
     * nothing has checked. The quiet ground, or the splash held via
     * `SplashScreen.setKeepOnScreenCondition`, are the two honest renderings.
     */
    UNKNOWN,

    /** The database answered: there is nothing readable. Now the empty state is the truth. */
    EMPTY,

    /** The database answered: there is something to read. */
    HAS_ITEMS,
}

/**
 * The host for this composition, rebuilt when the vault behind it opens.
 *
 * Before that it holds a null repository: every read is empty and every write is a no-op. That is
 * **not** the empty state — it is [VaultLoad.UNKNOWN], and the difference is the whole of the
 * fix described on [AppVaultHost.load]. A device that has genuinely never held anything reaches
 * [VaultLoad.EMPTY] a moment later, by having been asked.
 */
@Composable
fun rememberAppVaultHost(session: AppSession): AppVaultHost {
    val context = LocalContext.current
    val graph = session.vault
    val identity = session.identity
    // `androidx.compose.ui.text.intl.Locale.current`, not `java.util.Locale.getDefault()`. The
    // latter is read once and never again: a device whose language changes under a live process
    // keeps stamping `body_lang` with the old tag, and `TECH.md` §3.1 makes i18n a day-one
    // property rather than a retrofit. This one is a composition local, so the host is rebuilt.
    val language = LanguageTag(Locale.current.toLanguageTag())

    val ledger = remember(context) { PrefsRevealLedger(context) }

    val host = remember(graph, identity) {
        AppVaultHost(
            repository = graph?.repository,
            photos = graph?.ownerPhotos?.let(::OwnerPickedPhotos),
            vaultId = graph?.vault,
            ownerPersonId = identity?.personId,
            bodyLang = language,
            scope = VaultWriteScope.scope,
            reveals = graph?.database?.let(::DbRevealSource),
            revealLedger = ledger,
        )
    }

    LaunchedEffect(host) { host.observe() }
    return host
}

/**
 * The scope the owner's writes run on. The **process's**, not the composition's.
 *
 * `rememberCoroutineScope()` was the obvious choice and it is the wrong one, for the same reason
 * the composer's teardown was: it makes a write's survival depend on a screen. That scope is
 * cancelled the moment the composition leaves — a rotation, a font-scale or theme change, the
 * Activity being finished by a swipe out of Recents — and `add` suspends across a SQLCipher
 * transaction and, when there is a photograph, a file promotion before it. A "Keep this" followed
 * inside that window by any of those events left the coroutine cancelled halfway: no row, no
 * outbox entry, no error, and the composer already dismissed saying it had been kept. That is the
 * same failure this whole class was rewritten for, arriving through a different door.
 *
 * `TECH.md` C3 makes durability the product promise, so a write that has been started finishes
 * against the local database regardless of what happens to the screen that asked for it. It is
 * cheap to promise: every write here is a local transaction plus a rename, measured in
 * milliseconds, and nothing on this scope waits for a network.
 *
 * [SupervisorJob] because the failure of one owner action may not cancel the next. `Main.immediate`
 * because the host's state is Compose snapshot state that the screens read on the main thread, and
 * because it keeps the ordering the composer relies on — everything before the first suspension
 * point in `add` runs inside the call itself, which is what takes the staged photo out of reach of
 * the teardown that follows one line later.
 */
private object VaultWriteScope {
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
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
    val contract = ActivityResultContracts.PickVisualMedia()
    val picker = rememberLauncherForActivityResult(contract) { uri ->
        host.photoPicked(uri)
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
            onBlockPerson = host::blockPerson,
            // Dialling is `safety.CrisisBinding`'s, wired by `ui.vaultScreens` whenever the host
            // supplies no resources of its own — which it does not, on purpose.
            onCrisisResource = {},
            onSurfacingOutcome = host::recordOutcome,
            onAcknowledgeAdd = host::acknowledgeAdd,
            onRevealOpened = host::revealOpened,
            onRevealDone = host::revealDone,
        )
    }
}
