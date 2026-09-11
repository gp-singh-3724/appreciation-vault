package com.example.vault.android.data.repo

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import com.example.vault.android.data.LocalOnly
import com.example.vault.android.data.db.VaultItem
import com.example.vault.android.data.db.VaultPhoto
import com.example.vault.android.data.db.exportItemOf
import com.example.vault.android.data.db.toCandidate
import com.example.vault.android.data.db.toVaultItem
import com.example.vault.android.data.db.toVaultPhoto
import com.example.vault.android.data.db.vaultItemOf
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.android.data.outbox.itemSurfaceableDelta
import com.example.vault.android.data.outbox.itemVisibilityDelta
import com.example.vault.android.data.outbox.relationshipStateDelta
import com.example.vault.android.data.outbox.relationshipSurfaceableDelta
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.BlackoutDate
import com.example.vault.shared.model.ClientEventId
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.QuietHours
import com.example.vault.shared.model.RelationshipKind
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.SurfacingChannel
import com.example.vault.shared.model.SurfacingEvent
import com.example.vault.shared.model.SurfacingFilter
import com.example.vault.shared.model.SurfacingOutcome
import com.example.vault.shared.model.SurfacingPrefs
import com.example.vault.shared.model.SurfacingRule
import com.example.vault.shared.model.SurfacingRuleId
import com.example.vault.shared.model.SurfacingWeight
import com.example.vault.shared.model.TimeOfDay
import com.example.vault.shared.model.TimeZoneId
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.TombstoneReason
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.sync.ServerStamp
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.UuidGenerator
import com.example.vault.shared.surfacing.SurfacingCandidate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The vault, as the screens see it.
 *
 * ### The local database is the read source of truth
 *
 * `TECH.md` C1: someone is low at 3am on a bad connection, and a spinner at that moment is total
 * product failure. **Nothing on this class suspends on the network.** Every read is a Flow over an
 * indexed local query and every write lands locally first, in the same transaction as the outbox
 * row that will eventually carry it up. Sync is a background optimisation that this class does not
 * wait for and has no reference to.
 *
 * ### What is not on this class
 *
 * - **No raw query escapes.** The screens get `VaultItem`, `VaultPhoto` and `Contributor`; the
 *   SQLDelight types stay behind this boundary, so a UI change cannot quietly widen a filter.
 * - **No counts.** `DESIGN.md` §13: a number turns love into a score. [pendingChanges] is a
 *   boolean, [contributors] is a list of people the per-person screen actually renders, and there
 *   is no "how many messages" accessor anywhere. `VaultItem.mediaCount` is a layout input for the
 *   photo grid and is never a numeral on screen.
 * - **No list of message bodies for the reader.** [readingOrder] hands out ids and [item] resolves
 *   one at a time, so a scrolling wall of praise is not a shape this API can produce
 *   (`DESIGN.md` §13, "no feed").
 */
class VaultRepository(
    private val db: VaultDatabase,
    private val vaultId: VaultId,
    private val outbox: OutboxStore,
    private val clock: Clock,
    private val uuids: UuidGenerator,
    private val io: CoroutineDispatcher,
    private val json: Json = Json { encodeDefaults = true; ignoreUnknownKeys = true },
) {

    /**
     * The instant every reveal predicate is evaluated against.
     *
     * A reveal fires by the *clock*, not by a sync, so a query bound to a `now` captured at
     * subscription time would keep a birthday message hidden until something else happened to
     * invalidate the query. The worker pulses this after every sync and the app pulses it on
     * resume; both are cheap because the underlying query is indexed.
     *
     * Because this is a *captured* instant rather than a live clock read, it is not enough on its
     * own: a row this repository writes is stamped `revealed_at` from the clock as it reads at
     * write time, which is by construction later than the instant the readable queries are still
     * bound to. Every local write that stamps a reveal therefore has to move this itself — see
     * [advanceNowTo] and its one call site in [addOwnItem]. Table-change notifications from
     * SQLDelight re-run the query but cannot fix the *bound value*, which is why the row would
     * otherwise stay invisible however many times the query re-ran.
     */
    private val now = MutableStateFlow(clock.now())

    /** Re-evaluate every reveal predicate against the clock as it reads right now. */
    fun refreshNow() {
        advanceNowTo(clock.now())
    }

    /**
     * Move the reveal instant to [instant] unless it is already at or past it.
     *
     * Forward only. A wall clock that is corrected backwards — NTP, a manual change, a timezone
     * database update — must not un-reveal a message the owner has already been shown, and
     * callers pass an instant they have read from [clock], so this can only ever bring a reveal
     * that has genuinely fired into view and never fire one early.
     */
    private fun advanceNowTo(instant: Timestamp) {
        now.update { current -> if (instant.epochMillis > current.epochMillis) instant else current }
    }

    // -----------------------------------------------------------------------------------------
    // The vault itself
    // -----------------------------------------------------------------------------------------

    /**
     * Surfacing preferences, as the vault row has them.
     *
     * Absent until the first sync page delivers the vault row, and absent means
     * `unpromptedEnabled = false`: nothing surfaces unprompted while the owner's actual preference
     * is unknown, which is the only safe direction for that flag to fail in.
     */
    val surfacingPrefs: Flow<SurfacingPrefs> =
        db.vaultQueries.selectVault(vaultId.value)
            .asFlow()
            .mapToOneOrNull(io)
            .map { row ->
                if (row == null) {
                    SurfacingPrefs(unpromptedEnabled = false)
                } else {
                    SurfacingPrefs(
                        unpromptedEnabled = row.prefs_unprompted_enabled,
                        includeOwnMaterial = row.prefs_include_own,
                        timezone = TimeZoneId(row.prefs_timezone),
                    )
                }
            }
            .distinctUntilChanged()

    /** True once there is something to read. Drives Empty.dc.html vs Reader.dc.html. */
    val hasContent: Flow<Boolean> =
        readableIdsFlow().map { it.isNotEmpty() }.distinctUntilChanged()

    // -----------------------------------------------------------------------------------------
    // Reading
    // -----------------------------------------------------------------------------------------

    /**
     * The order the reader moves through, newest first. **Ids only.**
     *
     * Handing out ids rather than rows is what makes "one message at a time" structural: to show
     * two messages the caller would have to resolve two ids on purpose, and there is no call here
     * that returns a page of bodies.
     */
    val readingOrder: Flow<List<ItemId>> = readableIdsFlow()

    /** One message. The whole reader is this call. */
    fun item(id: ItemId): Flow<VaultItem?> =
        now.flatMapLatest { instant ->
            db.itemQueries.selectReadableItem(id.value, instant.epochMillis, ::vaultItemOf)
                .asFlow()
                .mapToOneOrNull(io)
        }

    /**
     * The photos on one item, in ordinal order.
     *
     * `DESIGN.md` §10: an item whose photo has not arrived renders with a warm placeholder, so a
     * [VaultPhoto] with a null `localPath` is a normal, expected state and never an error. The
     * metadata path is never blocked on a blob.
     */
    fun photos(id: ItemId): Flow<List<VaultPhoto>> =
        db.mediaQueries.selectMediaForItem(id.value)
            .asFlow()
            .mapToList(io)
            .map { rows -> rows.map { it.toVaultPhoto() } }

    /** Everything one person wrote. The per-person view. */
    fun itemsByAuthor(personId: PersonId): Flow<List<ItemId>> =
        now.flatMapLatest { instant ->
            db.itemQueries
                .selectByAuthor(vaultId.value, personId.value, instant.epochMillis) { id, _, _, _,
                    _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ ->
                    ItemId(id)
                }
                .asFlow()
                .mapToList(io)
        }

    /** The archive drawer. Archived is out of rotation, not destroyed. */
    val archived: Flow<List<VaultItem>> =
        db.itemQueries.selectArchived(vaultId.value)
            .asFlow()
            .mapToList(io)
            .map { rows -> rows.map { it.toVaultItem() } }

    /**
     * The people who have written, blocked ones excluded.
     *
     * The screens phrase this in words — "six people have written for you" is fine, "6" is not
     * (`DESIGN.md` §13). This returns the people, not a tally, precisely so that phrasing is a
     * choice the copy makes rather than a number the data hands over.
     */
    val contributors: Flow<List<Contributor>> =
        db.partyQueries.selectContributors(vaultId.value)
            .asFlow()
            .mapToList(io)
            .map { rows ->
                rows.map { row ->
                    Contributor(
                        id = PersonId(row.id),
                        displayName = row.display_name,
                        state = RelationshipState.fromWireName(row.state),
                        surfaceableUnpromptedDefault = row.surfaceable_unprompted_default,
                    )
                }
            }

    // -----------------------------------------------------------------------------------------
    // Surfacing
    // -----------------------------------------------------------------------------------------

    /**
     * The candidate projection for one channel. **No body columns cross this call** — the engine
     * ranks on `(authored_by_owner, type)` and must not be able to see message content.
     */
    suspend fun surfacingCandidates(at: Timestamp): List<SurfacingCandidate> = withContext(io) {
        db.itemQueries.selectSurfacingCandidates(vaultId.value, at.epochMillis)
            .executeAsList()
            .map { it.toCandidate() }
    }

    /**
     * The readable set with every silenced author taken out of it, newest first.
     *
     * This is the **fallback** for `AppVaultHost.askForOne` and nothing else uses it. That fallback
     * exists because the surfacing projection requires per-item `consent_surfaceable_unprompted`,
     * and an owner who has just tapped *Read one* has asked, so a vault where every item's author
     * declined to be shown unasked should still answer with a message rather than an empty card.
     *
     * What it must not do is ignore the **person** switch while doing that. Falling back to "the
     * most recent readable item" reinstates exactly the person the owner silenced, on the screen
     * they silenced them for, and the spelling of that bug is *a deceased mother's words served at
     * 3am to someone who had explicitly chosen not to be shown them*.
     *
     * So the ceiling is applied here too, off the denormalised `author_surfaceable_default` that
     * `setPersonSurfaceable` keeps current. The result is empty only when **every** author is
     * silenced, which is the one state where an empty card is the honest answer.
     */
    suspend fun readableFromUnsilencedAuthors(): List<ItemId> = withContext(io) {
        db.itemQueries.selectReadable(vaultId.value, now.value.epochMillis)
            .executeAsList()
            .filter { it.author_surfaceable_default }
            .map { ItemId(it.id) }
    }

    suspend fun surfacingRule(channel: SurfacingChannel): SurfacingRule? = withContext(io) {
        db.surfacingQueries.selectRuleForChannel(vaultId.value, channel.wireName)
            .executeAsOneOrNull()
            ?.let { row ->
                SurfacingRule(
                    id = SurfacingRuleId(row.id),
                    vaultId = VaultId(row.vault_id),
                    channel = SurfacingChannel.fromWireName(row.channel),
                    enabled = row.enabled,
                    filter = json.decodeFromString(SurfacingFilter.serializer(), row.filter_json),
                    weights = json.decodeFromString(
                        ListSerializer(SurfacingWeight.serializer()),
                        row.weights_json,
                    ),
                    quietHours = row.quiet_start?.let { start ->
                        row.quiet_end?.let { end ->
                            QuietHours(TimeOfDay.parse(start), TimeOfDay.parse(end))
                        }
                    },
                    blackoutDates = json.decodeFromString(
                        ListSerializer(BlackoutDate.serializer()),
                        row.blackouts_json,
                    ),
                    minGapHours = row.min_gap_hours.toInt(),
                    updatedAt = Timestamp(row.updated_at),
                )
            }
    }

    /**
     * Records that an item was shown, and queues the telemetry.
     *
     * `last_surfaced_at` is device-local — never pushed, never pulled — and is what stops the same
     * three messages cycling forever. The [SurfacingEvent] carries item ids and an outcome and has
     * no field that could hold content.
     */
    suspend fun recordSurfaced(
        itemId: ItemId,
        channel: SurfacingChannel,
        outcome: SurfacingOutcome,
        at: Timestamp = clock.now(),
    ) = withContext(io) {
        val event = SurfacingEvent(
            clientEventId = ClientEventId(uuids.newUuid()),
            vaultId = vaultId,
            itemId = itemId,
            channel = channel,
            shownAt = at,
            outcome = outcome,
        )
        db.transaction {
            db.itemQueries.markSurfaced(at.epochMillis, itemId.value)
            db.surfacingQueries.recordSurfacingEvent(
                client_event_id = event.clientEventId.value,
                vault_id = vaultId.value,
                item_id = itemId.value,
                channel = channel.wireName,
                shown_at = at.epochMillis,
                outcome = outcome.wireName,
            )
            outbox.enqueueEvent(event)
        }
    }

    // -----------------------------------------------------------------------------------------
    // The owner's intent
    //
    // Each of these applies locally and queues the delta in ONE transaction. Applying without
    // queueing loses the change on the next pull; queueing without applying makes the UI wait for
    // a round trip, which C1 forbids.
    // -----------------------------------------------------------------------------------------

    /** Archive or hide. Both are live rows — still readable, still exportable, still printable. */
    suspend fun setVisibility(itemId: ItemId, visibility: Visibility) = withContext(io) {
        val at = clock.now()
        db.transaction {
            val observed = observedStampOf(itemId)
            db.itemQueries.setVisibility(visibility.wireName, itemId.value)
            outbox.enqueueChange(
                itemVisibilityDelta(
                    clientEventId = ClientEventId(uuids.newUuid()),
                    vaultId = vaultId,
                    itemId = itemId,
                    visibility = visibility,
                    observedAt = at,
                    observedStamp = observed,
                ),
            )
        }
    }

    /** The per-item half of the bereavement and estrangement control, on its own. */
    suspend fun setSurfaceableUnprompted(itemId: ItemId, surfaceable: Boolean) = withContext(io) {
        val at = clock.now()
        db.transaction { applySurfaceable(itemId, surfaceable, at) }
    }

    /**
     * One item's consent, applied and queued. **Call inside a transaction.**
     *
     * Shared by [setSurfaceableUnprompted] and by the per-item half of [setPersonSurfaceable], so
     * the two cannot drift on the thing that is easy to get wrong here — reading the row's
     * observed stamp inside the same transaction as the delta, so the outbox row says exactly
     * which version of the row the owner was looking at.
     */
    private fun applySurfaceable(itemId: ItemId, surfaceable: Boolean, at: Timestamp) {
        val observed = observedStampOf(itemId)
        db.itemQueries.setConsentSurfaceable(surfaceable, itemId.value)
        outbox.enqueueChange(
            itemSurfaceableDelta(
                clientEventId = ClientEventId(uuids.newUuid()),
                vaultId = vaultId,
                itemId = itemId,
                surfaceable = surfaceable,
                observedAt = at,
                observedStamp = observed,
            ),
        )
    }

    /**
     * The bereavement and estrangement control, per **person**. One transaction.
     *
     * ### The rule, stated once, here
     *
     * `Relationship.surfaceable_unprompted_default` is a **ceiling**. Per-item
     * `Consent.surfaceable_unprompted` is a further restriction *beneath* it. There is no upward
     * override in either direction: with the ceiling down, no per-item `true` can make a message
     * arrive unasked (`SurfacingEngine.isEligible` `&&`-es both gates and neither is a weight);
     * with the ceiling up, a per-item `false` still keeps that one message out.
     *
     * ### Why the relationship row is the load-bearing write and the per-item writes are not
     *
     * The per-item writes only ever reach items that exist *now*. The relationship row is the only
     * place the decision can be recorded for everything that person sends **later** — and "later"
     * is reachable today, not at Stage 2: silence a deceased mother, then import a screenshot of
     * something she wrote and type her name, and the new item's `author_surfaceable_default` is
     * denormalised straight off her relationship row. With that row untouched it arrives as `1`,
     * and the owner's decision has silently not applied to the one thing they would most have
     * wanted it to.
     *
     * It is also the only **durable** half. Before this existed the switch lived in an in-memory
     * map on `AppVaultHost` and in per-item columns, so the screen read ON again after every
     * process death while the items underneath stayed off — a control that lies about its own
     * state, on the screen `IDEA.md` §6.2 exists for.
     *
     * [denormaliseAuthors] runs last and inside the transaction because the widget and the
     * surfacing projection read the denormalised copy, never the relationship row: without it the
     * owner's decision would be live in `relationship` and stale on every item until the next
     * sync page happened to land.
     *
     * ### A person this device made up is silenced locally and nowhere else
     *
     * The name the owner typed into *"Who wrote it"* mints a [LocalOnly] person and a relationship
     * row, and that row is what puts her on the people screen with these controls on her. The
     * server has never heard of her — there is no owner-facing endpoint that could create her, see
     * [LocalOnly] — so a relationship delta naming that id is a push that can only be refused. The
     * write applies; the op is not queued. This is the same rule `SupabasePush.createItem` applies
     * to `author_person_id`, at the one other place a person id would leave the device.
     */
    suspend fun setPersonSurfaceable(
        personId: PersonId,
        surfaceable: Boolean,
    ) = withContext(io) {
        val at = clock.now()
        val instant = now.value
        db.transaction {
            val itemIds = db.itemQueries
                .selectByAuthor(vaultId.value, personId.value, instant.epochMillis)
                .executeAsList()
                .map { it.id }

            itemIds.forEach { applySurfaceable(ItemId(it), surfaceable, at) }

            db.partyQueries.setRelationshipSurfaceableDefault(
                surfaceable_unprompted_default = surfaceable,
                vault_id = vaultId.value,
                person_id = personId.value,
            )
            if (!LocalOnly.isLocal(personId)) {
                outbox.enqueueChange(
                    relationshipSurfaceableDelta(
                        clientEventId = ClientEventId(uuids.newUuid()),
                        vaultId = vaultId,
                        personId = personId,
                        surfaceable = surfaceable,
                        observedAt = at,
                    ),
                )
            }

            db.itemQueries.denormaliseAuthors(vaultId.value)
        }
    }

    /**
     * Block a contributor (`FEATURES.md` §4.6, Stage 1). One transaction.
     *
     * This is the only write in the app that the owner cannot walk back from this screen, so what
     * it does locally is deliberately narrow and deliberately non-destructive:
     *
     * - **The relationship state**, which is the push. `SupabasePush` turns it into
     *   `public.block_contributor`, and that function is what actually removes the person's items —
     *   through `app.remove_item`, so real tombstones are issued and every other device learns.
     *   The tombstones come back on the next pull and `applyTombstone` deletes the rows here.
     * - **`surfaceable_unprompted_default` to false**, mirroring the same line inside
     *   `block_contributor` rather than waiting for a pull to tell this device what it just asked
     *   for.
     * - **Their items hidden**, so the reader, the per-person view and the archive drawer are all
     *   empty of them immediately, offline, before any round trip. Hidden and not deleted: a block
     *   whose push never lands must not be indistinguishable from data loss, and `visibility` is a
     *   live-row state (`TECH.md` §5.2).
     *
     * **No item visibility deltas are queued for that hide**, unlike [setVisibility]. The server
     * is about to remove those rows outright, so a per-item delta against them can only ever be a
     * push the server refuses — exactly the `SYNC_PUSH_REJECTED` noise that masks real rejections.
     * The one relationship delta carries the whole intent — and it is not queued at all for a
     * [LocalOnly] person, who exists on this device and nowhere else. See [setPersonSurfaceable].
     *
     * ### The one surface this does not reach, stated rather than hidden
     *
     * [exportItems] reads `selectForExport`, which filters on moderation and the reveal clock and
     * **deliberately does not filter on visibility** — `TECH.md` C3 makes "an export contains what
     * you hid" a promise, so a hide cannot be how a row leaves it. So between a block and the pull
     * that delivers its tombstones, an export still contains that person's words. It closes on its
     * own the moment sync runs, and closing it sooner means excluding a blocked author in
     * `selectForExport` itself, which is a query this module does not own.
     */
    suspend fun blockPerson(personId: PersonId) = withContext(io) {
        val at = clock.now()
        db.transaction {
            db.partyQueries.setRelationshipState(
                state = RelationshipState.BLOCKED.wireName,
                vault_id = vaultId.value,
                person_id = personId.value,
            )
            db.partyQueries.setRelationshipSurfaceableDefault(
                surfaceable_unprompted_default = false,
                vault_id = vaultId.value,
                person_id = personId.value,
            )

            // Everything of theirs the owner can currently reach: the readable set, plus the
            // archive drawer, which `selectByAuthor` filters out and which `selectForExport`
            // deliberately includes.
            val readable = db.itemQueries
                .selectByAuthor(vaultId.value, personId.value, now.value.epochMillis)
                .executeAsList()
                .map { it.id }
            val archived = db.itemQueries.selectArchived(vaultId.value)
                .executeAsList()
                .filter { it.author_person_id == personId.value }
                .map { it.id }
            (readable + archived).forEach {
                db.itemQueries.setVisibility(Visibility.HIDDEN.wireName, it)
            }

            if (!LocalOnly.isLocal(personId)) {
                outbox.enqueueChange(
                    relationshipStateDelta(
                        clientEventId = ClientEventId(uuids.newUuid()),
                        vaultId = vaultId,
                        personId = personId,
                        state = RelationshipState.BLOCKED,
                        observedAt = at,
                    ),
                )
            }

            db.itemQueries.denormaliseAuthors(vaultId.value)
        }
    }

    /**
     * What a field delta on this row is made against: the server's `updated_at` for the row,
     * verbatim, as the last pull delivered it. Read inside the same transaction as the delta, so
     * the outbox row says exactly which version of the row the owner was looking at.
     *
     * Null for a row the server has never stamped — an item kept on this device that no pull has
     * returned yet — and the push then falls back to the device clock, which is all it has. A
     * stamp the local row holds that this build cannot parse is treated the same way rather than
     * failing the owner's tap: the row was written by a pull, so this cannot happen, but "cannot"
     * is not a reason to make a hide throw.
     */
    private fun observedStampOf(itemId: ItemId): ServerStamp? =
        db.itemQueries.selectObservedStamp(itemId.value)
            .executeAsOneOrNull()
            ?.let { runCatching { ServerStamp.parse(it) }.getOrNull() }

    /**
     * The owner's own material — AddYourOwn.dc.html.
     *
     * `authored_by_owner` is stored, never derived: an imported screenshot is authored by someone
     * else but added by the owner. Type-weighted surfacing hangs entirely off this flag being an
     * explicit fact (`FEATURES.md` §1.1), which is how others' words keep outranking the owner's
     * own in anything shown unprompted.
     *
     * The row is `approved` and revealed immediately, because there is no organizer and no clock
     * standing between the owner and something they wrote themselves. **"Revealed immediately"
     * is a claim about the reader, not just about the column** — see [advanceNowTo] below, which
     * is what makes it true.
     */
    suspend fun addOwnItem(item: Item) = withContext(io) {
        val at = clock.now()
        db.transaction {
            db.itemQueries.upsertItemFromServer(
                id = item.id.value,
                vault_id = item.vaultId.value,
                type = item.type.wireName,
                author_person_id = item.authorPersonId?.value,
                authored_by_owner = item.authoredByOwner,
                provenance = item.provenance.wireName,
                body_what_happened = item.body?.whatHappened,
                body_why_it_mattered = item.body?.whyItMattered,
                body_lang = item.bodyLang.value,
                collection_id = item.collectionId?.value,
                prompt_id = item.promptId.value,
                prompt_version = item.promptVersion.toLong(),
                created_at = item.createdAt.epochMillis,
                event_date = item.eventDate?.toIso8601(),
                event_date_precision = item.eventDatePrecision.wireName,
                visibility = item.visibility.wireName,
                moderation_state = item.moderationState.wireName,
                revealed_at = item.revealedAt?.epochMillis,
                consent_surfaceable_unprompted = item.consent.surfaceableUnprompted,
                consent_printable = item.consent.printable,
                consent_author_revocable = item.consent.authorRevocable,
                consent_receipt_hash = item.consent.revocationReceiptHash,
                updated_at = item.updatedAt.epochMillis,
                // The server has never seen this row, so there is no stamp to carry. The pull
                // that returns the accepted create fills it in.
                updated_at_wire = null,
            )
            item.orderedMedia().forEach { ref ->
                db.mediaQueries.upsertItemMedia(
                    item_id = item.id.value,
                    media_id = ref.mediaId.value,
                    ordinal = ref.ordinal.toLong(),
                )
            }
            db.itemQueries.refreshMediaCounts(vaultId.value)
            db.itemQueries.denormaliseAuthors(vaultId.value)
            outbox.enqueueCreate(ClientEventId(uuids.newUuid()), item, at)
        }
        // The reveal this row was stamped with has already fired, so the reader has to be looking
        // at an instant that includes it. `now` was captured when this repository was constructed
        // — when the vault opened — and `revealed_at` here is a clock read from a moment ago, so
        // `revealed_at <= ?` in selectReadable is FALSE for the note the owner just kept. Without
        // this line it stays false through `hasContent`, `readingOrder` and `item()` until
        // something unrelated pulses the clock (MainActivity.onResume, or a sync), and neither of
        // those runs while the composer is on screen: the owner keeps a note, lands back on a
        // vault that still says "There is nothing here yet", and reads it as the note being lost.
        //
        // After the transaction, not inside it: until the commit the row is not visible to the
        // read connection, so a subscriber woken any earlier would re-run the query and still
        // find nothing.
        advanceNowTo(at)
    }

    /**
     * A name the owner typed, as a [PersonId] an item can actually be attributed to.
     *
     * The saved-message composer asks "Who wrote it" under the promise *"These are their words,
     * not yours. The vault keeps that difference"*. Keeping that difference needs somewhere for
     * the name to live: `item` has no free-text author column, and `denormaliseAuthors` resolves
     * `author_display_name` from `person` by `author_person_id`. So the name becomes a `person`
     * row and a `relationship` row — which is not a workaround but the model's own answer,
     * `FEATURES.md` §3: *"may exist with no account — a contributor who never signed up is still a
     * Person"*.
     *
     * Both rows in one transaction, because `selectContributors` is a join over the pair: a person
     * with no relationship is invisible to the People screen, and a relationship with no person is
     * a row the join drops. Half of this landing is a name that exists and cannot be seen.
     *
     * The id is minted through [LocalOnly] and never reaches the server — see that object for the
     * RLS policy that makes it impossible for the owner to create this person server-side, and for
     * exactly what is given up as a result.
     *
     * ### Reuse, and its deliberate limit
     *
     * Three messages kept from Aunt Rina are one person, not three, so an existing **local**
     * contributor with the same name (trimmed, case-insensitive) is reused. A *synced* person who
     * happens to share the name is **not** — matching a real contributor on a string would let a
     * typo attach the owner's screenshot to someone who never wrote it, and blocking that person
     * would then tombstone an item they had nothing to do with (`FEATURES.md` §4.6). A name is not
     * an identity; only the server issuing an id is.
     */
    suspend fun localContributorNamed(name: String): PersonId? = withContext(io) {
        val display = name.trim()
        if (display.isEmpty()) return@withContext null

        val existing = db.partyQueries.selectContributors(vaultId.value)
            .executeAsList()
            .firstOrNull {
                LocalOnly.isLocalPersonId(it.id) && it.display_name.equals(display, true)
            }
        if (existing != null) return@withContext PersonId(existing.id)

        val minted = LocalOnly.personId(uuids.newUuid())
        db.transaction {
            db.partyQueries.upsertPerson(
                id = minted.value,
                display_name = display,
                // The schema's own defaults, and both are a refusal to guess. Nothing in v1 fires
                // in a *contributor's* zone — reveals fire in the recipient's (`TECH.md` §3.1) —
                // and stamping this phone's zone and language onto a person the owner merely named
                // would assert two facts about them that nobody has stated.
                timezone = UNKNOWN_TIMEZONE,
                locale = UNKNOWN_LOCALE,
                // She never signed up. That is the whole point of the row existing.
                has_account = false,
            )
            db.partyQueries.upsertRelationship(
                vault_id = vaultId.value,
                person_id = minted.value,
                kind = RelationshipKind.CONTRIBUTOR.wireName,
                state = RelationshipState.ACTIVE.wireName,
                permissions = "",
                // The bereavement and estrangement control starts where every contributor's does.
                // The owner can turn it off per person from the People screen the moment this row
                // makes her visible there.
                surfaceable_unprompted_default = true,
                // A SYNC CURSOR STAMP, and only the server writes one. Zero means "never stamped",
                // so if this vault ever does learn a real person by this name, the pull that
                // carries them wins the upsert instead of losing to a local clock.
                updated_at = NEVER_STAMPED,
            )
        }
        // No `denormaliseAuthors` here: nothing points at a person minted a line ago. The item
        // that will is written by [addOwnItem], which runs the pass itself inside its own
        // transaction — so the name lands on the row in the same commit as the row.
        minted
    }

    /**
     * Real removal, which the server turns into a tombstone.
     *
     * **Not** how archive or hide is expressed. Those are visibility changes on a live row; this
     * one destroys the message, so it is deliberately a different call with a different name.
     */
    suspend fun removeItem(itemId: ItemId, reason: TombstoneReason) = withContext(io) {
        val at = clock.now()
        db.transaction {
            db.mediaQueries.deleteItemMediaFor(itemId.value)
            db.itemQueries.deleteItem(itemId.value)
            outbox.enqueueRemove(ClientEventId(uuids.newUuid()), vaultId, itemId, reason, at)
        }
    }

    /** True when something the owner did is still waiting to reach the server. Never a count. */
    suspend fun pendingChanges(): Boolean = withContext(io) { outbox.hasPending(vaultId) }

    // -----------------------------------------------------------------------------------------
    // Export
    // -----------------------------------------------------------------------------------------

    /**
     * `FEATURES.md` §4.3 and `TECH.md` C3: full export, any time, and it runs entirely off the
     * local cache — the promise is "this will be here when you need it", which an export that
     * needed a network would not keep.
     *
     * Archived and hidden items are included on purpose. An export that quietly omitted what the
     * owner hid would break the promise; rejected and unrevealed items stay out because those were
     * never the owner's to have.
     */
    suspend fun exportItems(at: Timestamp = clock.now()): List<Item> = withContext(io) {
        db.itemQueries.selectForExport(vaultId.value, at.epochMillis, ::exportItemOf)
            .executeAsList()
    }

    // -----------------------------------------------------------------------------------------

    /**
     * The reader's set, as ids.
     *
     * `selectReadable` is the only place any of this filtering happens — owner says `normal`,
     * organizer says `approved`, clock says revealed. The pull stream itself carries every row
     * whatever its state, because a filtered stream is how a hide made on another device never
     * arrives (`TECH.md` §5.2 rule 1).
     */
    private fun readableIdsFlow(): Flow<List<ItemId>> =
        now.flatMapLatest { instant ->
            db.itemQueries
                .selectReadable(vaultId.value, instant.epochMillis) { id, _, _, _, _, _, _, _, _,
                    _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ ->
                    ItemId(id)
                }
                .asFlow()
                .mapToList(io)
        }

    private companion object {
        /** `person.timezone` is NOT NULL and the schema's own default. See the call site. */
        const val UNKNOWN_TIMEZONE = "UTC"

        /** `person.locale` is NOT NULL and the schema's own default. See the call site. */
        const val UNKNOWN_LOCALE = "en"

        /** `updated_at` is a sync cursor stamp; only `app.stamp()` writes one. */
        const val NEVER_STAMPED = 0L
    }
}

/** A person who has written, as the per-person screen needs them. */
data class Contributor(
    val id: PersonId,
    val displayName: String,
    val state: RelationshipState,
    val surfaceableUnpromptedDefault: Boolean,
) {
    val isBlocked: Boolean get() = state == RelationshipState.BLOCKED
}
