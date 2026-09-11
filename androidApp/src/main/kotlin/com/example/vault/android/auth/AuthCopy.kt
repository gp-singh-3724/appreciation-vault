package com.example.vault.android.auth

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import com.example.vault.R

/**
 * The words on the sign-in and recovery screens.
 *
 * **Where the words actually are.** In `res/values/strings.xml` under `auth_*`, with Hindi in
 * `res/values-hi/`. `TECH.md` §3.1 puts i18n on day one and Hindi cannot ship out of Kotlin
 * literals, so this object is no longer a store of strings — it is the named seam between the
 * screens and the resource ids, and it is where the *reasoning* lives. The register below is the
 * reason each sentence is what it is; a translator gets the short form of it in the XML comments.
 *
 * Reading a resource needs a composition, which is why everything here is a `@Composable` getter.
 * The call sites did not have to change for that: they are all inside composables already, and
 * `AuthCopy.HEADLINE` still reads as a constant at the point of use.
 *
 * There are no exceptions left. The two reads that happen outside a composition go to the same
 * ids by another route: `AuthScreen.kt`'s `AuthFailure.sentence()` became `@Composable` (its one
 * call site already was), and `AppSignIn.openSupportMail()` is a `Context` extension, so it calls
 * `getString(R.string.auth_recovery_eyebrow)`. No auth string exists twice any more.
 *
 * ### The register
 *
 * Two rules, and both are about not lying to a frightened person.
 *
 * **Never imply the vault is behind the account.** It is not — the vault opens, reads and exports
 * with no account at all. Every sentence here says what signing in *adds* rather than what not
 * signing in *costs*. The screen that says "sign in to see your messages" is the screen that
 * makes someone believe they have lost a dead parent's words.
 *
 * **Never manufacture urgency.** `DESIGN.md` §13 forbids re-engagement manipulation, and a sign-in
 * screen is where it usually creeps in: no "don't lose your vault", no "secure your memories now".
 */
internal object AuthCopy {

    val EYEBROW: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_eyebrow)

    val HEADLINE: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_headline)

    /** The sentence that has to be true, and has to be said. */
    val BODY: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_body)

    val GOOGLE: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_google)

    val EMAIL: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_email)

    val EMAIL_PROMPT: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_email_prompt)

    val EMAIL_PLACEHOLDER: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_email_placeholder)

    val EMAIL_SEND: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_email_send)

    val CODE_PROMPT: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_code_prompt)

    val CODE_PLACEHOLDER: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_code_placeholder)

    val CODE_SUBMIT: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_code_submit)

    val CODE_RESEND: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_code_resend)

    val SKIP: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_skip)

    val RECOVERY_LINK: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_recovery_link)

    // ── The claim ──

    /** The entry point, for a recipient who starts on this phone with only the link. */
    val CLAIM_LINK: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_claim_link)

    /**
     * Says what the link does — makes the messages land *here* — and never that signing in is
     * how one gets to read them: the link already opens the reveal in any browser.
     */
    val CLAIM_PROMPT: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_claim_prompt)

    val CLAIM_PLACEHOLDER: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_claim_placeholder)

    val CLAIM_CONTINUE: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_claim_continue)

    val CLAIM_BACK: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_claim_back)

    /** Shown above the sign-in methods while a link is held. */
    val CLAIM_HELD: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_claim_held)

    /** [CLAIM_PROMPT] for a phone that is already signed in: there is no "next step". */
    val CLAIM_PROMPT_SIGNED_IN: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_claim_prompt_signed_in)

    /**
     * The state a refused claim leaves behind, said plainly: the account has no vault yet and
     * what is written stays on the phone until it does. A fact, not a warning — no "don't lose",
     * no "secure now" (`DESIGN.md` §13).
     */
    val CLAIM_NO_VAULT_BODY: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_claim_no_vault_body)

    /** The other exit: no link, so a vault of the account's own. `AuthController.provisionVault`. */
    val CLAIM_NO_LINK: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_claim_no_link)

    // ── Recovery ──

    /**
     * Also the subject line of the mail `AppSignIn.openSupportMail()` composes — that one is a
     * plain `Context` extension, so it reads `R.string.auth_recovery_eyebrow` with `getString`
     * rather than through this getter. Same id, same locale, one place to translate.
     */
    val RECOVERY_EYEBROW: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_recovery_eyebrow)

    /** The first thing on the screen, because it is the thing they came to find out. */
    val RECOVERY_REASSURANCE: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_recovery_reassurance)

    val RECOVERY_EMAIL_TITLE: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_recovery_email_title)

    val RECOVERY_EMAIL_BODY: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_recovery_email_body)

    val RECOVERY_GOOGLE_TITLE: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_recovery_google_title)

    val RECOVERY_GOOGLE_BODY: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_recovery_google_body)

    val RECOVERY_EXPORT_TITLE: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_recovery_export_title)

    val RECOVERY_EXPORT_BODY: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_recovery_export_body)

    val RECOVERY_LOST_TITLE: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_recovery_lost_title)

    val RECOVERY_LOST_BODY: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_recovery_lost_body)

    val RECOVERY_CONTACT: String
        @Composable @ReadOnlyComposable get() = stringResource(R.string.auth_recovery_contact)
}
