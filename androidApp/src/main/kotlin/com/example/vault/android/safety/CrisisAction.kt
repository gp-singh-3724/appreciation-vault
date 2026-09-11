package com.example.vault.android.safety

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
// The shared types directly: Kotlin will not let the package's type aliases qualify a nested
// classifier, and every branch below names one (`CrisisContact.Phone`).
import com.example.vault.shared.safety.CrisisContact
import com.example.vault.shared.safety.CrisisResource

/**
 * Turning a [CrisisResource] into something the phone does.
 *
 * The screens never build an [Intent] themselves — `VaultActions.onCrisisResource` hands the
 * resource back to the host and this is what the host calls. That keeps the composables pure
 * (they stay renderable in a preview) and keeps the one security-relevant decision here, in one
 * place, where it can be reviewed:
 *
 * **`ACTION_DIAL`, never `ACTION_CALL`.** The number is composed into the dialer and the owner
 * presses the green button. It costs one tap and it buys two things that matter more: the owner
 * keeps the last word at the moment they are least able to undo a mistake, and the app needs no
 * `CALL_PHONE` permission — so this feature adds nothing to the Play data-safety form and no
 * runtime permission prompt ever appears on the screen someone reached at 3am.
 *
 * Nothing here is logged. Not the resource, not the region, not that the screen was opened. See
 * the note on [CrisisPreferences].
 */
object CrisisAction {

    /**
     * Result of trying to act on a resource. [Unavailable] is not an error to apologise for —
     * a tablet with no dialer is a real device, and the screen just says so quietly.
     */
    sealed interface Outcome {
        data object Opened : Outcome
        data object Unavailable : Outcome
    }

    fun open(context: Context, resource: CrisisResource): Outcome =
        open(context, resource.contact)

    fun open(context: Context, contact: CrisisContact): Outcome {
        val intent = when (contact) {
            is CrisisContact.Phone ->
                Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", contact.number, null))

            is CrisisContact.Sms ->
                Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", contact.number, null))
                    // Prefilled, not sent. Every text line needs its keyword as the first
                    // message, and expecting someone to remember and type it is a step too many.
                    .putExtra("sms_body", contact.keyword)

            is CrisisContact.Web ->
                Intent(Intent.ACTION_VIEW, Uri.parse(contact.url))
                    // A crisis chat opens in the browser, with its own address bar and its own
                    // cookie jar. An in-app WebView would put this app between a person and a
                    // counselling service, which is the last place it should be.
                    .addCategory(Intent.CATEGORY_BROWSABLE)
        }

        // Outside an Activity there is no task to attach to, so one has to be started.
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        // No resolveActivity() check first: under Android 11 package visibility that call
        // returns null for apps this one has not declared in <queries>, so it would report
        // "unavailable" for a dialer that is in fact present. Starting and catching is the
        // behaviour that is actually correct on modern Android.
        return try {
            context.startActivity(intent)
            Outcome.Opened
        } catch (_: ActivityNotFoundException) {
            Outcome.Unavailable
        } catch (_: SecurityException) {
            Outcome.Unavailable
        }
    }
}
