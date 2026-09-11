package com.example.vault.android.data.outbox

import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.ClientEventId
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.SurfacingEvent
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.TombstoneReason
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.sync.DeltaTarget
import com.example.vault.shared.sync.DeltaValue
import com.example.vault.shared.sync.FieldDelta
import com.example.vault.shared.sync.MutableField
import com.example.vault.shared.sync.PushBatch
import com.example.vault.shared.sync.PushOp
import com.example.vault.shared.sync.ServerStamp
import kotlinx.serialization.json.JsonPrimitive

/**
 * What this device still owes the server.
 *
 * Every enqueue below is called from **inside the same transaction as the local write it belongs
 * to** (see `VaultRepository`). That ordering is the whole of the offline story: the owner's
 * intent lands in the local row and in the outbox atomically, so the UI updates immediately
 * (`TECH.md` C1 — a spinner at 3am is total product failure) and the network is free to be absent.
 *
 * A `change` supersedes any pending delta for the same field, guarded by `observed_at`. Hide →
 * unhide → hide while offline pushes once, not three times, and the last intent is the only one
 * that was ever true.
 */
class OutboxStore(
    private val db: VaultDatabase,
    private val codec: OutboxCodec = OutboxCodec(),
) {

    // -----------------------------------------------------------------------------------------
    // Enqueue. Call inside a transaction.
    // -----------------------------------------------------------------------------------------

    fun enqueueChange(delta: FieldDelta) {
        db.outboxQueries.enqueueChange(
            client_event_id = delta.clientEventId.value,
            vault_id = delta.vaultId.value,
            target_kind = codec.targetKind(delta.target),
            target_id = delta.target.id.value,
            field_ = codec.fieldName(delta.field),
            value_json = codec.encodeValue(delta.value),
            observed_at = delta.observedAt.epochMillis,
            // The server's own string, so the push can hand it straight back.
            observed_stamp = delta.observedStamp?.wire,
        )
    }

    fun enqueueCreate(clientEventId: ClientEventId, item: Item, observedAt: Timestamp) {
        db.outboxQueries.enqueueCreate(
            client_event_id = clientEventId.value,
            vault_id = item.vaultId.value,
            target_id = item.id.value,
            value_json = codec.encodeItem(item),
            observed_at = observedAt.epochMillis,
        )
    }

    fun enqueueRemove(
        clientEventId: ClientEventId,
        vaultId: VaultId,
        itemId: ItemId,
        reason: TombstoneReason,
        observedAt: Timestamp,
    ) {
        db.outboxQueries.enqueueRemove(
            client_event_id = clientEventId.value,
            vault_id = vaultId.value,
            target_id = itemId.value,
            value_json = JsonPrimitive(reason.wireName).toString(),
            observed_at = observedAt.epochMillis,
        )
    }

    fun enqueueEvent(event: SurfacingEvent) {
        db.outboxQueries.enqueueEvent(
            client_event_id = event.clientEventId.value,
            vault_id = event.vaultId.value,
            target_id = event.itemId.value,
            value_json = codec.encodeEvent(event),
            observed_at = event.shownAt.epochMillis,
        )
    }

    // -----------------------------------------------------------------------------------------
    // Drain
    // -----------------------------------------------------------------------------------------

    /**
     * The next batch, oldest first, so the server applies the owner's decisions in the order they
     * made them.
     *
     * Undecodable rows are dropped here rather than skipped. A row that cannot be decoded can
     * never be sent, and leaving it would wedge every later op behind it (the drain is ordered).
     */
    fun nextBatch(vaultId: VaultId, limit: Int = DEFAULT_BATCH): PushBatch {
        val rows = db.outboxQueries.selectOutbox(vaultId.value, limit.toLong()).executeAsList()
        val ops = ArrayList<PushOp>(rows.size)
        val undecodable = ArrayList<String>()
        rows.forEach { row ->
            val op = codec.decode(row)
            if (op == null) undecodable += row.client_event_id else ops += op
        }
        if (undecodable.isNotEmpty()) {
            db.outboxQueries.settleOps(undecodable)
        }
        return PushBatch(vaultId, ops)
    }

    /** True when anything is waiting. A boolean, never a count — `DESIGN.md` §13. */
    fun hasPending(vaultId: VaultId): Boolean =
        db.outboxQueries.countOutbox(vaultId.value).executeAsOne() > 0L

    /**
     * Removes ops the server accepted or permanently rejected. A retryable rejection leaves its
     * row exactly where it is, with its attempt recorded so backoff can see it.
     */
    fun settle(
        accepted: List<ClientEventId>,
        dropped: List<ClientEventId>,
        retried: List<ClientEventId>,
        at: Timestamp,
    ) {
        db.transaction {
            val settled = (accepted + dropped).map { it.value }
            if (settled.isNotEmpty()) db.outboxQueries.settleOps(settled)
            if (retried.isNotEmpty()) {
                db.outboxQueries.recordAttempt(at.epochMillis, retried.map { it.value })
            }
        }
    }

    companion object {
        /**
         * One request, not one row. A device that has been offline all week has tens of ops, not
         * thousands: the owner is the sole writer of their own content.
         */
        const val DEFAULT_BATCH: Int = 100
    }
}

/**
 * Convenience constructors for the deltas the M3 vault app can actually produce.
 *
 * [observedStamp] is the item row's `updated_at_wire` as it stands in the transaction that queues
 * the delta — `selectObservedStamp` in `Item.sq` — and null only for a row the server has never
 * stamped. See [FieldDelta.observedStamp] for why it is the version, not the clock, that the
 * server is asked to compare against.
 *
 * The two RELATIONSHIP factories below carry no stamp, and that is not an omission. A stamp is
 * what `push_item_fields(p_observed_at)` compares a delta against, and there is no equivalent on
 * either relationship path: `block_contributor` is an idempotent action under the vault lock, and
 * the `surfaceable_unprompted_default` PATCH is a plain column write (`SupabasePush.sendChange`).
 * `relationship` also has no `updated_at_wire` column locally to read one from — `Party.sq` keeps
 * only the millisecond `updated_at` a pull delivered.
 */
internal fun itemVisibilityDelta(
    clientEventId: ClientEventId,
    vaultId: VaultId,
    itemId: ItemId,
    visibility: com.example.vault.shared.model.Visibility,
    observedAt: Timestamp,
    observedStamp: ServerStamp?,
): FieldDelta = FieldDelta(
    clientEventId = clientEventId,
    vaultId = vaultId,
    target = DeltaTarget.OfItem(itemId),
    field = MutableField.ITEM_VISIBILITY,
    value = DeltaValue.OfVisibility(visibility),
    observedAt = observedAt,
    observedStamp = observedStamp,
)

internal fun itemSurfaceableDelta(
    clientEventId: ClientEventId,
    vaultId: VaultId,
    itemId: ItemId,
    surfaceable: Boolean,
    observedAt: Timestamp,
    observedStamp: ServerStamp?,
): FieldDelta = FieldDelta(
    clientEventId = clientEventId,
    vaultId = vaultId,
    target = DeltaTarget.OfItem(itemId),
    field = MutableField.ITEM_CONSENT_SURFACEABLE_UNPROMPTED,
    value = DeltaValue.OfBoolean(surfaceable),
    observedAt = observedAt,
    observedStamp = observedStamp,
)

/**
 * A person's standing with this vault — the block.
 *
 * `SupabasePush.pushRelationshipState` turns a [com.example.vault.shared.model.RelationshipState]
 * of `BLOCKED` into `public.block_contributor`, which is one action and not two: it sets the
 * state, it stamps `blocked_at`, it sets `surfaceable_unprompted_default` to false, and it removes
 * the person's items through `app.remove_item` so real tombstones are issued — all under the same
 * vault lock. Every other state is the plain PATCH.
 */
internal fun relationshipStateDelta(
    clientEventId: ClientEventId,
    vaultId: VaultId,
    personId: PersonId,
    state: RelationshipState,
    observedAt: Timestamp,
): FieldDelta = FieldDelta(
    clientEventId = clientEventId,
    vaultId = vaultId,
    target = DeltaTarget.OfRelationship(personId),
    field = MutableField.RELATIONSHIP_STATE,
    value = DeltaValue.OfRelationshipState(state),
    observedAt = observedAt,
    observedStamp = null,
)

/**
 * The bereavement and estrangement control, per **person** —
 * `Relationship.surfaceable_unprompted_default`.
 *
 * This is the ceiling the per-item delta above sits beneath. The two are separate fields on
 * separate rows on purpose: the per-item one is about one message, this one is about everything
 * that person has ever sent *and everything they send later*, which is the whole reason it cannot
 * be expressed as a fan-out over today's items.
 */
internal fun relationshipSurfaceableDelta(
    clientEventId: ClientEventId,
    vaultId: VaultId,
    personId: PersonId,
    surfaceable: Boolean,
    observedAt: Timestamp,
): FieldDelta = FieldDelta(
    clientEventId = clientEventId,
    vaultId = vaultId,
    target = DeltaTarget.OfRelationship(personId),
    field = MutableField.RELATIONSHIP_SURFACEABLE_UNPROMPTED_DEFAULT,
    value = DeltaValue.OfBoolean(surfaceable),
    observedAt = observedAt,
    observedStamp = null,
)
