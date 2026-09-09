package com.example.vault.android.data.db

import com.example.vault.android.data.repo.VaultRepository
import com.example.vault.android.data.outbox.OutboxStore
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.SurfacingPrefs
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.TimeZoneId
import com.example.vault.shared.platform.Clock
import com.example.vault.shared.platform.FixedClock
import com.example.vault.shared.platform.systemUuidGenerator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The `vault` row on a device that has never synced.
 *
 * `LocalVaultExportSource.snapshot` returns null without it, and null is
 * `ExportResult.Failed(NothingToExport)` — so before this existed, "export everything, any time,
 * no account needed to keep it" produced an empty result on exactly the device that promise is
 * about. That path cannot be asserted from here (`ExportSource` composes its `vault.json` with
 * `org.json`, which is a throwing stub off a device), so what is asserted is the row it reads.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalVaultRowTest {

    private val db = TestVault.database()
    private val clock: Clock = FixedClock(Timestamp(1_700_000_000_000L))

    @Test
    fun `an unsynced vault gets a row the export source can read`() {
        assertTrue(LocalVaultRow.ensure(db, TestVault.VAULT, TestVault.OWNER, "Asia/Kolkata"))

        val row = assertNotNull(
            db.vaultQueries.selectVault(TestVault.VAULT.value).executeAsOneOrNull(),
            "the export source opens with exactly this query",
        )
        assertEquals(TestVault.OWNER.value, row.owner_person_id)
        assertEquals("Asia/Kolkata", row.prefs_timezone)
        assertFalse(row.prefs_unprompted_enabled, "nothing surfaces unprompted until asked")
        assertEquals(
            0L,
            row.updated_at,
            "updated_at is the SERVER's cursor stamp: zero, so the first pull wins the upsert",
        )
    }

    /** A row that has been synced is the server's. This never touches it. */
    @Test
    fun `an existing row is left exactly as it was`() {
        SqlDelightLocalStore(db, TestVault.VAULT).transaction {
            upsertVault(
                TestVault.vault(
                    prefs = SurfacingPrefs(
                        unpromptedEnabled = true,
                        timezone = TimeZoneId("Europe/Berlin"),
                    ),
                    stamp = 4_242L,
                ),
            )
        }

        assertFalse(LocalVaultRow.ensure(db, TestVault.VAULT, PersonId("someone-else"), "UTC"))

        val row = assertNotNull(db.vaultQueries.selectVault(TestVault.VAULT.value).executeAsOneOrNull())
        assertEquals(TestVault.OWNER.value, row.owner_person_id)
        assertEquals("Europe/Berlin", row.prefs_timezone)
        assertTrue(row.prefs_unprompted_enabled)
        assertEquals(4_242L, row.updated_at)
    }

    /**
     * The one behaviour that must not change: an absent vault row already read as
     * `unpromptedEnabled = false`, and the row this writes has to read the same way. Seeding a
     * vault is not consent to surface anything.
     */
    @Test
    fun `seeding the row does not turn unprompted surfacing on`() = runTest {
        val io = UnconfinedTestDispatcher(testScheduler)
        val repo = VaultRepository(
            db = db,
            vaultId = TestVault.VAULT,
            outbox = OutboxStore(db),
            clock = clock,
            uuids = systemUuidGenerator(),
            io = io,
        )
        val before = repo.surfacingPrefs.first()

        LocalVaultRow.ensure(db, TestVault.VAULT, TestVault.OWNER, "Asia/Kolkata")

        assertFalse(before.unpromptedEnabled)
        assertFalse(repo.surfacingPrefs.first().unpromptedEnabled)
        assertEquals(before.includeOwnMaterial, repo.surfacingPrefs.first().includeOwnMaterial)
    }
}
