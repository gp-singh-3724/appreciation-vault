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
 * Two, not three. "Choose a method" and "type the code". There is no separate "enter your email"
 * screen — the field is on the first one, under the Google affordance, because a person who has
 * decided to use email should not have to press a button to be allowed to type.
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
)

enum class SignInStep { CHOOSE, CODE }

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

        when (state.step) {
            SignInStep.CHOOSE -> ChooseStep(state, actions)
            SignInStep.CODE -> CodeStep(state, actions)
        }

        state.failure?.let { failure ->
            Gap(AvSpacing.Scale.md)
            VaultText(
                text = failure.sentence(),
                token = AvType.uiSmall,
                colour = colours.inkMuted.c(),
            )
        }

        Gap(AvSpacing.Scale.xxl)

        if (state.dismissible) {
            QuietLink(
                label = AuthCopy.SKIP,
                onClick = actions.onSkip,
                colour = colours.inkMuted.c(),
                token = AvType.uiBase,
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
