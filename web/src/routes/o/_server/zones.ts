/**
 * The recipient's timezone — the single most consequential field on the create
 * form.
 *
 * FEATURES.md §3.1, ninth correction: `reveal_at` as an instant fires on the
 * wrong local day when tzdata changes, so the INTENT is stored —
 * `(reveal_local_date, reveal_local_time, reveal_timezone)` — and the instant is
 * derived and recomputed nightly. TECH.md §3.1: "Reveals schedule in the
 * recipient's timezone. Store a timezone per person. A birthday reveal that
 * fires on the wrong day is an unrecoverable failure."
 *
 * So the zone here is the RECIPIENT's, never the organizer's, and the form
 * cannot be allowed to quietly default to whichever machine filled it in. An
 * organizer in London collecting for a grandmother in Chennai is the ordinary
 * case for this product, not an edge case.
 */

/**
 * A short, curated list for the two markets TECH.md §3 commits to, used when the
 * runtime cannot enumerate zones. Every entry is a live IANA name — the
 * `person.timezone` check and `app.assert_iana_timezone` both reject anything
 * Postgres does not know.
 */
const FALLBACK_ZONES = [
	'Asia/Kolkata',
	'Asia/Dubai',
	'Asia/Singapore',
	'Asia/Tokyo',
	'Australia/Sydney',
	'Europe/London',
	'Europe/Dublin',
	'Europe/Paris',
	'Europe/Berlin',
	'America/New_York',
	'America/Chicago',
	'America/Denver',
	'America/Los_Angeles',
	'America/Toronto',
	'America/Sao_Paulo',
	'Africa/Lagos',
	'Africa/Johannesburg',
	'Pacific/Auckland',
	'Etc/UTC'
] as const;

/**
 * Every zone the runtime knows, sorted. `Intl.supportedValuesOf` exists in
 * modern V8 and in workerd; the fallback keeps this working if it ever does not.
 */
export function timezoneOptions(): string[] {
	try {
		const supported = Intl.supportedValuesOf('timeZone');
		if (supported.length > 0) return [...supported].sort();
		/* c8 ignore next 3 -- older runtime */
	} catch {
		/* fall through */
	}
	return [...FALLBACK_ZONES];
}

/** Whether a submitted string is a zone this runtime recognises. Postgres checks again. */
export function isKnownTimezone(value: string): boolean {
	if (!/^[A-Za-z0-9+_/-]{1,64}$/.test(value)) return false;
	try {
		new Intl.DateTimeFormat('en', { timeZone: value });
		return true;
		/* c8 ignore next 3 */
	} catch {
		return false;
	}
}

/**
 * A starting point for the select, and nothing more — the field is required and
 * the form makes the organizer look at it. Cloudflare resolves the request's
 * own zone at the edge, which is the organizer's; it is offered because it is
 * right more often than not (most collections are for someone nearby) and is
 * visibly wrong when it is not.
 */
export function suggestedTimezone(edgeTimezone: string | undefined): string {
	return edgeTimezone && isKnownTimezone(edgeTimezone) ? edgeTimezone : 'Asia/Kolkata';
}
