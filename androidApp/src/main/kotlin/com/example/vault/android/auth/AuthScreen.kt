package com.example.vault.android.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import com.example.vault.android.ui.support.Gap
import com.example.vault.android.ui.support.VaultText
import com.example.vault.android.ui.support.c
import com.example.vault.android.ui.support.palette
import com.example.vault.android.ui.support.pressable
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

    // Not VaultScreen: the sign-in screen is hosted inside whatever the app's shell is, and
    // owning the window background from here would fight it. The column is still scrollable
    // through its host, and nothing in it has a fixed height.
    Column(
        modifier.fillMaxWidth(),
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
            VaultText(
                text = AuthCopy.SKIP,
                token = AvType.uiBase,
                colour = colours.inkMuted.c(),
                modifier = Modifier.pressable(onClick = actions.onSkip),
            )
            Gap(AvSpacing.Scale.md)
        }

        VaultText(
            text = AuthCopy.RECOVERY_LINK,
            token = AvType.uiSmall,
            colour = colours.inkDim.c(),
            modifier = Modifier.pressable(onClick = actions.onRecovery),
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

    VaultText(
        text = AuthCopy.CODE_RESEND,
        token = AvType.uiSmall,
        colour = colours.inkDim.c(),
        align = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .pressable(onClick = actions.onResend, enabled = !state.busy),
    )
}

/**
 * One sentence per failure.
 *
 * [AuthFailure.Rejected] deliberately does **not** render its status. A number on this screen
 * tells the owner nothing and reads as an error code at the moment they most need plain language;
 * the status is in the log, where it is useful.
 */
internal fun AuthFailure.sentence(): String = when (this) {
    AuthFailure.Offline -> AuthCopy.ERROR_OFFLINE
    AuthFailure.BadCode -> AuthCopy.ERROR_BAD_CODE
    AuthFailure.NoGoogleAccount -> AuthCopy.ERROR_NO_GOOGLE
    is AuthFailure.NotConfigured -> AuthCopy.ERROR_NOT_CONFIGURED
    AuthFailure.Cancelled -> ""
    is AuthFailure.Rejected -> AuthCopy.ERROR_UNKNOWN
    AuthFailure.Unknown -> AuthCopy.ERROR_UNKNOWN
}
