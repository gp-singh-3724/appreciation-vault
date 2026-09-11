/**
 * Which country's helplines the web vault shows, and how it decides.
 *
 * ── THE DECISION, AND WHY THERE IS NO COUNTRY HEADER ──
 *
 * Android's `CrisisLocale` reads the SIM, then the network, then the device locale, and rules out
 * location permission, IP geolocation and any network call in writing: asking a person where they
 * are in order to show them a phone number would be grotesque on this screen, and `IDEA.md` §6.3
 * makes privacy the product.
 *
 * A browser has no SIM. What it does have, already, for free, with no permission prompt and
 * without telling anyone, is the clock: `Intl.DateTimeFormat().resolvedOptions().timeZone`. So
 * that is the signal. Specifically NOT used, and not to be added without arguing with this
 * paragraph first:
 *
 *   · `CF-IPCountry` or any other edge geo header. It would work, it is one line, and it would
 *     mean the server learns the country a recipient opened their dead mother's words in — a fact
 *     the product currently cannot know and has no use for. The vault's own logs carry no content
 *     and no location; this would put a location beside a vault token in a request the operator
 *     can read.
 *   · `navigator.language` as a *place* signal. It is a language, and `en-GB` in Bangalore is the
 *     ordinary case (the same trap `CrisisLocale` documents for the device locale).
 *   · `navigator.geolocation`. A permission prompt on this screen is unthinkable.
 *
 * A time zone is a worse signal than a SIM and a better one than an IP. It is wrong for a
 * traveller whose phone has moved, and it cannot split the countries that share a zone. Both
 * failures cost one tap: every region is in the chooser, and the worldwide directories are on
 * every region's list, so a wrong guess is never a dead end. Nothing about the guess is stored or
 * sent anywhere.
 */

import {
	CRISIS_LISTINGS,
	CRISIS_REGIONS,
	CRISIS_TIME_ZONES,
	CRISIS_TIME_ZONE_PREFIXES,
	type CrisisContact,
	type CrisisRegionId,
	type CrisisRegionListing,
	type CrisisResource
} from './crisis-directory.generated';

/* Re-exported so a component needs one import, and so the generated file is imported by this
   module and the tests only — nothing else reaches past it. */
export type { CrisisContact, CrisisResource, CrisisRegionId, CrisisRegionListing };

/** Authored order: India first, the worldwide list last. Never sorted by anything else. */
export const CRISIS_REGION_IDS: readonly CrisisRegionId[] = CRISIS_REGIONS;

/**
 * The worldwide directories, and the answer whenever the zone is unknown, blank or unmapped.
 * A real list (`findahelpline`, `befrienders`), never an empty state.
 */
export const FALLBACK_REGION: CrisisRegionId = 'INTERNATIONAL';

/**
 * The region for an IANA zone id. Prefixes first (`Australia/…` is a dozen zones and one
 * country), then the exact map, case-insensitively because nothing guarantees the case.
 *
 * The map itself is generated from the Kotlin, so this function and Android's
 * `CrisisRegion.forTimeZone` cannot disagree about what `Asia/Calcutta` means.
 */
export function regionForTimeZone(zone: string | null | undefined): CrisisRegionId {
	const key = (zone ?? '').trim();
	if (key === '') return FALLBACK_REGION;
	const lowered = key.toLowerCase();

	for (const [prefix, region] of CRISIS_TIME_ZONE_PREFIXES) {
		if (lowered.startsWith(prefix.toLowerCase())) return region;
	}
	for (const [zoneId, region] of Object.entries(CRISIS_TIME_ZONES)) {
		if (zoneId.toLowerCase() === lowered) return region;
	}
	return FALLBACK_REGION;
}

/**
 * The browser's zone, or null.
 *
 * Wrapped because this runs on the page a person reached at 3am: a locked-down or ancient engine
 * that throws out of `Intl` must cost the worldwide directories, not the screen.
 *
 * Call it from the client only. On the server it would answer with the *server's* zone, which is
 * a confident wrong answer — the worst kind here — so the component resolves inside an effect,
 * which never runs during SSR.
 */
export function currentTimeZone(): string | null {
	try {
		return new Intl.DateTimeFormat().resolvedOptions().timeZone ?? null;
	} catch {
		return null;
	}
}

/** The list to render. Always non-empty; the worldwide directories are already appended. */
export function listingFor(region: CrisisRegionId): CrisisRegionListing {
	return CRISIS_LISTINGS[region] ?? CRISIS_LISTINGS[FALLBACK_REGION];
}

/** `true` for a region id that came from outside this module — a stale chooser value, say. */
export function isCrisisRegion(value: unknown): value is CrisisRegionId {
	return typeof value === 'string' && (CRISIS_REGIONS as readonly string[]).includes(value);
}

/**
 * What a row links to. The Android semantics, in the two places they differ on the web:
 *
 *   · `tel:` composes the number for the dialer and stops. The person presses call. This is the
 *     web equivalent of `ACTION_DIAL, never ACTION_CALL` — the owner keeps the last word at the
 *     moment they are least able to undo a mistake.
 *   · `sms:` prefills the keyword. `?&body=` rather than `?body=` is the form that works on iOS
 *     as well as Android, and iOS is most of this page's audience. The person presses send.
 *   · A directory or chat link is the URL itself, opened in a new tab by the caller (see
 *     [opensInNewTab]) and never in an embedded frame.
 */
export function hrefFor(contact: CrisisContact): string {
	switch (contact.kind) {
		case 'phone':
			return `tel:${contact.number}`;
		case 'sms':
			return `sms:${contact.number}?&body=${encodeURIComponent(contact.keyword)}`;
		case 'web':
			return contact.url;
	}
}

/**
 * What a row *says*, which is not the same string as what it links to.
 *
 * ── WHY THE DIGITS ARE ON SCREEN ──
 *
 * `tel:` and `sms:` are inert on most desktops, on a Mac, on an iPad, on a locked-down work
 * laptop — all ordinary ways to open a link out of a months-old chat. A row whose only affordance
 * is the tap is, on those machines, a bordered box that does nothing, with no number anywhere on
 * screen to write down and dial from a handset. That is the same broken promise as a dead phone
 * number, in miniature, on the one screen in this product that carries a duty of care
 * (`IDEA.md` §6.1).
 *
 * It is also what Android already does: `CrisisResourcesScreen.CrisisRow` renders
 * `"$verb $reach · ${availability}"` as visible body text and puts the number in the row's
 * `contentDescription`, so a screen reader hears it too. The web block is the same screen for the
 * recipients who have no app, and it says the same things.
 *
 * ── THE FORM ──
 *
 * A phone row and a text row show the reach string verbatim, exactly as Android does. There is
 * deliberately no grouping applied here: `1-866-488-7386` and `1300 22 4636` are per-country
 * conventions that no formatter derives from digits alone without occasionally getting one wrong,
 * so the authored form belongs beside the number in the Kotlin directory (Android's
 * `CrisisResource.reachDisplay` KDoc says where), not in a regex on this side. Until it is
 * authored there, both platforms show the same raw run of digits rather than two different
 * guesses at it.
 *
 * A web row shows the host — `findahelpline.com` — because that is the part a person types into
 * another device, and the scheme is noise on a line already labelled "Open". A URL that will not
 * parse falls back to the whole string: on this screen an ugly line beats a missing one.
 */
export function reachFor(contact: CrisisContact): string {
	switch (contact.kind) {
		case 'phone':
		case 'sms':
			return contact.number;
		case 'web':
			try {
				return new URL(contact.url).host || contact.url;
			} catch {
				return contact.url;
			}
	}
}

/**
 * True only for a web resource. A new tab with `rel="noopener noreferrer"`, never an iframe and
 * never an in-app WebView: the product must not sit between a person and a counselling service,
 * and the referrer must not carry a vault token to a third party.
 */
export function opensInNewTab(contact: CrisisContact): boolean {
	return contact.kind === 'web';
}
