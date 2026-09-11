package com.example.vault.shared.safety

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The test `CrisisDirectory.allResources()` says exists.
 *
 * ── WHAT THIS FILE IS FOR ──
 *
 * Not to check that a phone number is correct — no test can do that, only a person with a phone
 * can. It is to make the **bookkeeping** of that human work impossible to skip. The pins below
 * are a list of every row in the directory and what has actually been verified about it, so:
 *
 *  · adding a resource fails this test until its id is pinned, which is the moment someone has
 *    to say where its claims came from;
 *  · removing one fails it too, so a row cannot quietly vanish from the screen either;
 *  · the day the first number is dialled, [UNDIALLED] shrinks and the diff says so out loud.
 *
 * `docs/RELEASE.md` §1 is the other half: this test keeps the ledger honest, RELEASE.md is what
 * stops the build reaching a stranger while the ledger still says nobody has called.
 *
 * Do not relax a pin to make a build green. The entire point of the file is that it cannot be
 * satisfied by remembering a number.
 */
class CrisisDirectoryTest {

    /**
     * Every row whose name, number, hours and cost were read off the organisation's own current
     * page, with the page and date on the row itself. These are the rows that may be shown.
     */
    private val pageVerified = setOf(
        "find-a-helpline",
        "befrienders-worldwide",
        "in-aasra",
        "in-vandrevala",
        "in-icall",
        "in-sneha",
        "us-988",
        "us-crisis-text-line",
        "us-trevor",
        "uk-samaritans",
        "uk-shout",
        "ca-988",
        "au-lifeline",
        "au-beyond-blue",
        "nz-1737",
        "ie-samaritans",
        "ie-text-about-it",
    )

    /**
     * Rows in the file that reach no screen, because nobody has managed to read their claims off
     * the organisation's own page. Each one's Kotlin carries the reason and what to do about it.
     *
     * This set shrinking is good news and has to be deliberate; it growing means a row was added
     * without evidence, and that is what this pin is here to catch.
     */
    private val withheld = setOf(
        "in-tele-manas",
        "in-kiran",
        "sg-sos",
    )

    /**
     * Every row a human still has to dial or text from the country it is listed under.
     *
     * It is currently every phone and text row in the file: NOT ONE NUMBER HAS BEEN CALLED. The
     * dial pass — India by the author, the other countries by the closed testers who are already
     * in them (RELEASE.md §1.3) — ends with ids leaving this set, one date at a time.
     */
    private val undialled = setOf(
        "in-aasra",
        "in-vandrevala",
        "in-icall",
        "in-sneha",
        "us-988",
        "us-crisis-text-line",
        "us-trevor",
        "uk-samaritans",
        "uk-shout",
        "ca-988",
        "au-lifeline",
        "au-beyond-blue",
        "nz-1737",
        "ie-samaritans",
        "ie-text-about-it",
    )

    @Test
    fun everyRowIsPinnedAndEveryPinIsARow() {
        val ids = CrisisDirectory.allResources().map { it.id }
        assertEquals(ids.size, ids.toSet().size, "two rows share an id: ${duplicates(ids)}")
        assertEquals(
            (pageVerified + withheld).sorted(),
            ids.sorted(),
            "the directory and the pinned list above disagree. A new resource has to be pinned " +
                "here, which is where someone has to say what was verified about it.",
        )
    }

    @Test
    fun pinnedVerificationMatchesTheRows() {
        CrisisDirectory.allResources().forEach { resource ->
            val verification = resource.verification
            assertTrue(
                verification.page.startsWith("http"),
                "${resource.id} has no page behind it. Every row records the organisation's own " +
                    "page, even the withheld ones — that is where the next person starts.",
            )
            if (resource.id in withheld) {
                assertEquals(
                    null,
                    verification.pageReadOn,
                    "${resource.id} is pinned as withheld but carries a page date",
                )
                assertFalse(
                    verification.note.isNullOrBlank(),
                    "${resource.id} is withheld and does not say why",
                )
            } else {
                assertEquals(
                    true,
                    verification.pageReadOn?.let { isIsoDate(it) },
                    "${resource.id} is pinned as verified but its page date is " +
                        "${verification.pageReadOn}; it must be an ISO-8601 date",
                )
            }
        }
    }

    @Test
    fun nothingHasBeenDialledYetAndTheFileSaysSo() {
        // Showable rows only. A withheld row is undialled by definition and is pinned by
        // `withheld` above; listing it here too would mean un-withholding a row quietly passes
        // this test because its id was already in the ledger.
        val dialable = CrisisDirectory.allResources()
            .filter { it.verification.isShowable }
            .filter { it.contact is CrisisContact.Phone || it.contact is CrisisContact.Sms }
        val stillUndialled = dialable
            .filter { it.verification.dialledOn == null }
            .map { it.id }
            .sorted()
        assertEquals(
            undialled.sorted(),
            stillUndialled,
            "the dial ledger moved. If a number was actually called from the country it is " +
                "listed under, take its id out of `undialled` above in the same commit as the " +
                "date; if one was added, it starts in here.",
        )
        // A Web row is verified by opening it, which is the whole test, so it carries a date.
        CrisisDirectory.allResources()
            .filter { it.contact is CrisisContact.Web }
            .forEach {
                assertEquals(
                    true,
                    it.verification.dialledOn?.let(::isIsoDate),
                    "${it.id} is a link nobody has opened",
                )
            }
    }

    @Test
    fun noRegionEverShowsAWithheldRowAndNoneIsEmpty() {
        CrisisRegion.entries.forEach { region ->
            val listing = CrisisDirectory.listingFor(region)
            assertTrue(
                listing.resources.isNotEmpty(),
                "$region would render an empty screen",
            )
            listing.resources.forEach { resource ->
                assertFalse(
                    resource.id in withheld,
                    "$region renders ${resource.id}, which nobody has verified",
                )
                assertTrue(
                    resource.verification.isShowable,
                    "$region renders ${resource.id} with no page behind it",
                )
            }
            assertTrue(
                listing.emergencyNumber.isNotBlank(),
                "$region has no emergency number for its closing sentence",
            )
        }
    }

    /**
     * The worldwide directories are on every region's list, not only on the fallback. A wrong
     * region — a traveller, a shared zone, a country this file has never heard of — must never be
     * a dead end, and `findahelpline` in Portuguese is a better answer than an Indian number to
     * someone in Lisbon.
     */
    @Test
    fun theWorldwideDirectoriesAreReachableFromEveryRegion() {
        CrisisRegion.entries.forEach { region ->
            val ids = CrisisDirectory.listingFor(region).resources.map { it.id }
            assertTrue("find-a-helpline" in ids, "$region cannot reach Find a Helpline")
            assertTrue("befrienders-worldwide" in ids, "$region cannot reach Befrienders")
            // Authored order: the region's own lines first, the directories last. Nothing here is
            // sorted or ranked (DESIGN.md §8, STRATEGY.md §4.2).
            assertEquals(ids.size - 2, ids.indexOf("find-a-helpline"))
            assertEquals(ids.size - 1, ids.indexOf("befrienders-worldwide"))
        }
    }

    @Test
    fun everyShownRowIsActionableAndSaysSomething() {
        CrisisDirectory.regions().flatMap { CrisisDirectory.listingFor(it).resources }
            .distinctBy { it.id }
            .forEach { resource ->
                assertTrue(resource.name.isNotBlank(), "${resource.id} has no name")
                assertTrue(resource.description.isNotBlank(), "${resource.id} says nothing")
                assertTrue(resource.availability.isNotBlank(), "${resource.id} states no hours")
                when (val contact = resource.contact) {
                    is CrisisContact.Phone -> assertTrue(
                        contact.number.isNotBlank() &&
                            contact.number.all { it.isDigit() || it == '+' } &&
                            !contact.number.drop(1).contains('+'),
                        "${resource.id} has a number a dialer cannot take: ${contact.number}",
                    )

                    is CrisisContact.Sms -> {
                        assertTrue(
                            contact.number.all { it.isDigit() },
                            "${resource.id} has a short code with punctuation in it",
                        )
                        assertTrue(
                            contact.keyword.isNotBlank(),
                            "${resource.id} would send an empty first message",
                        )
                    }

                    // A tapped link is https, always: a crisis chat over http is a chat anyone on
                    // the network can read. `http` is still allowed in a verification record,
                    // where it is evidence a maintainer reads and not a link a reader taps.
                    is CrisisContact.Web -> assertTrue(
                        contact.url.startsWith("https://"),
                        "${resource.id} would open ${contact.url} in the clear",
                    )
                }
            }
    }

    /** No numerals-as-scores anywhere, per DESIGN.md §13, including in these strings. */
    @Test
    fun nothingCountsAnything() {
        CrisisDirectory.allResources().forEach { resource ->
            assertFalse(
                Regex("""\b(\d+)\s+(helplines?|resources?|options?|lines?)\b""")
                    .containsMatchIn(resource.description.lowercase()),
                "${resource.id} counts something in its description",
            )
        }
    }

    @Test
    fun theTimeZoneMapResolvesTheCountriesItClaims() {
        assertEquals(CrisisRegion.INDIA, CrisisRegion.forTimeZone("Asia/Kolkata"))
        assertEquals(CrisisRegion.INDIA, CrisisRegion.forTimeZone("Asia/Calcutta"))
        assertEquals(CrisisRegion.UNITED_STATES, CrisisRegion.forTimeZone("America/New_York"))
        assertEquals(CrisisRegion.UNITED_STATES, CrisisRegion.forTimeZone("America/Indiana/Knox"))
        assertEquals(CrisisRegion.CANADA, CrisisRegion.forTimeZone("America/Toronto"))
        assertEquals(CrisisRegion.UNITED_KINGDOM, CrisisRegion.forTimeZone("Europe/London"))
        assertEquals(CrisisRegion.IRELAND, CrisisRegion.forTimeZone("Europe/Dublin"))
        assertEquals(CrisisRegion.AUSTRALIA, CrisisRegion.forTimeZone("Australia/Perth"))
        assertEquals(CrisisRegion.NEW_ZEALAND, CrisisRegion.forTimeZone("Pacific/Auckland"))
        assertEquals(CrisisRegion.SINGAPORE, CrisisRegion.forTimeZone("Asia/Singapore"))
        // Case is not guaranteed by anything; a browser in a country with no list, a blank and a
        // null all land on the worldwide directories rather than on somebody else's numbers.
        assertEquals(CrisisRegion.INDIA, CrisisRegion.forTimeZone("asia/kolkata"))
        assertEquals(CrisisRegion.INTERNATIONAL, CrisisRegion.forTimeZone("Europe/Lisbon"))
        assertEquals(CrisisRegion.INTERNATIONAL, CrisisRegion.forTimeZone("   "))
        assertEquals(CrisisRegion.INTERNATIONAL, CrisisRegion.forTimeZone(null))
        // And a zone is never allowed to mean a region this file has no list for.
        CrisisRegion.zones.values.forEach { assertTrue(it in CrisisDirectory.regions()) }
        CrisisRegion.zonePrefixes.forEach { (_, region) ->
            assertTrue(region in CrisisDirectory.regions())
        }
    }

    /** The SIM path Android resolves with, unchanged by the move into `shared`. */
    @Test
    fun theCountryMapStillResolves() {
        assertEquals(CrisisRegion.INDIA, CrisisRegion.forCountry("in"))
        assertEquals(CrisisRegion.SINGAPORE, CrisisRegion.forCountry("SG"))
        assertEquals(CrisisRegion.INTERNATIONAL, CrisisRegion.forCountry("PT"))
        assertEquals(CrisisRegion.INTERNATIONAL, CrisisRegion.forCountry(""))
        assertEquals(CrisisRegion.INTERNATIONAL, CrisisRegion.forCountry(null))
    }

    private fun duplicates(ids: List<String>): List<String> =
        ids.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.toList()

    private fun isIsoDate(value: String): Boolean =
        Regex("""^\d{4}-\d{2}-\d{2}$""").matches(value)
}
