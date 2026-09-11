package com.example.vault

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.vault.android.auth.AccountRecoveryScreen
import com.example.vault.android.auth.AuthOutcome
import com.example.vault.android.auth.AuthState
import com.example.vault.android.auth.ClaimFailure
import com.example.vault.android.auth.RecoveryActions
import com.example.vault.android.auth.RevealClaim
import com.example.vault.android.auth.RevealLink
import com.example.vault.android.auth.SignInActions
import com.example.vault.android.auth.SignInScreen
import com.example.vault.android.auth.SignInState
import com.example.vault.android.auth.SignInStep
import com.example.vault.android.auth.awaitsServerVault
import kotlinx.coroutines.launch

/**
 * Sign in, offered exactly once and never as a wall.
 *
 * ## When this shows
 *
 * On a device that has **never held a vault** — `AuthState.identity == null`, which
 * `AuthState.SignedIn`'s KDoc says happens only on a fresh install. That is a different condition
 * from being signed out, and the difference is the whole design: signing out keeps the local
 * SQLCipher database and the cached identity, so a signed-out owner still opens straight into
 * their vault and reads every message. `AuthController`'s KDoc is blunt about it — *"any screen
 * that gates on `AuthState.SignedIn` to decide whether to render the vault has misread this
 * file"* — and this one does not.
 *
 * What it does gate on is whether there is a vault to read at all. Without a [VaultIdentity]
 * there is no `vault_id` to query, so the alternative is not "the vault, offline" but an empty
 * seeding screen whose Keep button has nowhere to write. Offering the one step that fixes that,
 * with *Not now* on it, is the honest version.
 *
 * ## The claim
 *
 * A recipient who starts on this phone — no account, one link — takes "I received a collection",
 * pastes the link, and then signs in as anyone would. The [RevealClaim] rides along on the
 * sign-in call, so the account the sign-in creates is bound to the collection's person row
 * before anything is provisioned into it; `AuthController.establish` says why that order cannot
 * be the other way round. A claim that fails leaves the person signed in and on this screen with
 * one sentence and the link still held, so a mistyped paste is a retry and not a dead end.
 *
 * ## Signed in, with no vault on the server
 *
 * That refused claim leaves the account owning nothing on the server (`AppSession.
 * awaitingServerVault`): sync is off, deliberately — `SyncDriver.vaultIsServerIssued` — and
 * nothing written reaches anywhere until the account is bound to a collection or given a vault of
 * its own. So the shell shows this screen again on every launch while that is so, opening on the
 * claim step with two exits in words: paste the link, or *I did not receive a link*, which calls
 * `AuthController.provisionVault`. *Not now* dismisses it for the launch. Without this the only
 * way out was to sign out and in again, and nothing said so.
 *
 * ## Why the screen holds no controller
 *
 * `SignInScreen` and `AccountRecoveryScreen` are pure functions of their state — that is what
 * makes their previews real. Every side effect they need is performed here.
 */
@Composable
fun AppSignIn(
    session: AppSession,
    onSkip: () -> Unit,
    /**
     * Whether a claim is still being worked on. A refused claim leaves the phone signed in, which
     * on its own would end this screen's reason to show (`AppSession.neverHadAVault` turns false
     * the moment a session has an identity); the shell keeps it up while this is true so the
     * sentence saying why is seen and the link can be corrected.
     */
    onClaimOutstanding: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth = session.auth

    var state by remember {
        // A phone already signed in over a vault no server issued opens on the claim step: the
        // sign-in methods are behind it, and "Back" to them would sign in a second time.
        val awaiting = session.awaitingServerVault
        mutableStateOf(
            SignInState(
                googleAvailable = auth.googleAvailable,
                step = if (awaiting) SignInStep.CLAIM else SignInStep.CHOOSE,
                signedIn = awaiting,
            ),
        )
    }
    var recovery by rememberSaveable { mutableStateOf(false) }

    fun settle(outcome: AuthOutcome) {
        when (outcome) {
            is AuthOutcome.Success -> {
                onClaimOutstanding(false)
                scope.launch { session.adopt(outcome.state) }
                // Signed in, but the identity did not resolve — the network went, or the server
                // answered nothing — so the account owns no vault yet. The shell keeps this
                // screen up for that; move to the step that says so rather than showing the
                // sign-in methods to somebody who has just used one.
                if (outcome.state.awaitsServerVault) {
                    state = state.copy(
                        step = SignInStep.CLAIM,
                        busy = false,
                        failure = null,
                        claimFailure = null,
                        signedIn = true,
                    )
                }
            }
            is AuthOutcome.CodeSent -> state = state.copy(
                step = SignInStep.CODE,
                email = outcome.email,
                code = "",
                busy = false,
                failure = null,
            )

            is AuthOutcome.Failed -> state = state.copy(busy = false, failure = outcome.failure)

            // Signed in; the collection is not theirs yet. The session is adopted — the phone is
            // now signed in whatever happens next — and the screen stays, saying why, with the
            // link still held so a corrected paste is one more tap.
            is AuthOutcome.ClaimFailed -> {
                onClaimOutstanding(true)
                scope.launch { session.adopt(outcome.state) }
                state = state.copy(
                    step = SignInStep.CLAIM,
                    busy = false,
                    failure = null,
                    claimFailure = outcome.failure,
                    signedIn = true,
                )
            }
        }
    }

    fun attempt(block: suspend () -> AuthOutcome) {
        if (state.busy) return
        state = state.copy(busy = true, failure = null, claimFailure = null)
        scope.launch { settle(block()) }
    }

    /**
     * Read the pasted link. With a session already on this phone the claim is made right away;
     * without one it is held and the sign-in that follows carries it.
     */
    fun continueClaim() {
        val token = RevealLink.tokenOf(state.claimInput)
        if (token == null) {
            state = state.copy(claimFailure = ClaimFailure.NOT_FOUND)
            return
        }
        val claim = RevealClaim(token)
        if (session.state is AuthState.SignedIn) {
            state = state.copy(claim = claim)
            attempt { auth.claim(claim) }
        } else {
            state = state.copy(claim = claim, step = SignInStep.CHOOSE, claimFailure = null)
        }
    }

    if (recovery) {
        AccountRecoveryScreen(
            actions = RecoveryActions(
                onBack = { recovery = false },
                // Not reachable: `hasLocalVault` is false below, which is what hides the export
                // row. This screen only ever opens on a device with no vault on it, so there is
                // nothing to take a copy of — and offering a button that produces an empty file
                // to somebody who is frightened would be worse than not offering one.
                onExport = {},
                onTryEmail = {
                    recovery = false
                    state = state.copy(step = SignInStep.CHOOSE, failure = null)
                },
                onTryGoogle = {
                    recovery = false
                    attempt { auth.signInWithGoogle(context, state.claim) }
                },
                onContactSupport = { context.openSupportMail() },
            ),
            googleAvailable = auth.googleAvailable,
            hasLocalVault = false,
        )
        return
    }

    SignInScreen(
        state = state,
        actions = SignInActions(
            onEmailChange = { state = state.copy(email = it, failure = null) },
            onCodeChange = { state = state.copy(code = it, failure = null) },
            onGoogle = { attempt { auth.signInWithGoogle(context, state.claim) } },
            onSendCode = { attempt { auth.sendEmailCode(state.email) } },
            onSubmitCode = { attempt { auth.verifyEmailCode(state.email, state.code, state.claim) } },
            onResend = { attempt { auth.sendEmailCode(state.email) } },
            onSkip = {
                onClaimOutstanding(false)
                onSkip()
            },
            onRecovery = { recovery = true },
            onClaim = { state = state.copy(step = SignInStep.CLAIM, failure = null) },
            onClaimInputChange = { state = state.copy(claimInput = it, claimFailure = null) },
            onClaimContinue = ::continueClaim,
            // No link: a vault of the account's own. Only rendered while `signedIn`.
            onProvision = { attempt { auth.provisionVault() } },
            onClaimBack = {
                onClaimOutstanding(false)
                state = state.copy(
                    step = SignInStep.CHOOSE,
                    claim = null,
                    claimInput = "",
                    claimFailure = null,
                )
            },
        ),
    )
}

/**
 * "Write to us."
 *
 * The composer opens with the subject filled and **no recipient**, because this build genuinely
 * has no support address: `TECH.md` §7.2's neutral domain is a gate before the first upload, and
 * the package name is still the deliberate `com.example` placeholder. Inventing a plausible
 * address here would send the one person who most needs a human reply into a black hole.
 */
private fun android.content.Context.openSupportMail() {
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
        putExtra(Intent.EXTRA_SUBJECT, getString(R.string.auth_recovery_eyebrow))
    }
    runCatching { startActivity(intent) }
}
