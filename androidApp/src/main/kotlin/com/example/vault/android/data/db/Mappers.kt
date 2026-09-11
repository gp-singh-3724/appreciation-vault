package com.example.vault.android.data.db

import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.CollectionId
import com.example.vault.shared.model.Consent
import com.example.vault.shared.model.EventDatePrecision
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.ItemBody
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.ItemType
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.MediaId
import com.example.vault.shared.model.MediaState
import com.example.vault.shared.model.ModerationState
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.PromptId
import com.example.vault.shared.model.Provenance
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.surfacing.SurfacingCandidate
import com.example.vault.shared.db.Item as ItemRow
import com.example.vault.shared.db.Media_object as MediaRow
import com.example.vault.shared.db.SelectSurfacingCandidates as CandidateRow

/**
 * Row ↔ model, in one place.
 *
 * Every enum crosses as its `wireName`, which is the same text the server sends and the same text
 * the column stores — a row read out of the cache and a row read off the wire are byte-identical
 * (`Enums.kt`). Nothing here parses a body for display; the body columns are copied verbatim.
 */

internal fun Timestamp?.millis(): Long? = this?.epochMillis

internal fun Long?.timestamp(): Timestamp? = this?.let { Timestamp(it) }

internal fun CalendarDate?.iso(): String? = this?.toIso8601()

internal fun String?.calendarDate(): CalendarDate? =
    this?.takeIf { it.isNotBlank() }?.let { CalendarDate.parse(it) }

/**
 * The reader's item.
 *
 * Denormalised author fields ride along because the 3am read path must render one message from one
 * indexed row read, with no join and no second query (`TECH.md` C1).
 *
 * There is deliberately no count of anything on this type beyond [mediaCount], which is a layout
 * fact the renderer needs (one photo or three) and is never shown to the owner as a number
 * (`DESIGN.md` §13).
 */
data class VaultItem(
    val id: ItemId,
    val type: ItemType,
    val authorPersonId: PersonId?,
    val authorDisplayName: String?,
    val authorRelationshipState: RelationshipState?,
    val authoredByOwner: Boolean,
    val provenance: Provenance,
    val whatHappened: String?,
    val whyItMattered: String?,
    val bodyLang: LanguageTag,
    val promptId: PromptId,
    val collectionId: CollectionId?,
    val createdAt: Timestamp,
    val eventDate: CalendarDate?,
    val eventDatePrecision: EventDatePrecision,
    val visibility: Visibility,
    val moderationState: ModerationState,
    val revealedAt: Timestamp?,
    val consentPrintable: Boolean,
    val consentSurfaceableUnprompted: Boolean,
    /** How many photos hang off this item. A layout input, never rendered as a numeral. */
    val mediaCount: Int,
    val coverMediaId: MediaId?,
    val lastSurfacedAt: Timestamp?,
    val updatedAt: Timestamp,
) {
    /** True when there is something written. A pure-photo item is complete without one. */
    val hasBody: Boolean
        get() = !whatHappened.isNullOrBlank() || !whyItMattered.isNullOrBlank()

    val hasPhoto: Boolean get() = mediaCount > 0
}

internal fun ItemRow.toVaultItem(): VaultItem = VaultItem(
    id = ItemId(id),
    type = ItemType.fromWireName(type),
    authorPersonId = author_person_id?.let(::PersonId),
    authorDisplayName = author_display_name,
    authorRelationshipState = author_relationship_state?.let(RelationshipState::fromWireName),
    authoredByOwner = authored_by_owner,
    provenance = Provenance.fromWireName(provenance),
    whatHappened = body_what_happened,
    whyItMattered = body_why_it_mattered,
    bodyLang = LanguageTag(body_lang),
    promptId = PromptId(prompt_id),
    collectionId = collection_id?.let(::CollectionId),
    createdAt = Timestamp(created_at),
    eventDate = event_date.calendarDate(),
    eventDatePrecision = EventDatePrecision.fromWireName(event_date_precision),
    visibility = Visibility.fromWireName(visibility),
    moderationState = ModerationState.fromWireName(moderation_state),
    revealedAt = revealed_at.timestamp(),
    consentPrintable = consent_printable,
    consentSurfaceableUnprompted = consent_surfaceable_unprompted,
    mediaCount = media_count.toInt(),
    coverMediaId = cover_media_id?.let(::MediaId),
    lastSurfacedAt = last_surfaced_at.timestamp(),
    updatedAt = Timestamp(updated_at),
)

/**
 * The positional mapper, for the filtered projections.
 *
 * `selectReadable`, `selectReadableItem`, `selectByAuthor`, `selectForExport` and
 * `selectPrintable` are each `SELECT *` over `item` and each generates its own row type, identical
 * to `Item` except that `revealed_at` narrows to non-null. Rather than five near-identical
 * adapters, this one function is handed to every query's mapper overload: Kotlin's function
 * parameters are contravariant, so a mapper declared with `revealed_at: Long?` satisfies a
 * `(…, Long, …) -> T` expectation as well as a nullable one.
 *
 * If a column is ever added to `item`, this signature stops compiling — which is the point. A
 * silently-dropped column on the reader path is exactly the bug a hand-written `SELECT` list would
 * hide.
 */
@Suppress("LongParameterList")
internal fun vaultItemOf(
    id: String,
    vault_id: String,
    type: String,
    author_person_id: String?,
    authored_by_owner: Boolean,
    provenance: String,
    body_what_happened: String?,
    body_why_it_mattered: String?,
    body_lang: String,
    collection_id: String?,
    prompt_id: String,
    prompt_version: Long,
    created_at: Long,
    event_date: String?,
    event_date_precision: String,
    visibility: String,
    moderation_state: String,
    revealed_at: Long?,
    consent_surfaceable_unprompted: Boolean,
    consent_printable: Boolean,
    consent_author_revocable: Boolean,
    consent_receipt_hash: String?,
    author_display_name: String?,
    author_relationship_state: String?,
    author_surfaceable_default: Boolean,
    media_count: Long,
    cover_media_id: String?,
    last_surfaced_at: Long?,
    updated_at: Long,
    @Suppress("UNUSED_PARAMETER") updated_at_wire: String?,
): VaultItem = VaultItem(
    id = ItemId(id),
    type = ItemType.fromWireName(type),
    authorPersonId = author_person_id?.let(::PersonId),
    authorDisplayName = author_display_name,
    authorRelationshipState = author_relationship_state?.let(RelationshipState::fromWireName),
    authoredByOwner = authored_by_owner,
    provenance = Provenance.fromWireName(provenance),
    whatHappened = body_what_happened,
    whyItMattered = body_why_it_mattered,
    bodyLang = LanguageTag(body_lang),
    promptId = PromptId(prompt_id),
    collectionId = collection_id?.let(::CollectionId),
    createdAt = Timestamp(created_at),
    eventDate = event_date.calendarDate(),
    eventDatePrecision = EventDatePrecision.fromWireName(event_date_precision),
    visibility = Visibility.fromWireName(visibility),
    moderationState = ModerationState.fromWireName(moderation_state),
    revealedAt = revealed_at.timestamp(),
    consentPrintable = consent_printable,
    consentSurfaceableUnprompted = consent_surfaceable_unprompted,
    mediaCount = media_count.toInt(),
    coverMediaId = cover_media_id?.let(::MediaId),
    lastSurfacedAt = last_surfaced_at.timestamp(),
    updatedAt = Timestamp(updated_at),
)

/** The full model shape, for export. Same positional contract as [vaultItemOf]. */
@Suppress("LongParameterList")
internal fun exportItemOf(
    id: String,
    vault_id: String,
    type: String,
    author_person_id: String?,
    authored_by_owner: Boolean,
    provenance: String,
    body_what_happened: String?,
    body_why_it_mattered: String?,
    body_lang: String,
    collection_id: String?,
    prompt_id: String,
    prompt_version: Long,
    created_at: Long,
    event_date: String?,
    event_date_precision: String,
    visibility: String,
    moderation_state: String,
    revealed_at: Long?,
    consent_surfaceable_unprompted: Boolean,
    consent_printable: Boolean,
    consent_author_revocable: Boolean,
    consent_receipt_hash: String?,
    author_display_name: String?,
    author_relationship_state: String?,
    author_surfaceable_default: Boolean,
    media_count: Long,
    cover_media_id: String?,
    last_surfaced_at: Long?,
    updated_at: Long,
    updated_at_wire: String?,
): Item = Item(
    id = ItemId(id),
    vaultId = com.example.vault.shared.model.VaultId(vault_id),
    type = ItemType.fromWireName(type),
    authorPersonId = author_person_id?.let(::PersonId),
    authoredByOwner = authored_by_owner,
    provenance = Provenance.fromWireName(provenance),
    body = if (body_what_happened == null && body_why_it_mattered == null) {
        null
    } else {
        ItemBody(body_what_happened.orEmpty(), body_why_it_mattered.orEmpty())
    },
    bodyLang = LanguageTag(body_lang),
    collectionId = collection_id?.let(::CollectionId),
    promptId = PromptId(prompt_id),
    promptVersion = prompt_version.toInt(),
    createdAt = Timestamp(created_at),
    eventDate = event_date.calendarDate(),
    eventDatePrecision = EventDatePrecision.fromWireName(event_date_precision),
    visibility = Visibility.fromWireName(visibility),
    moderationState = ModerationState.fromWireName(moderation_state),
    revealedAt = revealed_at.timestamp(),
    consent = Consent(
        surfaceableUnprompted = consent_surfaceable_unprompted,
        printable = consent_printable,
        authorRevocable = consent_author_revocable,
        revocationReceiptHash = consent_receipt_hash,
    ),
    media = emptyList(),
    updatedAt = Timestamp(updated_at),
    updatedAtWire = updated_at_wire,
)

/** The full model shape, for export and for anything that needs the two body halves as a pair. */
internal fun ItemRow.toItem(vaultIdValue: String = vault_id): Item = Item(
    id = ItemId(id),
    vaultId = com.example.vault.shared.model.VaultId(vaultIdValue),
    type = ItemType.fromWireName(type),
    authorPersonId = author_person_id?.let(::PersonId),
    authoredByOwner = authored_by_owner,
    provenance = Provenance.fromWireName(provenance),
    body = if (body_what_happened == null && body_why_it_mattered == null) {
        null
    } else {
        ItemBody(body_what_happened.orEmpty(), body_why_it_mattered.orEmpty())
    },
    bodyLang = LanguageTag(body_lang),
    collectionId = collection_id?.let(::CollectionId),
    promptId = PromptId(prompt_id),
    promptVersion = prompt_version.toInt(),
    createdAt = Timestamp(created_at),
    eventDate = event_date.calendarDate(),
    eventDatePrecision = EventDatePrecision.fromWireName(event_date_precision),
    visibility = Visibility.fromWireName(visibility),
    moderationState = ModerationState.fromWireName(moderation_state),
    revealedAt = revealed_at.timestamp(),
    consent = Consent(
        surfaceableUnprompted = consent_surfaceable_unprompted,
        printable = consent_printable,
        authorRevocable = consent_author_revocable,
        revocationReceiptHash = consent_receipt_hash,
    ),
    media = emptyList(),
    updatedAt = Timestamp(updated_at),
)

/**
 * The surfacing engine's projection. No body columns cross this boundary at all — the engine ranks
 * on `(authored_by_owner, type)` and must not be able to see message content
 * (`SurfacingEngine`, `FEATURES.md` §3).
 */
internal fun CandidateRow.toCandidate(): SurfacingCandidate = SurfacingCandidate(
    itemId = ItemId(id),
    type = ItemType.fromWireName(type),
    authoredByOwner = authored_by_owner,
    authorPersonId = author_person_id?.let(::PersonId),
    visibility = Visibility.fromWireName(visibility),
    moderationState = ModerationState.fromWireName(moderation_state),
    revealedAt = Timestamp(revealed_at),
    surfaceableUnprompted = consent_surfaceable_unprompted,
    relationshipState = author_relationship_state?.let(RelationshipState::fromWireName),
    relationshipSurfaceableDefault = author_surfaceable_default,
    eventDate = event_date.calendarDate(),
    lastSurfacedAt = last_surfaced_at.timestamp(),
)

/** A photo, as the reader needs it: where the bytes are locally, or that they have not arrived. */
data class VaultPhoto(
    val id: MediaId,
    val mime: String,
    val widthPx: Int?,
    val heightPx: Int?,
    val state: MediaState,
    /**
     * Null until the prefetcher has the bytes. `DESIGN.md` §10: an item whose photo has not
     * arrived renders with a warm placeholder — never a grey box, never a spinner, and never a
     * blocked metadata path.
     */
    val localPath: String?,
) {
    val isReady: Boolean get() = localPath != null
}

internal fun MediaRow.toVaultPhoto(): VaultPhoto = VaultPhoto(
    id = MediaId(id),
    mime = mime,
    widthPx = width?.toInt(),
    heightPx = height?.toInt(),
    state = MediaState.fromWireName(state),
    localPath = local_path,
)
