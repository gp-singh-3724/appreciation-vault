package com.example.vault.android.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import com.example.vault.R
import com.example.vault.android.ui.support.Gap
import com.example.vault.android.ui.support.VaultScreen
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.palette
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvType

/**
 * Sign in.
 *
 * ### What this screen is not
 *
 * It is **not a gate**. C1 says the vault works offline and `STRATEGY.md` §4 says no account is
 * needed to keep it, so this screen is always skippable and never blocks the vault. [SignInState]
 * carries [SignInState.dismissible] and it is true in every flow except the one where the owner
 * navigated here deliberately.
 *
 * A pure function of its state, like the rest of the app's screens: it performs no side effect
 * and holds no controller, so a preview of it is a real rendering of a real state.
 *
 * ### Which step is showing
 *
 * "Choose a method" and "type the code", plus one that comes *before* choosing: "I received a
 * collection". There is no separate "enter your email" screen — the field is on the first one,
 * under the Google affordance, because a person who has decided to use email should not have to
 * press a button to be allowed to type.
 *
 * ### The claim
 *
 * A recipient who starts on this phone has one thing: the reveal link the organizer sent. The
 * [SignInStep.CLAIM] step takes it, and from then on the ordinary sign-in carries
 * [SignInState.claim] with it, so the account the sign-in creates is bound to the collection's
 * person row before anything else happens to it ([AuthController] says why the order matters).
 * The body copy above the steps does not change: the vault on this phone still works without an
 * account, and the claim is what makes the messages written for them land in it.
 */
@Immutable
data class SignInState(
    val step: SignInStep = SignInStep.CHOOSE,
    val email: String = "",
    val code: String = "",
    /** Only offered when a Google client id is configured — see [AuthConfig.googleAvailable]. */
    val googleAvailable: Boolean = false,
    val busy: Boolean = false,
    /** Null when nothing has gone wrong. Rendered as one quiet line, never as a red banner. */
    val failure: AuthFailure? = null,
    /** False only when the owner reached this screen on purpose from settings. */
    val dismissible: Boolean = true,
    /** What was pasted on the claim step, verbatim, until it is read into [claim]. */
    val claimInput: String = "",
    /** The reveal link, held: the sign-in that follows will claim with it. */
    val claim: RevealClaim? = null,
    /** Why the last claim did not bind. One quiet line, like [failure]. */
    val claimFailure: ClaimFailure? = null,
    /**
     * The phone is already signed in and the account owns no server vault — the state a refused
     * claim leaves behind (`AuthState.awaitsServerVault`). The claim step then reads differently:
     * the link binds the account directly rather than "on the next step", "Back" has nowhere to
     * go and becomes *Not now*, and the way out for someone with no link is offered in words —
     * [SignInActions.onProvision] — so the account is never left vault-less with no exit.
     */
    val signedIn: Boolean = false,
)

enum class SignInStep { CHOOSE, CODE, CLAIM }

@Stable
class SignInActions(
    val onEmailChange: (String) -> Unit = {},
    val onCodeChange: (String) -> Unit = {},
    val onGoogle: () -> Unit = {},
    val onSendCode: () -> Unit = {},
    val onSubmitCode: () -> Unit = {},
    val onResend: () -> Unit = {},
    val onSkip: () -> Unit = {},
    val onRecovery: () -> Unit = {},
    /** "I received a collection" — into the claim step. */
    val onClaim: () -> Unit = {},
    val onClaimInputChange: (String) -> Unit = {},
    /** Read the pasted link and go on to sign in with it held. */
    val onClaimContinue: () -> Unit = {},
    /** Leave the claim step, dropping whatever was pasted. */
    val onClaimBack: () -> Unit = {},
    /**
     * "I did not receive a link": give the signed-in account a vault of its own instead.
     * Offered only while [SignInState.signedIn]. See `AuthController.provisionVault`.
     */
    val onProvision: () -> Unit = {},
)

@Composable
fun SignInScreen(
    state: SignInState,
    actions: SignInActions,
    modifier: Modifier = Modifier,
) {
    val colours = palette()

    // VaultScreen, like every other screen in the app: its verticalScroll is the accessibility
    // contract (`ui.support.Scaffold`), not a layout convenience. At 200% text scale this screen
    // is taller than any phone viewport, and without the scroll the bottom of it — "I cannot get
    // in", the entry to account recovery — is simply unreachable. `DESIGN.md` §11 forbids that.
    VaultScreen(
        modifier = modifier,
        verticalArrangement = Arrangement.Top,
    ) {
        VaultText(
            text = AuthCopy.EYEBROW.uppercase(),
            token = AvType.eyebrow,
            colour = colours.inkDim.c(),
        )
        Gap(AvSpacing.Scale.lg)

        VaultText(
            text = AuthCopy.HEADLINE,
            token = AvType.title,
            colour = colours.ink.c(),
        )
        Gap(AvSpacing.Scale.md)

        VaultText(
            text = AuthCopy.BODY,
            token = AvType.prose,
            colour = colours.inkMuted.c(),
        )
        Gap(AvSpacing.Scale.xxl)

        if (state.claim != null && state.step != SignInStep.CLAIM) {
            // The link is in hand. Said once, above the methods, so the person knows the sign-in
            // they are about to do is the one that opens the collection here.
            VaultText(
                text = AuthCopy.CLAIM_HELD,
                token = AvType.uiBase,
                colour = colours.ink.c(),
            )
            Gap(AvSpacing.Scale.xl)
        }

        when (state.step) {
            SignInStep.CHOOSE -> ChooseStep(state, actions)
            SignInStep.CODE -> CodeStep(state, actions)
            SignInStep.CLAIM -> ClaimStep(state, actions)
        }

        state.failure?.let { failure ->
            Gap(AvSpacing.Scale.md)
            VaultText(
                text = failure.sentence(),
                token = AvType.uiSmall,
                colour = colours.inkMuted.c(),
            )
        }
        state.claimFailure?.let { failure ->
            Gap(AvSpacing.Scale.md)
            VaultText(
                text = failure.sentence(),
                token = AvType.uiSmall,
                colour = colours.inkMuted.c(),
            )
        }

        Gap(AvSpacing.Scale.xxl)

        if (state.step == SignInStep.CLAIM) {
            if (state.signedIn) {
                // Already signed in, over a vault no server holds. Said plainly — what is
                // written stays on this phone until the account has a vault — and both exits
                // offered: a vault of its own, or not now. Neither sentence makes the vault
                // sound like it is behind the account; it is not, and it is open behind this.
                VaultText(
                    text = AuthCopy.CLAIM_NO_VAULT_BODY,
                    token = AvType.uiSmall,
                    colour = colours.inkMuted.c(),
                )
                Gap(AvSpacing.Scale.md)
                QuietLink(
                    label = AuthCopy.CLAIM_NO_LINK,
                    onClick = actions.onProvision,
                    colour = colours.inkMuted.c(),
                    token = AvType.uiBase,
                    enabled = !state.busy,
                )
                Gap(AvSpacing.Scale.md)
                QuietLink(
                    label = AuthCopy.SKIP,
                    onClick = actions.onSkip,
                    colour = colours.inkMuted.c(),
                    token = AvType.uiBase,
                )
            } else {
                QuietLink(
                    label = AuthCopy.CLAIM_BACK,
                    onClick = actions.onClaimBack,
                    colour = colours.inkMuted.c(),
                    token = AvType.uiBase,
                )
            }
            return@VaultScreen
        }

        if (state.dismissible) {
            QuietLink(
                label = AuthCopy.SKIP,
                onClick = actions.onSkip,
                colour = colours.inkMuted.c(),
                token = AvType.uiBase,
            )
            Gap(AvSpacing.Scale.md)
        }

        if (state.claim == null) {
            QuietLink(
                label = AuthCopy.CLAIM_LINK,
                onClick = actions.onClaim,
                colour = colours.inkDim.c(),
            )
            Gap(AvSpacing.Scale.md)
        }

        QuietLink(
            label = AuthCopy.RECOVERY_LINK,
            onClick = actions.onRecovery,
            colour = colours.inkDim.c(),
        )
    }
}

/**
 * The reveal link, pasted.
 *
 * One field and one button. The field takes anything — the whole link, the message it came in,
 * the bare secret — and [RevealLink] reads the secret out of it; the shell decides what to do
 * when there is none to read. The keyboard is a URI keyboard so the punctuation a link needs is
 * on the first layer.
 */
@Composable
private fun ClaimStep(state: SignInState, actions: SignInActions) {
    val colours = palette()

    VaultText(
        // "Signing in on the next step" is not true of a phone that already has.
        text = if (state.signedIn) AuthCopy.CLAIM_PROMPT_SIGNED_IN else AuthCopy.CLAIM_PROMPT,
        token = AvType.uiBase,
        colour = colours.inkMuted.c(),
    )
    Gap(AvSpacing.Scale.base)

    QuietTextField(
        value = state.claimInput,
        onValueChange = actions.onClaimInputChange,
        placeholder = AuthCopy.CLAIM_PLACEHOLDER,
        keyboardType = KeyboardType.Uri,
        imeAction = ImeAction.Go,
        onImeAction = actions.onClaimContinue,
    )
    Gap(AvSpacing.Scale.md)

    QuietButton(
        label = AuthCopy.CLAIM_CONTINUE,
        onClick = actions.onClaimContinue,
        enabled = !state.busy && state.claimInput.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ChooseStep(state: SignInState, actions: SignInActions) {
    val colours = palette()

    if (state.googleAvailable) {
        QuietButton(
            label = AuthCopy.GOOGLE,
            onClick = actions.onGoogle,
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth(),
        )
        Gap(AvSpacing.Scale.xl)
    }

    VaultText(
        text = AuthCopy.EMAIL_PROMPT,
        token = AvType.uiBase,
        colour = colours.inkMuted.c(),
    )
    Gap(AvSpacing.Scale.base)

    QuietTextField(
        value = state.email,
        onValueChange = actions.onEmailChange,
        placeholder = AuthCopy.EMAIL_PLACEHOLDER,
        keyboardType = KeyboardType.Email,
        imeAction = ImeAction.Send,
        onImeAction = actions.onSendCode,
    )
    Gap(AvSpacing.Scale.md)

    QuietButton(
        label = AuthCopy.EMAIL_SEND,
        onClick = actions.onSendCode,
        enabled = !state.busy && state.email.isNotBlank(),
        emphasis = !state.googleAvailable,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun CodeStep(state: SignInState, actions: SignInActions) {
    val colours = palette()

    VaultText(
        text = AuthCopy.CODE_PROMPT,
        token = AvType.uiBase,
        colour = colours.inkMuted.c(),
    )
    Gap(AvSpacing.Scale.base)

    QuietTextField(
        value = state.code,
        onValueChange = { typed ->
            // Filtered here rather than validated later, so the field cannot hold a value the
            // server would reject and the owner never sees "that code is wrong" for a stray space
            // a keyboard's autocorrect put in.
            actions.onCodeChange(typed.filter(Char::isDigit).take(EMAIL_CODE_LENGTH))
        },
        placeholder = AuthCopy.CODE_PLACEHOLDER,
        keyboardType = KeyboardType.NumberPassword,
        imeAction = ImeAction.Go,
        onImeAction = actions.onSubmitCode,
    )
    Gap(AvSpacing.Scale.md)

    QuietButton(
        label = AuthCopy.CODE_SUBMIT,
        onClick = actions.onSubmitCode,
        enabled = !state.busy && state.code.length == EMAIL_CODE_LENGTH,
        modifier = Modifier.fillMaxWidth(),
    )
    Gap(AvSpacing.Scale.md)

    QuietLink(
        label = AuthCopy.CODE_RESEND,
        onClick = actions.onResend,
        colour = colours.inkDim.c(),
        modifier = Modifier.fillMaxWidth(),
        enabled = !state.busy,
        align = TextAlign.Center,
    )
}

/**
 * One sentence per failure.
 *
 * [AuthFailure.Rejected] deliberately does **not** render its status. A number on this screen
 * tells the owner nothing and reads as an error code at the moment they most need plain language;
 * the status is in the log, where it is useful.
 *
 * `@Composable` only because the words live in `res/values/strings.xml` now, and [stringResource]
 * needs a composition to read the right locale's copy out of. A person who cannot get in is
 * exactly who should not be handed an English sentence under a Hindi headline. Nothing about the
 * mapping is stateful — hence `@ReadOnlyComposable`.
 */
@Composable
@ReadOnlyComposable
internal fun AuthFailure.sentence(): String = when (this) {
    AuthFailure.Offline -> stringResource(R.string.auth_error_offline)
    AuthFailure.BadCode -> stringResource(R.string.auth_error_bad_code)
    AuthFailure.NoGoogleAccount -> stringResource(R.string.auth_error_no_google)
    is AuthFailure.NotConfigured -> stringResource(R.string.auth_error_not_configured)
    AuthFailure.Cancelled -> ""
    is AuthFailure.Rejected -> stringResource(R.string.auth_error_unknown)
    AuthFailure.Unknown -> stringResource(R.string.auth_error_unknown)
}

/**
 * One sentence per refusal. The server makes "no such link", "revoked" and "expired" one answer
 * on purpose, so they are one sentence here; the two it does distinguish — already claimed, and
 * an account that already holds a vault — each get the sentence that tells the person what to do.
 */
@Composable
@ReadOnlyComposable
internal fun ClaimFailure.sentence(): String = when (this) {
    ClaimFailure.NOT_FOUND -> stringResource(R.string.auth_claim_error_not_found)
    ClaimFailure.ALREADY_CLAIMED -> stringResource(R.string.auth_claim_error_taken)
    ClaimFailure.ACCOUNT_NOT_EMPTY -> stringResource(R.string.auth_claim_error_not_empty)
    ClaimFailure.NOT_SIGNED_IN -> stringResource(R.string.auth_claim_error_not_signed_in)
    ClaimFailure.UNAVAILABLE -> stringResource(R.string.auth_claim_error_unavailable)
}
