package com.example.vault.android.data.media

import com.example.vault.android.data.db.SqlDelightLocalStore
import com.example.vault.android.data.db.TestVault
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.MediaId
import com.example.vault.shared.model.MediaState
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.platform.FixedClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The local half of an owner-added photo, end to end, on a real database and a real filesystem.
 *
 * No Robolectric and no emulator: everything worth testing here is SQL and file behaviour, and
 * both behave the same on the JVM. What this cannot cover is the decode — `PhotoEncoder` needs
 * `android.graphics` — which is exactly why the encode is a separate class and the arithmetic that
 * drives it is [com.example.vault.android.media.CompressionPlan], tested separately.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MediaIngestTest {

    private val root: File = Files.createTempDirectory("vault-media-test").toFile()
    private val db = TestVault.database()
    private val store = SqlDelightLocalStore(db, TestVault.VAULT)
    private val blobs = MediaBlobStore(root)
    private val clock = FixedClock(Timestamp(1_700_000_000_000L))
    private val ingest = MediaIngest(db, blobs, clock, UnconfinedTestDispatcher())

    private val mediaId = MediaId("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa")
    private val itemId = ItemId("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb")

    private val bytes = ByteArray(64) { it.toByte() }
    private val encoded = EncodedImage(bytes, "image/webp", widthPx = 1200, heightPx = 1600)

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun givenAnItem() {
        store.transaction { upsertItem(TestVault.item(itemId.value, authoredByOwner = true)) }
    }

    // ---------------------------------------------------------------------------------------

    /**
     * The gap M3 left: the composer showed a photo and nothing wrote it. This is the assertion
     * that the bytes now exist somewhere the reader can find them.
     */
    @Test
    fun `keeping a photo writes the blob, the media row and the link`() = runTest {
        givenAnItem()
        val staged = ingest.stage(mediaId, encoded)
        val ref = ingest.attach(TestVault.VAULT, itemId, staged)

        assertEquals(mediaId, ref.mediaId)
        assertEquals(0, ref.ordinal)

        val rows = db.mediaQueries.selectMediaForItem(itemId.value).executeAsList()
        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals(mediaId.value, row.id)
        assertEquals("image/webp", row.mime)
        assertEquals(bytes.size.toLong(), row.byte_size)
        assertEquals(1200L, row.width)
        assertEquals(1600L, row.height)

        val path = assertNotNull(row.local_path, "the blob has to be findable from the row")
        assertTrue(File(path).exists())
        assertTrue(bytes.contentEquals(File(path).readBytes()), "the stored bytes are the bytes")
    }

    /**
     * `state = 'pending'` is the schema's own word for "no object exists server-side yet", and it
     * is what keeps this row out of the prefetch queue — which wants `uploaded` with no local copy.
     * A photo that started here must never be queued for download.
     */
    @Test
    fun `an owner-added photo is pending, and the prefetcher leaves it alone`() = runTest {
        givenAnItem()
        val staged = ingest.stage(mediaId, encoded)
        ingest.attach(TestVault.VAULT, itemId, staged)

        val row = db.mediaQueries.selectMediaForItem(itemId.value).executeAsList().single()
        assertEquals(MediaState.PENDING.wireName, row.state)

        val queue = db.mediaQueries
            .selectPrefetchQueue(TestVault.VAULT.value, Long.MAX_VALUE, 100L)
            .executeAsList()
        assertTrue(queue.none { it.id == mediaId.value }, "a local photo is not a download")
    }

    /**
     * No key is invented. The real one is minted and signed by the server at upload time — a
     * client-chosen key is the hole `web/src/lib/server/media/tickets.ts` exists to close — so the
     * placeholder has to be impossible to mistake for one.
     */
    @Test
    fun `the object key is a marked placeholder, not a plausible bucket path`() = runTest {
        givenAnItem()
        val staged = ingest.stage(mediaId, encoded)
        ingest.attach(TestVault.VAULT, itemId, staged)

        val row = db.mediaQueries.selectMediaForItem(itemId.value).executeAsList().single()
        assertTrue(row.r2_key.startsWith(MediaIngest.LOCAL_KEY_PREFIX), row.r2_key)
    }

    /**
     * `updated_at` is a sync cursor stamp and only the server writes one. A local clock value here
     * would make the first pull that carries this row lose to it.
     */
    @Test
    fun `a local row claims no server stamp`() = runTest {
        givenAnItem()
        val staged = ingest.stage(mediaId, encoded)
        ingest.attach(TestVault.VAULT, itemId, staged)

        val row = db.mediaQueries.selectMediaForItem(itemId.value).executeAsList().single()
        assertEquals(0L, row.updated_at)
    }

    /** The hash on the row is the hash of the object, so it can be verified after an upload. */
    @Test
    fun `the content hash is the hash of the stored bytes`() = runTest {
        givenAnItem()
        val staged = ingest.stage(mediaId, encoded)
        assertEquals(MediaIngest.sha256Hex(bytes), staged.contentHash)

        ingest.attach(TestVault.VAULT, itemId, staged)
        val row = db.mediaQueries.selectMediaForItem(itemId.value).executeAsList().single()
        assertEquals(MediaIngest.sha256Hex(bytes), row.content_hash)
    }

    /**
     * A photo picked and then abandoned must leave nothing behind. The staging area is what makes
     * that a file deletion rather than a query nothing can express.
     */
    @Test
    fun `a picked photo the owner did not keep leaves no row and no file`() = runTest {
        val staged = ingest.stage(mediaId, encoded)
        assertTrue(File(staged.path).exists())

        ingest.discard(staged)

        assertFalse(File(staged.path).exists())
        assertEquals(
            0,
            db.mediaQueries.selectMediaForItem(itemId.value).executeAsList().size,
        )
    }

    /** A composer killed by the system leaves bytes nothing references. The sweep is unconditional. */
    @Test
    fun `the staging sweep drops what a killed composer left`() = runTest {
        val staged = ingest.stage(mediaId, encoded)
        assertTrue(File(staged.path).exists())

        ingest.sweepStaging()

        assertFalse(File(staged.path).exists())
    }

    /** Promotion moves the bytes; it does not leave a second copy in the staging area. */
    @Test
    fun `keeping a photo moves it out of staging`() = runTest {
        givenAnItem()
        val staged = ingest.stage(mediaId, encoded)
        ingest.attach(TestVault.VAULT, itemId, staged)

        assertFalse(File(staged.path).exists(), "the staged copy is gone")
        assertTrue(blobs.exists(mediaId, "image/webp"), "the stored copy is there")
    }

    /**
     * `VaultRepository.addOwnItem` re-upserts the same `item_media` row from `Item.media`. Both
     * statements have to be idempotent or the order of the two calls would matter.
     */
    @Test
    fun `attaching twice is the same as attaching once`() = runTest {
        givenAnItem()
        ingest.attach(TestVault.VAULT, itemId, ingest.stage(mediaId, encoded))
        // A replay: the same media id, the same item, staged again.
        ingest.attach(TestVault.VAULT, itemId, ingest.stage(mediaId, encoded))

        assertEquals(1, db.mediaQueries.selectMediaForItem(itemId.value).executeAsList().size)
    }

    /**
     * The replay that actually happens. `OwnerPhotos.keep` runs *before* `addOwnItem`, so a second
     * tap on Add — or a retry after `addOwnItem` threw — calls `attach` again with the **same**
     * [StagedPhoto], whose staged copy the first, successful attach already consumed. The photo
     * must survive that: nothing uploads it, `selectPrefetchQueue` skips a `pending` row, and a
     * blob destroyed here is destroyed for good.
     */
    @Test
    fun `attaching the same staged photo twice keeps the stored blob`() = runTest {
        givenAnItem()
        val staged = ingest.stage(mediaId, encoded)
        ingest.attach(TestVault.VAULT, itemId, staged)
        // The same StagedPhoto, not a re-staged one: its staging file is already gone.
        ingest.attach(TestVault.VAULT, itemId, staged)

        assertTrue(blobs.exists(mediaId, "image/webp"), "the stored blob survived the replay")

        val row = db.mediaQueries.selectMediaForItem(itemId.value).executeAsList().single()
        val path = assertNotNull(row.local_path, "the row still points at the blob")
        assertTrue(File(path).exists(), "and the file it points at is still there")
        assertTrue(bytes.contentEquals(File(path).readBytes()), "with the original bytes")
    }

    /** Nothing staged and nothing stored is a real failure, and stays one. */
    @Test
    fun `promoting bytes that were never staged fails`() = runTest {
        assertFailsWith<IOException> { blobs.promote(mediaId, "image/webp") }
    }

    /** The reader renders `item.cover_media_id`; a photo that is not the cover is not shown. */
    @Test
    fun `the first photo becomes the item's cover`() = runTest {
        givenAnItem()
        ingest.attach(TestVault.VAULT, itemId, ingest.stage(mediaId, encoded))

        // The mapper's type parameter is bound to `Any`, so a null cover comes back as an empty
        // string rather than as null — the same shape `MediaPrefetcher` reads it in.
        val cover = db.itemQueries
            .selectReadableItem(itemId.value, Long.MAX_VALUE) { _, _, _, _, _, _, _, _, _, _, _,
                _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, coverMediaId, _, _, _ ->
                coverMediaId.orEmpty()
            }
            .executeAsOneOrNull()
        assertEquals(mediaId.value, cover)
    }
}
