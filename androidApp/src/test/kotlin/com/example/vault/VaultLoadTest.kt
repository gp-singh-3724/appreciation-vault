package com.example.vault

import com.example.vault.android.data.db.TestVault
import com.example.vault.android.data.db.TestVault.VAULT
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.android.data.repo.VaultRepository
import com.example.vault.shared.model.LanguageTag
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.FixedClock
import com.example.vault.shared.platform.UuidGenerator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "I have not looked yet" is not "there is nothing here".
 *
 * ### The bug this pins
 *
 * Recorded on a device: every cold start of a **populated** vault rendered the empty state —
 * "There is nothing here yet. / Most people already have some of this saved somewhere." — for a
 * second to three and a half seconds before the real home screen appeared, offline and online
 * alike. A returning owner is told their vault is gone.
 *
 * The cause was a two-valued flag. `AppVaultHost` reported `hasAnything = false` from the moment
 * the composition started, and it starts long before `AppBootstrap.openVault` has loaded
 * SQLCipher's native library and unsealed a Keystore key — so the default of an **unopened**
 * database was indistinguishable from an empty one, and `VaultScreens.Home` branched straight into
 * the empty state. `TECH.md` C1 makes the local database the read source of truth; asserting what
 * it contains before reading it is the failure C1 calls total product failure.
 *
 * [VaultLoad] gives the unread state a name. These tests hold three things: that it is the
 * default, that only a real emission of `repo.hasContent` moves off it, and that `hasAnything` —
 * which the screens still consume — can never be true from it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VaultLoadTest {

    private val clock: Clock = FixedClock(Timestamp(1_700_000_000_000L))
    private val db = TestVault.database()

    private fun host(scope: CoroutineScope, repository: VaultRepository?) = AppVaultHost(
        repository = repository,
        photos = null,
        vaultId = VAULT,
        ownerPersonId = TestVault.OWNER,
        bodyLang = LanguageTag.EN,
        scope = scope,
        clock = clock,
        uuids = FixedUuids,
    )

    /**
     * The `io` dispatcher is the **test's own scheduler**, not a fresh one. `repo.hasContent` is a
     * SQLDelight flow that runs its query on this dispatcher; give it a scheduler `runTest` cannot
     * advance and the collection never runs, and every assertion below passes for the wrong
     * reason — reading UNKNOWN because nothing was ever asked.
     */
    private fun repository(io: CoroutineDispatcher) = VaultRepository(
        db = db,
        vaultId = VAULT,
        outbox = OutboxStore(db),
        clock = clock,
        uuids = FixedUuids,
        io = io,
    )

    // ---------------------------------------------------------------------------------------

    /** The first frame of a cold start. The vault is not open; nothing has been read. */
    @Test
    fun `a host with no vault open has not looked yet`() = runTest {
        val host = host(backgroundScope, repository = null)

        assertEquals(VaultLoad.UNKNOWN, host.load)
        assertFalse(
            host.content.hasAnything,
            "and it must not claim to hold anything either — unknown is unknown",
        )

        // Observing with no repository returns immediately and changes nothing: there is no
        // database to answer, so the honest state is still UNKNOWN rather than EMPTY.
        host.observe()
        assertEquals(VaultLoad.UNKNOWN, host.load)
    }

    /** A vault with nothing in it reaches EMPTY — but by being asked, not by default. */
    @Test
    fun `an empty vault reaches EMPTY only once the database has answered`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val host = host(backgroundScope, repository(io))
        assertEquals(VaultLoad.UNKNOWN, host.load, "before observe, nothing has been read")

        backgroundScope.launch(io) { host.observe() }

        assertEquals(VaultLoad.EMPTY, host.load)
        assertFalse(host.content.hasAnything)
    }

    /** The populated vault the device bug lied about. */
    @Test
    fun `a populated vault never passes through EMPTY`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val repo = repository(io)
        repo.addOwnItem(
            TestVault.item(
                id = "aaaaaaaa-0000-0000-0000-00000000000a",
                authoredByOwner = true,
                revealedAt = clock.now().epochMillis,
                createdAt = clock.now().epochMillis,
                stamp = clock.now().epochMillis,
            ),
        )

        val host = host(backgroundScope, repo)
        val seen = mutableListOf<VaultLoad>()
        seen += host.load

        backgroundScope.launch(io) { host.observe() }
        seen += host.load

        assertEquals(listOf(VaultLoad.UNKNOWN, VaultLoad.HAS_ITEMS), seen)
        assertTrue(host.content.hasAnything)
    }
}

private object FixedUuids : UuidGenerator {
    private var n = 0
    override fun newUuid(): String = "bbbbbbbb-0000-0000-0000-%012d".format(++n)
}
