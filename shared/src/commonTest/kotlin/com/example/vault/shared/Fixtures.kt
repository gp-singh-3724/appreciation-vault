package com.example.vault.shared

import com.example.vault.shared.model.Consent
import com.example.vault.shared.model.Item
import com.example.vault.shared.model.ItemBody
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.ItemType
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.MediaObject
import com.example.vault.shared.model.ModerationState
import com.example.vault.shared.model.Person
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.PromptIds
import com.example.vault.shared.model.Provenance
import com.example.vault.shared.model.Relationship
import com.example.vault.shared.model.SurfacingRule
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Tombstone
import com.example.vault.shared.model.Vault
import com.example.vault.shared.model.VaultCollection
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.sync.LocalStore
import com.example.vault.shared.sync.LocalWriter
import com.example.vault.shared.sync.ServerStamp
import com.example.vault.shared.sync.SyncState

internal val VAULT = VaultId("vault-1")
internal val OWNER = PersonId("person-owner")
internal val FRIEND = PersonId("person-friend")

internal fun at(millis: Long): Timestamp = Timestamp(millis)

/** A server stamp at millisecond precision, for pages a test builds by hand. */
internal fun stampAt(millis: Long): ServerStamp = ServerStamp.of(Timestamp(millis))

/**
 * The string PostgREST emits for an instant [micros] microseconds after the epoch: six fractional
 * digits and a numeric offset, e.g. `1970-01-01T00:00:00.500028+00:00`. This is the precision the
 * real server stamps at, and the precision [FakeServer] therefore stamps at.
 */
internal fun microIso(micros: Long): String {
    val millis = micros.floorDiv(1_000L)
    val rest = micros.mod(1_000L).toString().padStart(3, '0')
    return Timestamp(millis).toIso8601().dropLast(1) + rest + "+00:00"
}

/** A server stamp [micros] microseconds after the epoch, carried exactly as the wire would. */
internal fun stampMicros(micros: Long): ServerStamp = ServerStamp.parse(microIso(micros))

internal fun item(
    id: String,
    updatedAt: Long,
    authoredByOwner: Boolean = false,
    type: ItemType = ItemType.APPRECIATION,
    visibility: Visibility = Visibility.NORMAL,
    moderationState: ModerationState = ModerationState.APPROVED,
    revealedAt: Long? = 0L,
    author: PersonId? = FRIEND,
    surfaceable: Boolean = true,
): Item = Item(
    id = ItemId(id),
    vaultId = VAULT,
    type = type,
    authorPersonId = author,
    authoredByOwner = authoredByOwner,
    provenance = if (authoredByOwner) Provenance.SELF else Provenance.COLLECTED,
    body = ItemBody("you drove four hours and sat with me", "it was the right thing"),
    bodyLang = LanguageTag.EN,
    collectionId = null,
    promptId = if (authoredByOwner) PromptIds.SELF_NOTE else PromptIds.SHOWED_UP,
    promptVersion = 1,
    createdAt = at(updatedAt),
    revealedAt = revealedAt?.let { at(it) },
    visibility = visibility,
    moderationState = moderationState,
    consent = Consent.COLLECTED_DEFAULT.copy(surfaceableUnprompted = surfaceable),
    updatedAt = at(updatedAt),
)

/**
 * An in-memory [LocalStore] whose transaction is genuinely atomic: writes are staged and applied
 * only on normal return, so a test can assert that a failed page leaves the cursor untouched.
 */
internal class FakeLocalStore : LocalStore {

    val items = linkedMapOf<ItemId, Item>()
    val people = linkedMapOf<PersonId, Person>()
    val relationships = linkedMapOf<PersonId, Relationship>()
    val collections = linkedMapOf<String, VaultCollection>()
    val media = linkedMapOf<String, MediaObject>()
    val rules = linkedMapOf<String, SurfacingRule>()
    val tombstones = linkedMapOf<ItemId, Tombstone>()
    var vault: Vault? = null
    var syncState: SyncState? = null

    var commits = 0
    var rollbacks = 0

    /** Set to make the n-th staged write throw, to test rollback. */
    var failOnWriteNumber: Int? = null
    private var writeNumber = 0

    override fun readSyncState(vaultId: VaultId): SyncState? =
        syncState?.takeIf { it.vaultId == vaultId }

    override fun <T> transaction(body: LocalWriter.() -> T): T {
        val staged = StagingWriter()
        return try {
            val result = staged.body()
            staged.pending.forEach { it() }
            commits += 1
            result
        } catch (t: Throwable) {
            rollbacks += 1
            throw t
        }
    }

    private inner class StagingWriter : LocalWriter {
        val pending = mutableListOf<() -> Unit>()

        private fun stage(action: () -> Unit) {
            writeNumber += 1
            if (writeNumber == failOnWriteNumber) error("simulated local write failure")
            pending += action
        }

        override fun upsertVault(vault: Vault) = stage { this@FakeLocalStore.vault = vault }

        override fun upsertItem(item: Item) = stage { items[item.id] = item }

        override fun upsertPerson(person: Person) = stage { people[person.id] = person }

        override fun upsertRelationship(relationship: Relationship) =
            stage { relationships[relationship.personId] = relationship }

        override fun upsertCollection(collection: VaultCollection) =
            stage { collections[collection.id.value] = collection }

        override fun upsertMedia(media: MediaObject) =
            stage { this@FakeLocalStore.media[media.id.value] = media }

        override fun upsertSurfacingRule(rule: SurfacingRule) =
            stage { rules[rule.id.value] = rule }

        override fun applyTombstone(tombstone: Tombstone) = stage {
            tombstones[tombstone.id] = tombstone
            items.remove(tombstone.id)
        }

        override fun clearVault(vaultId: VaultId) = stage {
            items.clear(); people.clear(); relationships.clear()
            collections.clear(); media.clear(); rules.clear(); tombstones.clear()
            this@FakeLocalStore.vault = null
        }

        override fun writeSyncState(state: SyncState) = stage { syncState = state }
    }
}
