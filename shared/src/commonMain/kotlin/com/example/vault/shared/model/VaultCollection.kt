package com.example.vault.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * `FEATURES.md` §3 `Collection` — an organizer-led gathering of messages for one occasion.
 *
 * Named [VaultCollection] in Kotlin only to stay out of `kotlin.collections.Collection`'s way.
 * The wire and SQL name is `collection`.
 *
 * **The reveal is stored as intent, never as an instant.** Governments change DST rules with
 * weeks of notice; an instant frozen months earlier fires an hour off, and near midnight that is
 * the wrong *day* (`TECH.md` §7.1 rule 2). [revealAt] is derived from the three intent fields and
 * recomputed nightly, so it is a cache and never the source of truth.
 */
@Serializable
data class VaultCollection(
    @SerialName("id") val id: CollectionId,
    @SerialName("organizer_person_id") val organizerPersonId: PersonId,
    @SerialName("recipient_person_id") val recipientPersonId: PersonId,
    @SerialName("recipient_vault_id") val recipientVaultId: VaultId,

    @SerialName("occasion") val occasion: String,
    @SerialName("deadline_at") val deadlineAt: Timestamp? = null,

    // ── the intent ──
    @SerialName("reveal_local_date") val revealLocalDate: CalendarDate,
    @SerialName("reveal_local_time") val revealLocalTime: TimeOfDay,
    @SerialName("reveal_timezone") val revealTimezone: TimeZoneId,

    /** Derived from the three fields above, recomputed nightly. Never authoritative. */
    @SerialName("reveal_at") val revealAt: Timestamp? = null,

    @SerialName("state") val state: CollectionState = CollectionState.DRAFT,

    /**
     * Payment gates *scheduling*, not firing (`STRATEGY.md` §3). Once a collection is scheduled
     * the reveal fires unconditionally — a refund is recoverable, a missed birthday is not.
     */
    @SerialName("paid") val paid: Boolean = false,
    @SerialName("currency") val currency: String? = null,
    @SerialName("payment_provider") val paymentProvider: String? = null,
    @SerialName("payment_ref") val paymentRef: String? = null,

    @SerialName("updated_at") val updatedAt: Timestamp = Timestamp.EPOCH,
)

/**
 * The contributor link. The secret itself is never stored — only its hash — so a database read
 * cannot mint a working link, and each link is revocable and rate-limitable on its own
 * (`TECH.md` §6).
 */
@Serializable
data class CollectionLink(
    @SerialName("collection_id") val collectionId: CollectionId,
    @SerialName("token_hash") val tokenHash: String,
    @SerialName("expires_at") val expiresAt: Timestamp? = null,
    @SerialName("revoked_at") val revokedAt: Timestamp? = null,
    @SerialName("max_submissions") val maxSubmissions: Int? = null,
    @SerialName("submission_count") val submissionCount: Int = 0,
)

/**
 * A blob on R2. A table, not an array on [Item]: an array cannot carry a foreign key, upload
 * state, byte size, content hash or key version, and the R2 flow needs all five
 * (`FEATURES.md` §3.1).
 */
@Serializable
data class MediaObject(
    @SerialName("id") val id: MediaId,
    @SerialName("vault_id") val vaultId: VaultId,
    @SerialName("r2_key") val r2Key: String,
    @SerialName("content_hash") val contentHash: String,
    @SerialName("byte_size") val byteSize: Long,
    @SerialName("mime") val mime: String,
    @SerialName("width") val width: Int? = null,
    @SerialName("height") val height: Int? = null,
    @SerialName("state") val state: MediaState = MediaState.PENDING,

    /** Envelope encryption: the per-vault data key, wrapped by KMS (`TECH.md` §6). */
    @SerialName("wrapped_object_key") val wrappedObjectKey: String? = null,
    @SerialName("key_version") val keyVersion: Int = 1,

    /** R2 grace period, so in-flight signed URLs do not 404 after a delete. */
    @SerialName("purge_after") val purgeAfter: Timestamp? = null,

    @SerialName("updated_at") val updatedAt: Timestamp = Timestamp.EPOCH,
) {
    /** Only an uploaded blob is worth asking R2 for. */
    val isReadable: Boolean get() = state == MediaState.UPLOADED
}
