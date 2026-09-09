package com.example.vault.android.auth

import android.net.Uri
import com.example.vault.shared.model.Timestamp

/**
 * An email sign-in link that arrived as a deep link.
 *
 * ### Read this before wiring an intent filter
 *
 * The **typed six-digit code is the primary email path** on Android, not the link. Three reasons,
 * and all three are about a person who is already having a bad day:
 *
 * · A link has to survive being opened by whichever browser the mail client feels like using,
 *   then handed back to the app. Every hop is a place it fails silently.
 * · The redirect has to be allowlisted server-side. `supabase/config.toml` currently names only
 *   `http://127.0.0.1:5173` and `:3000`; an app scheme has to be added there *and* in every
 *   deployed environment before a single link can work.
 * · Recovery is the case that matters most (`TECH.md` §7), and in recovery the person often does
 *   not have the old phone. They read the email on a laptop. A code can be carried across the
 *   room; a link cannot.
 *
 * So this file exists to make a link that *does* arrive work properly, not to be the mechanism
 * sign-in depends on.
 *
 * ### The two shapes Supabase sends
 *
 * **Implicit** — tokens in the URL *fragment*:
 * `vault://auth#access_token=…&refresh_token=…&expires_in=3600&type=magiclink`
 *
 * **Verification token** — in the query, to be exchanged for a session:
 * `vault://auth?token=…&type=magiclink&email=…`
 *
 * Both are handled. A fragment is never sent to a server by a browser, which is why the implicit
 * form puts the tokens there; on this side of the redirect that distinction does not protect
 * anything, so [parse] treats the two as equally sensitive and neither is ever logged.
 */
sealed interface MagicLink {

    /**
     * A complete session, straight out of the fragment. Nothing further to exchange — hand it to
     * [AuthController.adoptSession].
     */
    data class Ready(val session: AuthSession) : MagicLink

    /** A token to exchange. Hand it to [AuthController.completeMagicLink]. */
    data class Exchange(val params: MagicLinkParams) : MagicLink

    /**
     * The link carried an error rather than a credential — most often an expired one, because a
     * magic link is single-use and mail scanners in corporate inboxes follow links.
     */
    data object Expired : MagicLink

    companion object {

        /**
         * Parse an incoming [Uri]. Returns null when it is not a sign-in link at all, which is
         * the normal case for every other deep link the app may grow.
         */
        fun parse(uri: Uri?): MagicLink? {
            if (uri == null) return null

            // Supabase puts its error in the fragment for the implicit flow and in the query for
            // the other; check both before looking for a credential.
            val fragment = uri.fragment?.let(::parseUrlEncodedPairs).orEmpty()
            val query = runCatching { uri.queryParameterNames }.getOrNull().orEmpty()
                .associateWith { name -> uri.getQueryParameter(name).orEmpty() }

            if (fragment.containsKey("error") || query.containsKey("error")) return Expired

            val access = fragment["access_token"]
            val refresh = fragment["refresh_token"]
            if (!access.isNullOrBlank() && !refresh.isNullOrBlank()) {
                val expiresIn = fragment["expires_in"]?.toLongOrNull() ?: DEFAULT_EXPIRY_SECONDS
                return Ready(
                    AuthSession(
                        accessToken = access,
                        refreshToken = refresh,
                        expiresAt = Timestamp(System.currentTimeMillis() + expiresIn * 1_000L),
                        // The fragment carries no user object. Left blank rather than guessed;
                        // AuthController resolves the real identity from the server anyway, and
                        // a fabricated id would be worse than an absent one.
                        authUserId = fragment["user_id"].orEmpty(),
                        email = null,
                    ),
                )
            }

            val token = query["token"] ?: query["token_hash"] ?: fragment["token"]
            val email = query["email"] ?: fragment["email"]
            if (!token.isNullOrBlank() && !email.isNullOrBlank()) {
                return Exchange(MagicLinkParams(email = email, token = token))
            }

            return null
        }

        /**
         * Split `a=1&b=2` with percent-decoding.
         *
         * Hand-rolled because [Uri.getQueryParameter] only reads the query, and the implicit flow
         * puts everything in the fragment. Building a synthetic `Uri` to reuse that parser works
         * until a token contains a character the round trip re-encodes.
         */
        private fun parseUrlEncodedPairs(raw: String): Map<String, String> =
            raw.split('&')
                .mapNotNull { pair ->
                    val separator = pair.indexOf('=')
                    if (separator <= 0) return@mapNotNull null
                    val key = Uri.decode(pair.substring(0, separator))
                    val value = Uri.decode(pair.substring(separator + 1))
                    key to value
                }
                .toMap()

        private const val DEFAULT_EXPIRY_SECONDS = 3_600L
    }
}

/**
 * A verification token and the address it was issued to.
 *
 * Both are required: GoTrue's `/verify` matches the token *against* the address, which is what
 * stops a token intercepted in transit from being redeemed by somebody who does not know whose
 * it is.
 *
 * `toString` is overridden because a data class would print the token, and a stack trace or a
 * debug log is exactly where a bearer credential must never end up (`TECH.md` §6).
 */
data class MagicLinkParams(val email: String, val token: String) {
    override fun toString(): String = "MagicLinkParams(email=<redacted>, token=<redacted>)"
}
