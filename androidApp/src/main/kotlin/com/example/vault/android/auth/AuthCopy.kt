package com.example.vault.android.auth

/**
 * The words on the sign-in and recovery screens.
 *
 * Held here for the same reason [com.example.vault.android.safety.CrisisCopy] is held next to the
 * crisis data: `res/values/` belongs to another part of the app in M3, and a string that exists
 * in one of two places is worse than one that exists honestly in the wrong place. The app's other
 * screens read from `com.example.vault.android.ui.copy.VaultCopy`, and these belong there.
 *
 * TODO(i18n) — fold into `VaultCopy` and then into `res/values` and `res/values-hi` string resources, with `hi` at the
 *  same time. `TECH.md` §3.1 puts i18n on day one.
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

    const val EYEBROW = "Your vault"

    const val HEADLINE = "Sign in to keep this vault in more than one place."

    /** The sentence that has to be true, and has to be said. */
    const val BODY =
        "Your vault already works on this phone without an account. Signing in adds a second " +
            "copy, so it survives losing the phone."

    const val GOOGLE = "Continue with Google"
    const val EMAIL = "Use an email address"

    const val EMAIL_PROMPT = "Where should the code go?"
    const val EMAIL_PLACEHOLDER = "you@example.com"
    const val EMAIL_SEND = "Send me a code"

    const val CODE_PROMPT = "We have sent a code. It is six digits."
    const val CODE_PLACEHOLDER = "000000"
    const val CODE_SUBMIT = "Continue"
    const val CODE_RESEND = "Send another one"

    const val SKIP = "Not now"
    const val RECOVERY_LINK = "I cannot get in"

    // ── Failures. One honest sentence each; never a status code, never a stack trace. ──

    const val ERROR_OFFLINE = "No connection. Your vault still works without one."
    const val ERROR_BAD_CODE = "That code did not work. Codes expire after a while."
    const val ERROR_NO_GOOGLE = "No Google account is available on this phone. Email works."
    const val ERROR_NOT_CONFIGURED = "This build cannot sign in. That is a fault at our end."
    const val ERROR_UNKNOWN = "That did not work. Try again in a moment."

    // ── Recovery ──

    const val RECOVERY_EYEBROW = "Getting back in"

    /** The first thing on the screen, because it is the thing they came to find out. */
    const val RECOVERY_REASSURANCE =
        "Nothing has been deleted. Vaults are not removed, and messages written for you stay " +
            "written for you."

    const val RECOVERY_EMAIL_TITLE = "Try the email address you used"
    const val RECOVERY_EMAIL_BODY =
        "A code goes to the address, not to the phone. You can read it on a laptop and type it " +
            "here."

    const val RECOVERY_GOOGLE_TITLE = "Try the Google account you used"
    const val RECOVERY_GOOGLE_BODY =
        "If you signed in with Google before, it will be the account you had then — not " +
            "necessarily the one this phone uses now."

    const val RECOVERY_EXPORT_TITLE = "Take a copy first"
    const val RECOVERY_EXPORT_BODY =
        "Whatever is already on this phone can be saved somewhere else right now, without " +
            "signing in to anything. Do this before you try anything else."

    const val RECOVERY_LOST_TITLE = "The address itself is gone"
    const val RECOVERY_LOST_BODY =
        "This is the one case we cannot solve from here, and it is the one we take most " +
            "seriously. Write to us and a person will read it — say which address you used and " +
            "roughly when. Do not delete the app in the meantime: the copy on this phone is real."

    const val RECOVERY_CONTACT = "Write to us"
}
