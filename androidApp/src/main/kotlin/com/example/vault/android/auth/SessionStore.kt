package com.example.vault.android.auth

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Base64
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.VaultId
import org.json.JSONObject
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Where the session lives between launches.
 *
 * Two different things are stored here and they are stored differently on purpose:
 *
 * **The tokens are sealed.** A refresh token is a bearer credential for the server-side copy of
 * somebody's vault. `TECH.md` §6.3's argument about the on-device database applies to it word for
 * word — the phone is the copy an attacker reaches — so it is encrypted with AES-256/GCM under a
 * non-exportable Android Keystore key, exactly as the database passphrase is.
 *
 * **The [VaultIdentity] is not.** It is two opaque UUIDs and a flag saying whether a server
 * issued them ([VaultIdentity.serverIssued]), it describes nothing, and it is the one
 * thing the app needs *before* it can do anything at all: C1 says the vault opens offline, and
 * the local read path cannot run a query without a [VaultId]. Keeping it in the clear means a
 * launch with a wiped Keystore entry still opens the owner's vault read-only instead of showing
 * them an empty box, which is the difference between a bad morning and a lost inheritance.
 *
 * ### Why its own Keystore key rather than [com.example.vault.android.data.crypto.VaultKeyStore]'s
 *
 * Different lifetimes and different blast radii. Signing out destroys the token key's contents;
 * it must not touch the key that opens the database, because the database is still the owner's
 * to read (see [AuthController.signOut]). One alias per purpose keeps that guarantee mechanical
 * rather than remembered.
 */
class SessionStore(context: Context) {

    private val appContext = context.applicationContext

    private val prefs
        get() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // -----------------------------------------------------------------------------------------
    // Session
    // -----------------------------------------------------------------------------------------

    /**
     * The stored session, or null if there is none or it can no longer be opened.
     *
     * A Keystore entry can vanish — a restore onto new hardware, a lock-screen credential change
     * that invalidates keys, an OEM firmware update. That is not corruption to shout about: it
     * means "signed out", and the owner signs in again. The identity survives it, so the vault
     * still opens.
     */
    fun readSession(): AuthSession? {
        val payload = unseal(prefs.getString(KEY_SESSION, null)) ?: return null
        return runCatching {
            val json = JSONObject(payload)
            AuthSession(
                accessToken = json.getString("access_token"),
                refreshToken = json.getString("refresh_token"),
                expiresAt = Timestamp(json.getLong("expires_at")),
                authUserId = json.getString("auth_user_id"),
                email = json.optString("email").takeIf { it.isNotBlank() },
            )
        }.getOrNull()
    }

    fun writeSession(session: AuthSession) {
        val json = JSONObject()
            .put("access_token", session.accessToken)
            .put("refresh_token", session.refreshToken)
            .put("expires_at", session.expiresAt.epochMillis)
            .put("auth_user_id", session.authUserId)
            .put("email", session.email ?: "")
        // commit(), not apply(): a session written and then lost to a process death is a
        // sign-in the owner has to do twice for no reason they can see.
        prefs.edit()
            .putString(KEY_SESSION, seal(json.toString()))
            // A signed-in device has no sign-out reason. Leaving a stale one would make the next
            // sign-out screen explain a sign-out that already ended.
            .remove(KEY_SIGN_OUT_REASON)
            .commit()
    }

    /**
     * Forget the tokens, recording why. Leaves [readIdentity] intact, deliberately.
     *
     * The reason is persisted because the sign-in screen has to say something true on the *next*
     * launch, and by then the process that knew is gone. "You signed out" and "your session
     * expired" are different sentences, and showing the wrong one to somebody who is afraid they
     * have lost a dead parent's messages is a real harm rather than a copy nit (`TECH.md` §7).
     *
     * It is stored in the clear: it is one enum constant naming a state transition, it describes
     * nobody, and it has to be readable even when the Keystore entry the session was sealed with
     * has been lost — which is one of the situations it exists to explain.
     */
    fun clearSession(reason: SignOutReason) {
        prefs.edit()
            .remove(KEY_SESSION)
            .putString(KEY_SIGN_OUT_REASON, reason.name)
            .commit()
    }

    /**
     * Why there is no session, when this device has held one before.
     *
     * [SignOutReason.NEVER_SIGNED_IN] when nothing was ever recorded — which is both the
     * fresh-install case and the case where a session was written by a build older than this
     * field. Neither deserves a specific sentence.
     */
    fun readSignOutReason(): SignOutReason {
        val stored = prefs.getString(KEY_SIGN_OUT_REASON, null) ?: return SignOutReason.NEVER_SIGNED_IN
        return SignOutReason.entries.firstOrNull { it.name == stored }
            ?: SignOutReason.NEVER_SIGNED_IN
    }

    // -----------------------------------------------------------------------------------------
    // Identity — plaintext, and load-bearing for the offline path
    // -----------------------------------------------------------------------------------------

    fun readIdentity(): VaultIdentity? {
        val person = prefs.getString(KEY_PERSON_ID, null) ?: return null
        val vault = prefs.getString(KEY_VAULT_ID, null) ?: return null
        // Absent — an identity written by a build before this flag existed — reads as NOT
        // server-issued. That is the safe side: sync waits for one `refreshIdentity` to confirm
        // the vault, which a signed-in launch does anyway, rather than pushing a possibly
        // device-minted vault's outbox into a server that would drop it.
        val issued = prefs.getBoolean(KEY_SERVER_ISSUED, false)
        return runCatching { VaultIdentity(PersonId(person), VaultId(vault), serverIssued = issued) }
            .getOrNull()
    }

    fun writeIdentity(identity: VaultIdentity) {
        prefs.edit()
            .putString(KEY_PERSON_ID, identity.personId.value)
            .putString(KEY_VAULT_ID, identity.vaultId.value)
            .putBoolean(KEY_SERVER_ISSUED, identity.serverIssued)
            .commit()
    }

    /**
     * Forget which vault this device belongs to.
     *
     * Only ever called from the explicit "remove this vault from this phone" path, never from an
     * ordinary sign-out. Losing this is what makes a vault look empty, so it is separated from
     * [clearSession] by more than a boolean.
     */
    fun clearIdentity() {
        prefs.edit().remove(KEY_PERSON_ID).remove(KEY_VAULT_ID).remove(KEY_SERVER_ISSUED).commit()
    }

    // -----------------------------------------------------------------------------------------
    // Sealing. Same shape as the database passphrase: AES-256/GCM, key never leaves the Keystore.
    // -----------------------------------------------------------------------------------------

    private fun seal(plaintext: String): String? = try {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val sealed = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        // nonce and ciphertext in one string, so a half-written pair is not representable.
        b64(cipher.iv) + "." + b64(sealed)
    } catch (_: GeneralSecurityException) {
        null
    }

    private fun unseal(stored: String?): String? {
        if (stored.isNullOrBlank()) return null
        val separator = stored.indexOf('.')
        if (separator <= 0) return null
        val key = existingWrappingKey() ?: return null
        return try {
            val nonce = unb64(stored.substring(0, separator))
            val body = unb64(stored.substring(separator + 1))
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
            String(cipher.doFinal(body), Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            // The Keystore entry is gone: a restore onto new hardware, a lock-screen credential
            // change, an OEM update. The tokens can never be opened again, which is a sign-out.
            clearSession(SignOutReason.REFRESH_REJECTED)
            null
        } catch (_: IllegalArgumentException) {
            clearSession(SignOutReason.REFRESH_REJECTED)
            null
        }
    }

    private fun existingWrappingKey(): SecretKey? = runCatching {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }.getOrNull()

    private fun wrappingKey(): SecretKey = existingWrappingKey() ?: generateWrappingKey()

    private fun generateWrappingKey(): SecretKey {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                return generate(strongBox = true)
            } catch (_: StrongBoxUnavailableException) {
                // Absent on most mid-range hardware; fall through to the TEE.
            } catch (_: GeneralSecurityException) {
                // Some OEMs throw a plain KeyStoreException rather than the documented subclass.
            }
        }
        return generate(strongBox = false)
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                // Off, for the same reason as the database key: background sync runs from
                // WorkManager with no user present and must be able to refresh a token.
                .setUserAuthenticationRequired(false)
                .apply {
                    if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        setIsStrongBoxBacked(true)
                    }
                }
                .build(),
        )
        return generator.generateKey()
    }

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, B64_FLAGS)

    private fun unb64(text: String): ByteArray = Base64.decode(text, B64_FLAGS)

    private companion object {
        const val PREFS = "vault.session"
        const val PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "com.example.vault.session.wrapping-key.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val B64_FLAGS = Base64.NO_WRAP or Base64.NO_PADDING or Base64.URL_SAFE

        const val KEY_SESSION = "session"
        const val KEY_SIGN_OUT_REASON = "sign_out_reason"
        const val KEY_PERSON_ID = "person_id"
        const val KEY_VAULT_ID = "vault_id"
        /** See [VaultIdentity.serverIssued]. */
        const val KEY_SERVER_ISSUED = "vault_server_issued"
    }
}
