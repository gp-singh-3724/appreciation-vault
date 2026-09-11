package com.example.vault.android.data.db

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.CalendarDate
import com.example.vault.shared.model.CollectionId
import com.example.vault.shared.model.CollectionState
import com.example.vault.shared.model.Consent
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
import com.example.vault.shared.model.Relationship
import com.example.vault.shared.model.RelationshipKind
import com.example.vault.shared.model.RelationshipState
import com.example.vault.shared.model.SurfacingPrefs
import com.example.vault.shared.model.TimeZoneId
import com.example.vault.shared.model.TimeOfDay
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Vault
import com.example.vault.shared.model.VaultCollection
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.model.Visibility

/**
 * A real database, in memory, on the JVM.
 *
 * No Robolectric and no emulator: everything worth testing about the store — the transaction
 * boundary, the upsert column list, what the read queries filter — is SQL behaviour, and SQL
 * behaves the same here. The one thing this cannot cover is SQLCipher's own bundled SQLite
 * version, which is exactly why the driver carries that argument in a comment rather than a test.
 */
object TestVault {

    val VAULT: VaultId = VaultId("11111111-1111-1111-1111-111111111111")
    val ALICE: PersonId = PersonId("22222222-2222-2222-2222-222222222222")
    val OWNER: PersonId = PersonId("33333333-3333-3333-3333-333333333333")

    fun database(): VaultDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        VaultDatabase.Schema.create(driver)
        return VaultDatabase(driver)
    }

    fun vault(prefs: SurfacingPrefs = SurfacingPrefs.DEFAULT, stamp: Long = 1_000L): Vault = Vault(
        id = VAULT,
        ownerPersonId = OWNER,
        surfacingPrefs = prefs,
        syncEpoch = 1L,
        updatedAt = Timestamp(stamp),
    )

    fun person(id: PersonId = ALICE, name: String = "Alice"): Person =
        Person(id = id, displayName = name, timezone = TimeZoneId("Asia/Kolkata"))

    fun relationship(
        personId: PersonId = ALICE,
        state: RelationshipState = RelationshipState.ACTIVE,
        stamp: Long = 1_000L,
    ): Relationship = Relationship(
        vaultId = VAULT,
        personId = personId,
        kind = RelationshipKind.CONTRIBUTOR,
        state = state,
        updatedAt = Timestamp(stamp),
    )

    /** A revealed birthday collection for the owner's vault. Nothing about money: the product is free. */
    fun collection(id: String, updatedAt: Long = 1_000L): VaultCollection = VaultCollection(
        id = CollectionId(id),
        organizerPersonId = ALICE,
        recipientPersonId = OWNER,
        recipientVaultId = VAULT,
        occasion = "birthday",
        revealLocalDate = CalendarDate(2024, 3, 14),
        revealLocalTime = TimeOfDay(9, 0),
        revealTimezone = TimeZoneId("Asia/Kolkata"),
        revealAt = Timestamp(1_710_387_000_000L),
        state = CollectionState.REVEALED,
        updatedAt = Timestamp(updatedAt),
    )

    fun item(
        id: String,
        authoredByOwner: Boolean = false,
        visibility: Visibility = Visibility.NORMAL,
        moderation: ModerationState = ModerationState.APPROVED,
        revealedAt: Long? = 500L,
        createdAt: Long = 1_000L,
        stamp: Long = 1_000L,
        media: List<MediaRef> = emptyList(),
    ): Item = Item(
        id = ItemId(id),
        vaultId = VAULT,
        type = ItemType.APPRECIATION,
        authorPersonId = if (authoredByOwner) OWNER else ALICE,
        authoredByOwner = authoredByOwner,
        provenance = if (authoredByOwner) Provenance.SELF else Provenance.COLLECTED,
        body = ItemBody("what happened", "why it mattered"),
        bodyLang = LanguageTag.EN,
        collectionId = null,
        promptId = PromptId("anchor.showed_up"),
        promptVersion = 1,
        createdAt = Timestamp(createdAt),
        visibility = visibility,
        moderationState = moderation,
        revealedAt = revealedAt?.let(::Timestamp),
        consent = Consent.COLLECTED_DEFAULT,
        media = media,
        updatedAt = Timestamp(stamp),
    )

    fun media(id: String, stamp: Long = 1_000L): MediaObject = MediaObject(
        id = MediaId(id),
        vaultId = VAULT,
        r2Key = "vaults/$VAULT/$id",
        contentHash = "abc",
        byteSize = 2_048L,
        mime = "image/jpeg",
        state = MediaState.UPLOADED,
        updatedAt = Timestamp(stamp),
    )
}
