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

/* ------------------------------------------------------------------------ */
/* The recipient's wall clock                                                 */
/* ------------------------------------------------------------------------ */

/**
 * What time it is WHERE THE RECIPIENT IS, as the two strings the reveal intent
 * is made of: 'YYYY-MM-DD' and 'HH:MM'.
 *
 * Everything below compares those strings and never an instant, for the same
 * reason nothing in this area ever sends an instant: an organizer in London
 * collecting for a grandmother in Chennai is the ordinary case, so the question
 * "is that date still ahead?" has a different answer in the two places for four
 * and a half hours of every day. Both formats sort lexicographically, so a
 * string comparison is a chronological one.
 *
 * `hourCycle: 'h23'` rather than `hour12: false`, which some runtimes render as
 * '24:00' at midnight.
 */
export function localNowIn(
	timezone: string,
	now: Date = new Date()
): { date: string; time: string } {
	const parts = new Intl.DateTimeFormat('en-GB', {
		timeZone: timezone,
		year: 'numeric',
		month: '2-digit',
		day: '2-digit',
		hour: '2-digit',
		minute: '2-digit',
		hourCycle: 'h23'
	}).formatToParts(now);
	const part = (type: string) => parts.find((piece) => piece.type === type)?.value ?? '';
	return {
		date: `${part('year')}-${part('month')}-${part('day')}`,
		time: `${part('hour')}:${part('minute')}`
	};
}

/**
 * Whether a reveal intent names a moment that has already gone by in the
 * recipient's own zone.
 *
 * `public.schedule_reveal` raises 22023 for a reveal_at in the past, so a
 * collection created with a date already gone can never be booked at all — the
 * organizer finds that out on a later screen, after filling in a form and
 * sending a link. Checking it at the point of typing is the difference between a
 * field hint and a dead collection.
 */
export function localMomentHasPassed(
	localDate: string,
	localTime: string,
	timezone: string,
	now: Date = new Date()
): boolean {
	if (!isKnownTimezone(timezone)) return false;
	const here = localNowIn(timezone, now);
	return `${localDate}T${localTime}` <= `${here.date}T${here.time}`;
}

/**
 * Whether today, where the RECIPIENT is, is the day. Not "within 24 hours" —
 * the organizer set a calendar date in someone else's zone and that date is
 * what the sentence on screen is about.
 */
export function isRevealDayIn(
	localDate: string,
	timezone: string,
	now: Date = new Date()
): boolean {
	if (!isKnownTimezone(timezone)) return false;
	return localNowIn(timezone, now).date === localDate;
}
