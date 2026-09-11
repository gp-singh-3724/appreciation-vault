package com.example.vault.android.safety

import android.content.Context
import android.os.Build
import android.telephony.TelephonyManager
import com.example.vault.shared.safety.CrisisDirectory
import com.example.vault.shared.safety.CrisisRegion
import com.example.vault.shared.safety.CrisisRegionListing
import java.util.Locale

/**
 * Which country's helplines to show, and in which language to say it.
 *
 * `TECH.md` §3 ships to India *and* global, so "which list" is a real decision on every launch,
 * not a default with an override. Three signals, in this order:
 *
 *  1. **The SIM's country.** Where the phone's account lives. Survives travel, which is the point
 *     — a person abroad for a fortnight usually still wants the line they can afford to call and
 *     that answers in their language.
 *  2. **The network's country.** Used only when there is no SIM (dual-eSIM handsets, tablets,
 *     the emulator). A phone on Wi-Fi with no SIM reports nothing, and that is fine.
 *  3. **The device locale's region.** Always present, never wrong about *language*, often wrong
 *     about *place* — an `en-GB` phone in Bangalore is common. Hence last.
 *
 * Deliberately absent: location permission, IP geolocation, and any network call. Asking for
 * location to show a phone number would be grotesque on this screen, and `IDEA.md` §6.3 makes
 * privacy the product. If all three signals fail, [CrisisRegion.INTERNATIONAL] is a genuine
 * list of worldwide directories, not a degraded state.
 *
 * The owner can override the result — see [CrisisPreferences]. A person who has moved country
 * knows better than three heuristics, and a wrong list is exactly the failure that makes someone
 * give up on the screen.
 */
object CrisisLocale {

    /**
     * Resolve the region to show. Never throws: every call here is wrapped, because a
     * [TelephonyManager] on an odd OEM build is not worth a crash on this screen of all screens.
     */
    fun resolveRegion(context: Context, override: CrisisRegion? = null): CrisisRegion {
        override?.let { return it }

        val telephony = runCatching {
            context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        }.getOrNull()

        val sim = runCatching { telephony?.simCountryIso }.getOrNull()
        if (!sim.isNullOrBlank()) {
            val region = CrisisRegion.forCountry(sim)
            if (region != CrisisRegion.INTERNATIONAL) return region
        }

        // Empty with no service, and historically meaningless on CDMA-only hardware. There is no
        // need to test for that: `phoneType` is deprecated, and a blank result already falls
        // through to the locale — which is the same answer the test would have produced.
        val network = runCatching { telephony?.networkCountryIso }.getOrNull()
        if (!network.isNullOrBlank()) {
            val region = CrisisRegion.forCountry(network)
            if (region != CrisisRegion.INTERNATIONAL) return region
        }

        return CrisisRegion.forCountry(deviceLocale(context).country)
    }

    /** The listing to render. Always non-empty. */
    fun listingFor(context: Context, override: CrisisRegion? = null): CrisisRegionListing =
        CrisisDirectory.listingFor(resolveRegion(context, override))

    /**
     * Which language the screen speaks.
     *
     * Separate from the region on purpose: a Hindi-reading person in the UK should get the UK
     * numbers in Hindi, not Indian numbers in English. `DESIGN.md` §4.1 and `TECH.md` §3.1 both
     * treat that split as a day-one requirement rather than a Stage 2 retrofit.
     */
    fun resolveLanguage(context: Context): CrisisLanguage =
        CrisisLanguage.forTag(deviceLocale(context).language)

    private fun deviceLocale(context: Context): Locale {
        val config = context.resources.configuration
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            config.locales.takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
        } else {
            @Suppress("DEPRECATION")
            config.locale ?: Locale.getDefault()
        }
    }
}

/**
 * The owner's explicit choice of region, when they have made one.
 *
 * Stored in plain [android.content.SharedPreferences] and never synced. It is a display
 * preference, it contains nothing private, and putting it in the vault database would make it a
 * row that travels the sync stream — which is more machinery than a country code deserves.
 *
 * **Nothing else about this screen is ever recorded.** There is no "opened crisis resources"
 * event, no `SurfacingEvent`, no analytics, and no log line — not locally, and certainly not on a
 * server. `IDEA.md` §6.3 says privacy is the product; the moment somebody's worst night becomes a
 * row in a table, that claim is a lie. This absence is a feature, and it must survive review.
 */
object CrisisPreferences {

    private const val FILE = "vault_crisis_prefs"
    private const val KEY_REGION = "region_override"

    fun regionOverride(context: Context): CrisisRegion? {
        val stored = context
            .getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY_REGION, null)
            ?: return null
        return CrisisRegion.entries.firstOrNull { it.name == stored }
    }

    /** Pass null to go back to automatic detection. */
    fun setRegionOverride(context: Context, region: CrisisRegion?) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .apply { if (region == null) remove(KEY_REGION) else putString(KEY_REGION, region.name) }
            .apply()
    }
}
