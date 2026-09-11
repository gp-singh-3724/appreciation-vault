package com.example.vault.android.data.crypto

import java.security.KeyStoreException
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A Keystore hiccup is not a lost key.
 *
 * The bug: `VaultKeyStore.unseal` treated *any* failure to open the seal as "the key is gone",
 * cleared the sealed passphrase and the alias, minted a fresh one, and told `VaultDatabaseFactory`
 * to discard the database — which deleted `vault.db` and every photo beside it. Android documents
 * Keystore errors as retryable; on a mid-range phone after a reboot they are routine. For a device
 * that never signed in, that was the silent, unrecoverable loss of the only copy of the vault.
 *
 * Everything below runs on the JVM against the two seams the class was given for exactly this
 * purpose: where the sealed bytes live, and what the Keystore answers. No Android in it.
 */
class VaultKeyStoreTest {

    // ── the seams ───────────────────────────────────────────────────────────────────────────

    private class Prefs : SealedPassphraseStore {
        var stored: SealedPassphrase? = null
        var corrupt = false
        var clears = 0
        override fun read(): SealedPassphrase? {
            if (corrupt) throw SealedPassphraseCorruptException()
            return stored
        }
        override fun write(sealed: SealedPassphrase) {
            stored = sealed
        }
        override fun clear() {
            clears += 1
            stored = null
        }
    }

    /**
     * A wrapping key that "encrypts" by XOR with its own bytes and refuses bytes sealed under a
     * different key — the one property of AES/GCM this test needs.
     *
     * It honours the platform's real contract, not a kinder one: `existing()` answers null only
     * when [key] is null AND nothing is queued in [existingFailures]. A queued failure is thrown
     * regardless of whether the alias "would have enumerated" — which is exactly what Android's
     * `KeyStore.getKey` does (`UnrecoverableKeyException` for every error code but
     * `KEY_NOT_FOUND`), and exactly what `aliases()`/`containsAlias()` do not.
     */
    private class Keystore : WrappingKeys {
        var key: SecretKey? = SecretKeySpec(ByteArray(32) { 7 }, "AES")
        val existingFailures = ArrayDeque<Throwable>()
        val openFailures = ArrayDeque<Throwable>()
        val generateFailures = ArrayDeque<Throwable>()
        val sealFailures = ArrayDeque<Throwable>()
        var generated = 0
        var deleted = 0

        override fun existing(): SecretKey? {
            existingFailures.removeFirstOrNull()?.let { throw it }
            return key
        }

        override fun generate(): SecretKey {
            generateFailures.removeFirstOrNull()?.let { throw it }
            generated += 1
            return SecretKeySpec(ByteArray(32) { (generated + 40).toByte() }, "AES").also { key = it }
        }

        override fun delete() {
            deleted += 1
            key = null
        }

        override fun open(key: SecretKey, sealed: SealedPassphrase): ByteArray {
            openFailures.removeFirstOrNull()?.let { throw it }
            if (!sealed.nonce.contentEquals(key.encoded.copyOf(12))) throw AEADBadTagException("tag mismatch")
            return xor(sealed.bytes, key)
        }

        override fun seal(passphrase: ByteArray, key: SecretKey): SealedPassphrase {
            sealFailures.removeFirstOrNull()?.let { throw it }
            return SealedPassphrase(bytes = xor(passphrase, key), nonce = key.encoded.copyOf(12))
        }

        private fun xor(bytes: ByteArray, key: SecretKey): ByteArray =
            ByteArray(bytes.size) { i -> (bytes[i].toInt() xor key.encoded[i % key.encoded.size].toInt()).toByte() }
    }

    private val prefs = Prefs()
    private val keystore = Keystore()
    private val pauses = mutableListOf<Int>()

    private fun store() = VaultKeyStore(sealed = prefs, keys = keystore, pause = { pauses += it })

    /** A device that has run before: a passphrase sealed under the live key. */
    private fun sealed(): ByteArray {
        val passphrase = ByteArray(32) { (it * 3).toByte() }
        prefs.stored = keystore.seal(passphrase, keystore.key!!)
        return passphrase
    }

    // ── the regression ──────────────────────────────────────────────────────────────────────

    /** The finding, verbatim: a transient exception does not trigger discard. */
    @Test
    fun `a transient Keystore failure never discards the vault`() {
        val before = sealed()
        repeat(3) { keystore.existingFailures += ProviderException("Keystore operation failed") }

        assertFailsWith<VaultKeyUnavailableException> { store().unseal() }

        assertEquals(0, prefs.clears, "the sealed passphrase was left alone")
        assertNotNull(prefs.stored, "and is still there")
        assertEquals(0, keystore.deleted, "the alias was not touched")
        assertEquals(0, keystore.generated, "and no key was minted over it")
        // The proof that nothing was lost: the same bytes still open once the Keystore answers.
        assertContentEquals(before, store().unseal().passphrase)
    }

    @Test
    fun `a Keystore that answers on the second try opens the same vault`() {
        val before = sealed()
        keystore.existingFailures += KeyStoreException("daemon restarting")

        val key = store().unseal()

        assertContentEquals(before, key.passphrase)
        assertFalse(key.discardExistingDatabase, "nothing to discard: the seal opened")
        assertEquals(listOf(0), pauses, "one pause, before the retry that succeeded")
    }

    @Test
    fun `an unusable answer from the store is not proof either`() {
        sealed()
        // The alias enumerated but the entry would not read as a secret key. Odd, unproven.
        repeat(3) { keystore.existingFailures += IllegalStateException("alias present but unreadable") }

        assertFailsWith<VaultKeyUnavailableException> { store().unseal() }
        assertEquals(0, prefs.clears)
        assertEquals(0, keystore.deleted)
    }

    /**
     * The door the first fix left open. On Android, `aliases()` and `containsAlias()` answer
     * "absent" for *any* Keystore failure, so a store that would enumerate as empty is not a store
     * that has said the alias is gone. Here the fake's alias would enumerate as empty (`key = null`)
     * and the store throws the way `getKey` does for every error code but `KEY_NOT_FOUND`. That is
     * a non-answer, and a non-answer is retried — never a rename, never a `generate()` over an
     * alias that may be perfectly alive.
     */
    @Test
    fun `a store that will not answer is not an empty store`() {
        val before = sealed()
        keystore.key = null // what enumeration would report while the daemon is down
        repeat(3) { keystore.existingFailures += UnrecoverableKeyException("BACKEND_BUSY") }

        assertFailsWith<VaultKeyUnavailableException> { store().unseal() }

        assertEquals(0, keystore.deleted, "the alias was not deleted on a non-answer")
        assertEquals(0, keystore.generated, "and nothing was generated over it")
        assertEquals(0, prefs.clears)
        assertNotNull(prefs.stored, "the sealed passphrase is untouched")
        // The daemon comes back with the key it always had: the same vault opens.
        keystore.key = SecretKeySpec(ByteArray(32) { 7 }, "AES")
        val key = store().unseal()
        assertContentEquals(before, key.passphrase)
        assertFalse(key.discardExistingDatabase)
    }

    @Test
    fun `a transient failure while opening the cipher is retried, not treated as loss`() {
        val before = sealed()
        keystore.openFailures += ProviderException("TEE timed out")

        val key = store().unseal()

        assertContentEquals(before, key.passphrase)
        assertFalse(key.discardExistingDatabase)
    }

    // ── positive proof, and only positive proof ─────────────────────────────────────────────

    @Test
    fun `an alias the store itself reports absent is proof, and the file is set aside`() {
        val original = sealed()
        keystore.key = null

        val key = store().unseal()

        assertTrue(key.discardExistingDatabase, "the caller is told the file is unreadable")
        assertEquals(1, keystore.generated, "a fresh key was minted for the fresh passphrase")
        assertNotNull(prefs.stored, "and the fresh passphrase was sealed under it")
        assertEquals(0, prefs.clears, "by overwriting the old blob, never by clearing it first")
        assertContentEquals(key.passphrase, store().unseal().passphrase)
        assertFalse(original.contentEquals(key.passphrase))
    }

    // ── a recovery interrupted is a recovery resumed, never a vault stranded ────────────────

    /**
     * The second finding. Proof of loss and a Keystore hiccup arrive together — both are what a
     * reboot looks like — and the old code had cleared the sealed blob before the mint. When the
     * mint then failed, the next launch found no sealed material, took the first-run path, and
     * opened the old ciphertext with a brand-new passphrase: `file is not a database`, every
     * launch, forever, with `retry` unable to clear it. Now nothing is removed until the fresh
     * seal is written, so the next launch derives the same proof and finishes the job.
     */
    @Test
    fun `a mint that fails after proof of loss leaves the proof in place for the next launch`() {
        sealed()
        val original = prefs.stored!!
        keystore.key = null
        keystore.generateFailures += ProviderException("Keystore operation failed")

        assertFailsWith<VaultKeyUnavailableException> { store().unseal() }

        assertEquals(0, prefs.clears, "the sealed blob was not cleared ahead of a seal that failed")
        assertContentEquals(original.bytes, prefs.stored?.bytes, "and is still the original")
        assertContentEquals(original.nonce, prefs.stored?.nonce)

        // The Keystore answers on the next launch: the recovery completes, the file is set aside.
        val next = store().unseal()
        assertTrue(next.discardExistingDatabase, "the old ciphertext is still known to be unreadable")
        assertEquals(1, keystore.generated)
        assertContentEquals(next.passphrase, store().unseal().passphrase)
    }

    @Test
    fun `a seal that fails over a live key after proof of loss also leaves the proof in place`() {
        val other = SecretKeySpec(ByteArray(32) { 99 }, "AES")
        val original = keystore.seal(ByteArray(32), other).also { prefs.stored = it }
        keystore.sealFailures += ProviderException("TEE timed out")

        assertFailsWith<VaultKeyUnavailableException> { store().unseal() }

        assertEquals(0, prefs.clears)
        assertContentEquals(original.bytes, prefs.stored?.bytes)
        assertEquals(0, keystore.deleted, "the live key was not touched on the way to the failure")
        assertEquals(0, keystore.generated)

        val next = store().unseal()
        assertTrue(next.discardExistingDatabase)
        assertEquals(0, keystore.generated, "sealed over the live key, which was never replaced")
    }

    @Test
    fun `a store that will not answer during a mint is not a licence to generate`() {
        // Proof of loss of the kind that keeps the alias, met by a Keystore that then goes quiet.
        prefs.corrupt = true
        keystore.existingFailures += ProviderException("not ready")

        assertFailsWith<VaultKeyUnavailableException> { store().unseal() }

        assertEquals(0, keystore.generated, "no key is ever generated as a fallback to an exception")
        assertEquals(0, keystore.deleted)
    }

    @Test
    fun `sealed bytes a live key cannot open are proof, and the live key is kept`() {
        // A prefs file restored onto a different device: the alias is fine, the bytes are not its.
        val other = SecretKeySpec(ByteArray(32) { 99 }, "AES")
        prefs.stored = keystore.seal(ByteArray(32), other)

        val key = store().unseal()

        assertTrue(key.discardExistingDatabase)
        assertEquals(0, keystore.deleted, "a key that still works is never regenerated over")
        assertEquals(0, keystore.generated)
        // And the fresh passphrase opens under the live key, so the next launch is ordinary.
        assertContentEquals(key.passphrase, store().unseal().passphrase)
    }

    @Test
    fun `a sealed blob that no longer decodes is proof and keeps the alias`() {
        prefs.corrupt = true

        val key = store().unseal()

        assertTrue(key.discardExistingDatabase)
        assertEquals(0, keystore.deleted)
        assertEquals(0, prefs.clears, "replaced by the write, not cleared ahead of it")
        assertNotNull(prefs.stored)
    }

    // ── first run ───────────────────────────────────────────────────────────────────────────

    @Test
    fun `a first run mints and seals without discarding anything`() {
        keystore.key = null

        val key = store().unseal()

        assertFalse(key.discardExistingDatabase)
        assertEquals(1, keystore.generated)
        assertNotNull(prefs.stored)
    }

    @Test
    fun `a first run whose Keystore will not answer persists nothing`() {
        keystore.key = null
        keystore.existingFailures += ProviderException("not ready")

        assertFailsWith<VaultKeyUnavailableException> { store().unseal() }

        assertEquals(null, prefs.stored, "no half-state to trip over next time")
    }

    // ── the classification itself ───────────────────────────────────────────────────────────

    @Test
    fun `only three things count as proof`() {
        assertEquals(KeyLossProof.SEAL_UNOPENABLE, KeyLossProof.of(AEADBadTagException("")))
        assertEquals(KeyLossProof.SEAL_UNOPENABLE, KeyLossProof.of(SealedPassphraseCorruptException()))
        assertEquals(null, KeyLossProof.of(ProviderException("")))
        assertEquals(null, KeyLossProof.of(KeyStoreException("")))
        assertEquals(null, KeyLossProof.of(IllegalStateException("")))
        assertEquals(null, KeyLossProof.of(java.security.UnrecoverableKeyException("")))
    }
}
