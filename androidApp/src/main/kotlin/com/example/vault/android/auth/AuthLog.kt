package com.example.vault.android.auth

import android.util.Log

/**
 * Structured logging for auth, with the same discipline as
 * [com.example.vault.shared.platform.Log] and for the same reason.
 *
 * `TECH.md` §6: *"No message content in logs. Ever. Scrub at the logger, from the first commit."*
 * The shared logger enforces that by having no free-text parameter anywhere — a closed [LogEvent]
 * enum, a closed `LogKey` enum, and no `String` overload on the field builder. Auth has no
 * message content to leak, but it has something almost as bad: **email addresses, bearer tokens
 * and Google account names**. So it gets the same shape.
 *
 * ### Why this is here and not in `shared`
 *
 * It should be in `shared`, as three more constants on `LogEvent`. It is not, because
 * the `shared` module is outside this area's write boundary in M3 and adding an enum constant there
 * would be a concurrent edit to a file another agent is holding.
 *
 * TODO(shared) — fold [AuthEvent] into `com.example.vault.shared.platform.LogEvent` and
 *  [AuthField] into `LogKey`, then delete this file and log through `systemLog()`. One logger,
 *  one place where the no-content rule is enforced, is strictly better than two.
 *
 * The constraint that matters is preserved exactly meanwhile: **there is no way to pass a string
 * into this logger.** [record] takes an event and an optional enum-or-int field, and nothing
 * else. An email address is not a value this function will accept.
 */
internal object AuthLog {

    private const val TAG = "vault"

    /** Every line auth can emit. Adding one is a deliberate act. */
    enum class AuthEvent {
        AUTH_SESSION_RESTORED,
        AUTH_SESSION_ABSENT,
        AUTH_REFRESH_SUCCEEDED,
        AUTH_REFRESH_REJECTED,
        AUTH_REFRESH_OFFLINE,
        AUTH_GOOGLE_SUCCEEDED,
        AUTH_GOOGLE_UNAVAILABLE,
        AUTH_EMAIL_CODE_SENT,
        AUTH_EMAIL_CODE_ACCEPTED,
        AUTH_EMAIL_CODE_REJECTED,
        AUTH_IDENTITY_RESOLVED,
        AUTH_VAULT_PROVISIONED,
        AUTH_VAULT_CLAIMED,
        AUTH_CLAIM_REFUSED,
        /** The server named a different vault than this device held; the rows were moved. */
        AUTH_IDENTITY_ADOPTED,
        /** The move failed and was rolled back; the device keeps the vault it had. */
        AUTH_IDENTITY_ADOPTION_FAILED,
        AUTH_SIGNED_OUT,
        AUTH_FAILED,
    }

    /** Every field name. Values may only be an enum constant or a number — never a string. */
    enum class AuthField {
        REASON,
        CAUSE,
        HTTP_STATUS,
    }

    fun record(event: AuthEvent) {
        Log.i(TAG, event.name.lowercase())
    }

    fun record(event: AuthEvent, field: AuthField, value: Enum<*>) {
        Log.i(TAG, "${event.name.lowercase()} ${field.name.lowercase()}=${value.name.lowercase()}")
    }

    fun record(event: AuthEvent, field: AuthField, value: Int) {
        Log.i(TAG, "${event.name.lowercase()} ${field.name.lowercase()}=$value")
    }
}
