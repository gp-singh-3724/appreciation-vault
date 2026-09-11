package com.example.vault.android.auth

import android.content.Context
import com.example.vault.android.auth.AuthLog.AuthEvent
import com.example.vault.android.auth.AuthLog.AuthField
import com.example.vault.shared.model.PersonId
import com.example.vault.shared.model.VaultId
import com.example.vault.shared.model.Timestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Who is signed in, and everything that changes that.
 *
 * ### The rule this class exists to enforce
 *
 * **Signing out never touches the vault.** C1 says the vault must work offline; `STRATEGY.md` §4
 * says *"export everything, any time, no account needed to keep it"*. Both mean the same thing
 * in code: the local SQLCipher database and the cached [VaultIdentity] outlive the session. An
 * expired token, a rejected refresh, a plane, a factory-reset Keystore — none of them may turn
 * into an empty screen for someone opening the app to read a message from a person who has died.
 *
 * So there is exactly one path that forgets which vault this phone belongs to
 * ([forgetVaultOnThisDevice]), it is never reached by an ordinary sign-out, and it says out loud
 * what it does.
 *
 * ### What "signed in" buys
 *
 * Sync, and a server-side copy. Nothing else. Reading, adding an item, exporting, and the crisis
 * resources all work signed out. Any screen that gates on [AuthState.SignedIn] to decide whether
 * to *render the vault* has misread this file.
 */
class AuthController(
    context: Context,
    private val config: AuthConfig = AuthConfig.from(context),
    private val api: SupabaseAuthApi = SupabaseAuthApi(config),
    private val store: SessionStore = SessionStore(context),
    private val google: GoogleIdTokenProvider =
        CredentialManagerGoogleSignIn.forConfig(context, config),
    private val now: () -> Timestamp = { Timestamp(System.currentTimeMillis()) },
    /**
     * Move what this device holds under [from] onto [to] and rebind the open vault. Throws if it
     * could not, in which case nothing has changed. `AppBootstrap.adoptIdentity` in the app; a
     * recording lambda in a test.
     */
    private val adopt: suspend (from: VaultIdentity?, to: VaultIdentity) -> Unit = { from, to ->
        com.example.vault.AppBootstrap.adoptIdentity(context.applicationContext, from, to)
    },
    /** One bounded sync run, in the caller's coroutine, after a claim. See `AppBootstrap.pullNow`. */
    private val firstPull: suspend () -> Unit = {
        com.example.vault.AppBootstrap.pullNow(context.applicationContext)
    },
) {

    private val state = MutableStateFlow<AuthState>(AuthState.Loading)

    /** The current state. Never null, never blocking, safe to collect from composition. */
    val authState: StateFlow<AuthState> = state.asStateFlow()

    private val unreachable = MutableStateFlow(false)

    /**
     * True when the last attempt to reach the server failed for want of a network.
     *
     * **Transient, and deliberately not part of [AuthState].** Losing signal is not a sign-out:
     * the session is still on disk and still valid, and flipping [authState] to
     * [AuthState.SignedOut] for it would put a sign-in screen in front of somebody whose train
     * went into a tunnel. A screen that wants to say "we could not reach the server" reads this
     * instead, and it clears itself the moment anything succeeds.
     */
    val serverUnreachable: StateFlow<Boolean> = unreachable.asStateFlow()

    /** Serialises refresh, so ten parallel callers produce one network round trip and not ten. */
    private val refreshLock = Mutex()

    /** Whether Google sign-in should be offered on the sign-in screen at all. */
    val googleAvailable: Boolean get() = config.googleAvailable

    // -----------------------------------------------------------------------------------------
    // Boot
    // -----------------------------------------------------------------------------------------

    /**
     * Read what is on disk. Call once, early, and **do not block the first frame on it**: the
     * identity is what the vault needs to open, and it is in the clear precisely so this is
     * instant.
     *
     * No network call happens here. A stale access token is fine — it is refreshed lazily the
     * first time something actually needs one ([accessToken]). Refreshing eagerly at launch would
     * put a round trip in front of the 3am screen for no benefit.
     */
    /**
     * The vault this device holds, creating a LOCAL-ONLY one if it has never held any.
     *
     * WHY THIS EXISTS
     * ---------------
     * [AuthState]'s own KDoc says "SignedOut is a working state, not an error state... Any code
     * that treats SignedOut as a login wall has broken the product's central requirement", and
     * the sign-in screen promises the user in as many words: "Your vault already works on this
     * phone without an account."
     *
     * Both were false. `AppSession.adopt` returned early when there was no [VaultIdentity], so
     * the data graph was never installed, every vault action fell back to a no-op, and SQLCipher
     * never opened a database. Found by running the app on an emulator: a note could be written
     * and "kept", and it silently vanished. No unit test could see it — all 135 are JVM tests
     * and the failure is in composition-local wiring.
     *
     * A device-local vault id makes the promise true. It is generated here, sealed into the same
     * Keystore-backed store as everything else, and is a real vault the local SQLCipher database
     * belongs to. Signing in later adds sync and a server copy; it does not create the vault.
     *
     * When a server identity later arrives with a DIFFERENT vaultId — a sign-in, a claim, or a
     * refresh that finds the account bound elsewhere — the local rows are migrated onto it rather
     * than dropped: [adoptIdentity], and `VaultMigration` behind it. Losing a message someone
     * wrote is the one failure this product cannot have.
     *
     * The identity minted here is marked as **not** server-issued ([VaultIdentity.serverIssued]),
     * and that mark is persisted with it. It is what stops a sync run from draining this vault's
     * outbox into a server that has never heard of the vault — `SyncDriver.vaultIsServerIssued`
     * — in the one case `ownsVault` cannot see: a session that names this same local identity
     * because its claim was refused. Only an identity the server answered with clears the mark,
     * by way of [rememberIdentity].
     */
    suspend fun identityOrCreateLocal(): VaultIdentity = withContext(Dispatchers.IO) {
        store.readIdentity() ?: VaultIdentity(
            personId = PersonId(java.util.UUID.randomUUID().toString()),
            vaultId = VaultId(java.util.UUID.randomUUID().toString()),
            serverIssued = false,
        ).also { store.writeIdentity(it) }
    }

    suspend fun restore(): AuthState = withContext(Dispatchers.IO) {
        val identity = store.readIdentity()
        val session = store.readSession()
        val restored = if (session == null) {
            AuthLog.record(AuthEvent.AUTH_SESSION_ABSENT)
            AuthState.SignedOut(
                identity = identity,
                // Read back rather than guessed. "You signed out" and "your session expired" are
                // different sentences and the owner is entitled to the true one.
                reason = store.readSignOutReason(),
            )
        } else {
            AuthLog.record(AuthEvent.AUTH_SESSION_RESTORED)
            AuthState.SignedIn(session, identity)
        }
        state.value = restored
        restored
    }

    // -----------------------------------------------------------------------------------------
    // Tokens
    // -----------------------------------------------------------------------------------------

    /**
     * A usable access token, refreshing if needed, or null when there is no session or the
     * network is unreachable.
     *
     * **Null is not an error.** Every caller of this — sync, export's server path — has a local
     * fallback, and returning null is how they are told to take it.
     */
    suspend fun accessToken(): String? = refreshLock.withLock {
        val current = state.value
        val session = (current as? AuthState.SignedIn)?.session ?: return@withLock null
        if (session.isFresh(now())) return@withLock session.accessToken

        when (val refreshed = withContext(Dispatchers.IO) { api.refresh(session.refreshToken) }) {
            is ApiResult.Ok -> {
                AuthLog.record(AuthEvent.AUTH_REFRESH_SUCCEEDED)
                persist(refreshed.value, current.identity)
                refreshed.value.accessToken
            }

            is ApiResult.Err -> when (refreshed.cause) {
                ApiCause.OFFLINE -> {
                    // Keep everything — including the state. A plane is not a sign-out, and
                    // clearing the refresh token here would make a fortnight offline cost the
                    // owner their session for no reason at all. Moving the StateFlow to
                    // SignedOut would be exactly as destructive in practice: every consumer
                    // reads that as signed out, this method would then return null on its first
                    // line for the rest of the process, and sync would stay dead long after the
                    // signal came back. So the session stands, null says "take your local
                    // fallback", and the fact that the server was unreachable is carried by
                    // [serverUnreachable], which is transient and which the next success clears.
                    AuthLog.record(AuthEvent.AUTH_REFRESH_OFFLINE)
                    unreachable.value = true
                    null
                }

                else -> {
                    // Rotation is on with a ten-second reuse interval, so a replayed token is
                    // rejected. The session is over; the vault is not.
                    AuthLog.record(
                        AuthEvent.AUTH_REFRESH_REJECTED,
                        AuthField.HTTP_STATUS,
                        refreshed.status,
                    )
                    store.clearSession(SignOutReason.REFRESH_REJECTED)
                    state.value =
                        AuthState.SignedOut(current.identity, SignOutReason.REFRESH_REJECTED)
                    null
                }
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Sign-in — Google
    // -----------------------------------------------------------------------------------------

    /**
     * Google Sign-In through Credential Manager.
     *
     * [activityContext] must be an Activity; the system draws its own bottom sheet over it.
     */
    suspend fun signInWithGoogle(activityContext: Context, claim: RevealClaim? = null): AuthOutcome {
        val clientId = config.googleServerClientId
            ?: return failed(AuthFailure.NotConfigured("google_server_client_id"))

        return when (val token = google.requestToken(activityContext, clientId)) {
            is GoogleTokenResult.Cancelled -> AuthOutcome.Failed(AuthFailure.Cancelled)

            is GoogleTokenResult.NoAccount -> {
                AuthLog.record(AuthEvent.AUTH_GOOGLE_UNAVAILABLE)
                AuthOutcome.Failed(AuthFailure.NoGoogleAccount)
            }

            is GoogleTokenResult.Failed -> failed(AuthFailure.Unknown)

            is GoogleTokenResult.Ok -> {
                val exchanged = withContext(Dispatchers.IO) {
                    api.signInWithGoogleIdToken(token.token.idToken, token.token.rawNonce)
                }
                when (exchanged) {
                    is ApiResult.Ok -> {
                        AuthLog.record(AuthEvent.AUTH_GOOGLE_SUCCEEDED)
                        establish(exchanged.value, claim)
                    }

                    is ApiResult.Err -> failed(exchanged.toFailure())
                }
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Sign-in — email
    // -----------------------------------------------------------------------------------------

    /**
     * Send a sign-in email. The reply is a code to type, not only a link to tap — see
     * [SupabaseAuthApi.verifyEmailCode] for why that ordering is deliberate on this platform.
     */
    suspend fun sendEmailCode(email: String): AuthOutcome {
        val address = email.trim()
        if (!address.looksLikeAnEmailAddress()) return AuthOutcome.Failed(AuthFailure.BadCode)

        return when (val sent = withContext(Dispatchers.IO) { api.sendEmailCode(address) }) {
            is ApiResult.Ok -> {
                AuthLog.record(AuthEvent.AUTH_EMAIL_CODE_SENT)
                AuthOutcome.CodeSent(address)
            }

            is ApiResult.Err -> failed(sent.toFailure())
        }
    }

    /** Redeem the code from the email. */
    suspend fun verifyEmailCode(email: String, code: String, claim: RevealClaim? = null): AuthOutcome {
        val digits = code.filter(Char::isDigit)
        if (digits.length != EMAIL_CODE_LENGTH) return AuthOutcome.Failed(AuthFailure.BadCode)

        val verified = withContext(Dispatchers.IO) { api.verifyEmailCode(email.trim(), digits) }
        return when (verified) {
            is ApiResult.Ok -> {
                AuthLog.record(AuthEvent.AUTH_EMAIL_CODE_ACCEPTED)
                establish(verified.value, claim)
            }

            is ApiResult.Err -> {
                AuthLog.record(
                    AuthEvent.AUTH_EMAIL_CODE_REJECTED,
                    AuthField.HTTP_STATUS,
                    verified.status,
                )
                // 4xx on a verify is a wrong or expired code, which is the one failure the owner
                // can fix by retyping. Everything else keeps its own sentence.
                if (verified.status in 400..499) {
                    AuthOutcome.Failed(AuthFailure.BadCode)
                } else {
                    AuthOutcome.Failed(verified.toFailure())
                }
            }
        }
    }

    /**
     * Redeem a magic-link token that arrived as a deep link.
     *
     * Present so a link that does reach the app works. It is not the primary path: the redirect
     * allowlist in `supabase/config.toml` currently names only the two web origins, and a link
     * has to survive whichever browser the mail client chooses to open it in.
     */
    suspend fun completeMagicLink(link: MagicLinkParams, claim: RevealClaim? = null): AuthOutcome {
        val verified = withContext(Dispatchers.IO) {
            api.verifyMagicLinkToken(link.email, link.token)
        }
        return when (verified) {
            is ApiResult.Ok -> establish(verified.value, claim)
            is ApiResult.Err -> AuthOutcome.Failed(
                if (verified.status in 400..499) AuthFailure.BadCode else verified.toFailure(),
            )
        }
    }

    /**
     * Take a session that arrived complete in a link's URL fragment.
     *
     * The tokens are already valid, so there is nothing to exchange — only the identity to
     * resolve. See [MagicLink.Ready].
     */
    suspend fun adoptSession(session: AuthSession, claim: RevealClaim? = null): AuthOutcome =
        establish(session, claim)

    // -----------------------------------------------------------------------------------------
    // The claim, and keeping the identity honest
    // -----------------------------------------------------------------------------------------

    /**
     * Present the reveal link and take the vault the collection made for this person.
     *
     * For a device that is already signed in. The sign-in paths take a [RevealClaim] directly so
     * that on a fresh install the claim runs **before** anything is provisioned or pushed — see
     * [establish] for why that order is load-bearing.
     *
     * On success the resolved identity is adopted ([adoptIdentity]) and one sync run is made in
     * this coroutine, so the vault the owner lands in already holds what was written for them.
     */
    suspend fun claim(claim: RevealClaim): AuthOutcome {
        val current = state.value as? AuthState.SignedIn
            ?: return AuthOutcome.ClaimFailed(state.value, ClaimFailure.NOT_SIGNED_IN)
        val token = accessToken()
            ?: return AuthOutcome.ClaimFailed(state.value, ClaimFailure.UNAVAILABLE)
        return when (val claimed = withContext(Dispatchers.IO) { api.claimVault(token, claim) }) {
            is ApiResult.Ok -> {
                AuthLog.record(AuthEvent.AUTH_VAULT_CLAIMED)
                adoptIdentity(claimed.value)
                firstPull()
                AuthOutcome.Success(state.value)
            }

            is ApiResult.Err -> {
                AuthLog.record(AuthEvent.AUTH_CLAIM_REFUSED, AuthField.HTTP_STATUS, claimed.status)
                AuthOutcome.ClaimFailed(current, claimed.toClaimFailure())
            }
        }
    }

    /**
     * Ask the server which vault this account owns now, and adopt it if that has changed.
     *
     * The identity is cached so the vault opens offline, and the cache is right until something
     * on the server moves the account: a claim made on the web after this device signed in, or a
     * recovery that released the empty account this device provisioned. Neither sends anything to
     * the phone, so this is asked once per foreground session, off the critical path, by
     * `AppSession`. A null answer — no vault for this account — changes nothing: "unknown" is not
     * evidence, and the device's own vault is still the owner's to read.
     *
     * Never provisions. A fresh account with no vault stays that way here, so that a claim can
     * still be made into it — provisioning an empty vault and then migrating this device's notes
     * into it would fill the account, and `claim_vault` refuses a full account (`AV004`).
     * Provisioning is the person's deliberate act instead: [provisionVault].
     */
    suspend fun refreshIdentity(): VaultIdentity? {
        if (state.value !is AuthState.SignedIn) return null
        val token = accessToken() ?: return null
        val found = withContext(Dispatchers.IO) { api.fetchIdentity(token) }
        val resolved = (found as? ApiResult.Ok)?.value ?: return null
        adoptIdentity(resolved)
        return resolved
    }

    /**
     * Take [resolved] as this device's identity, carrying across whatever the current vault
     * holds. The last step of every path that learns an identity from the server.
     *
     * Order matters, and it is the reverse of the obvious one:
     *
     * 1. The **in-memory** state names [resolved] first. `SyncDriver.ownsVault` compares the
     *    session's vault with the graph's on every run, so from this line no sync can push the
     *    old vault's outbox anywhere — the push that would have been `INVALID` and dropped.
     * 2. The rows move and the graph is rebound ([adopt]). One transaction; a failure rolls back.
     * 3. Only then is [resolved] written to disk. A process that dies between 1 and 3 restarts
     *    with the old identity on disk and every row still under it, and the next sign-in or
     *    [refreshIdentity] runs this again from the top.
     *
     * If the move fails, the in-memory state goes back to the identity the rows actually carry,
     * and the owner sees the vault they had. The failure is logged by class, never by message.
     */
    suspend fun adoptIdentity(resolved: VaultIdentity) {
        val local = withContext(Dispatchers.IO) { store.readIdentity() }
        val current = state.value
        if (local != null && local.sameVaultAs(resolved)) {
            // The same vault, whoever issued it. Remembering the server's answer is what clears
            // an unconfirmed mark on disk (`VaultIdentity.serverIssued`) and lets sync run again.
            rememberIdentity(current, resolved)
            return
        }
        state.value = current.withIdentity(resolved)
        try {
            adopt(local, resolved)
        } catch (cancellation: CancellationException) {
            state.value = current
            throw cancellation
        } catch (@Suppress("TooGenericExceptionCaught") _: Throwable) {
            AuthLog.record(AuthEvent.AUTH_IDENTITY_ADOPTION_FAILED)
            state.value = current
            return
        }
        AuthLog.record(AuthEvent.AUTH_IDENTITY_ADOPTED)
        rememberIdentity(current, resolved)
    }

    /**
     * Persist [identity] and re-issue the state around it, session and all.
     *
     * Every identity that reaches here came from the server ([SupabaseAuthApi] marks them
     * `serverIssued`), so this is also where a device-minted identity's mark is cleared on disk.
     */
    private suspend fun rememberIdentity(current: AuthState, identity: VaultIdentity) {
        withContext(Dispatchers.IO) { store.writeIdentity(identity) }
        state.value = current.withIdentity(identity)
    }

    /**
     * Give a signed-in account that owns no server vault one of its own, and adopt it.
     *
     * The way out of the state a refused claim leaves behind. [establish] deliberately never
     * provisions when a claim is in hand, and [refreshIdentity] never provisions at all, so that
     * a claim can still be made into the empty account — but "still possible" is only a promise
     * if the person can also *decline* it. Someone whose link was mistyped will paste it again;
     * someone whose collection was already claimed, or who simply signed in and lost the network
     * before the identity resolved, needs a vault of their own or their account stays vault-less
     * for ever, with sync off (`SyncDriver.vaultIsServerIssued`) and no word about why. This is
     * the deliberate act the claim step offers as "I did not receive a link".
     *
     * Asks the server first, in case the account has been bound elsewhere since — a claim made on
     * the web, say — and provisions only when it genuinely owns nothing. Whatever results is
     * adopted the ordinary way: this device's rows migrate onto it, and the outbox follows.
     * Nothing is done when the account already holds a server-issued vault.
     */
    suspend fun provisionVault(): AuthOutcome {
        val current = state.value as? AuthState.SignedIn
            ?: return AuthOutcome.ClaimFailed(state.value, ClaimFailure.NOT_SIGNED_IN)
        if (current.identity?.serverIssued == true) return AuthOutcome.Success(current)
        val token = accessToken() ?: return failed(AuthFailure.Offline)
        val resolved = withContext(Dispatchers.IO) {
            when (val found = api.fetchIdentity(token)) {
                is ApiResult.Ok -> found.value?.let { ApiResult.Ok(it) }
                    ?: provision(token, current.session)
                is ApiResult.Err -> found
            }
        }
        return when (resolved) {
            is ApiResult.Ok -> {
                AuthLog.record(AuthEvent.AUTH_IDENTITY_RESOLVED)
                adoptIdentity(resolved.value)
                AuthOutcome.Success(state.value)
            }

            is ApiResult.Err -> failed(resolved.toFailure())
        }
    }

    // -----------------------------------------------------------------------------------------
    // Sign-out and the two recoveries
    // -----------------------------------------------------------------------------------------

    /**
     * Sign out, keeping the vault.
     *
     * The local database, its Keystore key and the cached [VaultIdentity] are all untouched. The
     * owner can still read every message, still add their own material, and still export the
     * whole thing — `STRATEGY.md` §4's promise is *no account needed to keep it*, and this is
     * where that promise is either kept or quietly broken.
     */
    suspend fun signOut(): AuthState {
        val session = (state.value as? AuthState.SignedIn)?.session
        if (session != null) {
            // Best effort. An owner who taps this on a train with no signal has still signed out.
            withContext(Dispatchers.IO) { api.signOut(session.accessToken) }
        }
        store.clearSession(SignOutReason.OWNER_REQUESTED)
        AuthLog.record(AuthEvent.AUTH_SIGNED_OUT, AuthField.REASON, SignOutReason.OWNER_REQUESTED)
        val next = AuthState.SignedOut(store.readIdentity(), SignOutReason.OWNER_REQUESTED)
        state.value = next
        return next
    }

    /**
     * Forget which vault this phone belongs to.
     *
     * **The only call in the app that makes a vault look empty**, and it is separated from
     * [signOut] on purpose. It is for handing a phone on, or for a device somebody else will use
     * — never for an expired token.
     *
     * It does not delete the vault. The server-side copy is untouched and signing in again on any
     * device brings it all back. The caller is responsible for clearing the local database; this
     * only drops the pointer to it. **Offer an export first** — see
     * [com.example.vault.android.export.ExportController] and `TECH.md` §7.
     */
    suspend fun forgetVaultOnThisDevice(): AuthState {
        signOut()
        store.clearIdentity()
        val next = AuthState.SignedOut(identity = null, reason = SignOutReason.OWNER_REQUESTED)
        state.value = next
        return next
    }

    // -----------------------------------------------------------------------------------------
    // Internals
    // -----------------------------------------------------------------------------------------

    /**
     * Turn a fresh session into a signed-in state, resolving or creating the vault behind it.
     *
     * Resolution failing is **not** fatal to the sign-in. The tokens are real and the vault will
     * resolve on the next attempt; leaving the owner on a sign-in screen because one PostgREST
     * read timed out would be the wrong trade.
     *
     * ### With a claim: claim first, provision never
     *
     * A recipient who starts on this phone pastes the reveal link and then signs in. The account
     * that sign-in produces is brand new and empty, and `claim_vault` binds the collection's
     * person row to it — **only** while it is empty (`AV004`). So when a claim is in hand nothing
     * is provisioned and nothing is migrated before the claim has been made: provisioning would
     * create a vault, adoption would move this device's notes into it, the first sync would push
     * them, and the claim would then be refused for ever. If the claim fails the session stands
     * with the identity this device already had, no vault is provisioned, and the claim can be
     * tried again with [claim] — or declined, and the account given a vault of its own with
     * [provisionVault]. Until one of those happens the session names a device-minted identity
     * and sync refuses to run over it (`SyncDriver.vaultIsServerIssued`), so nothing written
     * meanwhile is pushed anywhere it would be dropped.
     *
     * Whatever identity results, the device's existing vault is reconciled onto it
     * ([adoptIdentity]) rather than overwritten.
     */
    private suspend fun establish(session: AuthSession, claim: RevealClaim? = null): AuthOutcome {
        if (claim != null) {
            val claimed = withContext(Dispatchers.IO) { api.claimVault(session.accessToken, claim) }
            return when (claimed) {
                is ApiResult.Ok -> {
                    AuthLog.record(AuthEvent.AUTH_VAULT_CLAIMED)
                    persist(session, identity = null)
                    adoptIdentity(claimed.value)
                    firstPull()
                    AuthOutcome.Success(state.value)
                }

                is ApiResult.Err -> {
                    // Signed in, not claimed. The identity on disk — if any — is the one kept,
                    // and provisioning is deliberately skipped: see the KDoc.
                    AuthLog.record(AuthEvent.AUTH_CLAIM_REFUSED, AuthField.HTTP_STATUS, claimed.status)
                    persist(session, identity = null)
                    AuthOutcome.ClaimFailed(state.value, claimed.toClaimFailure())
                }
            }
        }

        val resolved = withContext(Dispatchers.IO) {
            when (val found = api.fetchIdentity(session.accessToken)) {
                is ApiResult.Ok -> found.value
                    ?: (provision(session.accessToken, session) as? ApiResult.Ok)?.value
                is ApiResult.Err -> null
            }
        }
        if (resolved != null) AuthLog.record(AuthEvent.AUTH_IDENTITY_RESOLVED)
        // The session first, with whatever this device already knew, so a signed-in state never
        // has a *worse* identity than the signed-out state it replaced; then the server's answer
        // reconciled onto it — an empty local vault replaced, a non-empty one migrated.
        persist(session, identity = null)
        if (resolved != null) adoptIdentity(resolved)
        return AuthOutcome.Success(state.value)
    }

    /**
     * An account with no vault yet: make one. [accessToken] is the token to spend — the session's
     * own on a fresh sign-in, a refreshed one from [provisionVault].
     */
    private fun provision(accessToken: String, session: AuthSession): ApiResult<VaultIdentity> {
        // A session adopted from a magic link's URL fragment carries no user object, so there is
        // no id to hang a `person` row off. Not an error: the next refresh returns a full session
        // and the vault is provisioned then. Guessing an id here would write a `person` row that
        // no RLS policy could ever match.
        if (session.authUserId.isBlank()) return ApiResult.Err(status = 0, cause = ApiCause.MALFORMED)

        val created = api.provisionVault(
            accessToken = accessToken,
            authUserId = session.authUserId,
            // The local-part of the address is a poor name and the owner will rename themselves;
            // it beats an empty string, which `person.display_name`'s CHECK rejects outright.
            displayName = session.email?.substringBefore('@').orEmpty(),
            locale = Locale.getDefault().language.ifBlank { "en" },
        )
        if (created is ApiResult.Ok) AuthLog.record(AuthEvent.AUTH_VAULT_PROVISIONED)
        return created
    }

    private suspend fun persist(session: AuthSession, identity: VaultIdentity?) {
        // Anything that produced a session reached the server, so the transient flag is stale.
        unreachable.value = false
        withContext(Dispatchers.IO) {
            store.writeSession(session)
            identity?.let(store::writeIdentity)
            state.value = AuthState.SignedIn(session, identity ?: store.readIdentity())
        }
    }

    private fun failed(failure: AuthFailure): AuthOutcome {
        AuthLog.record(AuthEvent.AUTH_FAILED)
        return AuthOutcome.Failed(failure)
    }

    private companion object {
        /** `otp_length = 6` in `supabase/config.toml`. */
        const val EMAIL_CODE_LENGTH = 6
    }
}

/** The number of digits in a sign-in code, for the screens to size their field against. */
const val EMAIL_CODE_LENGTH: Int = 6

private fun ApiResult.Err.toFailure(): AuthFailure = when (cause) {
    ApiCause.OFFLINE -> AuthFailure.Offline
    ApiCause.NOT_CONFIGURED -> AuthFailure.NotConfigured("supabase_anon_key")
    ApiCause.MALFORMED -> AuthFailure.Unknown
    ApiCause.REJECTED -> AuthFailure.Rejected(status)
}

/**
 * `claim_vault`'s refusals, by SQLSTATE (`0010_vault_claim.sql` §6). Everything the server
 * deliberately makes indistinguishable — no such link, revoked, expired — arrives as `42501`
 * and is one sentence here too.
 */
private fun ApiResult.Err.toClaimFailure(): ClaimFailure = when {
    cause != ApiCause.REJECTED -> ClaimFailure.UNAVAILABLE
    sqlState == SQLSTATE_ALREADY_CLAIMED -> ClaimFailure.ALREADY_CLAIMED
    sqlState == SQLSTATE_ACCOUNT_NOT_EMPTY -> ClaimFailure.ACCOUNT_NOT_EMPTY
    sqlState == SQLSTATE_INSUFFICIENT_PRIVILEGE -> ClaimFailure.NOT_FOUND
    status == HTTP_FORBIDDEN -> ClaimFailure.NOT_FOUND
    // PGRST202: the function is not on this deployment.
    status == HTTP_NOT_FOUND -> ClaimFailure.UNAVAILABLE
    else -> ClaimFailure.UNAVAILABLE
}

private const val SQLSTATE_ALREADY_CLAIMED = "AV003"
private const val SQLSTATE_ACCOUNT_NOT_EMPTY = "AV004"
private const val SQLSTATE_INSUFFICIENT_PRIVILEGE = "42501"
private const val HTTP_FORBIDDEN = 403
private const val HTTP_NOT_FOUND = 404

/** The same state, naming a different vault. */
private fun AuthState.withIdentity(identity: VaultIdentity): AuthState = when (this) {
    is AuthState.SignedIn -> copy(identity = identity)
    is AuthState.SignedOut -> copy(identity = identity)
    AuthState.Loading -> AuthState.SignedOut(identity, SignOutReason.NEVER_SIGNED_IN)
}

/**
 * Enough of a check to catch a typo before spending a round trip, and no more.
 *
 * Deliberately not a full RFC 5322 grammar: every real attempt at one rejects addresses that
 * work, and the only honest validator of an email address is sending an email to it.
 */
private fun String.looksLikeAnEmailAddress(): Boolean {
    val at = indexOf('@')
    if (at <= 0 || at != lastIndexOf('@')) return false
    val domain = substring(at + 1)
    return domain.length >= 3 && domain.contains('.') && !domain.startsWith('.') &&
        !domain.endsWith('.') && none(Char::isWhitespace)
}
