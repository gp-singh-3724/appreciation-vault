package com.example.vault.android.data.repo

import com.example.vault.android.data.LocalOnly
import com.example.vault.android.data.db.TestVault
import com.example.vault.android.data.db.TestVault.VAULT
import com.example.vault.android.data.media.MediaBlobStore
import com.example.vault.android.data.media.MediaIngest
import com.example.vault.android.data.media.EncodedImage
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.Consent
import com.example.vault.shared.model.ItemBody
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.ItemType
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.MediaId
import com.example.vault.shared.model.ModerationState
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.PromptId
import com.example.vault.shared.model.Provenance
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.Visibility
import com.example.vault.shared.model.Item
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.FixedClock
import com.example.vault.shared.platform.UuidGenerator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What survives "Keep this", other than the words.
 *
 * ### The two failures this file pins
 *
 * Both were found by running the app, not by running the suite, and both have the same shape as
 * the note-that-vanished: the composer accepts something, says it is kept, and writes nothing.
 *
 * 1. **The name.** The saved-message composer asks "Who wrote it" under the sentence *"These are
 *    their words, not yours. The vault keeps that difference"*, and the item was stored with
 *    `author_person_id = null`. The reader then rendered somebody else's message with no
 *    attribution at all, the People screen stayed empty, and the home headline went on saying
 *    "Nothing has been written for you yet."
 * 2. **The photo.** The composer previewed a picked image, offered "Choose a different photo" and
 *    "Remove this photo", and then wrote `media = emptyList()`. Two items kept with a photo left
 *    nothing on disk at all.
 *
 * Neither is visible to a test that stops at "the row was inserted", which is why every assertion
 * below reads back through the **same query the reader uses** — `selectReadableItem` and
 * `selectMediaForItem` — rather than through the write it just made.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OwnItemAttributionTest {

    private companion object {
        const val OPENED_AT = 1_700_000_000_000L
        const val SAVED = "dddddddd-0000-0000-0000-00000000000a"
        const val SECOND = "dddddddd-0000-0000-0000-00000000000b"
        const val OWN = "dddddddd-0000-0000-0000-00000000000c"
    }

    private val root: File = Files.createTempDirectory("vault-attribution-test").toFile()
    private val db: VaultDatabase = TestVault.database()
    private val clock: Clock = FixedClock(Timestamp(OPENED_AT))
    private val io: CoroutineDispatcher = UnconfinedTestDispatcher()

    private val repo = VaultRepository(
        db = db,
        vaultId = VAULT,
        outbox = OutboxStore(db),
        clock = clock,
        uuids = CountingUuids(),
        io = io,
    )

    private val ingest = MediaIngest(db, MediaBlobStore(root), clock, io)

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    // ---------------------------------------------------------------------------------------
    // The name
    // ---------------------------------------------------------------------------------------

    /** The device bug: "Aunt Rina" typed, "Keep this" tapped, and the reader shows no name. */
    @Test
    fun `a name typed into who wrote it comes back on the item the reader serves`() = runTest {
        val author = repo.localContributorNamed("Aunt Rina")
        assertNotNull(author, "a non-blank name must resolve to a person")

        repo.addOwnItem(savedMessage(SAVED, author))

        val served = repo.item(ItemId(SAVED)).first()
        assertNotNull(served, "the item the owner just kept must be readable")
        assertEquals(
            "Aunt Rina",
            served.authorDisplayName,
            "the reader's attribution line comes from this column and nowhere else",
        )
        assertEquals(false, served.authoredByOwner, "her words are not the owner's")
    }

    /** The People screen is a join over person + relationship. Half of it landing shows nobody. */
    @Test
    fun `the person the name created is listed among the people who have written`() = runTest {
        val author = assertNotNull(repo.localContributorNamed("Aunt Rina"))
        repo.addOwnItem(savedMessage(SAVED, author))

        val people = repo.contributors.first()
        assertEquals(listOf("Aunt Rina"), people.map { it.displayName })
        assertEquals(author, people.single().id)
        assertTrue(
            people.single().surfaceableUnpromptedDefault,
            "she starts where every contributor starts; the owner turns it off per person",
        )
    }

    /** Three messages from one person are one person. */
    @Test
    fun `the same name twice is the same person, whatever the spacing and case`() = runTest {
        val first = assertNotNull(repo.localContributorNamed("Aunt Rina"))
        val again = assertNotNull(repo.localContributorNamed("  aunt rina "))

        assertEquals(first, again)
        repo.addOwnItem(savedMessage(SAVED, first))
        repo.addOwnItem(savedMessage(SECOND, again))
        assertEquals(1, repo.contributors.first().size, "one person, two messages")
        assertEquals(
            listOf(ItemId(SECOND), ItemId(SAVED)),
            repo.itemsByAuthor(first).first(),
            "both messages are hers, newest first",
        )
    }

    /**
     * The id must be recognisable as one the server has never heard of.
     *
     * `public.item.author_person_id` is `references public.person (id) on delete restrict` and
     * `person_insert_self` forbids the owner from creating this row server-side, so a create that
     * carried this id would be rejected `400` → `INVALID` → **dropped**, and the owner's item would
     * exist on one phone and nowhere else. `SupabasePush.createItem` omits it on this predicate;
     * if the prefix ever stops being applied here, that guard silently stops guarding.
     */
    @Test
    fun `the minted person id is marked local so it can never reach the server`() = runTest {
        val author = assertNotNull(repo.localContributorNamed("Aunt Rina"))
        assertTrue(LocalOnly.isLocal(author), "expected a local-only id, got ${author.value}")
    }

    /** A blank field is not a person. The composer allows keeping a message with no name. */
    @Test
    fun `a blank name creates nobody`() = runTest {
        assertNull(repo.localContributorNamed("   "))
        assertEquals(emptyList(), repo.contributors.first())
    }

    /**
     * A name is not an identity.
     *
     * A *synced* contributor who happens to share the name is deliberately not reused: matching on
     * a string would let a typo attach the owner's screenshot to someone who never wrote it, and
     * blocking that person would then tombstone an item they had nothing to do with.
     */
    @Test
    fun `a synced person with the same name is not reused`() = runTest {
        db.partyQueries.upsertPerson(
            id = TestVault.ALICE.value,
            display_name = "Aunt Rina",
            timezone = "Asia/Kolkata",
            locale = "en",
            has_account = true,
        )
        db.partyQueries.upsertRelationship(
            vault_id = VAULT.value,
            person_id = TestVault.ALICE.value,
            kind = "contributor",
            state = "active",
            permissions = "",
            surfaceable_unprompted_default = true,
            updated_at = 1_000L,
        )

        val minted = assertNotNull(repo.localContributorNamed("Aunt Rina"))
        assertTrue(minted != TestVault.ALICE, "a shared name is not a shared identity")
        assertTrue(LocalOnly.isLocal(minted))
    }

    // ---------------------------------------------------------------------------------------
    // The photo
    // ---------------------------------------------------------------------------------------

    /**
     * The order `AppVaultHost.add` uses: the media rows are written first so the [MediaRef] can
     * ride on the item and therefore into the outbox create. This asserts the reader finds the
     * photo through `selectMediaForItem` afterwards — the query the card actually runs.
     */
    @Test
    fun `a photo kept with the item is on the item the reader serves`() = runTest {
        val bytes = ByteArray(48) { it.toByte() }
        val staged = ingest.stage(
            MediaId("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee"),
            EncodedImage(bytes, "image/webp", widthPx = 1200, heightPx = 1600),
        )
        val itemId = ItemId(OWN)
        val ref = ingest.attach(VAULT, itemId, staged)

        repo.addOwnItem(ownNote(OWN, listOf(ref)))

        val photos = repo.photos(itemId).first()
        assertEquals(1, photos.size, "the picture the composer showed must be on the card")
        val path = assertNotNull(photos.single().localPath, "the bytes must be somewhere")
        assertTrue(File(path).exists(), "and the file at that path must really exist")
        assertEquals(1200, photos.single().widthPx)

        val served = assertNotNull(repo.item(itemId).first())
        assertEquals(1, served.mediaCount, "the layout input for the photo frame")
    }

    /** Keeping the item without a photo must not conjure one. */
    @Test
    fun `an item kept with no photo has none`() = runTest {
        repo.addOwnItem(ownNote(OWN, emptyList()))
        assertEquals(emptyList(), repo.photos(ItemId(OWN)).first())
    }

    // ---------------------------------------------------------------------------------------

    /** What `AppVaultHost.newItem` builds for a saved message: not the owner's, and attributed. */
    private fun savedMessage(id: String, author: PersonId): Item = Item(
        id = ItemId(id),
        vaultId = VAULT,
        type = ItemType.SAVED_MESSAGE,
        authorPersonId = author,
        authoredByOwner = false,
        provenance = Provenance.IMPORTED,
        body = ItemBody("You always knew when to call", ""),
        bodyLang = LanguageTag.EN,
        collectionId = null,
        promptId = PromptId("import.screenshot"),
        promptVersion = 1,
        createdAt = clock.now(),
        visibility = Visibility.NORMAL,
        moderationState = ModerationState.APPROVED,
        revealedAt = clock.now(),
        consent = Consent.OWN_MATERIAL_DEFAULT,
        media = emptyList(),
        updatedAt = clock.now(),
    )

    private fun ownNote(id: String, media: List<com.example.vault.shared.model.MediaRef>): Item =
        Item(
            id = ItemId(id),
            vaultId = VAULT,
            type = ItemType.PHOTO,
            authorPersonId = TestVault.OWNER,
            authoredByOwner = true,
            provenance = Provenance.SELF,
            body = ItemBody("The day we moved in", ""),
            bodyLang = LanguageTag.EN,
            collectionId = null,
            promptId = PromptId("self.photo"),
            promptVersion = 1,
            createdAt = clock.now(),
            visibility = Visibility.NORMAL,
            moderationState = ModerationState.APPROVED,
            revealedAt = clock.now(),
            consent = Consent.OWN_MATERIAL_DEFAULT,
            media = media,
            updatedAt = clock.now(),
        )

    private class CountingUuids : UuidGenerator {
        private var n = 0
        override fun newUuid(): String = "ffffffff-0000-0000-0000-%012d".format(++n)
    }
}
