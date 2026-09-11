package com.example.vault

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.example.vault.android.data.db.TestVault
import com.example.vault.android.data.db.TestVault.VAULT
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.android.data.repo.VaultRepository
import com.example.vault.android.ui.model.AddKind
import com.example.vault.android.ui.model.AddOutcome
import com.example.vault.android.ui.model.NewItem
import com.example.vault.shared.db.VaultDatabase
import com.example.vault.shared.model.ItemBody
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.FixedClock
import com.example.vault.shared.platform.UuidGenerator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * "Keep this", from the composer's draft to the row the reader serves.
 *
 * `OwnItemAttributionTest` holds the repository's half. This holds the **wiring** — the half that
 * was actually broken on the device, where `AppVaultHost.newItem` wrote
 * `authorPersonId = if (draft.authoredByOwner) ownerPersonId else null` and threw away a name the
 * screen had just promised to keep: *"These are their words, not yours. The vault keeps that
 * difference."*
 *
 * The photo half of [AppVaultHost.add] cannot be reached from a JVM test — it needs
 * `android.graphics` to decode, which is why the decode lives in `media.PhotoEncoder` and
 * everything below it (`MediaIngest`, the blob store, the rows) is tested without a device. What is
 * asserted here is the branch that decides whether a staged photo is kept at all.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppVaultHostAddTest {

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

    private fun host(scope: CoroutineScope, repository: VaultRepository) = AppVaultHost(
        repository = repository,
        // No photo path on the JVM: `OwnerPhotos` decodes through `android.graphics`.
        photos = null,
        vaultId = VAULT,
        ownerPersonId = TestVault.OWNER,
        bodyLang = LanguageTag.EN,
        scope = scope,
        clock = clock,
        uuids = SequentialUuids(),
    )

    // ---------------------------------------------------------------------------------------

    /** The device bug, from the composer's side. */
    @Test
    fun `a saved message keeps the name the owner typed`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val repo = repository(io)
        val host = host(CoroutineScope(backgroundScope.coroutineContext + io), repo)

        host.add(
            NewItem(
                kind = AddKind.SAVED_MESSAGE,
                body = ItemBody("You always knew when to call", ""),
                photo = null,
                attributedTo = "Aunt Rina",
            ),
        )

        val id = repo.readingOrder.first().single()
        val served = assertNotNull(repo.item(id).first())
        assertEquals("Aunt Rina", served.authorDisplayName)
        assertEquals(false, served.authoredByOwner, "her words keep their tier")
        assertEquals(listOf("Aunt Rina"), repo.contributors.first().map { it.displayName })
    }

    /** A note to self is the owner's, and creates nobody. */
    @Test
    fun `the owner's own note is attributed to the owner and invents no contributor`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val repo = repository(io)
        val host = host(CoroutineScope(backgroundScope.coroutineContext + io), repo)

        host.add(
            NewItem(
                kind = AddKind.NOTE,
                body = ItemBody("I finished it", "It took a year"),
                photo = null,
            ),
        )

        val id = repo.readingOrder.first().single()
        val served = assertNotNull(repo.item(id).first())
        assertEquals(TestVault.OWNER, served.authorPersonId)
        assertTrue(served.authoredByOwner)
        assertEquals(emptyList(), repo.contributors.first(), "nobody wrote this but the owner")
    }

    /** A saved message with the name left blank is still keepable, and still nobody's. */
    @Test
    fun `a saved message with no name kept as before`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val repo = repository(io)
        val host = host(CoroutineScope(backgroundScope.coroutineContext + io), repo)

        host.add(
            NewItem(
                kind = AddKind.SAVED_MESSAGE,
                body = ItemBody("Thank you", ""),
                photo = null,
                attributedTo = null,
            ),
        )

        val id = repo.readingOrder.first().single()
        val served = assertNotNull(repo.item(id).first())
        assertEquals(null, served.authorPersonId)
        assertEquals(emptyList(), repo.contributors.first())
    }

    /**
     * The database refuses the write.
     *
     * Two things have to be true and neither was. The owner has to be **told** — a "Keep this" that
     * wrote nothing is a lost item, and the composer had already dismissed itself saying otherwise.
     * And the throw must not escape the coroutine: [AppVaultHost] launches every action the owner
     * takes on one shared scope, so an escaping exception used to cancel it and leave the host
     * inert — every later save, every "Read one", every archive silently doing nothing, with no
     * crash and no message to say why. See `VaultWriteScope`.
     */
    @Test
    fun `a database that will not take the item reports the loss and leaves the host working`() =
        runTest {
            val io = UnconfinedTestDispatcher(testScheduler)
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            VaultDatabase.Schema.create(driver)
            val vault = VaultDatabase(driver)
            val repo = VaultRepository(
                db = vault,
                vaultId = VAULT,
                outbox = OutboxStore(vault),
                clock = clock,
                uuids = SequentialUuids(),
                io = io,
            )
            // A scope of its own, so that "did this survive" is a question with an answer. The
            // real one is process-lifetime and belongs to nobody's composition.
            val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
            val host = host(scope, repo)

            // The vault file has gone out from under the app: an ejected card, a database the
            // platform closed, a disk with nothing left on it.
            driver.close()

            host.add(NewItem(kind = AddKind.NOTE, body = ItemBody("I finished it", ""), photo = null))
            advanceUntilIdle()

            assertEquals(AddFailure.NOT_WRITTEN, host.addFailure, "the owner is told it was lost")
            assertTrue(scope.isActive, "and the host can still be used afterwards")
        }

    // ── the composer waits for the commit ───────────────────────────────────────────────────
    //
    // `VaultScreens.AddYourOwn` used to drop the draft and pop to the vault on the tap, before the
    // transaction ran. It now acts only on `AddOutcome.Kept`, and these hold the host's side of
    // that contract: `Keeping` from the tap, `Kept` only once the row is in, `NotKept` otherwise.

    @Test
    fun `keep this is Keeping from the tap and Kept only once the row has landed`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val repo = repository(io)
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val host = host(scope, repo)

        host.add(NewItem(kind = AddKind.NOTE, body = ItemBody("I finished it", ""), photo = null))

        assertEquals(
            AddOutcome.Keeping(AddKind.NOTE),
            host.addOutcome,
            "held from the tap itself, before anything has suspended",
        )
        assertEquals(AddOutcome.Keeping(AddKind.NOTE), host.content.add, "and the screens see it")

        advanceUntilIdle()

        assertEquals(AddOutcome.Kept(AddKind.NOTE), host.addOutcome)
        assertEquals(1, repo.readingOrder.first().size, "and now the row is there")

        host.acknowledgeAdd()
        assertEquals(null, host.addOutcome)
    }

    @Test
    fun `a database that will not take the item reports NotKept for the draft's own kind`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        VaultDatabase.Schema.create(driver)
        val vault = VaultDatabase(driver)
        val repo = VaultRepository(
            db = vault,
            vaultId = VAULT,
            outbox = OutboxStore(vault),
            clock = clock,
            uuids = SequentialUuids(),
            io = io,
        )
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val host = host(scope, repo)
        driver.close()

        host.add(
            NewItem(
                kind = AddKind.SAVED_MESSAGE,
                body = ItemBody("You always knew when to call", ""),
                photo = null,
                attributedTo = "Aunt Rina",
            ),
        )
        advanceUntilIdle()

        assertEquals(
            AddOutcome.NotKept(AddKind.SAVED_MESSAGE, AddFailure.NOT_WRITTEN),
            host.addOutcome,
            "the composer holding these words is told, by kind, that they are still its only copy",
        )
    }

    @Test
    fun `with no vault open, keep this is refused rather than swallowed`() = runTest {
        val host = AppVaultHost(
            repository = null,
            photos = null,
            vaultId = null,
            ownerPersonId = null,
            bodyLang = LanguageTag.EN,
            scope = backgroundScope,
            clock = clock,
            uuids = SequentialUuids(),
        )

        host.add(NewItem(kind = AddKind.NOTE, body = ItemBody("I finished it", ""), photo = null))

        assertEquals(AddOutcome.NotKept(AddKind.NOTE, AddFailure.NOT_WRITTEN), host.addOutcome)
    }

    private class SequentialUuids : UuidGenerator {
        private var n = 0
        override fun newUuid(): String = "cccccccc-0000-0000-0000-%012d".format(++n)
    }
}
