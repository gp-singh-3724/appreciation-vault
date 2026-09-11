package com.example.vault.android.data.outbox

import com.example.vault.shared.model.BlackoutDate
import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.ClientEventId
import com.example.vault.shared.model.EventDatePrecision
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.QuietHours
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.SurfacingEvent
import com.example.vault.shared.model.SurfacingFilter
import com.example.vault.shared.model.SurfacingPrefs
import com.example.vault.shared.model.SurfacingRuleId
import com.example.vault.shared.model.SurfacingWeight
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.TombstoneReason
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.sync.DeltaTarget
import com.example.vault.shared.sync.DeltaValue
import com.example.vault.shared.sync.FieldDelta
import com.example.vault.shared.sync.MutableField
import com.example.vault.shared.sync.PushOp
import com.example.vault.shared.sync.ServerStamp
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import com.example.vault.shared.db.Outbox as OutboxRow

/**
 * The outbox row format, both directions.
 *
 * ### Why there is no "whole row" case in here
 *
 * `TECH.md` §5.2 rule 2: a device offline for a week that pushes a whole row with
 * `visibility='normal'` reverts a hide made on another device, and the owner's decision to stop
 * seeing a message is silently undone. The outbox table has no column for a row and [MutableField]
 * names exactly one column, so a whole-row push is not a thing this format can express. That is
 * structural, not a convention — the only op that carries a row is [PushOp.Create], and the server
 * inserts it conflict-do-nothing so a replayed create can never overwrite state changed since.
 *
 * `moderation_state` and `revealed_at` are absent from [MutableField] for the same kind of reason:
 * the first belongs to the organizer, the second to the clock, and a client that could push either
 * could un-hide a blocked contributor's message or fire a reveal early.
 */
class OutboxCodec(
    private val json: Json = Json { encodeDefaults = true; ignoreUnknownKeys = true },
) {

    // -----------------------------------------------------------------------------------------
    // Encode — model to row
    // -----------------------------------------------------------------------------------------

    fun targetKind(target: DeltaTarget): String = when (target) {
        is DeltaTarget.OfItem -> KIND_ITEM
        is DeltaTarget.OfRelationship -> KIND_RELATIONSHIP
        is DeltaTarget.OfRule -> KIND_RULE
        is DeltaTarget.OfVault -> KIND_VAULT
    }

    fun fieldName(field: MutableField): String = field.name.lowercase()

    fun encodeValue(value: DeltaValue): String = when (value) {
        is DeltaValue.OfBoolean -> JsonPrimitive(value.value).toString()
        is DeltaValue.OfInt -> JsonPrimitive(value.value).toString()
        is DeltaValue.OfVisibility -> quoted(value.value.wireName)
        is DeltaValue.OfRelationshipState -> quoted(value.value.wireName)
        is DeltaValue.OfDate -> value.value?.let { quoted(it.toIso8601()) } ?: NULL
        is DeltaValue.OfDatePrecision -> quoted(value.value.wireName)
        is DeltaValue.OfQuietHours -> value.value
            ?.let { json.encodeToString(QuietHours.serializer(), it) } ?: NULL
        is DeltaValue.OfBlackoutDates ->
            json.encodeToString(ListSerializer(BlackoutDate.serializer()), value.value)
        is DeltaValue.OfWeights ->
            json.encodeToString(ListSerializer(SurfacingWeight.serializer()), value.value)
        is DeltaValue.OfFilter -> json.encodeToString(SurfacingFilter.serializer(), value.value)
        is DeltaValue.OfSurfacingPrefs ->
            json.encodeToString(SurfacingPrefs.serializer(), value.value)
    }

    fun encodeItem(item: Item): String = json.encodeToString(Item.serializer(), item)

    fun encodeEvent(event: SurfacingEvent): String =
        json.encodeToString(SurfacingEvent.serializer(), event)

    // -----------------------------------------------------------------------------------------
    // Decode — row to op
    // -----------------------------------------------------------------------------------------

    /**
     * Returns null for a row this build cannot understand.
     *
     * Null means "drop it", which is deliberate: a row that cannot be decoded is a row that can
     * never be sent, and leaving it in place would wedge the drain behind it forever. The cost of
     * dropping is one lost local intent; the cost of wedging is every later intent.
     */
    fun decode(row: OutboxRow): PushOp? = try {
        when (row.op) {
            OP_CREATE -> row.value_json?.let {
                PushOp.Create(ClientEventId(row.client_event_id), json.decodeFromString(Item.serializer(), it))
            }

            OP_REMOVE -> PushOp.Remove(
                clientEventId = ClientEventId(row.client_event_id),
                itemId = ItemId(row.target_id),
                reason = row.value_json
                    ?.let { TombstoneReason.fromWireName(unquote(it)) }
                    ?: TombstoneReason.OWNER_DELETED,
            )

            OP_EVENT -> row.value_json?.let {
                PushOp.Event(
                    ClientEventId(row.client_event_id),
                    json.decodeFromString(SurfacingEvent.serializer(), it),
                )
            }

            OP_CHANGE -> decodeChange(row)

            else -> null
        }
    } catch (_: Exception) {
        null
    }

    private fun decodeChange(row: OutboxRow): PushOp.Change? {
        val fieldText = row.field_ ?: return null
        val field = MutableField.entries.firstOrNull { it.name.equals(fieldText, ignoreCase = true) }
            ?: return null
        val raw = row.value_json ?: return null
        val value = decodeValue(field, raw) ?: return null
        val target = when (row.target_kind) {
            KIND_ITEM -> DeltaTarget.OfItem(ItemId(row.target_id))
            KIND_RELATIONSHIP -> DeltaTarget.OfRelationship(PersonId(row.target_id))
            KIND_RULE -> DeltaTarget.OfRule(SurfacingRuleId(row.target_id))
            KIND_VAULT -> DeltaTarget.OfVault(VaultId(row.target_id))
            else -> return null
        }
        return PushOp.Change(
            clientEventId = ClientEventId(row.client_event_id),
            delta = FieldDelta(
                clientEventId = ClientEventId(row.client_event_id),
                vaultId = VaultId(row.vault_id),
                target = target,
                field = field,
                value = value,
                observedAt = Timestamp(row.observed_at),
                // Verbatim, as `VaultRepository` copied it off the item row. A stamp this build
                // cannot parse is not a reason to drop the owner's change — the push falls back
                // to the clock, which is what it had before stamps were carried at all.
                observedStamp = row.observed_stamp?.let { runCatching { ServerStamp.parse(it) }.getOrNull() },
            ),
        )
    }

    private fun decodeValue(field: MutableField, raw: String): DeltaValue? {
        val element = json.parseToJsonElement(raw)
        val isNull = element is JsonNull
        return when (field) {
            MutableField.ITEM_VISIBILITY ->
                DeltaValue.OfVisibility(Visibility.fromWireName(element.jsonPrimitive.content))

            MutableField.ITEM_CONSENT_SURFACEABLE_UNPROMPTED,
            MutableField.ITEM_CONSENT_PRINTABLE,
            MutableField.RULE_ENABLED,
            MutableField.RELATIONSHIP_SURFACEABLE_UNPROMPTED_DEFAULT,
            -> DeltaValue.OfBoolean(element.jsonPrimitive.boolean)

            MutableField.ITEM_EVENT_DATE -> DeltaValue.OfDate(
                if (isNull) null else CalendarDate.parse(element.jsonPrimitive.content),
            )

            MutableField.ITEM_EVENT_DATE_PRECISION -> DeltaValue.OfDatePrecision(
                EventDatePrecision.fromWireName(element.jsonPrimitive.content),
            )

            MutableField.RELATIONSHIP_STATE -> DeltaValue.OfRelationshipState(
                RelationshipState.fromWireName(element.jsonPrimitive.content),
            )

            MutableField.RULE_QUIET_HOURS -> DeltaValue.OfQuietHours(
                if (isNull) null else json.decodeFromString(QuietHours.serializer(), raw),
            )

            MutableField.RULE_BLACKOUT_DATES -> DeltaValue.OfBlackoutDates(
                json.decodeFromString(ListSerializer(BlackoutDate.serializer()), raw),
            )

            MutableField.RULE_MIN_GAP_HOURS -> DeltaValue.OfInt(element.jsonPrimitive.int)

            MutableField.RULE_WEIGHTS -> DeltaValue.OfWeights(
                json.decodeFromString(ListSerializer(SurfacingWeight.serializer()), raw),
            )

            MutableField.RULE_FILTER -> DeltaValue.OfFilter(
                json.decodeFromString(SurfacingFilter.serializer(), raw),
            )

            MutableField.VAULT_SURFACING_PREFS -> DeltaValue.OfSurfacingPrefs(
                json.decodeFromString(SurfacingPrefs.serializer(), raw),
            )
        }
    }

    private fun quoted(text: String): String = JsonPrimitive(text).toString()

    private fun unquote(text: String): String = json.parseToJsonElement(text).jsonPrimitive.content

    companion object {
        const val OP_CREATE = "create"
        const val OP_CHANGE = "change"
        const val OP_REMOVE = "remove"
        const val OP_EVENT = "event"

        const val KIND_ITEM = "item"
        const val KIND_RELATIONSHIP = "relationship"
        const val KIND_RULE = "rule"
        const val KIND_VAULT = "vault"

        private const val NULL = "null"
    }
}
