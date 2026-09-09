package com.example.vault.android.safety

/*
 * =============================================================================================
 *  ⚠  THIS LIST NEEDS HUMAN VERIFICATION BEFORE ANY REAL RELEASE.  ⚠
 *
 *  Every number, hour and language claim below was written from memory and has NOT been dialled.
 *  Crisis lines change numbers, change hours, run out of funding and close. A dead crisis line
 *  is worse than no crisis line: someone reaches the end of their tolerance for trying, and the
 *  product told them this was where to go.
 *
 *  Before the first build that reaches a person who is not the author:
 *
 *   1. DIAL every [CrisisContact.Phone] in this file, from the country it is listed under.
 *      Confirm it is answered, confirm it is free or note the cost, confirm the stated hours.
 *   2. SEND to every [CrisisContact.Sms] short code and confirm the auto-reply arrives.
 *   3. OPEN every [CrisisContact.Web] URL and confirm it still resolves to a helpline directory
 *      and not to a parked domain, an ad page, or a redirect chain.
 *   4. Re-check the language claims. "20 languages" is a marketing line on a government page,
 *      not a promise; state only what a caller actually gets.
 *   5. Put a recurring calendar reminder — quarterly — to do 1–4 again. This file rots silently.
 *
 *  Sources to verify against, not to trust blindly:
 *   · Tele-MANAS   — Ministry of Health and Family Welfare, Government of India
 *   · KIRAN        — Ministry of Social Justice and Empowerment, Government of India
 *   · AASRA / Vandrevala / iCall / Sneha — each org's own current site
 *   · findahelpline.com and befrienders.org — maintained directories, best universal fallback
 *
 *  DO NOT add a resource here without a source and a dialled test. DO NOT let a translation
 *  agency touch these strings without a native speaker re-reading the tone: `IDEA.md` §6.1 is a
 *  duty of care, not a compliance checkbox.
 * =============================================================================================
 */

/**
 * How to reach a resource. Closed, because every arm needs a different [android.content.Intent]
 * and a stringly-typed "contact" field is how a phone number ends up in a browser.
 *
 * There is deliberately no `Email` arm. Email is not a crisis channel — the reply latency is
 * days, and offering it beside a 24-hour line implies an equivalence that does not exist.
 */
sealed interface CrisisContact {

    /**
     * A number to dial.
     *
     * The app **composes** the number and hands it to the dialer; it never places the call
     * (`ACTION_DIAL`, never `ACTION_CALL`). Two reasons, and both matter more than the extra tap:
     * the owner keeps the last word at the moment they are least able to undo a mistake, and the
     * app needs no `CALL_PHONE` permission, so nothing about this feature shows up in the Play
     * data-safety form as a capability the product does not want.
     */
    data class Phone(val number: String) : CrisisContact

    /** A text line. [keyword] is prefilled; the owner still presses send. */
    data class Sms(val number: String, val keyword: String) : CrisisContact

    /** A directory or a chat service. Opened in the browser, never in an in-app WebView. */
    data class Web(val url: String) : CrisisContact
}

/**
 * One place to reach.
 *
 * Note what this type does not carry: severity, priority, an icon, or a colour. Every resource
 * renders identically and in the authored order. Ranking them would be a clinical judgement the
 * product is not qualified to make, and colour-coding them would make the screen alarming, which
 * `STRATEGY.md` §4.2 rules out explicitly.
 */
data class CrisisResource(
    /** Stable, for tests and for the quarterly re-verification pass. Never shown. */
    val id: String,
    val name: String,
    /** One line, plain, no urgency language. */
    val description: String,
    /** Hours as a caller experiences them, not as a press release states them. */
    val availability: String,
    val contact: CrisisContact,
)

/**
 * A country's list, plus the emergency number that country actually uses.
 *
 * [emergencyNumber] is rendered as a quiet closing sentence, never as a row and never first.
 * Leading with "call 112" treats a person looking for someone to talk to as an incident, which
 * is precisely the register `DESIGN.md` §8 rules out for this screen.
 */
data class CrisisRegionListing(
    val region: CrisisRegion,
    val resources: List<CrisisResource>,
    val emergencyNumber: String,
)

/**
 * Which country's list to show.
 *
 * `TECH.md` §3 committed to India *and* global from day one, so there is no "default" market
 * here — [INTERNATIONAL] is a real fallback list of worldwide directories, not an empty state.
 */
enum class CrisisRegion(val isoCountry: String?) {
    INDIA("IN"),
    UNITED_STATES("US"),
    UNITED_KINGDOM("GB"),
    CANADA("CA"),
    AUSTRALIA("AU"),
    NEW_ZEALAND("NZ"),
    IRELAND("IE"),
    SINGAPORE("SG"),

    /** Everywhere else, and the fallback when the country cannot be determined. */
    INTERNATIONAL(null),
    ;

    companion object {
        private val byCountry: Map<String, CrisisRegion> =
            entries.mapNotNull { r -> r.isoCountry?.let { it to r } }.toMap()

        /** Case-insensitive ISO-3166 alpha-2 lookup. Unknown or blank falls to [INTERNATIONAL]. */
        fun forCountry(isoCountry: String?): CrisisRegion {
            val key = isoCountry?.trim()?.uppercase().orEmpty()
            if (key.length != 2) return INTERNATIONAL
            return byCountry[key] ?: INTERNATIONAL
        }
    }
}

/**
 * The resources themselves. A data file, not a composable (per the M3 brief) — so that a
 * verification pass is a diff a non-Android person can read, and so the whole list is testable
 * without a device.
 *
 * Ordering rule, applied to every list: **free, national, 24-hour, human-answered first**;
 * directories last. Nothing here is ranked by how "serious" it is.
 */
object CrisisDirectory {

    /**
     * Directories that work from anywhere. Appended to every region's list, including
     * [CrisisRegion.INTERNATIONAL]'s own, because a person may be travelling, may be an
     * immigrant who wants a line in their own language, or may be in a country this file has
     * never heard of.
     */
    private val universal: List<CrisisResource> = listOf(
        CrisisResource(
            id = "find-a-helpline",
            name = "Find a Helpline",
            description = "Free helplines in almost every country, by phone, text or chat.",
            availability = "Open in your browser",
            contact = CrisisContact.Web("https://findahelpline.com"),
        ),
        CrisisResource(
            id = "befrienders-worldwide",
            name = "Befrienders Worldwide",
            description = "A directory of emotional-support centres run by volunteers.",
            availability = "Open in your browser",
            contact = CrisisContact.Web("https://www.befrienders.org"),
        ),
    )

    // ── India ────────────────────────────────────────────────────────────────────────────────
    //
    // TECH.md §3 sequences India first, so this is the list most likely to be used and the one
    // that most needs dialling before release. Numbers are written in the form a caller dials
    // from an Indian phone — no +91 on the national short codes, because prefixing them breaks
    // the call.
    private val india: List<CrisisResource> = listOf(
        CrisisResource(
            id = "in-tele-manas",
            name = "Tele-MANAS",
            description = "The national mental-health helpline. Free, and answered in many languages.",
            availability = "Day and night",
            contact = CrisisContact.Phone("14416"),
        ),
        CrisisResource(
            id = "in-kiran",
            name = "KIRAN",
            description = "A free national helpline for distress, anxiety and low mood.",
            availability = "Day and night",
            contact = CrisisContact.Phone("18005990019"),
        ),
        CrisisResource(
            id = "in-aasra",
            name = "AASRA",
            description = "Volunteers who listen, without judgement and without advice you did not ask for.",
            availability = "Day and night",
            contact = CrisisContact.Phone("+919820466726"),
        ),
        CrisisResource(
            id = "in-vandrevala",
            name = "Vandrevala Foundation",
            description = "Counsellors on the phone, free, anywhere in India.",
            availability = "Day and night",
            contact = CrisisContact.Phone("+919999666555"),
        ),
        CrisisResource(
            id = "in-icall",
            name = "iCall",
            description = "Trained counsellors at TISS. Good if you would rather talk than be talked to.",
            availability = "Monday to Saturday, 10am to 8pm",
            contact = CrisisContact.Phone("+919152987821"),
        ),
        CrisisResource(
            id = "in-sneha",
            name = "SNEHA, Chennai",
            description = "Volunteers who sit with people in despair. In Tamil and English.",
            availability = "Day and night",
            contact = CrisisContact.Phone("+914424640050"),
        ),
    )

    private val unitedStates: List<CrisisResource> = listOf(
        CrisisResource(
            id = "us-988",
            name = "988 Suicide & Crisis Lifeline",
            description = "Call or text. Free and confidential, anywhere in the US.",
            availability = "Day and night",
            contact = CrisisContact.Phone("988"),
        ),
        CrisisResource(
            id = "us-crisis-text-line",
            name = "Crisis Text Line",
            description = "If you would rather write than speak.",
            availability = "Day and night",
            contact = CrisisContact.Sms(number = "741741", keyword = "HOME"),
        ),
        CrisisResource(
            id = "us-trevor",
            name = "The Trevor Project",
            description = "For LGBTQ young people, by people who have been there.",
            availability = "Day and night",
            contact = CrisisContact.Phone("18664887386"),
        ),
    )

    private val unitedKingdom: List<CrisisResource> = listOf(
        CrisisResource(
            id = "uk-samaritans",
            name = "Samaritans",
            description = "Someone will listen for as long as you want to talk. Free from any phone.",
            availability = "Day and night",
            contact = CrisisContact.Phone("116123"),
        ),
        CrisisResource(
            id = "uk-shout",
            name = "Shout",
            description = "A text conversation with a trained volunteer.",
            availability = "Day and night",
            contact = CrisisContact.Sms(number = "85258", keyword = "SHOUT"),
        ),
    )

    private val canada: List<CrisisResource> = listOf(
        CrisisResource(
            id = "ca-988",
            name = "9-8-8 Suicide Crisis Helpline",
            description = "Call or text, in English or French.",
            availability = "Day and night",
            contact = CrisisContact.Phone("988"),
        ),
    )

    private val australia: List<CrisisResource> = listOf(
        CrisisResource(
            id = "au-lifeline",
            name = "Lifeline",
            description = "Crisis support and someone to talk to, anywhere in Australia.",
            availability = "Day and night",
            contact = CrisisContact.Phone("131114"),
        ),
        CrisisResource(
            id = "au-beyond-blue",
            name = "Beyond Blue",
            description = "For anxiety, depression and the long flat stretches.",
            availability = "Day and night",
            contact = CrisisContact.Phone("1300224636"),
        ),
    )

    private val newZealand: List<CrisisResource> = listOf(
        CrisisResource(
            id = "nz-1737",
            name = "1737, Need to Talk?",
            description = "Free call or text with a trained counsellor.",
            availability = "Day and night",
            contact = CrisisContact.Phone("1737"),
        ),
    )

    private val ireland: List<CrisisResource> = listOf(
        CrisisResource(
            id = "ie-samaritans",
            name = "Samaritans",
            description = "Someone will listen for as long as you want to talk. Free from any phone.",
            availability = "Day and night",
            contact = CrisisContact.Phone("116123"),
        ),
        CrisisResource(
            id = "ie-text-about-it",
            name = "Text About It",
            description = "A text conversation with a trained volunteer.",
            availability = "Day and night",
            contact = CrisisContact.Sms(number = "50808", keyword = "HELLO"),
        ),
    )

    private val singapore: List<CrisisResource> = listOf(
        CrisisResource(
            id = "sg-sos",
            name = "Samaritans of Singapore",
            description = "Someone to talk to when things are too much.",
            availability = "Day and night",
            contact = CrisisContact.Phone("1767"),
        ),
    )

    private val regional: Map<CrisisRegion, List<CrisisResource>> = mapOf(
        CrisisRegion.INDIA to india,
        CrisisRegion.UNITED_STATES to unitedStates,
        CrisisRegion.UNITED_KINGDOM to unitedKingdom,
        CrisisRegion.CANADA to canada,
        CrisisRegion.AUSTRALIA to australia,
        CrisisRegion.NEW_ZEALAND to newZealand,
        CrisisRegion.IRELAND to ireland,
        CrisisRegion.SINGAPORE to singapore,
        CrisisRegion.INTERNATIONAL to emptyList(),
    )

    /**
     * The emergency number per region. Rendered as one quiet closing sentence and nothing else.
     *
     * 112 works alongside the national number across the EU and in India; 911 in North America;
     * 999 in the UK and Ireland (112 also connects); 000 in Australia; 111 in New Zealand.
     */
    private val emergency: Map<CrisisRegion, String> = mapOf(
        CrisisRegion.INDIA to "112",
        CrisisRegion.UNITED_STATES to "911",
        CrisisRegion.UNITED_KINGDOM to "999",
        CrisisRegion.CANADA to "911",
        CrisisRegion.AUSTRALIA to "000",
        CrisisRegion.NEW_ZEALAND to "111",
        CrisisRegion.IRELAND to "112",
        CrisisRegion.SINGAPORE to "995",
        CrisisRegion.INTERNATIONAL to "112",
    )

    /** The list for one region, with the universal directories appended. Never empty. */
    fun listingFor(region: CrisisRegion): CrisisRegionListing = CrisisRegionListing(
        region = region,
        resources = regional.getValue(region) + universal,
        emergencyNumber = emergency.getValue(region),
    )

    /** Every id in the file, so a test can assert the verification pass covered all of them. */
    fun allResources(): List<CrisisResource> =
        (regional.values.flatten() + universal).distinctBy { it.id }
}
