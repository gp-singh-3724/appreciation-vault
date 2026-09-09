package com.example.vault.android.data.repo

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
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
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.BlackoutDate
import com.example.vault.shared.model.ClientEventId
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.QuietHours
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
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.UuidGenerator
import com.example.vault.shared.surfacing.SurfacingCandidate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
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
     * invalidate the query. The worker pulses this at the top of every sync and the app pulses it
     * on resume; both are cheap because the underlying query is indexed.
     */
    private val now = MutableStateFlow(clock.now())

    fun refreshNow() {
        now.value = clock.now()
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
                    _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ ->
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
            db.itemQueries.setVisibility(visibility.wireName, itemId.value)
            outbox.enqueueChange(
                itemVisibilityDelta(
                    clientEventId = ClientEventId(uuids.newUuid()),
                    vaultId = vaultId,
                    itemId = itemId,
                    visibility = visibility,
                    observedAt = at,
                ),
            )
        }
    }

    /** The per-item half of the bereavement and estrangement control. */
    suspend fun setSurfaceableUnprompted(itemId: ItemId, surfaceable: Boolean) = withContext(io) {
        val at = clock.now()
        db.transaction {
            db.itemQueries.setConsentSurfaceable(surfaceable, itemId.value)
            outbox.enqueueChange(
                itemSurfaceableDelta(
                    clientEventId = ClientEventId(uuids.newUuid()),
                    vaultId = vaultId,
                    itemId = itemId,
                    surfaceable = surfaceable,
                    observedAt = at,
                ),
            )
        }
    }

    /**
     * The owner's own material — AddYourOwn.dc.html.
     *
     * `authored_by_owner` is stored, never derived: an imported screenshot is authored by someone
     * else but added by the owner. Type-weighted surfacing hangs entirely off this flag being an
     * explicit fact (`FEATURES.md` §1.1), which is how others' words keep outranking the owner's
     * own in anything shown unprompted.
     *
     * The row is `approved` and revealed immediately, because there is no organizer and no clock
     * standing between the owner and something they wrote themselves.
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
                    _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ ->
                    ItemId(id)
                }
                .asFlow()
                .mapToList(io)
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
