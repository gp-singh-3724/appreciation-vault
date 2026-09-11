package com.example.vault.shared.safety

/*
 * =============================================================================================
 *  THE CRISIS DIRECTORY. ONE FILE, BOTH PLATFORMS.
 *
 *  This is the only hand-edited copy of these numbers. It lives in `shared/` because it is read
 *  by Android (directly) and by the web vault (through the emitted
 *  `web/src/lib/safety/crisis-directory.generated.ts`, which is produced from this file and
 *  checked against it on every `check` — see CrisisDirectoryEmitTest). A hand-written
 *  TypeScript transcription would be a fork, and a fork of this list is exactly the silent rot
 *  the verification rules below exist to prevent.
 *
 *  ── WHAT A ROW MUST CARRY BEFORE IT REACHES A PERSON ──
 *
 *  Every row carries a [CrisisVerification]: the organisation's own page the claims were read
 *  from, the date they were read, and the date a human last dialled or texted it from that
 *  country. A row whose claims nobody has been able to read off the organisation's own page is
 *  [CrisisVerification.withheld] and is **filtered out of every listing by
 *  [CrisisDirectory.listingFor]**, so it cannot reach a screen by being forgotten. The row stays
 *  in the file, visibly unfinished, because deleting it would also delete the knowledge that it
 *  is missing.
 *
 *  A dead crisis line is worse than no crisis line: someone reaches the end of their tolerance
 *  for trying, and the product told them this was where to go. `docs/IDEA.md` §6 is why that is
 *  the one unforgivable failure here, and `docs/RELEASE.md` §1 is the gate with teeth:
 *
 *   1. DIAL every [CrisisContact.Phone], from the country it is listed under. Confirm it is
 *      answered, confirm it is free or note the cost, confirm the stated hours.
 *   2. SEND to every [CrisisContact.Sms] short code with the keyword as written, and confirm the
 *      reply arrives.
 *   3. OPEN every [CrisisContact.Web] URL and confirm it still resolves to a helpline directory
 *      and not to a parked domain, an ad page, or a redirect chain.
 *   4. Re-check the language claims. "20 languages" is a marketing line on a government page,
 *      not a promise; state only what a caller actually gets.
 *   5. Quarterly, do 1-4 again and move the dates forward. RELEASE.md §1.5 owns the reminder.
 *
 *  A FAILED check is never left as it was: the row is removed, or its availability string is
 *  downgraded to what a caller actually gets. Both of those have already happened once — see
 *  `in-icall` and `in-aasra` below.
 *
 *  DO NOT add a resource here without a verification record; `CrisisDirectoryTest` pins the id
 *  list in both directions, so a new row fails the build until someone says where its claims
 *  came from. DO NOT let a translation agency touch these strings without a native speaker
 *  re-reading the tone: `IDEA.md` §6.1 is a duty of care, not a compliance checkbox.
 * =============================================================================================
 */

/**
 * How to reach a resource. Closed, because every arm needs a different platform affordance and a
 * stringly-typed "contact" field is how a phone number ends up in a browser.
 *
 * There is deliberately no `Email` arm. Email is not a crisis channel — the reply latency is
 * days, and offering it beside a 24-hour line implies an equivalence that does not exist.
 */
sealed interface CrisisContact {

    /**
     * A number to dial.
     *
     * Both platforms **compose** the number and hand it over; neither places the call. On
     * Android that is `ACTION_DIAL`, never `ACTION_CALL`; on the web it is a `tel:` link the
     * person taps, which hands the number to the dialer and stops. Two reasons, and both matter
     * more than the extra tap: the owner keeps the last word at the moment they are least able
     * to undo a mistake, and the app needs no `CALL_PHONE` permission, so nothing about this
     * feature shows up in the Play data-safety form as a capability the product does not want.
     */
    data class Phone(val number: String) : CrisisContact

    /** A text line. [keyword] is prefilled; the owner still presses send. */
    data class Sms(val number: String, val keyword: String) : CrisisContact

    /**
     * A directory or a chat service. Opened in the platform browser — on Android never an
     * in-app WebView, on the web a new tab with `rel="noopener noreferrer"` — so the product
     * never sits between a person and a counselling service.
     */
    data class Web(val url: String) : CrisisContact
}

/**
 * Where a row's claims came from, and what has actually been tried.
 *
 * This is data rather than a comment because a comment cannot be asserted on. `RELEASE.md` §1
 * reads these three fields directly, and [CrisisDirectory.listingFor] withholds rows that have
 * no page behind them.
 */
data class CrisisVerification(
    /**
     * The organisation's **own** current page the name, number, hours and cost were read off.
     * Never an aggregator, never a news article, never a government list quoting a third party.
     * `http` is permitted here — some of these charities have not moved — but a `Web` contact
     * that a person taps must still be `https`.
     */
    val page: String,
    /** ISO-8601 date that page was last read, or null when nobody has been able to read it. */
    val pageReadOn: String?,
    /**
     * ISO-8601 date a human last dialled or texted this row **from the country it is listed
     * under**, or null. Null is the state of every phone and text row in this file today: see
     * RELEASE.md §1.3, which is where the closed testers place those calls. A `Web` row needs no
     * dialling — opening it is the whole test — and carries the page date here.
     */
    val dialledOn: String?,
    /**
     * One line for the next person who tries, on a row nobody could verify. Never rendered — it
     * is a note to a maintainer, in the data rather than in a comment so that a test can insist
     * a withheld row explains itself.
     */
    val note: String? = null,
) {
    /**
     * Whether this row may be shown at all. False keeps it in the file and off every screen.
     *
     * Note what this does NOT gate: [dialledOn]. Gating the screen on a dialled test would empty
     * India on the first build, and a page-confirmed number is a defensible thing to show a
     * closed tester who has been told the list is unverified. Shipping to a stranger is gated on
     * it, and that gate is a human one in RELEASE.md §1 rather than a silent filter here.
     */
    val isShowable: Boolean get() = pageReadOn != null

    companion object {
        /** The claims below were read off the organisation's own page on [pageReadOn]. */
        fun page(url: String, on: String, dialledOn: String? = null) =
            CrisisVerification(page = url, pageReadOn = on, dialledOn = dialledOn)

        /**
         * Nobody has managed to read this organisation's own page, so the row is withheld from
         * every listing. [why] is one line for the next person who tries.
         */
        fun withheld(url: String, why: String) =
            CrisisVerification(page = url, pageReadOn = null, dialledOn = null, note = why)
    }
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
    val verification: CrisisVerification,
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

        /**
         * The region for an IANA time-zone id — `Asia/Kolkata`, `Europe/Dublin`,
         * `Australia/Perth`.
         *
         * **Why a time zone, and why there is no country header.** `CrisisLocale` on Android
         * refuses IP geolocation and location permission outright: asking a person where they
         * are in order to show them a phone number would be grotesque on this screen, and
         * `IDEA.md` §6.3 makes privacy the product. The web vault has no SIM to ask, so it asks
         * the browser what the clock is set to — `Intl.DateTimeFormat().resolvedOptions()
         * .timeZone`, a value the page already has, that costs no permission prompt, and that
         * never leaves the device. Nothing is sent to the server to resolve a region, no
         * `CF-IPCountry` or equivalent header is read, and the server therefore learns nothing
         * new about where a recipient opened their vault. If a country header is ever introduced
         * it has to be argued for here, in writing, against that sentence.
         *
         * A time zone is a worse signal than a SIM and a better one than an IP: it is wrong for
         * a traveller who has let their phone change zones, and it cannot distinguish the zones
         * several countries share. Both failures land on [INTERNATIONAL] or on a neighbour, and
         * both are recoverable in one tap because every surface offers the other regions and
         * keeps the worldwide directories in reach. It is never recorded.
         */
        fun forTimeZone(zoneId: String?): CrisisRegion {
            val key = zoneId?.trim().orEmpty()
            if (key.isEmpty()) return INTERNATIONAL
            zonePrefixes.firstOrNull { (prefix, _) -> key.startsWith(prefix, ignoreCase = true) }
                ?.let { return it.second }
            return zones.entries.firstOrNull { (zone, _) -> zone.equals(key, ignoreCase = true) }
                ?.value
                ?: INTERNATIONAL
        }

        /**
         * IANA zones this file has a list for. Deliberately not exhaustive: an unlisted zone
         * falls to [INTERNATIONAL], which is a genuine list of worldwide directories, so the
         * cost of an omission is one extra tap and never an empty screen.
         *
         * Emitted to the web alongside the resources, so neither platform carries its own copy.
         */
        val zones: Map<String, CrisisRegion> = buildMap {
            // India.
            put("Asia/Kolkata", INDIA)
            put("Asia/Calcutta", INDIA) // The pre-1993 name; still what some systems report.

            // United States. Puerto Rico and Honolulu are in: 988 answers there.
            listOf(
                "America/New_York", "America/Detroit", "America/Chicago", "America/Menominee",
                "America/Denver", "America/Boise", "America/Phoenix", "America/Los_Angeles",
                "America/Anchorage", "America/Juneau", "America/Sitka", "America/Metlakatla",
                "America/Yakutat", "America/Nome", "America/Adak", "America/Puerto_Rico",
                "Pacific/Honolulu",
            ).forEach { put(it, UNITED_STATES) }

            // United Kingdom. Europe/Belfast is an alias kept by some systems; the Crown
            // dependencies are here because Samaritans' own page covers them on 116 123.
            listOf(
                "Europe/London", "Europe/Belfast", "Europe/Jersey", "Europe/Guernsey",
                "Europe/Isle_of_Man",
            ).forEach { put(it, UNITED_KINGDOM) }

            listOf(
                "America/St_Johns", "America/Halifax", "America/Glace_Bay", "America/Moncton",
                "America/Goose_Bay", "America/Blanc-Sablon", "America/Toronto",
                "America/Nipigon", "America/Thunder_Bay", "America/Atikokan", "America/Iqaluit",
                "America/Pangnirtung", "America/Winnipeg", "America/Rainy_River",
                "America/Resolute", "America/Rankin_Inlet", "America/Regina",
                "America/Swift_Current", "America/Edmonton", "America/Cambridge_Bay",
                "America/Yellowknife", "America/Inuvik", "America/Creston",
                "America/Dawson_Creek", "America/Fort_Nelson", "America/Vancouver",
                "America/Whitehorse", "America/Dawson",
            ).forEach { put(it, CANADA) }

            put("Pacific/Auckland", NEW_ZEALAND)
            put("Pacific/Chatham", NEW_ZEALAND)
            put("Europe/Dublin", IRELAND)
            put("Asia/Singapore", SINGAPORE)
        }

        /**
         * Prefix rules, tried before the exact map. `Australia/…` is every Australian zone and
         * there are a dozen of them; the three American ones are sub-zone families.
         */
        val zonePrefixes: List<Pair<String, CrisisRegion>> = listOf(
            "Australia/" to AUSTRALIA,
            "America/Indiana/" to UNITED_STATES,
            "America/Kentucky/" to UNITED_STATES,
            "America/North_Dakota/" to UNITED_STATES,
        )
    }
}

/**
 * The resources themselves. A data file, not a composable and not a component — so that a
 * verification pass is a diff a non-Android, non-web person can read, and so the whole list is
 * testable with no device and no browser.
 *
 * Ordering rule, applied to every list: **free, national, 24-hour, human-answered first**;
 * directories last. Nothing here is ranked by how "serious" it is.
 *
 * ── VERIFICATION PASS OF 2026-09-11 ──
 *
 * Every non-India row was read off the organisation's own current page on that date, and the
 * page and date are recorded on the row. Four rows came back wrong, which is the argument for
 * the pass:
 *
 *  · `ie-text-about-it` texted the keyword HELLO. The service's own page says "Text TALK to
 *    50808 to begin". A wrong keyword is a text into silence.
 *  · `in-aasra` dialled +91 98204 66726, which AASRA's own contact page lists as the mobile of
 *    a named member of staff ("Contact Person Johnson Thomas"). Their 24-hour helpline is
 *    022-27546669. At 3am the difference is somebody's personal phone ringing.
 *  · `in-icall` claimed "Monday to Saturday, 10am to 8pm". iCall's own page says 8:00am to
 *    9:00pm, Monday to Saturday — we were shutting the door two hours early and opening it two
 *    hours late.
 *  · `nz-1737` was named "1737, Need to Talk?". Their own site titles itself 1737.
 *
 *  And two rows are withheld rather than shown, because nobody has been able to read their own
 *  page: see `in-tele-manas`, `in-kiran` and `sg-sos`.
 *
 * NOT ONE PHONE NUMBER IN THIS FILE HAS BEEN DIALLED. `dialledOn` is null on every phone and
 * text row, `CrisisDirectoryTest` pins that fact, and RELEASE.md §1 blocks the build that
 * reaches a stranger until it is not.
 */
object CrisisDirectory {

    /**
     * Directories that work from anywhere. Appended to every region's list, including
     * [CrisisRegion.INTERNATIONAL]'s own, because a person may be travelling, may be an
     * immigrant who wants a line in their own language, or may be in a country this file has
     * never heard of. They are appended on every region on purpose, not only when region
     * resolution fails: a wrong region must never be a dead end.
     */
    private val universal: List<CrisisResource> = listOf(
        CrisisResource(
            id = "find-a-helpline",
            name = "Find a Helpline",
            // Their own words: "Free, confidential support from a helpline or hotline near you.
            // Online chat, text or phone." The previous line here claimed "almost every
            // country", which is our claim and not theirs.
            description = "Free, confidential helplines near you, by phone, text or chat.",
            availability = "Opens in your browser",
            contact = CrisisContact.Web("https://findahelpline.com"),
            verification = CrisisVerification.page(
                url = "https://findahelpline.com/",
                on = "2026-09-11",
                dialledOn = "2026-09-11",
            ),
        ),
        CrisisResource(
            id = "befrienders-worldwide",
            name = "Befrienders Worldwide",
            description = "A directory of emotional-support centres run by volunteers.",
            availability = "Opens in your browser",
            contact = CrisisContact.Web("https://www.befrienders.org"),
            verification = CrisisVerification.page(
                url = "https://www.befrienders.org/",
                on = "2026-09-11",
                dialledOn = "2026-09-11",
            ),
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
            // WITHHELD. telemanas.mohfw.gov.in serves a JavaScript shell with no text in it to
            // anything that is not a browser, and on 2026-09-11 its TLS chain was incomplete
            // ("unable to get local issuer certificate"), so the claims above could not be read
            // off it at all. This is the national line and the single most valuable row in the
            // file for the first market: open the page in a browser, confirm the number, the
            // hours and — rule 4 — what "many languages" actually gets a caller, then dial it.
            verification = CrisisVerification.withheld(
                url = "https://telemanas.mohfw.gov.in/home",
                why = "page is a JS shell with an incomplete TLS chain; nothing could be read",
            ),
        ),
        CrisisResource(
            id = "in-kiran",
            name = "KIRAN",
            description = "A free national helpline for distress, anxiety and low mood.",
            availability = "Day and night",
            contact = CrisisContact.Phone("18005990019"),
            // WITHHELD. KIRAN is run by the Department of Empowerment of Persons with
            // Disabilities; socialjustice.gov.in's own pages list 14566 and 14567 on the front
            // page and do not mention this number or its hours anywhere a reader can find them.
            // Find the department's own current page for KIRAN, or drop the row: a remembered
            // toll-free number is exactly what this file is not allowed to contain.
            verification = CrisisVerification.withheld(
                url = "https://socialjustice.gov.in/",
                why = "the department's own pages do not state this number or its hours",
            ),
        ),
        CrisisResource(
            id = "in-aasra",
            name = "AASRA",
            description = "Volunteers who listen, without judgement and without advice you did not ask for.",
            // Their own contact page: "24 Hour Helpline 022-27546669", and separately
            // "Office (10am to 7pm) 022-27546667". The office number is deliberately not here.
            availability = "Day and night",
            // CHANGED 2026-09-11, and this is the one to re-read if anything here is doubted.
            // The row used to dial +91 98204 66726, which AASRA's own page gives as "Contact
            // Person Johnson Thomas, 9820466726" — a named person's mobile, not the helpline.
            contact = CrisisContact.Phone("+912227546669"),
            verification = CrisisVerification.page(
                url = "http://www.aasra.info/contact.html",
                on = "2026-09-11",
            ),
        ),
        CrisisResource(
            id = "in-vandrevala",
            name = "Vandrevala Foundation",
            description = "Counsellors on the phone, free, anywhere in India.",
            availability = "Day and night",
            contact = CrisisContact.Phone("+919999666555"),
            // Their own site is client-rendered, so the page's own words come from its markup:
            // the number as "+91 9999666555", and "our 24X7 free helpline". Both confirmed; the
            // hours still want a 3am dial, because 24x7 on a charity's own page is a claim about
            // intent as often as about staffing.
            verification = CrisisVerification.page(
                url = "https://www.vandrevalafoundation.com/",
                on = "2026-09-11",
            ),
        ),
        CrisisResource(
            id = "in-icall",
            name = "iCall",
            description = "Trained counsellors at TISS. Good if you would rather talk than be talked to.",
            // DOWNGRADED — or rather corrected outward — on 2026-09-11. This row used to say
            // "Monday to Saturday, 10am to 8pm". iCall's own page says "Available from Monday
            // to Saturday: 8:00 am to 9:00 pm", which is three hours longer at both ends of a
            // bad day than we were admitting.
            availability = "Monday to Saturday, 8am to 9pm",
            contact = CrisisContact.Phone("+919152987821"),
            verification = CrisisVerification.page(
                url = "https://icallhelpline.org/",
                on = "2026-09-11",
            ),
        ),
        CrisisResource(
            id = "in-sneha",
            name = "SNEHA, Chennai",
            // The language claim that used to be here ("In Tamil and English") is not on their
            // page, and rule 4 says state only what a caller actually gets. Their second line,
            // 044 2464 0060, is open 8am to 10pm and is deliberately not listed: one number per
            // row, and the 24-hour one is the one that matters at night.
            description = "Volunteers who sit with people in despair.",
            // Their own words: "You can call us anytime on our 24-hr helpline 91-44-24640050."
            availability = "Day and night",
            contact = CrisisContact.Phone("+914424640050"),
            verification = CrisisVerification.page(
                url = "https://snehaindia.org/new/index.php/call/",
                on = "2026-09-11",
            ),
        ),
    )

    private val unitedStates: List<CrisisResource> = listOf(
        CrisisResource(
            id = "us-988",
            name = "988 Suicide & Crisis Lifeline",
            description = "Call or text. Free and confidential, anywhere in the US.",
            // Their own words: "available 24/7/365" and "Your conversations are free and
            // confidential."
            availability = "Day and night",
            contact = CrisisContact.Phone("988"),
            verification = CrisisVerification.page(
                url = "https://988lifeline.org/",
                on = "2026-09-11",
            ),
        ),
        CrisisResource(
            id = "us-crisis-text-line",
            name = "Crisis Text Line",
            description = "If you would rather write than speak.",
            availability = "Day and night",
            // Their own words: "Text HOME to 741741 from anywhere in the United States - 24/7,
            // free, confidential."
            contact = CrisisContact.Sms(number = "741741", keyword = "HOME"),
            verification = CrisisVerification.page(
                url = "https://www.crisistextline.org/",
                on = "2026-09-11",
            ),
        ),
        CrisisResource(
            id = "us-trevor",
            name = "The Trevor Project",
            description = "For LGBTQ young people, by people who have been there.",
            // Their own words: "24/7, 365 days a year, from anywhere in the U.S", "100% free".
            availability = "Day and night",
            contact = CrisisContact.Phone("18664887386"),
            verification = CrisisVerification.page(
                url = "https://www.thetrevorproject.org/get-help/",
                on = "2026-09-11",
            ),
        ),
    )

    private val unitedKingdom: List<CrisisResource> = listOf(
        CrisisResource(
            id = "uk-samaritans",
            name = "Samaritans",
            // Their own words: free "from both landlines and mobiles, including pay-as-you-go",
            // and "The number also won't come up on your phone bill."
            description = "Someone will listen for as long as you want to talk. Free from any phone.",
            availability = "Day and night",
            contact = CrisisContact.Phone("116123"),
            verification = CrisisVerification.page(
                url = "https://www.samaritans.org/how-we-can-help/contact-samaritan/",
                on = "2026-09-11",
            ),
        ),
        CrisisResource(
            id = "uk-shout",
            name = "Shout",
            description = "A text conversation with a trained volunteer.",
            availability = "Day and night",
            // Their own words: "To start a conversation, text the word 'Shout' to 85258", and
            // "Shout is a free, confidential and 24/7 text messaging service for anyone in the
            // UK".
            contact = CrisisContact.Sms(number = "85258", keyword = "SHOUT"),
            verification = CrisisVerification.page(
                url = "https://giveusashout.org/get-help/",
                on = "2026-09-11",
            ),
        ),
    )

    private val canada: List<CrisisResource> = listOf(
        CrisisResource(
            id = "ca-988",
            name = "9-8-8 Suicide Crisis Helpline",
            description = "Call or text, in English or French.",
            // Their own words: "24/7/365 Crisis Support - Call 9-8-8 - Text 9-8-8", on a site
            // that serves itself in English and French.
            availability = "Day and night",
            contact = CrisisContact.Phone("988"),
            verification = CrisisVerification.page(url = "https://988.ca/en", on = "2026-09-11"),
        ),
    )

    private val australia: List<CrisisResource> = listOf(
        CrisisResource(
            id = "au-lifeline",
            name = "Lifeline",
            // No "free" claim: 13 11 14 is a local-call-cost number and their own page does not
            // call the phone line free.
            description = "Crisis support and someone to talk to, anywhere in Australia.",
            availability = "Day and night",
            contact = CrisisContact.Phone("131114"),
            verification = CrisisVerification.page(
                url = "https://www.lifeline.org.au/crisis-support/",
                on = "2026-09-11",
            ),
        ),
        CrisisResource(
            id = "au-beyond-blue",
            name = "Beyond Blue",
            description = "For anxiety, depression and the long flat stretches.",
            // Their own words: "Our free telephone and online counselling service is open 24/7
            // for everyone in Australia", with "(local call costs apply)" — which is why the
            // word free is not in the line above.
            availability = "Day and night",
            contact = CrisisContact.Phone("1300224636"),
            verification = CrisisVerification.page(
                url = "https://www.beyondblue.org.au/get-support/talk-to-a-counsellor",
                on = "2026-09-11",
            ),
        ),
    )

    private val newZealand: List<CrisisResource> = listOf(
        CrisisResource(
            // Renamed: their own site titles itself "1737", and the row used to carry a tagline
            // ("Need to Talk?") that is not how the service names itself today.
            id = "nz-1737",
            name = "1737",
            // Their own words: "Call or text 1737 for brief emotional support with trained
            // counsellors and peer support workers", "free, confidential 24/7 support".
            description = "Free call or text with a trained counsellor.",
            availability = "Day and night",
            contact = CrisisContact.Phone("1737"),
            verification = CrisisVerification.page(url = "https://1737.org.nz/", on = "2026-09-11"),
        ),
    )

    private val ireland: List<CrisisResource> = listOf(
        CrisisResource(
            id = "ie-samaritans",
            name = "Samaritans",
            description = "Someone will listen for as long as you want to talk. Free from any phone.",
            availability = "Day and night",
            contact = CrisisContact.Phone("116123"),
            // The same page as the UK row, and it is the Irish evidence too: "you will be put
            // through to a volunteer at one of more than 200 branches and locations across the
            // UK and Ireland."
            verification = CrisisVerification.page(
                url = "https://www.samaritans.org/how-we-can-help/contact-samaritan/",
                on = "2026-09-11",
            ),
        ),
        CrisisResource(
            id = "ie-text-about-it",
            name = "Text About It",
            description = "A text conversation with a trained volunteer.",
            // Their own words: "'Text About It' is free 24/7", "completely free on all major
            // networks and now on WhatsApp too".
            availability = "Day and night",
            // CHANGED 2026-09-11. The keyword was HELLO; spunout's own page says "Text TALK to
            // 50808 to begin". A wrong keyword is a text into silence at the worst moment, so
            // this is the single most valuable correction the verification pass produced.
            contact = CrisisContact.Sms(number = "50808", keyword = "TALK"),
            verification = CrisisVerification.page(
                url = "https://www.textaboutit.ie/",
                on = "2026-09-11",
            ),
        ),
    )

    private val singapore: List<CrisisResource> = listOf(
        CrisisResource(
            id = "sg-sos",
            name = "Samaritans of Singapore",
            description = "Someone to talk to when things are too much.",
            availability = "Day and night",
            contact = CrisisContact.Phone("1767"),
            // WITHHELD. sos.org.sg answered HTTP 503 to every attempt on 2026-09-11 — "Access
            // from your area has been temporarily limited for security reasons", which is a
            // blanket block on the checker's region rather than an outage. The number and the
            // hours above are therefore still remembered rather than read, so Singapore ships
            // with the worldwide directories and nothing else until somebody opens that page.
            // That is the safe outcome: fewer verified regions, never a remembered number.
            verification = CrisisVerification.withheld(
                url = "https://www.sos.org.sg/",
                why = "sos.org.sg blocks the checker's region with HTTP 503",
            ),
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
     * 999 in the UK (112 also connects); 112 in Ireland; 000 in Australia; 111 in New Zealand;
     * 995 for an ambulance in Singapore.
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

    /**
     * The list for one region, with the universal directories appended. Never empty, and never
     * carries a row whose claims nobody has read off the organisation's own page.
     */
    fun listingFor(region: CrisisRegion): CrisisRegionListing = CrisisRegionListing(
        region = region,
        resources = (regional.getValue(region) + universal).filter { it.verification.isShowable },
        emergencyNumber = emergency.getValue(region),
    )

    /** Every region, in authored order. India first, [CrisisRegion.INTERNATIONAL] last. */
    fun regions(): List<CrisisRegion> = regional.keys.toList()

    /**
     * Every id in the file, withheld rows included, so a test can assert the verification pass
     * covered all of them and a new row cannot be added without being accounted for.
     */
    fun allResources(): List<CrisisResource> =
        (regional.values.flatten() + universal).distinctBy { it.id }

    /** The ids that are in the file but on no screen. Ids only: they carry nothing dangerous. */
    fun withheldIds(): List<String> =
        allResources().filterNot { it.verification.isShowable }.map { it.id }
}
