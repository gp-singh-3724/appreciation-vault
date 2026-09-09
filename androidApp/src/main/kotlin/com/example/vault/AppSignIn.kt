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
import com.example.vault.android.auth.AuthCopy
import com.example.vault.android.auth.AuthOutcome
import com.example.vault.android.auth.RecoveryActions
import com.example.vault.android.auth.SignInActions
import com.example.vault.android.auth.SignInScreen
import com.example.vault.android.auth.SignInState
import com.example.vault.android.auth.SignInStep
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
 * ## Why the screen holds no controller
 *
 * `SignInScreen` and `AccountRecoveryScreen` are pure functions of their state — that is what
 * makes their previews real. Every side effect they need is performed here.
 */
@Composable
fun AppSignIn(session: AppSession, onSkip: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth = session.auth

    var state by remember { mutableStateOf(SignInState(googleAvailable = auth.googleAvailable)) }
    var recovery by rememberSaveable { mutableStateOf(false) }

    fun settle(outcome: AuthOutcome) {
        when (outcome) {
            is AuthOutcome.Success -> scope.launch { session.adopt(outcome.state) }
            is AuthOutcome.CodeSent -> state = state.copy(
                step = SignInStep.CODE,
                email = outcome.email,
                code = "",
                busy = false,
                failure = null,
            )

            is AuthOutcome.Failed -> state = state.copy(busy = false, failure = outcome.failure)
        }
    }

    fun attempt(block: suspend () -> AuthOutcome) {
        if (state.busy) return
        state = state.copy(busy = true, failure = null)
        scope.launch { settle(block()) }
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
                    attempt { auth.signInWithGoogle(context) }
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
            onGoogle = { attempt { auth.signInWithGoogle(context) } },
            onSendCode = { attempt { auth.sendEmailCode(state.email) } },
            onSubmitCode = { attempt { auth.verifyEmailCode(state.email, state.code) } },
            onResend = { attempt { auth.sendEmailCode(state.email) } },
            onSkip = onSkip,
            onRecovery = { recovery = true },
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
        putExtra(Intent.EXTRA_SUBJECT, AuthCopy.RECOVERY_EYEBROW)
    }
    runCatching { startActivity(intent) }
}
