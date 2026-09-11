package com.example.vault.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * The two-field scaffold, structured — never one `body_text` field.
 *
 * `PROMPTS.md` §2 fixes the shape at **two fields, fact first, significance second**, and the
 * labels change per anchor. Flattening the pair here would lose the distinction for the
 * one-at-a-time reader and for the printed book, and it is unrecoverable once written
 * (`FEATURES.md` §3.1).
 *
 * The *labels* are presentation and belong to the prompt anchor, not to the stored body. What is
 * stored is which half is which.
 */
@Serializable
data class ItemBody(
    @SerialName("what_happened") val whatHappened: String,
    @SerialName("why_it_mattered") val whyItMattered: String,
) {
    /** True when the contributor filled in neither half. Not a validation gate — see `PROMPTS.md` §4. */
    val isEmpty: Boolean get() = whatHappened.isBlank() && whyItMattered.isBlank()
}

/**
 * Consent, carried per item (`FEATURES.md` §2, P3). Retrofitting this is brutal, and it is what
 * makes estrangement and bereavement survivable rather than cruel.
 */
@Serializable
data class Consent(
    @SerialName("surfaceable_unprompted") val surfaceableUnprompted: Boolean,
    @SerialName("printable") val printable: Boolean,
    @SerialName("author_revocable") val authorRevocable: Boolean,
    /**
     * The hash of the receipt token issued to the contributor at submit time. Without it
     * [authorRevocable] is decorative: a contributor has no account and no other way back in
     * (`FEATURES.md` §3.1). The token itself is never stored, here or on the server.
     */
    @SerialName("revocation_receipt_hash") val revocationReceiptHash: String? = null,
) {
    companion object {
        /** What a collected message gets unless the contributor says otherwise. */
        val COLLECTED_DEFAULT: Consent = Consent(
            surfaceableUnprompted = true,
            printable = true,
            authorRevocable = true,
        )

        /** The owner's own material. Nobody else needs a revocation path into it. */
        val OWN_MATERIAL_DEFAULT: Consent = Consent(
            surfaceableUnprompted = true,
            printable = true,
            authorRevocable = false,
        )
    }
}

/** An ordered attachment. The join row of `ItemMedia`, denormalised onto the item. */
@Serializable
data class MediaRef(
    @SerialName("media_id") val mediaId: MediaId,
    @SerialName("ordinal") val ordinal: Int,
)

/**
 * The atom (`FEATURES.md` §2, P1). A birthday collection is one way an item comes into existence;
 * items stand alone with their own provenance.
 *
 * The three state columns are three different actors and are never collapsed:
 *
 * | column             | who writes it |
 * | ------------------ | ------------- |
 * | [visibility]       | the OWNER     |
 * | [moderationState]  | the ORGANIZER |
 * | [revealedAt]       | the CLOCK     |
 *
 * There is no `deleted` state here. Real removal is a [Tombstone], and archive/hide are not
 * removal (`TECH.md` §5.2).
 */
@Serializable
data class Item(
    @SerialName("id") val id: ItemId,
    @SerialName("vault_id") val vaultId: VaultId,
    @SerialName("type") val type: ItemType,

    /** Null when the author is genuinely unknown — an imported screenshot with no attribution. */
    @SerialName("author_person_id") val authorPersonId: PersonId?,

    /**
     * Stored, never derived from `authorPersonId == owner`. An imported screenshot is authored by
     * someone else but added by the owner; a note to self is both. The single most important flag
     * in the schema (`FEATURES.md` §3.1), because type-weighted surfacing hangs off it.
     */
    @SerialName("authored_by_owner") val authoredByOwner: Boolean,

    @SerialName("provenance") val provenance: Provenance,

    /** Null only for a pure-media item — a photo the owner added with nothing written on it. */
    @SerialName("body") val body: ItemBody?,

    @SerialName("body_lang") val bodyLang: LanguageTag,

    /** An item need NOT belong to a collection (P1). */
    @SerialName("collection_id") val collectionId: CollectionId?,

    /** Never null. Sentinels cover self-authored material — see [PromptIds]. */
    @SerialName("prompt_id") val promptId: PromptId,
    @SerialName("prompt_version") val promptVersion: Int,

    /** When it was written. */
    @SerialName("created_at") val createdAt: Timestamp,

    /** When the remembered thing happened. Different from [createdAt], and it matters. */
    @SerialName("event_date") val eventDate: CalendarDate? = null,
    @SerialName("event_date_precision") val eventDatePrecision: EventDatePrecision =
        EventDatePrecision.UNKNOWN,

    @SerialName("visibility") val visibility: Visibility = Visibility.NORMAL,
    @SerialName("moderation_state") val moderationState: ModerationState = ModerationState.PENDING,
    @SerialName("revealed_at") val revealedAt: Timestamp? = null,

    @SerialName("consent") val consent: Consent = Consent.COLLECTED_DEFAULT,
    @SerialName("media") val media: List<MediaRef> = emptyList(),

    /**
     * The commit-ordered stamp from the vault's `change_clock` (`TECH.md` §5.1). This is the
     * cursor key; it is allocated under the vault row lock and is *not* `now()`.
     */
    @SerialName("updated_at") val updatedAt: Timestamp,

    /**
     * The same stamp, **as the server wrote it** — character for character. Null for a row the
     * server has never stamped: an item the owner kept on this device that no pull has returned.
     *
     * [updatedAt] is milliseconds; a cursor stamp is microseconds. `push_item_fields` compares its
     * `p_observed_at` against the row at full precision, so a field delta measured against the
     * rounded value is stale against the very row it was made from, and the owner's hide is
     * dropped. This is what a delta says it was made against. Not serialised: it is a cache
     * carrier from the pull to the local row, never part of a create, an export or a fixture.
     */
    @Transient val updatedAtWire: String? = null,
) {
    /** Has the clock let this out yet? */
    fun isRevealedAt(now: Timestamp): Boolean {
        val at = revealedAt ?: return false
        return at <= now
    }

    /** Media in wire order. */
    fun orderedMedia(): List<MediaRef> = media.sortedBy { it.ordinal }
}

/**
 * Real removal, and nothing else. A tombstone carries no content — only
 * `(id, vault_id, deleted_at, updated_at, reason)`.
 *
 * This is a separate type from [Item] on purpose. There is no field on it that could carry a
 * body, so "tombstone an item to hide it" is not something the type system will let anyone
 * express (`TECH.md` §5.2).
 */
@Serializable
data class Tombstone(
    @SerialName("id") val id: ItemId,
    @SerialName("vault_id") val vaultId: VaultId,
    @SerialName("deleted_at") val deletedAt: Timestamp,
    @SerialName("updated_at") val updatedAt: Timestamp,
    @SerialName("reason") val reason: TombstoneReason,
)
