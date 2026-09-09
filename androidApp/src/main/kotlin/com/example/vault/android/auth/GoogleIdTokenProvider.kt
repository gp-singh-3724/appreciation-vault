package com.example.vault.android.auth

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * One Google ID token, and the nonce it was minted against.
 *
 * The pair travels together because it has to be used together: Credential Manager is handed
 * [nonceHash] and Supabase is handed [rawNonce], and losing track of which is which produces a
 * nonce-mismatch rejection that reads like a server misconfiguration.
 */
data class GoogleIdToken(
    val idToken: String,
    /** The unhashed nonce. This is what `grant_type=id_token` expects. */
    val rawNonce: String,
)

/**
 * How the app gets a Google ID token.
 *
 * An interface, with the Credential Manager implementation behind it, for two reasons that are
 * both about keeping this milestone honest:
 *
 * · [AuthController] is then testable on the JVM with a fake, and nothing about the auth state
 *   machine — refresh, provisioning, the offline paths — needs a device to exercise.
 * · Google sign-in is genuinely optional at runtime. There is no Google client id on a default
 *   developer machine (`supabase/config.toml` leaves `[auth.external.google]` disabled so that
 *   `supabase start` needs no credentials), there is no Play Services on many emulator images,
 *   and there are phones with no Google account on them. The email path has to carry sign-in on
 *   its own in all three cases, and an interface makes "absent" a first-class value rather than
 *   a crash.
 */
interface GoogleIdTokenProvider {

    /**
     * Show the account sheet and return a token.
     *
     * [activityContext] must be an Activity: Credential Manager renders a bottom sheet and needs
     * a window to render it into.
     */
    suspend fun requestToken(activityContext: Context, serverClientId: String): GoogleTokenResult
}

/** What [GoogleIdTokenProvider.requestToken] can end with. */
sealed interface GoogleTokenResult {
    data class Ok(val token: GoogleIdToken) : GoogleTokenResult

    /** The owner swiped the sheet away. Show nothing; this is not an error. */
    data object Cancelled : GoogleTokenResult

    /** No account to offer, or no Play Services. The email path still works. */
    data object NoAccount : GoogleTokenResult

    /** Anything else. Carries no message — a credential exception can quote an account name. */
    data object Failed : GoogleTokenResult
}

/**
 * The nonce.
 *
 * A one-time value bound into the ID token by Google and re-checked by Supabase. Without it, a
 * token captured from one app can be replayed into another, which is the whole attack that
 * `grant_type=id_token` needs defending against.
 *
 * Google's option builder wants the **SHA-256** of the nonce; the token exchange wants the
 * original. Both are produced here, together, so the two can never drift apart.
 */
object AuthNonce {

    private val random = SecureRandom()

    fun generate(): GoogleNonce {
        val bytes = ByteArray(32).also(random::nextBytes)
        val raw = Base64.encodeToString(bytes, Base64.NO_WRAP or Base64.NO_PADDING or Base64.URL_SAFE)
        return GoogleNonce(raw = raw, hashed = sha256Hex(raw))
    }

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
}

/** [hashed] goes to Google, [raw] goes to Supabase. */
data class GoogleNonce(val raw: String, val hashed: String)

/**
 * The stand-in used when there is no Google client id in this build, or no Credential Manager on
 * the classpath. Always reports [GoogleTokenResult.NoAccount], which the sign-in screen renders
 * as simply not offering the affordance.
 */
object UnavailableGoogleIdTokenProvider : GoogleIdTokenProvider {
    override suspend fun requestToken(
        activityContext: Context,
        serverClientId: String,
    ): GoogleTokenResult = GoogleTokenResult.NoAccount
}
