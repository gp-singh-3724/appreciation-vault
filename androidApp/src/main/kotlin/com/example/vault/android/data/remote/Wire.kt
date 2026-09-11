package com.example.vault.android.data.remote

import com.example.vault.shared.model.BlackoutDate
import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.CollectionId
import com.example.vault.shared.model.CollectionState
import com.example.vault.shared.model.Consent
import com.example.vault.shared.model.EventDatePrecision
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.ItemBody
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.ItemType
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.MediaId
import com.example.vault.shared.model.MediaObject
import com.example.vault.shared.model.MediaRef
import com.example.vault.shared.model.MediaState
import com.example.vault.shared.model.ModerationState
import com.example.vault.shared.model.Person
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.PromptId
import com.example.vault.shared.model.Provenance
import com.example.vault.shared.model.QuietHours
import com.example.vault.shared.model.Relationship
import com.example.vault.shared.model.RelationshipKind
import com.example.vault.shared.model.RelationshipPermission
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.SurfacingChannel
import com.example.vault.shared.model.SurfacingFilter
import com.example.vault.shared.model.SurfacingPrefs
import com.example.vault.shared.model.SurfacingRule
import com.example.vault.shared.model.SurfacingRuleId
import com.example.vault.shared.model.SurfacingWeight
import com.example.vault.shared.model.TimeOfDay
import com.example.vault.shared.model.TimeZoneId
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Tombstone
import com.example.vault.shared.model.TombstoneReason
import com.example.vault.shared.model.Vault
import com.example.vault.shared.model.VaultCollection
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.model.Visibility
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Postgres rows, decoded.
 *
 * The local schema is deliberately not the Postgres schema — Postgres is normalised, multi-tenant
 * and authoritative; the local one is a single-user denormalised read cache. **This file is where
 * the two are allowed to diverge**, and it is the only place that knows both shapes.
 *
 * Decoding goes through [JsonObject] rather than `@Serializable` DTOs on purpose: the server
 * projection carries columns this client has no local home for (`body_sealed`, `body_key_version`,
 * `submitted_via_link_id`, `duration_ms`), and a strict DTO would either have to name them all or
 * break the day one is added. Reading fields by name breaks on neither.
 *
 * Nothing here logs. The values passing through are message bodies.
 */
internal object Wire {

    val json: Json = Json { encodeDefaults = true; ignoreUnknownKeys = true; explicitNulls = false }

    // -- primitives ---------------------------------------------------------------------------

    /** `JsonNull` is itself a `JsonPrimitive`, so it has to be ruled out before `.content`. */
    fun JsonObject.str(key: String): String? {
        val element = this[key] ?: return null
        if (element is JsonNull) return null
        return (element as? JsonPrimitive)?.content
    }

    fun JsonObject.requireStr(key: String): String =
        str(key) ?: throw IllegalArgumentException("missing column")

    fun JsonObject.bool(key: String, default: Boolean): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull ?: default

    fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

    fun JsonObject.int(key: String): Int? = long(key)?.toInt()

    fun JsonObject.stamp(key: String): Timestamp? = str(key)?.let {
        // Postgres emits '-infinity' for a never-set purge horizon; that is not an instant.
        if (it.endsWith("infinity")) null else Timestamp.parse(it)
    }

    fun JsonObject.requireStamp(key: String): Timestamp =
        stamp(key) ?: throw IllegalArgumentException("missing stamp")

    fun JsonObject.date(key: String): CalendarDate? = str(key)?.let { CalendarDate.parse(it) }

    /** Postgres `time` arrives as `HH:MM:SS`; [TimeOfDay.parse] reads the first five characters. */
    fun JsonObject.timeOfDay(key: String): TimeOfDay? = str(key)?.let { TimeOfDay.parse(it) }

    fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

    // -- entities -----------------------------------------------------------------------------

    /**
     * `public.item` → [Item].
     *
     * Body is `jsonb {what_happened, why_it_mattered}` — two columns all the way down, never one
     * `body_text` (`PROMPTS.md` §2). `body_sealed` is the envelope-encrypted future of the same
     * object; when it is present and `body` is not, there is nothing this build can read, so the
     * item arrives with a null body and renders as a photo-only card rather than as an error.
     */
    fun item(row: JsonObject): Item {
        val body = row.obj("body")
        return Item(
            id = ItemId(row.requireStr("id")),
            vaultId = VaultId(row.requireStr("vault_id")),
            type = ItemType.fromWireName(row.requireStr("type")),
            authorPersonId = row.str("author_person_id")?.let(::PersonId),
            authoredByOwner = row.bool("authored_by_owner", false),
            provenance = Provenance.fromWireName(row.requireStr("provenance")),
            body = body?.let {
                ItemBody(
                    whatHappened = it.str("what_happened").orEmpty(),
                    whyItMattered = it.str("why_it_mattered").orEmpty(),
                )
            },
            bodyLang = LanguageTag(row.str("body_lang") ?: "en"),
            collectionId = row.str("collection_id")?.let(::CollectionId),
            promptId = PromptId(row.requireStr("prompt_id")),
            promptVersion = row.int("prompt_version") ?: 1,
            createdAt = row.requireStamp("created_at"),
            eventDate = row.date("event_date"),
            eventDatePrecision = EventDatePrecision.fromWireName(
                row.str("event_date_precision") ?: "unknown",
            ),
            visibility = Visibility.fromWireName(row.str("visibility") ?: "normal"),
            moderationState = ModerationState.fromWireName(row.str("moderation_state") ?: "pending"),
            revealedAt = row.stamp("revealed_at"),
            consent = Consent(
                surfaceableUnprompted = row.bool("consent_surfaceable_unprompted", true),
                printable = row.bool("consent_printable", true),
                authorRevocable = row.bool("consent_author_revocable", false),
                // receipt_token_hash is in no GRANT at all — it is the contributor's revocation
                // credential and no other party has any business reading it. Absent by design.
                revocationReceiptHash = null,
            ),
            media = emptyList(),
            updatedAt = row.requireStamp("updated_at"),
            // The same column, untouched. `requireStamp` above has already proved it parses;
            // this is the string the server will be asked to compare against itself.
            updatedAtWire = row.requireStr("updated_at"),
        )
    }

    /**
     * `public.tombstone` → [Tombstone], for `entity = 'item'` only.
     *
     * The server tombstones media, links and relationships too; those have no [Tombstone] shape on
     * this side because [com.example.vault.shared.sync.LocalWriter.applyTombstone] deletes an
     * *item*. Returning null for them is correct — the cursor still advances over the row, so the
     * stream stays gap-free, and the rows they name are cleaned up by the sync of their own tables.
     *
     * `entity_id`, not `id`: `id` is the tombstone's own primary key.
     */
    fun tombstone(row: JsonObject): Tombstone? {
        if (row.str("entity") != "item") return null
        return Tombstone(
            id = ItemId(row.requireStr("entity_id")),
            vaultId = VaultId(row.requireStr("vault_id")),
            deletedAt = row.requireStamp("deleted_at"),
            updatedAt = row.requireStamp("updated_at"),
            reason = TombstoneReason.fromWireName(row.requireStr("reason")),
        )
    }

    /**
     * `public.media_object` → [MediaObject].
     *
     * The column names differ on purpose (`width_px`/`height_px` server-side), and `byte_size`,
     * `mime` and `content_hash` are nullable until a blob is actually uploaded — the local model
     * wants them non-null, so a pending blob gets empty placeholders. It is `state` that says
     * whether the bytes exist, not the presence of a hash.
     */
    fun media(row: JsonObject): MediaObject = MediaObject(
        id = MediaId(row.requireStr("id")),
        vaultId = VaultId(row.requireStr("vault_id")),
        r2Key = row.requireStr("r2_key"),
        contentHash = row.str("content_hash").orEmpty(),
        byteSize = row.long("byte_size") ?: 0L,
        mime = row.str("mime") ?: "application/octet-stream",
        width = row.int("width_px"),
        height = row.int("height_px"),
        state = MediaState.fromWireName(row.str("state") ?: "pending"),
        wrappedObjectKey = row.str("wrapped_object_key"),
        keyVersion = row.int("key_version") ?: 1,
        purgeAfter = row.stamp("purge_after"),
        updatedAt = row.requireStamp("updated_at"),
    )

    /** `public.item_media` → the join, as `(itemId, ref)`. */
    fun itemMedia(row: JsonObject): Pair<ItemId, MediaRef> =
        ItemId(row.requireStr("item_id")) to MediaRef(
            mediaId = MediaId(row.requireStr("media_id")),
            ordinal = row.int("ordinal") ?: 0,
        )

    fun person(row: JsonObject): Person = Person(
        id = PersonId(row.requireStr("id")),
        displayName = row.str("display_name").orEmpty(),
        timezone = TimeZoneId(row.str("timezone") ?: "UTC"),
        locale = LanguageTag(row.str("locale") ?: "en"),
        // `has_account` is not in the sync_people projection; a person who is in this vault's
        // relationships either signed up or did not, and the vault app never renders that fact.
        hasAccount = row.bool("has_account", false),
    )

    fun relationship(row: JsonObject): Relationship = Relationship(
        vaultId = VaultId(row.requireStr("vault_id")),
        personId = PersonId(row.requireStr("person_id")),
        kind = RelationshipKind.fromWireName(row.str("kind") ?: "contributor"),
        state = RelationshipState.fromWireName(row.str("state") ?: "active"),
        permissions = row.arr("permissions")
            ?.mapNotNull { element ->
                runCatching { RelationshipPermission.fromWireName(element.jsonPrimitive.content) }
                    .getOrNull()
            }
            ?.toSet()
            .orEmpty(),
        surfaceableUnpromptedDefault = row.bool("surfaceable_unprompted_default", true),
        updatedAt = row.requireStamp("updated_at"),
    )

    fun collection(row: JsonObject): VaultCollection = VaultCollection(
        id = CollectionId(row.requireStr("id")),
        organizerPersonId = PersonId(row.requireStr("organizer_person_id")),
        recipientPersonId = PersonId(row.requireStr("recipient_person_id")),
        recipientVaultId = VaultId(row.requireStr("recipient_vault_id")),
        occasion = row.str("occasion").orEmpty(),
        deadlineAt = row.stamp("deadline_at"),
        revealLocalDate = row.date("reveal_local_date")
            ?: throw IllegalArgumentException("collection without reveal intent"),
        revealLocalTime = row.timeOfDay("reveal_local_time") ?: TimeOfDay.MIDNIGHT,
        revealTimezone = TimeZoneId(row.str("reveal_timezone") ?: "UTC"),
        // Derived server-side and recomputed nightly. Display only; never recomputed here.
        revealAt = row.stamp("reveal_at"),
        state = CollectionState.fromWireName(row.str("state") ?: "draft"),
        paid = row.bool("paid", false),
        currency = row.str("currency"),
        paymentProvider = row.str("payment_provider"),
        paymentRef = row.str("payment_ref"),
        updatedAt = row.requireStamp("updated_at"),
    )

    /**
     * `public.surfacing_rule` → [SurfacingRule], weights supplied separately.
     *
     * Weights live in their own table server-side, keyed on `(rule_id, authored_by_owner, type)`,
     * because keying on type alone cannot express `FEATURES.md` §1.1's own goal: a friend's note
     * and the owner's note to self are the same type and must not weigh the same. They are folded
     * back in here, and [SurfacingRule.DEFAULT_WEIGHTS] stands in when the server has none — that
     * default already ranks others' words above the owner's own.
     *
     * `min_gap_hours` has no server column: rotation is device-local, because "when did *this*
     * phone last show this" is not a fact any other device can answer.
     */
    fun rule(row: JsonObject, weights: List<SurfacingWeight>): SurfacingRule {
        val start = row.timeOfDay("quiet_hours_start")
        val end = row.timeOfDay("quiet_hours_end")
        return SurfacingRule(
            id = SurfacingRuleId(row.requireStr("id")),
            vaultId = VaultId(row.requireStr("vault_id")),
            channel = SurfacingChannel.fromWireName(row.requireStr("channel")),
            enabled = row.bool("enabled", false),
            filter = decodeFilter(row["filter"]),
            weights = weights.ifEmpty { SurfacingRule.DEFAULT_WEIGHTS },
            quietHours = if (start != null && end != null) QuietHours(start, end) else null,
            blackoutDates = decodeBlackouts(row["blackout_dates"]),
            minGapHours = 72,
            updatedAt = row.requireStamp("updated_at"),
        )
    }

    fun weight(row: JsonObject): Pair<SurfacingRuleId, SurfacingWeight>? {
        val ruleId = row.str("rule_id") ?: return null
        val type = row.str("type") ?: return null
        return SurfacingRuleId(ruleId) to SurfacingWeight(
            authoredByOwner = row.bool("authored_by_owner", false),
            type = ItemType.fromWireName(type),
            // numeric(6,3) on the wire; the model's weight is an ordering key, not a measurement.
            weight = (row["weight"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() ?: 1,
        )
    }

    /**
     * `public.vault` → [Vault].
     *
     * Fetched by a granted table read rather than through `sync_pull`, which has no `vault` entity.
     * It matters that this arrives at all: `surfacing_prefs` carries the owner's master switch and
     * the timezone every quiet-hours and blackout decision is made in. Without it a second device
     * would sit on `UTC` forever and make those decisions hours off, silently.
     */
    fun vault(row: JsonObject): Vault {
        val prefs = row.obj("surfacing_prefs")
        return Vault(
            id = VaultId(row.requireStr("id")),
            ownerPersonId = PersonId(row.requireStr("owner_person_id")),
            surfacingPrefs = SurfacingPrefs(
                unpromptedEnabled = prefs?.bool("unprompted_enabled", false) ?: false,
                includeOwnMaterial = prefs?.bool("include_own_material", true) ?: true,
                timezone = TimeZoneId(prefs?.str("timezone") ?: "UTC"),
            ),
            changeClock = row.stamp("change_clock") ?: Timestamp.EPOCH,
            syncEpoch = row.long("sync_epoch") ?: 1L,
            purgedBefore = row.stamp("purged_before"),
            updatedAt = row.stamp("updated_at") ?: Timestamp.EPOCH,
        )
    }

    // -- tolerant jsonb decoding ---------------------------------------------------------------

    /**
     * `filter` is free-shaped jsonb server-side. A shape this build does not understand decodes to
     * [SurfacingFilter.NONE] — "no restriction" — rather than throwing, because throwing here would
     * abort the whole pull over a settings blob that the vault app does not yet write.
     */
    private fun decodeFilter(element: JsonElement?): SurfacingFilter {
        val obj = element as? JsonObject ?: return SurfacingFilter.NONE
        return runCatching { json.decodeFromJsonElement(SurfacingFilter.serializer(), obj) }
            .getOrElse { SurfacingFilter.NONE }
    }

    /**
     * Blackout dates carry a recurrence per entry; a flat date list protects the first death
     * anniversary and then fails on precisely the day the feature exists for. An entry that cannot
     * be read is dropped rather than defaulted — a wrong blackout is worse than a missing one only
     * in one direction, and this is the direction where the owner still gets asked.
     */
    private fun decodeBlackouts(element: JsonElement?): List<BlackoutDate> {
        val array = element as? JsonArray ?: return emptyList()
        return runCatching {
            json.decodeFromJsonElement(ListSerializer(BlackoutDate.serializer()), array)
        }.getOrElse {
            array.mapNotNull { entry ->
                runCatching {
                    json.decodeFromJsonElement(BlackoutDate.serializer(), entry.jsonObject)
                }.getOrNull()
            }
        }
    }
}
