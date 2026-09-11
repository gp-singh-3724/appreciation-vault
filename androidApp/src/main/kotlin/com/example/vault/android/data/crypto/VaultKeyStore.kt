package com.example.vault.android.data.crypto

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The SQLCipher passphrase, and where it lives.
 *
 * `TECH.md` §6.3: server-side envelope encryption defends a stolen database snapshot and does
 * **nothing** for the plaintext SQLite file that is the read source of truth — on a phone that is
 * lost, rooted, backed up over ADB, or handed over at a border. That is the copy an attacker
 * actually reaches.
 *
 * ### The shape
 *
 * A 32-byte random passphrase is generated once and is **never** stored in the clear. It is
 * sealed with AES-256/GCM under a key that lives inside the Android Keystore and cannot be
 * exported from it — on hardware that has one, inside StrongBox. The sealed blob and its nonce
 * sit in `SharedPreferences`, which is useless without the Keystore key.
 *
 * Why a wrapped passphrase rather than using the Keystore key as the passphrase directly: a
 * Keystore key's raw bytes are not readable by design, and SQLCipher needs actual key material.
 * Wrapping is the standard resolution and it keeps the property that matters — the material is
 * only ever in memory, only ever after the OS has unsealed it for this app's uid.
 *
 * ### `setUserAuthenticationRequired` is deliberately OFF
 *
 * Required by `TECH.md` §6.3. The home-screen widget renders a message from a process that has no
 * user present and no way to prompt for one; requiring authentication would make the widget — the
 * whole 3am surface — unable to read at all. The trust boundary is the app sandbox plus the
 * device lock screen, and the widget process sits inside it.
 *
 * ### Nothing here is destroyed without proof
 *
 * This class used to treat *any* failure to open the seal as "the key is gone", and its caller
 * then deleted the database and every photo beside it. Android documents Keystore errors as
 * retryable — the daemon restarting, a TEE call timing out, a device still settling after boot —
 * so on a bad phone at 3am a hiccup that would have cleared itself in a second became the total,
 * silent, unrecoverable loss of a vault that, on a device that never signed in, existed nowhere
 * else. That is the one failure this product cannot have (`TECH.md` C3).
 *
 * So the rule is now: **discard only on positive proof, retry everything else, and even then set
 * the file aside rather than delete it.** The proof is [KeyLossProof]; the retries are [unseal];
 * the setting-aside is `VaultDatabaseFactory`. A failure that is not proof surfaces as
 * [VaultKeyUnavailableException], which the app renders as "try again" — never as an empty vault.
 */
class VaultKeyStore internal constructor(
    private val sealed: SealedPassphraseStore,
    private val keys: WrappingKeys,
    /** Between retries of a transient Keystore failure. Injected so a test does not sleep. */
    private val pause: (attempt: Int) -> Unit = { attempt -> Thread.sleep(RETRY_PAUSE_MS[attempt]) },
) {

    constructor(context: Context, prefsName: String = PREFS_NAME) : this(
        sealed = PrefsSealedPassphraseStore(context.applicationContext, prefsName),
        keys = AndroidKeystoreWrappingKeys(),
    )

    /**
     * The database passphrase, unsealing or minting it as needed.
     *
     * The returned [VaultKey.passphrase] is live key material. Hand it straight to SQLCipher and do
     * not copy it, log it, or put it anywhere it could be serialised.
     *
     * The second field is the half that makes a recovery real. Minting a fresh passphrase is only
     * half an answer: the file on disk is still ciphertext under the key that was lost, and SQLCipher
     * meeting it with a new key throws `file is not a database` on open — every launch, forever, with
     * no path out. So the caller is told which situation it is in and can set the unreadable file
     * aside before opening.
     *
     * @throws VaultKeyUnavailableException when the Keystore could not be used and nothing proves the
     *   key is gone. The sealed material and the alias are left exactly as they were; the next attempt
     *   may well succeed, and the caller must not treat this as an empty vault.
     */
    @Synchronized
    fun unseal(): VaultKey {
        val stored = try {
            sealed.read()
        } catch (_: SealedPassphraseCorruptException) {
            // The blob on disk is not one this class wrote. Whatever key exists, these bytes can
            // never become a passphrase again, so the file they belong to is unreadable — proof,
            // and of the kind that says nothing about the alias, which is therefore kept.
            return recoverFromLoss(Unsealed.Lost(KeyLossProof.SEAL_UNOPENABLE, aliasIsLive = true))
        } ?: return VaultKey(mintAndSeal(), discardExistingDatabase = false)

        var lastTransient: Throwable? = null
        for (attempt in 0 until MAX_ATTEMPTS) {
            if (attempt > 0) pause(attempt - 1)
            when (val outcome = tryOpen(stored)) {
                is Unsealed.Opened -> return VaultKey(outcome.passphrase, discardExistingDatabase = false)
                is Unsealed.Lost -> return recoverFromLoss(outcome)
                is Unsealed.Unavailable -> lastTransient = outcome.cause
            }
        }
        throw VaultKeyUnavailableException(lastTransient)
    }

    /** True once a passphrase exists. */
    fun hasPassphrase(): Boolean = sealed.read() != null

    // -----------------------------------------------------------------------------------------
    // Opening
    // -----------------------------------------------------------------------------------------

    private fun tryOpen(stored: SealedPassphrase): Unsealed {
        val key = try {
            keys.existing()
        } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
            return classify(failure)
        }
        // `existing()` returns null only when the store itself answered KEY_NOT_FOUND for the
        // alias. That is positive proof: the entry is gone, and no retry will bring it back. Every
        // other way of not getting a key is thrown, lands in `classify`, and is retried.
        if (key == null) return Unsealed.Lost(KeyLossProof.ALIAS_ABSENT, aliasIsLive = false)

        return try {
            Unsealed.Opened(keys.open(key, stored))
        } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
            classify(failure)
        }
    }

    private fun classify(failure: Throwable): Unsealed = when (val proof = KeyLossProof.of(failure)) {
        null -> Unsealed.Unavailable(failure)
        // An invalidated entry survives the invalidation and can neither decrypt nor encrypt;
        // sealing over it would throw. It is dead and is replaced. A tag failure under a key the
        // Keystore handed back perfectly happily is the opposite case: the key is alive and it is
        // the sealed bytes that are not its — a prefs file restored onto a different device.
        KeyLossProof.INVALIDATED -> Unsealed.Lost(proof, aliasIsLive = false)
        KeyLossProof.SEAL_UNOPENABLE -> Unsealed.Lost(proof, aliasIsLive = true)
        KeyLossProof.ALIAS_ABSENT -> Unsealed.Lost(proof, aliasIsLive = false)
    }

    /**
     * The key is provably gone. Mint a fresh passphrase and tell the caller the file is unreadable.
     *
     * The alias is regenerated only when it is dead or absent. A **live** alias is never replaced:
     * a key that still works is sealed over, because destroying working key material on the way
     * to a recovery is how a recovery becomes a second loss.
     *
     * The old sealed blob is **not** cleared first. [mintAndSeal] can still fail transiently — the
     * same restarting Keystore that just proved the loss — and if the blob had already been removed
     * the next launch would find no sealed material, take the first-run path, mint a passphrase
     * with `discardExistingDatabase = false`, and open the old ciphertext with it: `file is not a
     * database`, every launch, with nothing left anywhere that would ever set the file aside.
     * Leaving the blob in place means the next launch re-derives the same proof (an absent alias,
     * or bytes the live key cannot open) and completes the recovery instead. The write in
     * [mintAndSeal] overwrites both stored keys, so nothing is left behind once it succeeds.
     */
    private fun recoverFromLoss(loss: Unsealed.Lost): VaultKey {
        if (!loss.aliasIsLive) {
            try {
                keys.delete()
            } catch (_: GeneralSecurityException) {
                // Nothing to delete, or the store would not open. The generate below replaces the
                // alias either way; failing here must not fail the launch.
            } catch (_: IOException) {
            }
        }
        return VaultKey(mintAndSeal(), discardExistingDatabase = true)
    }

    /**
     * A fresh passphrase, sealed and persisted. Nothing is written or removed unless the seal
     * succeeded, so a transient failure here leaves whatever was stored exactly as it was — the
     * next attempt starts from the same facts and reaches the same answer.
     *
     * A wrapping key is generated **only** after [WrappingKeys.existing] has positively answered
     * null. If the store would not answer, that is not a licence to mint: generating over an alias
     * that may still be live is how the still-readable copy of a set-aside vault is destroyed in
     * the same breath as the file is renamed. The one exception is a key the store handed back and
     * then refused to run — `KeyPermanentlyInvalidatedException` from the cipher, the OS's own word
     * that the entry is dead — which is replaced.
     */
    private fun mintAndSeal(): ByteArray {
        val fresh = ByteArray(PASSPHRASE_BYTES).also { SecureRandom().nextBytes(it) }
        val key = try {
            keys.existing()
        } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
            throw VaultKeyUnavailableException(failure)
        }
        val sealedBytes = try {
            keys.seal(fresh, key ?: keys.generate())
        } catch (@Suppress("TooGenericExceptionCaught") failure: Throwable) {
            if (key != null && KeyLossProof.of(failure) == KeyLossProof.INVALIDATED) {
                // A present-but-dead alias, met on the sealing side. Replace it.
                try {
                    keys.delete()
                    keys.seal(fresh, keys.generate())
                } catch (@Suppress("TooGenericExceptionCaught") again: Throwable) {
                    throw VaultKeyUnavailableException(again)
                }
            } else {
                throw VaultKeyUnavailableException(failure)
            }
        }
        sealed.write(sealedBytes)
        return fresh
    }

    private sealed interface Unsealed {
        class Opened(val passphrase: ByteArray) : Unsealed
        class Lost(val proof: KeyLossProof, val aliasIsLive: Boolean) : Unsealed
        class Unavailable(val cause: Throwable) : Unsealed
    }

    companion object {
        /** 256 bits. SQLCipher takes raw key material of any length; this is the useful maximum. */
        private const val PASSPHRASE_BYTES = 32

        /**
         * Three tries, a second and a half in total. A Keystore that is restarting answers within
         * that; one that is genuinely broken will not answer in a minute either, and the owner is
         * better served by a screen that says "try again" than by a launch that hangs.
         */
        private const val MAX_ATTEMPTS = 3
        private val RETRY_PAUSE_MS = longArrayOf(250L, 1_000L)

        const val PREFS_NAME: String = "vault.key"
    }
}

/**
 * What [VaultKeyStore.unseal] produced.
 *
 * Two fields rather than a bare `ByteArray` because the passphrase alone is not enough to open a
 * database correctly: a *freshly minted* passphrase and an *existing* file are a combination that can
 * only fail, and the caller is the only place that can resolve it.
 */
class VaultKey internal constructor(
    /** Live key material. Hand it to SQLCipher, zero it, and never copy it anywhere else. */
    val passphrase: ByteArray,
    /**
     * True when sealed material existed and is **provably** unopenable, so [passphrase] is new.
     *
     * Any `vault.db` already on disk is ciphertext under a key that no longer exists and must be set
     * aside before opening — set aside, not deleted: `VaultDatabaseFactory` renames it, so that a
     * proof that turns out to have been wrong is a file that can be brought back rather than a
     * message that cannot.
     */
    val discardExistingDatabase: Boolean,
)

/**
 * The Keystore could not be used, and nothing proved the key is gone.
 *
 * Deliberately a checked-looking, named exception rather than a null: every caller has to decide
 * what to render, and the answer is never "an empty vault". `AppSession` turns it into the
 * vault-unavailable state, which reaches the crisis resources and offers a retry.
 */
class VaultKeyUnavailableException(cause: Throwable?) :
    RuntimeException("the vault key could not be unsealed right now", cause)

/**
 * The only three facts that count as proof the key is gone. Anything else is treated as transient.
 *
 * Android 13 documents Keystore errors as retryable, and on a mid-range phone they are routine:
 * `KeyStoreException`, `ProviderException`, `IllegalStateException`, a `null` key on a store
 * that would not enumerate. None of those is evidence about the alias. Treating them as loss is
 * exactly the bug this class was rewritten for.
 */
internal enum class KeyLossProof {
    /** `KeyPermanentlyInvalidatedException`: the OS itself says the entry can never be used again. */
    INVALIDATED,

    /**
     * A GCM tag failure under a key the Keystore returned and ran without complaint: the sealed
     * bytes are not this key's. Also a sealed blob that no longer decodes at all.
     */
    SEAL_UNOPENABLE,

    /** The store itself answered `KEY_NOT_FOUND` for the alias — not "it would not enumerate". */
    ALIAS_ABSENT,
    ;

    companion object {
        /** The proof [failure] constitutes, or null when it constitutes none. */
        fun of(failure: Throwable): KeyLossProof? = when (failure) {
            is KeyPermanentlyInvalidatedException -> INVALIDATED
            is AEADBadTagException -> SEAL_UNOPENABLE
            is SealedPassphraseCorruptException -> SEAL_UNOPENABLE
            else -> null
        }
    }
}

/** The stored blob is not something this class ever wrote. */
internal class SealedPassphraseCorruptException : GeneralSecurityException("corrupt sealed material")

/** The sealed passphrase and its nonce, as persisted. */
internal class SealedPassphrase(val bytes: ByteArray, val nonce: ByteArray)

/** Where the sealed passphrase lives. SharedPreferences on a device; a map in a test. */
internal interface SealedPassphraseStore {
    fun read(): SealedPassphrase?

    /** Replaces both stored halves atomically enough: a half-written pair is never observable. */
    fun write(sealed: SealedPassphrase)

    /**
     * Not part of any recovery. [VaultKeyStore] never clears; it only ever overwrites on a
     * successful seal, so a transient failure between "proof of loss" and "fresh seal" cannot
     * strand a database behind a passphrase nobody has.
     */
    fun clear()
}

/**
 * The Keystore operations, behind an interface so the decision logic above runs on a plain JVM.
 *
 * The contract that matters is on [existing]: it returns null **only** when the store itself
 * reported the alias as not found. Any failure to answer must be thrown, never turned into null —
 * a null here is read as proof, and acted on by renaming the database and regenerating the alias.
 *
 * **`KeyStore.aliases()` and `KeyStore.containsAlias()` must never be used as that proof.** On
 * Android both swallow every `android.security.KeyStoreException` — `getAliasesBatch` catches it,
 * logs "Failed to list keystore entries." and returns an empty array; `engineContainsAlias` goes
 * through `getKeyMetadata`, which returns null for *any* error code — so a Keystore daemon that is
 * restarting, or answering `BACKEND_BUSY` after boot, enumerates as "no aliases at all". The one
 * platform API that separates "not found" from "could not answer" is `KeyStore.getKey`: it
 * returns null only for `KEY_NOT_FOUND` and throws `UnrecoverableKeyException` for every other
 * error code. That is what [AndroidKeystoreWrappingKeys.existing] uses, and the only thing it may.
 */
internal interface WrappingKeys {
    /**
     * The wrapping key; null on positive absence only. Throws when the store cannot answer,
     * including `UnrecoverableKeyException`, which [KeyLossProof] classifies as transient.
     */
    fun existing(): SecretKey?

    fun generate(): SecretKey

    fun delete()

    /** AES/GCM open. Throws [AEADBadTagException] when the bytes are not this key's. */
    fun open(key: SecretKey, sealed: SealedPassphrase): ByteArray

    fun seal(passphrase: ByteArray, key: SecretKey): SealedPassphrase
}

// ── The Android implementations ──────────────────────────────────────────────────────────────

internal class PrefsSealedPassphraseStore(
    private val context: Context,
    private val prefsName: String,
) : SealedPassphraseStore {

    private val prefs: SharedPreferences
        get() = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    override fun read(): SealedPassphrase? {
        val sealed = prefs.getString(KEY_SEALED, null) ?: return null
        val nonce = prefs.getString(KEY_NONCE, null) ?: return null
        return SealedPassphrase(bytes = decode(sealed), nonce = decode(nonce))
    }

    override fun write(sealed: SealedPassphrase) {
        prefs.edit()
            .putString(KEY_SEALED, Base64Url.encode(sealed.bytes))
            .putString(KEY_NONCE, Base64Url.encode(sealed.nonce))
            .commit()
    }

    override fun clear() {
        prefs.edit().remove(KEY_SEALED).remove(KEY_NONCE).commit()
    }

    // Base64 without the platform class, so this is unit-testable off-device and cannot shift
    // under an API-level difference in android.util.Base64's flags.
    private fun decode(text: String): ByteArray =
        Base64Url.decode(text) ?: throw SealedPassphraseCorruptException()

    private companion object {
        const val KEY_SEALED = "sealed"
        const val KEY_NONCE = "nonce"
    }
}

/**
 * The real Keystore.
 *
 * @param alias the Keystore entry the wrapping key lives under. The app uses exactly one; the
 *   parameter exists so an on-device test can exercise this class against its own entry without
 *   deleting the vault's key out from under every other test in the run.
 */
internal class AndroidKeystoreWrappingKeys(
    private val alias: String = KEY_ALIAS,
) : WrappingKeys {

    /**
     * `getKey`, and nothing before it.
     *
     * This deliberately does **not** consult `aliases()` or `containsAlias()` first. Both of those
     * answer "absent" for any failure the Keystore has — see [WrappingKeys] — which would turn a
     * daemon restart into proof of loss, a renamed database, and a fresh key generated over the
     * still-live one. `getKey` is the one call whose null means `KEY_NOT_FOUND` and nothing else;
     * every other error code arrives as `UnrecoverableKeyException`, which propagates and is
     * retried.
     */
    override fun existing(): SecretKey? {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        val key = store.getKey(alias, null) ?: return null
        return key as? SecretKey
            // Present but not a secret key: an odd state, and not proof of anything.
            ?: throw IllegalStateException("keystore alias present but not a secret key")
    }

    override fun delete() {
        KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(alias)
    }

    override fun open(key: SecretKey, sealed: SealedPassphrase): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, sealed.nonce))
        return cipher.doFinal(sealed.bytes)
    }

    override fun seal(passphrase: ByteArray, key: SecretKey): SealedPassphrase {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return SealedPassphrase(cipher.doFinal(passphrase), cipher.iv)
    }

    /**
     * StrongBox where the device has it, the TEE where it does not.
     *
     * StrongBox is a separate tamper-resistant chip and is the stronger of the two, but it is
     * absent on most mid-range hardware and — worse — present-but-refusing on some. Both are
     * caught: a device that cannot mint a StrongBox key gets an ordinary hardware-backed key
     * rather than no vault at all.
     */
    override fun generate(): SecretKey {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                return generate(strongBox = true)
            } catch (_: StrongBoxUnavailableException) {
                // fall through
            } catch (_: GeneralSecurityException) {
                // Some OEMs throw a plain KeyStoreException instead of the documented subclass.
            }
        }
        return generate(strongBox = false)
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            // TECH.md §6.3, and not an oversight: the widget reads with no user present.
            .setUserAuthenticationRequired(false)
            .apply {
                if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    setIsStrongBoxBacked(true)
                }
            }
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "com.example.vault.db.wrapping-key.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
    }
}

/** Base64url, no padding. Small enough to own; stable enough not to move underneath us. */
internal object Base64Url {

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun encode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val out = StringBuilder((bytes.size + 2) / 3 * 4)
        var i = 0
        while (i + 2 < bytes.size) {
            val n = (bytes[i].toInt() and 0xFF shl 16) or
                (bytes[i + 1].toInt() and 0xFF shl 8) or
                (bytes[i + 2].toInt() and 0xFF)
            out.append(ALPHABET[n ushr 18 and 0x3F])
            out.append(ALPHABET[n ushr 12 and 0x3F])
            out.append(ALPHABET[n ushr 6 and 0x3F])
            out.append(ALPHABET[n and 0x3F])
            i += 3
        }
        when (bytes.size - i) {
            1 -> {
                val n = bytes[i].toInt() and 0xFF shl 16
                out.append(ALPHABET[n ushr 18 and 0x3F])
                out.append(ALPHABET[n ushr 12 and 0x3F])
            }
            2 -> {
                val n = (bytes[i].toInt() and 0xFF shl 16) or (bytes[i + 1].toInt() and 0xFF shl 8)
                out.append(ALPHABET[n ushr 18 and 0x3F])
                out.append(ALPHABET[n ushr 12 and 0x3F])
                out.append(ALPHABET[n ushr 6 and 0x3F])
            }
        }
        return out.toString()
    }

    fun decode(text: String): ByteArray? {
        val trimmed = text.trimEnd('=')
        if (trimmed.isEmpty()) return ByteArray(0)
        var accumulator = 0
        var bits = 0
        val out = ArrayList<Byte>(trimmed.length * 3 / 4 + 1)
        for (c in trimmed) {
            val v = ALPHABET.indexOf(c)
            if (v < 0) return null
            accumulator = accumulator shl 6 or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.add(((accumulator ushr bits) and 0xFF).toByte())
            }
        }
        return out.toByteArray()
    }
}
