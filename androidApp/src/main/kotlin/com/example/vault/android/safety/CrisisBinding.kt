package com.example.vault.android.safety

import android.content.Context
import com.example.vault.android.ui.model.CrisisResource as UiCrisisResource
// The shared types directly: `toSurface` names nested classifiers (`CrisisContact.Phone`), which
// a type alias cannot qualify.
import com.example.vault.shared.safety.CrisisContact
import com.example.vault.shared.safety.CrisisRegion
import com.example.vault.shared.safety.CrisisRegionListing
import com.example.vault.shared.safety.CrisisResource

/**
 * The seam between the resource *data* (this package) and the resource *screen*
 * (`ui.support`, which renders `VaultContent.crisisResources`).
 *
 * The screens deliberately know nothing about regions, SIM cards or intents — they take a flat
 * list and hand a tapped row back through `VaultActions.onCrisisResource`. This class produces
 * that list and turns the row that comes back into a dialer.
 *
 * It exists as its own file so that the coupling is exactly one import wide. If the UI model's
 * `CrisisResource` shape changes, this is the only thing that has to change with it;
 * [CrisisDirectory] stays pure Kotlin with no Android and no Compose in it, and stays testable
 * on the JVM.
 */
class CrisisBinding private constructor(
    val listing: CrisisRegionListing,
    val copy: CrisisCopy,
    private val bySurface: Map<UiCrisisResource, CrisisResource>,
) {

    /** What `VaultContent.crisisResources` is set to. Authored order, never sorted or ranked. */
    val resources: List<UiCrisisResource> get() = bySurface.keys.toList()

    /** "If someone is in danger right now, call 112." One quiet closing line, never a row. */
    val emergencySentence: String get() = copy.emergencySentence(listing.emergencyNumber)

    /**
     * Act on a tapped row.
     *
     * Returns [CrisisAction.Outcome.Unavailable] both when the phone has nothing to handle the
     * intent and when the row did not come from this binding — the latter can only happen if a
     * caller mixes lists from two regions, and silently dialling the wrong country's number
     * would be a genuinely dangerous way to fail.
     */
    fun open(context: Context, surface: UiCrisisResource): CrisisAction.Outcome {
        val resource = bySurface[surface] ?: return CrisisAction.Outcome.Unavailable
        return CrisisAction.open(context, resource)
    }

    companion object {

        /**
         * Build the binding for this device. Cheap and allocation-light — safe to call on
         * composition, though the host will normally hold one per screen.
         *
         * @param regionOverride the owner's explicit choice, if they have made one. Pass
         *   `CrisisPreferences.regionOverride(context)`; null means detect.
         */
        fun forDevice(context: Context, regionOverride: CrisisRegion? = null): CrisisBinding {
            val override = regionOverride ?: CrisisPreferences.regionOverride(context)
            val listing = CrisisLocale.listingFor(context, override)
            val copy = CrisisCopy.of(CrisisLocale.resolveLanguage(context))
            return CrisisBinding(
                listing = listing,
                copy = copy,
                bySurface = listing.resources.associateBy(::toSurface, { it }),
            )
        }

        /**
         * Map one resource onto the screens' type.
         *
         * The UI model carries `dial` / `sms` / `url` as three nullable strings and exactly one
         * is ever set, which is what keeps the row rendering trivial. The SMS *keyword* has no
         * home over there and does not need one: [CrisisBinding.open] looks the full contact back
         * up rather than reconstructing it from the surface, so nothing is lost in the crossing.
         */
        private fun toSurface(resource: CrisisResource): UiCrisisResource = UiCrisisResource(
            name = resource.name,
            description = resource.description,
            availability = resource.availability,
            dial = (resource.contact as? CrisisContact.Phone)?.number,
            sms = (resource.contact as? CrisisContact.Sms)?.number,
            url = (resource.contact as? CrisisContact.Web)?.url,
        )
    }
}
