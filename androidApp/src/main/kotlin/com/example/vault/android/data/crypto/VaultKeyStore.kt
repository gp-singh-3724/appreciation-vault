package com.example.vault.android.data.crypto

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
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
 */
class VaultKeyStore(
    context: Context,
    private val prefsName: String = PREFS_NAME,
) {

    private val appContext: Context = context.applicationContext

    private val prefs: SharedPreferences
        get() = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    /**
     * The database passphrase, unsealing or minting it as needed.
     *
     * The returned [VaultKey.passphrase] is live key material. Hand it straight to SQLCipher and do
     * not copy it, log it, or put it anywhere it could be serialised.
     *
     * The second field is the half that makes the recovery real. Minting a fresh passphrase is only
     * half an answer: the file on disk is still ciphertext under the key that was lost, and SQLCipher
     * meeting it with a new key throws `file is not a database` on open — every launch, forever, with
     * no path out. So the caller is told which situation it is in and can discard the unreadable file
     * before opening. The vault itself is not lost; the server holds it, and a database with no sync
     * state resumes from the beginning of the stream on its own.
     */
    @Synchronized
    fun unseal(): VaultKey {
        // Read BEFORE the unwrap attempt: the failure path clears these, and afterwards the two
        // situations — "first run" and "the Keystore entry was lost" — look identical.
        val hadSealedMaterial = hasPassphrase()

        readSealedPassphrase()?.let { return VaultKey(it, discardExistingDatabase = false) }

        val fresh = ByteArray(PASSPHRASE_BYTES).also { SecureRandom().nextBytes(it) }
        writeSealedPassphrase(fresh)
        return VaultKey(fresh, discardExistingDatabase = hadSealedMaterial)
    }

    /**
     * True once a passphrase exists. Read by [unseal] to tell "first run" from "the Keystore entry
     * was lost", which are different situations with different recoveries.
     */
    fun hasPassphrase(): Boolean = prefs.contains(KEY_SEALED)

    // -----------------------------------------------------------------------------------------
    // Sealing
    // -----------------------------------------------------------------------------------------

    private fun readSealedPassphrase(): ByteArray? {
        val sealed = prefs.getString(KEY_SEALED, null) ?: return null
        val nonce = prefs.getString(KEY_NONCE, null) ?: return null
        val key = existingWrappingKey() ?: return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key,
                GCMParameterSpec(GCM_TAG_BITS, decode(nonce)),
            )
            cipher.doFinal(decode(sealed))
        } catch (_: GeneralSecurityException) {
            // The Keystore entry can no longer open these bytes — a factory reset restore, a
            // lock-screen credential change that invalidated it, or hardware replacement. The sealed
            // bytes can never be opened again, so the encrypted database they belong to is
            // unreadable too. The vault itself is not lost: the server holds it.
            //
            // The ALIAS goes with the prefs, and that is not tidiness. `KeyPermanentlyInvalidatedException`
            // is a `GeneralSecurityException` and the entry SURVIVES the invalidation, so leaving it
            // would mean `existingWrappingKey` keeps handing back a key that can neither decrypt nor
            // encrypt — and the very next line of the recovery, sealing the fresh passphrase, would
            // throw. The recovery has to clear both halves or it is not a recovery.
            deleteWrappingKey()
            prefs.edit().remove(KEY_SEALED).remove(KEY_NONCE).apply()
            null
        }
    }

    private fun writeSealedPassphrase(passphrase: ByteArray) {
        val sealed = try {
            seal(passphrase, wrappingKey())
        } catch (_: GeneralSecurityException) {
            // A present-but-dead alias: invalidated, or generated under a spec this OS version no
            // longer accepts. Replace it rather than letting the exception leave this class — it
            // would take the whole boot path with it, before the database is even touched.
            deleteWrappingKey()
            seal(passphrase, generateWrappingKey())
        }
        prefs.edit()
            .putString(KEY_SEALED, encode(sealed.bytes))
            .putString(KEY_NONCE, encode(sealed.nonce))
            .commit()
    }

    private class Sealed(val bytes: ByteArray, val nonce: ByteArray)

    private fun seal(passphrase: ByteArray, key: SecretKey): Sealed {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return Sealed(cipher.doFinal(passphrase), cipher.iv)
    }

    private fun existingWrappingKey(): SecretKey? = try {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
    } catch (_: GeneralSecurityException) {
        // `UnrecoverableKeyException` is how some devices report the same loss. Treated as "no key",
        // which routes into the mint-and-discard path rather than out of the app.
        null
    } catch (_: IOException) {
        null
    }

    private fun deleteWrappingKey() {
        try {
            KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(KEY_ALIAS)
        } catch (_: GeneralSecurityException) {
            // Nothing to delete, or the store will not open. Either way the generate below replaces
            // the alias; failing here must not fail the launch.
        } catch (_: IOException) {
        }
    }

    private fun wrappingKey(): SecretKey = existingWrappingKey() ?: generateWrappingKey()

    /**
     * StrongBox where the device has it, the TEE where it does not.
     *
     * StrongBox is a separate tamper-resistant chip and is the stronger of the two, but it is
     * absent on most mid-range hardware and — worse — present-but-refusing on some. Both are
     * caught: a device that cannot mint a StrongBox key gets an ordinary hardware-backed key
     * rather than no vault at all.
     */
    private fun generateWrappingKey(): SecretKey {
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
            KEY_ALIAS,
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

    // -----------------------------------------------------------------------------------------
    // Base64 without the platform class, so this is unit-testable off-device and cannot shift
    // under an API-level difference in android.util.Base64's flags.
    // -----------------------------------------------------------------------------------------

    private fun encode(bytes: ByteArray): String = Base64Url.encode(bytes)

    private fun decode(text: String): ByteArray =
        Base64Url.decode(text) ?: throw GeneralSecurityException("corrupt key material")

    companion object {
        private const val PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "com.example.vault.db.wrapping-key.v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        /** 256 bits. SQLCipher takes raw key material of any length; this is the useful maximum. */
        private const val PASSPHRASE_BYTES = 32

        const val PREFS_NAME: String = "vault.key"
        private const val KEY_SEALED = "sealed"
        private const val KEY_NONCE = "nonce"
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
     * True when sealed material existed and could not be opened, so [passphrase] is new.
     *
     * Any `vault.db` already on disk is ciphertext under a key that no longer exists and must be
     * deleted before opening, along with the media blobs beside it. Ignoring this is the difference
     * between a device that resyncs and a device that throws `file is not a database` on every launch
     * for the rest of its life.
     */
    val discardExistingDatabase: Boolean,
)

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
