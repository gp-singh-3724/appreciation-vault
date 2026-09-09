package com.example.vault.android.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

/**
 * Google Sign-In through **Credential Manager** (`TECH.md` §8).
 *
 * The legacy `com.google.android.gms.auth.api.signin` API is deprecated and is not used anywhere
 * in this app. Credential Manager is not just its replacement — it is a different shape: there is
 * no `startActivityForResult`, no result code to plumb through an Activity, and no chooser the
 * app draws itself. The system renders a bottom sheet over the calling Activity and the call
 * suspends until it resolves.
 *
 * ### The two-pass flow, and why it is two passes
 *
 * `setFilterByAuthorizedAccounts(true)` offers only accounts that have already signed in to this
 * app before. For a returning owner that is a one-tap confirmation with no list to read, which is
 * the right experience and is why it is tried first. It throws [NoCredentialException] for
 * everybody else — including every first-time user — so the second pass repeats the request with
 * the filter off, which offers every Google account on the device.
 *
 * Doing it in the other order works but is worse: a returning owner would be shown a chooser
 * listing accounts they have never used with this app, at the moment they are trying to get back
 * into a vault they are afraid they have lost.
 *
 * ### What is deliberately absent
 *
 * · **No auto-select.** `setAutoSelectEnabled` stays off. Signing somebody in without a tap is
 *   wrong on an app that holds this kind of material, especially on a shared or family phone.
 * · **No profile fields kept.** The credential carries a display name and a photo URL; only the
 *   display name is read, only to seed `person.display_name` on a brand-new vault, and it is
 *   never stored in the session (see [AuthSession]).
 * · **No exception message anywhere.** A `GetCredentialException` message can quote an account
 *   name. `TECH.md` §6 is unconditional, so failures collapse to [GoogleTokenResult.Failed].
 */
class CredentialManagerGoogleSignIn(
    context: Context,
    private val nonces: () -> GoogleNonce = AuthNonce::generate,
) : GoogleIdTokenProvider {

    private val credentialManager = CredentialManager.create(context.applicationContext)

    override suspend fun requestToken(
        activityContext: Context,
        serverClientId: String,
    ): GoogleTokenResult {
        val nonce = nonces()

        // Pass one: accounts already authorised for this app.
        when (val first = attempt(activityContext, serverClientId, nonce, filterByAuthorized = true)) {
            is GoogleTokenResult.NoAccount -> Unit // fall through to pass two
            else -> return first
        }

        // Pass two: every Google account on the device.
        return attempt(activityContext, serverClientId, nonce, filterByAuthorized = false)
    }

    private suspend fun attempt(
        activityContext: Context,
        serverClientId: String,
        nonce: GoogleNonce,
        filterByAuthorized: Boolean,
    ): GoogleTokenResult {
        val option = GetGoogleIdOption.Builder()
            .setServerClientId(serverClientId)
            .setFilterByAuthorizedAccounts(filterByAuthorized)
            // Google binds the SHA-256 into the token's `nonce` claim; Supabase re-hashes the
            // raw value to compare. Sending the raw one here is the mistake that produces a
            // "nonce mismatch" that looks like a server problem.
            .setNonce(nonce.hashed)
            .setAutoSelectEnabled(false)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()

        return try {
            val response = credentialManager.getCredential(activityContext, request)
            val credential = response.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val google = GoogleIdTokenCredential.createFrom(credential.data)
                GoogleTokenResult.Ok(
                    GoogleIdToken(idToken = google.idToken, rawNonce = nonce.raw),
                )
            } else {
                // A credential of a type this app never asked for. Nothing useful to do with it.
                GoogleTokenResult.Failed
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleTokenResult.Cancelled
        } catch (_: NoCredentialException) {
            GoogleTokenResult.NoAccount
        } catch (_: GoogleIdTokenParsingException) {
            GoogleTokenResult.Failed
        } catch (_: GetCredentialException) {
            // Covers the missing-Play-Services and provider-configuration cases, both of which
            // are "Google is not available here", not "something is broken".
            GoogleTokenResult.Failed
        }
    }

    companion object {
        /**
         * The provider to use for this build: the real one when a Google client id is configured,
         * and [UnavailableGoogleIdTokenProvider] when it is not.
         *
         * A default developer machine has no client id — `supabase/config.toml` leaves
         * `[auth.external.google]` disabled so `supabase start` needs no credentials — so the
         * unavailable case is the *common* one during development, not an edge case.
         */
        fun forConfig(context: Context, config: AuthConfig): GoogleIdTokenProvider =
            if (config.googleAvailable) {
                CredentialManagerGoogleSignIn(context)
            } else {
                UnavailableGoogleIdTokenProvider
            }
    }
}
