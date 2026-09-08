package com.example.vault.shared.model

import kotlinx.serialization.Serializable

/**
 * The one thing every identifier in this module has in common: it is opaque. An id names a row,
 * it does not describe one, so it is the only kind of string that is safe to put in a log line
 * (see [com.example.vault.shared.platform.LogFieldsBuilder]).
 */
sealed interface OpaqueId {
    val value: String
}

/**
 * Typed identifiers.
 *
 * `Item.author_person_id`, `Item.vault_id` and `Collection.recipient_vault_id` are all opaque
 * strings on the wire; confusing two of them is a silent cross-tenant bug, so they are distinct
 * types here and the compiler does the checking.
 */

@Serializable(with = PersonIdSerializer::class)
data class PersonId(override val value: String) : OpaqueId {
    init { require(value.isNotBlank()) { "PersonId must not be blank" } }
    override fun toString(): String = value
}

@Serializable(with = VaultIdSerializer::class)
data class VaultId(override val value: String) : OpaqueId {
    init { require(value.isNotBlank()) { "VaultId must not be blank" } }
    override fun toString(): String = value
}

@Serializable(with = ItemIdSerializer::class)
data class ItemId(override val value: String) : OpaqueId {
    init { require(value.isNotBlank()) { "ItemId must not be blank" } }
    override fun toString(): String = value
}

@Serializable(with = CollectionIdSerializer::class)
data class CollectionId(override val value: String) : OpaqueId {
    init { require(value.isNotBlank()) { "CollectionId must not be blank" } }
    override fun toString(): String = value
}

@Serializable(with = MediaIdSerializer::class)
data class MediaId(override val value: String) : OpaqueId {
    init { require(value.isNotBlank()) { "MediaId must not be blank" } }
    override fun toString(): String = value
}

@Serializable(with = SurfacingRuleIdSerializer::class)
data class SurfacingRuleId(override val value: String) : OpaqueId {
    init { require(value.isNotBlank()) { "SurfacingRuleId must not be blank" } }
    override fun toString(): String = value
}

/**
 * Which prompt anchor produced an item. `NOT NULL` everywhere, with sentinels for material the
 * owner added themselves — `FEATURES.md` §3.1: a nullable `prompt_id` makes the Stage 2 themes
 * `GROUP BY` silently drop every self-authored item.
 */
@Serializable(with = PromptIdSerializer::class)
data class PromptId(override val value: String) : OpaqueId {
    init { require(value.isNotBlank()) { "PromptId must not be blank" } }
    override fun toString(): String = value
}

/**
 * An id minted by a client while offline, used to make a push replay-safe
 * (`FEATURES.md` §3, `SurfacingEvent.client_event_id`).
 */
@Serializable(with = ClientEventIdSerializer::class)
data class ClientEventId(override val value: String) : OpaqueId {
    init { require(value.isNotBlank()) { "ClientEventId must not be blank" } }
    override fun toString(): String = value
}

internal object PersonIdSerializer :
    StringFormSerializer<PersonId>("PersonId", PersonId::value, ::PersonId)

internal object VaultIdSerializer :
    StringFormSerializer<VaultId>("VaultId", VaultId::value, ::VaultId)

internal object ItemIdSerializer :
    StringFormSerializer<ItemId>("ItemId", ItemId::value, ::ItemId)

internal object CollectionIdSerializer :
    StringFormSerializer<CollectionId>("CollectionId", CollectionId::value, ::CollectionId)

internal object MediaIdSerializer :
    StringFormSerializer<MediaId>("MediaId", MediaId::value, ::MediaId)

internal object SurfacingRuleIdSerializer :
    StringFormSerializer<SurfacingRuleId>("SurfacingRuleId", SurfacingRuleId::value, ::SurfacingRuleId)

internal object PromptIdSerializer :
    StringFormSerializer<PromptId>("PromptId", PromptId::value, ::PromptId)

internal object ClientEventIdSerializer :
    StringFormSerializer<ClientEventId>("ClientEventId", ClientEventId::value, ::ClientEventId)
