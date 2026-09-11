package com.example.vault.shared.sync

import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.ClientEventId
import com.example.vault.shared.model.EventDatePrecision
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.MediaObject
import com.example.vault.shared.model.Person
import com.example.vault.shared.model.Relationship
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.SurfacingEvent
import com.example.vault.shared.model.SurfacingFilter
import com.example.vault.shared.model.SurfacingPrefs
import com.example.vault.shared.model.SurfacingRule
import com.example.vault.shared.model.SurfacingRuleId
import com.example.vault.shared.model.BlackoutDate
import com.example.vault.shared.model.OpaqueId
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.QuietHours
import com.example.vault.shared.model.SurfacingWeight
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Tombstone
import com.example.vault.shared.model.TombstoneReason
import com.example.vault.shared.model.Vault
import com.example.vault.shared.model.VaultCollection
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.model.Visibility

/** What the client asks for. One page, from a cursor. */
data class PullRequest(
    val vaultId: VaultId,
    /** Opaque; null means "from the beginning". */
    val cursor: String?,
    val limit: Int,
) {
    init { require(limit > 0) { "page limit must be positive" } }
}

/**
 * One page of the delta stream.
 *
 * **RULE 1 — the pull stream is never filtered on a mutable predicate** (`TECH.md` §5.2).
 * Tombstones, hidden rows and archived rows all flow through here. There is deliberately no
 * `visibility` or `moderation_state` parameter on [PullRequest] to filter by, because a filtered
 * stream is how a hidden item comes back: hiding an item makes it drop *out* of the delta, so a
 * device that never saw the change never learns about it. Filtering happens only in the client's
 * read queries — see `item.sq`.
 *
 * Items and [tombstones] are separate lists because they are different things. An archived or
 * hidden item arrives in [items] as a live row with a changed state column. Only real removal
 * arrives in [tombstones], and a [Tombstone] has no field that could carry content.
 */
data class PullPage(
    val vaultId: VaultId,
    /** The vault's `sync_epoch` at the moment the page was built. */
    val epoch: Long,

    val items: List<Item> = emptyList(),
    val tombstones: List<Tombstone> = emptyList(),
    val people: List<Person> = emptyList(),
    val relationships: List<Relationship> = emptyList(),
    val collections: List<VaultCollection> = emptyList(),
    val media: List<MediaObject> = emptyList(),
    val surfacingRules: List<SurfacingRule> = emptyList(),

    /**
     * The vault row itself, when it changed within this page's cursor window. Null on the pages
     * where it did not — it is one row, not a list.
     *
     * It travels the stream for the same reason everything else does: `VAULT_SURFACING_PREFS` is
     * a [MutableField], so the owner can turn unprompted surfacing on, or fix the timezone every
     * quiet-hours and blackout decision is made in, on device A. Without this field device B
     * would sit on `prefs_timezone` `'UTC'` forever and make those decisions hours off, silently.
     */
    val vault: Vault? = null,

    /** Where to resume. Null only when the stream is exhausted and nothing was returned. */
    val nextCursor: String?,
    val hasMore: Boolean,

    /**
     * Tombstones older than this have been purged server-side. A client that last pulled before
     * this instant cannot trust an incremental pull and must start over.
     */
    val purgedBefore: Timestamp? = null,
) {
    val rowCount: Int
        get() = items.size + tombstones.size + people.size + relationships.size +
            collections.size + media.size + surfacingRules.size + (if (vault == null) 0 else 1)
}

// ---------------------------------------------------------------------------------------------
// Push. Field deltas only.
// ---------------------------------------------------------------------------------------------

/**
 * Which single field a delta changes.
 *
 * **RULE 2 — push field-deltas, never whole rows** (`TECH.md` §5.2). A device offline for a week
 * that pushes a whole row with `visibility='normal'` reverts a hide that was made on another
 * device, and the owner's decision to stop seeing a message is silently undone.
 *
 * That failure is prevented here structurally rather than by discipline: a [FieldDelta] can only
 * name one of these constants, so "the whole row" is not a value this type can hold.
 *
 * Two columns are absent on purpose:
 * - `moderation_state` — the ORGANIZER's, decided on the web, never pushed by a vault client.
 * - `revealed_at` — the CLOCK's. A client that could push it could fire a reveal early.
 */
enum class MutableField {
    ITEM_VISIBILITY,
    ITEM_CONSENT_SURFACEABLE_UNPROMPTED,
    ITEM_CONSENT_PRINTABLE,
    ITEM_EVENT_DATE,
    ITEM_EVENT_DATE_PRECISION,

    RELATIONSHIP_STATE,
    RELATIONSHIP_SURFACEABLE_UNPROMPTED_DEFAULT,

    RULE_ENABLED,
    RULE_QUIET_HOURS,
    RULE_BLACKOUT_DATES,
    RULE_MIN_GAP_HOURS,
    RULE_WEIGHTS,
    RULE_FILTER,

    VAULT_SURFACING_PREFS,
    ;

    internal fun accepts(value: DeltaValue): Boolean = when (this) {
        ITEM_VISIBILITY -> value is DeltaValue.OfVisibility
        ITEM_CONSENT_SURFACEABLE_UNPROMPTED, ITEM_CONSENT_PRINTABLE, RULE_ENABLED,
        RELATIONSHIP_SURFACEABLE_UNPROMPTED_DEFAULT -> value is DeltaValue.OfBoolean
        ITEM_EVENT_DATE -> value is DeltaValue.OfDate
        ITEM_EVENT_DATE_PRECISION -> value is DeltaValue.OfDatePrecision
        RELATIONSHIP_STATE -> value is DeltaValue.OfRelationshipState
        RULE_QUIET_HOURS -> value is DeltaValue.OfQuietHours
        RULE_BLACKOUT_DATES -> value is DeltaValue.OfBlackoutDates
        RULE_MIN_GAP_HOURS -> value is DeltaValue.OfInt
        RULE_WEIGHTS -> value is DeltaValue.OfWeights
        RULE_FILTER -> value is DeltaValue.OfFilter
        VAULT_SURFACING_PREFS -> value is DeltaValue.OfSurfacingPrefs
    }
}

/**
 * The new value of exactly one field. Closed: there is no "arbitrary JSON" case, so a whole row
 * cannot be smuggled through as a payload, and no message body can either.
 */
sealed class DeltaValue {
    data class OfBoolean(val value: Boolean) : DeltaValue()
    data class OfInt(val value: Int) : DeltaValue()
    data class OfVisibility(val value: Visibility) : DeltaValue()
    data class OfRelationshipState(val value: RelationshipState) : DeltaValue()
    data class OfDate(val value: CalendarDate?) : DeltaValue()
    data class OfDatePrecision(val value: EventDatePrecision) : DeltaValue()
    data class OfQuietHours(val value: QuietHours?) : DeltaValue()
    data class OfBlackoutDates(val value: List<BlackoutDate>) : DeltaValue()
    data class OfWeights(val value: List<SurfacingWeight>) : DeltaValue()
    data class OfFilter(val value: SurfacingFilter) : DeltaValue()
    data class OfSurfacingPrefs(val value: SurfacingPrefs) : DeltaValue()
}

/** Which row a delta lands on. */
sealed class DeltaTarget {
    abstract val id: OpaqueId

    data class OfItem(override val id: ItemId) : DeltaTarget()
    data class OfRelationship(override val id: PersonId) : DeltaTarget()
    data class OfRule(override val id: SurfacingRuleId) : DeltaTarget()
    data class OfVault(override val id: VaultId) : DeltaTarget()
}

/**
 * One field, on one row, made against one version of that row.
 *
 * [observedStamp] is that version: the row's server `updated_at`, verbatim, as the last pull
 * delivered it to the device the owner made the change on. It is what `push_item_fields`
 * measures the delta against — a row the server has written *since* carries a later stamp, that
 * write is a decision made after the owner's, and the push is refused as [PushRejection.STALE]
 * rather than reverting it. Verbatim because the server compares its own value against itself:
 * stamps are microsecond-precise and one rounded to the millisecond is stale against its own
 * row, for ever. The server allocates the stamp under the vault lock; no client ever mints one.
 *
 * [observedAt] is the *device's* clock: the moment the owner made the change. It orders the
 * outbox drain and it coalesces repeated changes to one field, and it is the fallback the
 * transport measures the delta against **only** when no stamp is known — a row the server has
 * never stamped, or an outbox row written before stamps were carried. A device clock is not a
 * version: one that runs a minute behind would see every push refused, and one that runs ahead
 * would override a decision made elsewhere after the owner's.
 */
data class FieldDelta(
    val clientEventId: ClientEventId,
    val vaultId: VaultId,
    val target: DeltaTarget,
    val field: MutableField,
    val value: DeltaValue,
    val observedAt: Timestamp,
    val observedStamp: ServerStamp? = null,
) {
    init {
        require(field.accepts(value)) { "delta value does not match field ${field.name}" }
    }
}

/**
 * What a client may send up.
 *
 * [Create] is the only op that carries a whole row, and it can only ever create — the server
 * inserts on conflict-do-nothing, so a replayed create after a week offline cannot overwrite the
 * state columns that were changed in the meantime. Every subsequent change is a [Change].
 */
sealed class PushOp {
    abstract val clientEventId: ClientEventId

    /** An item the owner authored on this device. Insert-only, idempotent on `id`. */
    data class Create(
        override val clientEventId: ClientEventId,
        val item: Item,
    ) : PushOp()

    /** A field delta. Never a row. */
    data class Change(
        override val clientEventId: ClientEventId,
        val delta: FieldDelta,
    ) : PushOp()

    /**
     * Real removal, which the server turns into a tombstone. **Not** how archive or hide is
     * expressed — those are [Change] on `ITEM_VISIBILITY`, because an archived item still
     * exists, is still readable, still exportable and still printable (`TECH.md` §5.2).
     */
    data class Remove(
        override val clientEventId: ClientEventId,
        val itemId: ItemId,
        val reason: TombstoneReason,
    ) : PushOp()

    /** Telemetry. Item ids only; there is no field on [SurfacingEvent] that holds content. */
    data class Event(
        override val clientEventId: ClientEventId,
        val event: SurfacingEvent,
    ) : PushOp()
}

data class PushBatch(
    val vaultId: VaultId,
    val ops: List<PushOp>,
)

/**
 * Which ops the server took. [accepted] and [rejected] are both keyed by [ClientEventId] so the
 * outbox can be drained idempotently after a partial success or a retried request.
 */
data class PushResult(
    val accepted: List<ClientEventId>,
    val rejected: List<RejectedOp> = emptyList(),
)

data class RejectedOp(
    val clientEventId: ClientEventId,
    val reason: PushRejection,
)

enum class PushRejection {
    /** The row is gone. Drop the op; do not retry. */
    NOT_FOUND,

    /** RLS said no, or the relationship is blocked. Drop the op. */
    FORBIDDEN,

    /** A newer server-side value won. Drop the op and let the next pull deliver the truth. */
    STALE,

    /** Malformed. A bug on this client; drop it so the outbox cannot wedge. */
    INVALID,

    /** Transient. Keep the op and retry. */
    RETRY_LATER,
    ;

    val isRetryable: Boolean get() = this == RETRY_LATER
}

/**
 * The transport port. Implemented over Ktor by the platform layer once the endpoints exist; the
 * engine does not care.
 *
 * Note what [pull] does not take: any predicate. See RULE 1 on [PullPage].
 */
interface SyncApi {
    suspend fun pull(request: PullRequest): PullPage
    suspend fun push(batch: PushBatch): PushResult
}
