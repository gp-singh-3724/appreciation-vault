package com.example.vault

import com.example.vault.android.data.crypto.VaultKeyUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.security.ProviderException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Opening the vault cannot take the app down.
 *
 * `MainActivity`'s `LaunchedEffect` ran the open with no catch, so anything thrown between the
 * first frame and the SQLCipher connection — a Keystore `ProviderException`, which is a
 * `RuntimeException` the key path did not catch; a full disk; a damaged file; a split APK with no
 * `libsqlcipher.so` — was a crash on every launch, forever, with no route to the crisis resources.
 * [guardVaultOpen] is the seam `AppSession` now opens through; this is what it promises.
 */
class VaultOpenGuardTest {

    @Test
    fun `a Keystore that would not answer becomes a state, not a crash`() = runTest {
        val attempt = guardVaultOpen<Unit> { throw VaultKeyUnavailableException(ProviderException("x")) }
        assertEquals(VaultOpenAttempt.Failed(VaultOpenFailure.KEY_UNAVAILABLE), attempt)
    }

    @Test
    fun `a bare ProviderException from the Keystore is caught too`() = runTest {
        // The exact class the review named: a RuntimeException that nothing in the key path
        // caught, thrown from inside the Keystore provider.
        val attempt = guardVaultOpen<Unit> { throw ProviderException("Keystore operation failed") }
        assertEquals(VaultOpenAttempt.Failed(VaultOpenFailure.UNKNOWN), attempt)
    }

    @Test
    fun `a disk that will not read is storage`() = runTest {
        val attempt = guardVaultOpen<Unit> { throw IOException("ENOSPC") }
        assertEquals(VaultOpenAttempt.Failed(VaultOpenFailure.STORAGE), attempt)
    }

    @Test
    fun `a missing native library is named as such`() = runTest {
        val attempt = guardVaultOpen<Unit> { throw UnsatisfiedLinkError("libsqlcipher.so") }
        assertEquals(VaultOpenAttempt.Failed(VaultOpenFailure.NATIVE_LIBRARY), attempt)
    }

    @Test
    fun `an open that works is handed back whole`() = runTest {
        assertEquals(VaultOpenAttempt.Opened("the graph"), guardVaultOpen { "the graph" })
    }

    /** Cancellation is the caller being torn down, and must not be reported as a broken vault. */
    @Test
    fun `cancellation passes through`() = runTest {
        assertFailsWith<CancellationException> {
            guardVaultOpen<Unit> { throw CancellationException("composition left") }
        }
    }
}
