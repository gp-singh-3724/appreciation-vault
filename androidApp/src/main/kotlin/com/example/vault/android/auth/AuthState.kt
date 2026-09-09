package com.example.vault.android.auth

import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.Timestamp
import com.example.vault.shared.model.VaultId

/**
 * A signed-in session.
 *
 * Deliberately small. It holds bearer tokens and two identifiers, and nothing that describes the
 * person beyond the address they typed — no display name, no avatar URL, no provider profile.
 * `IDEA.md` §6.3 makes privacy the product, and a session blob is exactly the sort of thing that
 * accretes profile fields nobody ever needed.
 */
data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    /** When [accessToken] stops being accepted. Local clock; see [isFresh]. */
    val expiresAt: Timestamp,
    /** Supabase's `auth.users.id`. Not a [PersonId] — see [VaultIdentity]. */
    val authUserId: String,
    /** Null for a Google sign-in that returned no verified address. */
    val email: String?,
) {
    /**
     * A minute of slack, so a request is not started with a token that expires while it is in
     * flight. Refresh is cheap; a 401 in the middle of a sync is not.
     */
    fun isFresh(now: Timestamp): Boolean = expiresAt.epochMillis - now.epochMillis > 60_000L

    /** Never log or render this whole object — `toString` would print bearer tokens. */
    override fun toString(): String = "AuthSession(authUserId=$authUserId, expiresAt=$expiresAt)"
}

/**
 * Which vault this account owns.
 *
 * Supabase's `auth.users.id` is **not** the app's `person.id`: `0001_schema.sql` keeps them
 * apart precisely so that a contributor who never signed up is still a `Person`
 * (`TECH.md` §8). Every RLS policy joins through `person.auth_user_id`, so the client has to
 * resolve the pair once after signing in and then remember it.
 *
 * **Remembering it is what makes the offline promise work.** C1 says the vault must open with no
 * network. The read path needs a [VaultId] to query, and asking the server for it would put a
 * round trip in front of the 3am screen. So this is cached the moment it is known and is treated
 * as valid until an authenticated call says otherwise.
 */
data class VaultIdentity(
    val personId: PersonId,
    val vaultId: VaultId,
)

/**
 * What the app knows about who is holding the phone.
 *
 * **[SignedOut] is a working state, not an error state.** This is the whole point of C1: the
 * vault opens, reads from the local SQLCipher database, and shows the owner their messages with
 * no account and no network. Signing in adds sync and adds a server-side copy; it is not the
 * gate on reading what is already here. Any code that treats [SignedOut] as "show a login wall"
 * has broken the product's central requirement.
 */
sealed interface AuthState {

    /** The identity to read the local vault as, when one is known. Null only on a fresh install. */
    val identity: VaultIdentity?

    /** Before the stored session has been read off disk. Renders nothing; lasts milliseconds. */
    data object Loading : AuthState {
        override val identity: VaultIdentity? get() = null
    }

    /**
     * No session. If [identity] is non-null the owner has signed in on this device before and
     * the local vault is theirs to read — they are simply not currently able to sync.
     */
    data class SignedOut(
        override val identity: VaultIdentity?,
        /** Set when the session ended by itself rather than by the owner asking. */
        val reason: SignOutReason = SignOutReason.NEVER_SIGNED_IN,
    ) : AuthState

    /** Signed in. [identity] is null only in the moment between the token and its first use. */
    data class SignedIn(
        val session: AuthSession,
        override val identity: VaultIdentity?,
    ) : AuthState
}

/**
 * Why there is no session.
 *
 * This exists so the sign-in screen can say something true. "Your session expired" and "you
 * signed out" and "we could not reach the server" are three different sentences, and showing the
 * wrong one to a person who is worried they have lost a dead parent's messages is a real harm —
 * `TECH.md` §7 calls that the worst support case in the product.
 */
enum class SignOutReason {
    NEVER_SIGNED_IN,

    /** The owner asked. The local vault is untouched; see [AuthController.signOut]. */
    OWNER_REQUESTED,

    /**
     * The refresh token was rejected. Rotation is on (`supabase/config.toml`), so this is the
     * expected outcome of a token replayed after a long offline stretch, and it is recoverable
     * by signing in again — the vault is not gone.
     */
    REFRESH_REJECTED,

    // There is deliberately no OFFLINE member. Being unable to reach the server is not a reason
    // there is no session — the session is still on disk and still valid — so it never becomes a
    // SignedOut state and never gets written to the store. It is carried transiently by
    // AuthController.serverUnreachable instead.
}

/** Everything that can go wrong, in terms a screen can turn into one honest sentence. */
sealed interface AuthFailure {

    /** No network, DNS failure, timeout. Retryable, and never destructive. */
    data object Offline : AuthFailure

    /** The owner dismissed the Google sheet. Not an error; show nothing at all. */
    data object Cancelled : AuthFailure

    /**
     * Credential Manager found no Google account it could offer. Common on an emulator with no
     * Play Services and on a phone with no Google account, and the email path still works.
     */
    data object NoGoogleAccount : AuthFailure

    /** The configuration is incomplete — no anon key, or no Google client id. A build problem. */
    data class NotConfigured(val what: String) : AuthFailure

    /** The code was wrong or has expired. The only failure the owner can fix by retyping. */
    data object BadCode : AuthFailure

    /** The server said no, with a status. No body is carried: it can contain an email address. */
    data class Rejected(val httpStatus: Int) : AuthFailure

    /** Anything else. Carries no message, for the same reason. */
    data object Unknown : AuthFailure
}

/** The result of any auth attempt. */
sealed interface AuthOutcome {
    data class Success(val state: AuthState) : AuthOutcome

    /** A code has been emailed; the screen should ask for it. */
    data class CodeSent(val email: String) : AuthOutcome

    data class Failed(val failure: AuthFailure) : AuthOutcome
}
