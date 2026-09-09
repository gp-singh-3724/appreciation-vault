package com.example.vault

import android.net.Uri
import com.example.vault.android.data.db.TestVault
import com.example.vault.android.data.db.TestVault.VAULT
import com.example.vault.android.data.media.StagedPhoto
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.android.data.repo.VaultRepository
import com.example.vault.android.ui.model.AddKind
import com.example.vault.android.ui.model.NewItem
import com.example.vault.android.ui.model.PhotoRef
import com.example.vault.shared.model.ItemBody
import com.example.vault.shared.model.ItemId
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.MediaId
import com.example.vault.shared.model.MediaRef
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.FixedClock
import com.example.vault.shared.platform.UuidGenerator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The photograph, from "Keep this" to the blob that survives it.
 *
 * ### The bug this file exists for
 *
 * On a real emulator, three saves in four destroyed the photo the owner had just picked and wrote
 * the item anyway. The reader then showed a card with nothing on it but an attribution line, over
 * copy that said "Three people have written for you". Logcat had the shape of it:
 *
 * ```
 * E VAULTDIAG: photos.keep failed
 * E VAULTDIAG: java.io.IOException: could not promote staged media
 *     at com.example.vault.android.data.media.MediaBlobStore.promote(MediaBlobStore.kt:91)
 * ```
 *
 * `promote` throws that exactly when the staged file vanishes between its own `from.exists()` and
 * its `renameTo` — and what deleted it was the composer's own teardown. `onSave` called
 * `actions.onAdd(item)` and then, synchronously in the same frame, `closeComposer()`, which calls
 * `clearPickedPhoto()`, which launched `photos.forget(...)` on the *same* main-thread scope as the
 * add. The add was suspended in `MediaIngest.attach`'s `withContext(io)` at that instant, so the
 * forget ran first and deleted the only copy.
 *
 * None of the 135 JVM tests could see it: `AppVaultHost.photos` was `OwnerPhotos`, which needs a
 * `Context` and `android.graphics`, so the whole photo path was unreachable off a device.
 * [PickedPhotos] is the seam that makes it reachable, and [FakePhotos] below models the one rule
 * `MediaBlobStore` actually enforces — **a blob that has been forgotten cannot be promoted**.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppVaultHostPhotoTest {

    private val clock: Clock = FixedClock(Timestamp(1_700_000_000_000L))
    private val db = TestVault.database()

    private fun repository(io: CoroutineDispatcher) = VaultRepository(
        db = db,
        vaultId = VAULT,
        outbox = OutboxStore(db),
        clock = clock,
        uuids = SequentialUuids(),
        io = io,
    )

    private fun host(scope: CoroutineScope, repository: VaultRepository, photos: FakePhotos) =
        AppVaultHost(
            repository = repository,
            photos = photos,
            vaultId = VAULT,
            ownerPersonId = TestVault.OWNER,
            bodyLang = LanguageTag.EN,
            scope = scope,
            clock = clock,
            uuids = SequentialUuids(),
        )

    /**
     * The host's own coroutines run on a **queueing** dispatcher, not an unconfined one.
     *
     * That is the whole fidelity of these tests. On the device this scope is
     * `rememberCoroutineScope()`, which dispatches on the main thread: `add` and the teardown that
     * follows it are two queued coroutines that interleave at every suspension point. An
     * unconfined dispatcher would run `add` to completion inside the call itself and no ordering
     * bug could ever be expressed.
     *
     * A [Job] of its own rather than `backgroundScope`'s, because `advanceUntilIdle` is what drives
     * these tests and it does not run work that belongs to the background scope.
     */
    private fun TestScope.hostScope() = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())

    // ---------------------------------------------------------------------------------------

    /** The device bug, exactly as it happened: keep, then the composer tears itself down. */
    @Test
    fun `the composer's teardown cannot destroy the photo the save is keeping`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val repo = repository(io)
        val photos = FakePhotos()
        val host = host(hostScope(), repo, photos)

        val staged = photos.stage("aaaa1111")
        host.adoptStaged(staged)

        host.add(savedMessage(staged, words = ItemBody("", ""), from = "Sam"))
        // What `VaultScreens.closeComposer()` does, in the same frame as the tap on "Keep this".
        host.clearPickedPhoto()
        advanceUntilIdle()

        assertEquals(setOf("aaaa1111"), photos.stored, "the photo was kept, not deleted")
        assertEquals(emptySet(), photos.staging, "and it is no longer staged")
        assertNull(host.addFailure, "nothing failed, so nothing is reported")

        val id = repo.readingOrder.first().single()
        assertEquals(1, repo.item(id).first()?.mediaCount, "the item carries its photograph")
    }

    /**
     * The photograph was the item. If it cannot be kept, an empty card is not a lesser version of
     * it — it is the loss, dressed as a success.
     */
    @Test
    fun `a photo-only item is not written at all when the photo cannot be kept`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val repo = repository(io)
        val photos = FakePhotos().apply { failKeep = true }
        val host = host(hostScope(), repo, photos)

        val staged = photos.stage("bbbb2222")
        host.adoptStaged(staged)

        host.add(savedMessage(staged, words = ItemBody("", ""), from = "Sam"))
        advanceUntilIdle()

        assertEquals(emptyList(), repo.readingOrder.first(), "no empty card in the vault")
        assertEquals(AddFailure.NOTHING_KEPT_PHOTO_LOST, host.addFailure, "and the owner is told")
    }

    /** Words plus a photo that could not be kept: the words are worth keeping on their own. */
    @Test
    fun `the words survive a photo that cannot be kept, and the loss is reported`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val repo = repository(io)
        val photos = FakePhotos().apply { failKeep = true }
        val host = host(hostScope(), repo, photos)

        val staged = photos.stage("cccc3333")
        host.adoptStaged(staged)

        host.add(savedMessage(staged, words = ItemBody("You called at midnight", ""), from = "Sam"))
        advanceUntilIdle()

        val id = repo.readingOrder.first().single()
        val served = repo.item(id).first()
        assertEquals("You called at midnight", served?.whatHappened)
        assertEquals(0, served?.mediaCount, "the photograph is genuinely not there")
        assertEquals(AddFailure.PHOTO_NOT_KEPT, host.addFailure, "and it does not pretend it is")
    }

    /** "Remove this photo", then keep the words. The bytes go; the item is written without them. */
    @Test
    fun `a photo removed in the composer is forgotten and never attached`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val repo = repository(io)
        val photos = FakePhotos()
        val host = host(hostScope(), repo, photos)

        val staged = photos.stage("dddd4444")
        host.adoptStaged(staged)
        host.clearPickedPhoto()

        host.add(
            NewItem(
                kind = AddKind.NOTE,
                body = ItemBody("I finished it", "It took a year"),
                photo = null,
            ),
        )
        advanceUntilIdle()

        assertEquals(emptySet(), photos.staging, "the removed bytes are gone")
        assertEquals(emptySet(), photos.stored, "and were never promoted")
        val id = repo.readingOrder.first().single()
        assertEquals(0, repo.item(id).first()?.mediaCount)
    }

    /** Picking a second photo drops the first one's bytes, and only the second is kept. */
    @Test
    fun `replacing the picked photo forgets the one it replaced`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val repo = repository(io)
        val photos = FakePhotos()
        val host = host(hostScope(), repo, photos)

        host.adoptStaged(photos.stage("eeee5555"))
        val second = photos.stage("ffff6666")
        host.adoptStaged(second)

        host.add(savedMessage(second, words = ItemBody("", ""), from = "Nadia"))
        advanceUntilIdle()

        assertEquals(setOf("ffff6666"), photos.stored)
        assertEquals(emptySet(), photos.staging, "the replaced photo left nothing behind")
    }

    /** Keep with nothing in the composer: nothing is written, rather than an unreadable card. */
    @Test
    fun `an empty draft writes nothing`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val repo = repository(io)
        val photos = FakePhotos()
        val host = host(hostScope(), repo, photos)

        host.add(NewItem(kind = AddKind.NOTE, body = ItemBody("", ""), photo = null))
        advanceUntilIdle()

        assertEquals(emptyList(), repo.readingOrder.first())
        assertEquals(AddFailure.NOTHING_KEPT_EMPTY, host.addFailure)
    }

    /** [AppVaultHost.acknowledge] is the only way the failure clears. */
    @Test
    fun `a reported failure stays until it is acknowledged`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val repo = repository(io)
        val host = host(hostScope(), repo, FakePhotos())

        host.add(NewItem(kind = AddKind.NOTE, body = ItemBody("", ""), photo = null))
        advanceUntilIdle()
        assertTrue(host.addFailure != null)

        host.acknowledge()
        assertNull(host.addFailure)
    }

    // ---------------------------------------------------------------------------------------

    private fun savedMessage(staged: StagedPhoto, words: ItemBody, from: String) = NewItem(
        kind = AddKind.SAVED_MESSAGE,
        body = words,
        photo = PhotoRef(
            mediaId = staged.mediaId,
            aspectRatio = staged.aspectRatio,
            bitmap = null,
            description = "A photograph kept in this vault",
        ),
        attributedTo = from,
    )

    /**
     * The staging area and the store, as two sets.
     *
     * [keep] models `MediaBlobStore.promote`: it consumes the staged blob, and it **fails if the
     * blob is not there any more**, which is the exact failure the device produced. The `yield()`
     * stands in for `MediaIngest.attach`'s `withContext(io)` — the suspension point during which
     * the composer's teardown used to run.
     */
    private class FakePhotos : PickedPhotos {

        val staging = linkedSetOf<String>()
        val stored = linkedSetOf<String>()

        /** A full disk, or a database that will not take the rows. */
        var failKeep = false

        fun stage(id: String): StagedPhoto {
            staging += id
            return StagedPhoto(
                mediaId = MediaId(id),
                mime = "image/webp",
                byteSize = 2_048L,
                widthPx = 1_200,
                heightPx = 900,
                contentHash = "hash-$id",
                path = "/staging/$id.webp",
            )
        }

        override suspend fun pick(mediaId: MediaId, uri: Uri): StagedPhoto? =
            throw UnsupportedOperationException("the picker is Android's; see adoptStaged")

        override suspend fun keep(
            vaultId: VaultId,
            itemId: ItemId,
            staged: StagedPhoto,
        ): MediaRef {
            yield()
            if (failKeep) throw IOException("could not promote staged media")
            if (!staging.remove(staged.mediaId.value)) {
                throw IOException("could not promote staged media")
            }
            stored += staged.mediaId.value
            return MediaRef(mediaId = staged.mediaId, ordinal = 0)
        }

        override suspend fun forget(staged: StagedPhoto) {
            staging.remove(staged.mediaId.value)
        }

        override suspend fun sweep() {
            staging.clear()
        }
    }

    private class SequentialUuids : UuidGenerator {
        private var n = 0
        override fun newUuid(): String = "dddddddd-0000-0000-0000-%012d".format(++n)
    }
}
