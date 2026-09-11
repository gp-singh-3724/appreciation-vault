/**
 * One calendar event, so the organizer does not have to remember the one thing
 * only they can do.
 *
 * WHY THIS EXISTS. `app.execute_reveal()` flips the collection on the clock and
 * NOTHING REACHES THE RECIPIENT. There is no recipient address anywhere in this
 * product and there is not going to be one (surprise is the default, and a
 * message naming the recipient on a family lock screen ends the surprise); the
 * reveal link is minted by the organizer and pasted into WhatsApp by the
 * organizer. `zones.ts` says an organizer in London collecting for a grandmother
 * in Chennai is the ordinary case for this product, so 09:00 Asia/Kolkata is
 * routinely 03:30 where the organizer is asleep. Expecting them to remember is
 * not a plan, and the product had been telling them the opposite ("you do not
 * need to be awake, online, or anywhere near this page").
 *
 * WHY A .ics AND NOT A NOTIFICATION. It fires in a system the organizer already
 * trusts and already reads, with zero deliverability risk: no domain, no mail
 * provider, no spam folder, no push token, no stored address, nothing about it
 * for this product to get wrong at 3am. Email follows when the domain exists,
 * and the day-before one goes first because it has slack — a 09:00 mail that
 * lands in spam has no recovery.
 *
 * WHAT IT MAY NOT SAY. No recipient name, anywhere: not in the summary, not in
 * the description, not in the filename. A calendar entry is read on a lock
 * screen, and in the families this product is built for phones get passed
 * around — the surprise has to survive being seen by the person it is for. And
 * no count of messages (DESIGN.md §13); there is no number in this file at all.
 */

export interface RevealReminder {
	/** The collection id — used for the UID, never shown. */
	readonly collectionId: string;
	/** The derived reveal instant (`collection.reveal_at`), ISO-8601. */
	readonly revealAt: string;
	/** Absolute URL of the collection's own page, where the link is minted. */
	readonly collectionUrl: string;
	/** Stable across regenerations of the same intent; `new Date()` by default. */
	readonly stampedAt?: Date;
}

/**
 * The event is 15 minutes long because a calendar needs an end, not because the
 * work takes 15 minutes.
 */
const DURATION_MINUTES = 15;

/**
 * RFC 5545. Two alarms: one the day before, which is the one that actually
 * saves the day because it lands while the organizer is awake, and one at the
 * moment itself.
 */
export function revealReminderCalendar(input: RevealReminder): string | null {
	const start = new Date(input.revealAt);
	if (Number.isNaN(start.getTime())) return null;
	const end = new Date(start.getTime() + DURATION_MINUTES * 60_000);
	const stamp = input.stampedAt ?? new Date();

	const lines = [
		'BEGIN:VCALENDAR',
		'VERSION:2.0',
		'PRODID:-//Appreciation Vault//Reveal reminder//EN',
		'CALSCALE:GREGORIAN',
		'METHOD:PUBLISH',
		'BEGIN:VEVENT',
		`UID:reveal-${input.collectionId}@appreciation-vault`,
		`DTSTAMP:${utcStamp(stamp)}`,
		`DTSTART:${utcStamp(start)}`,
		`DTEND:${utcStamp(end)}`,
		// Deliberately says nothing about who, or about how many.
		`SUMMARY:${escapeText('Send the link — the collection you organised opens now')}`,
		`DESCRIPTION:${escapeText(
			'The messages unlock by themselves at this moment. ' +
				'What does not happen by itself is the link: nothing reaches them until you send it. ' +
				'Open the collection, make the link, and send it however you already talk to them.'
		)}`,
		`URL:${escapeText(input.collectionUrl)}`,
		'TRANSP:TRANSPARENT',
		...alarm('-P1D', 'Tomorrow: send the link when the collection opens'),
		...alarm('-PT0M', 'Send the link now'),
		'END:VEVENT',
		'END:VCALENDAR'
	];

	// CRLF, and a trailing one: a file that ends without it is rejected by some
	// calendar clients and silently truncated by others.
	return lines.flatMap(fold).join('\r\n') + '\r\n';
}

function alarm(trigger: string, description: string): string[] {
	return [
		'BEGIN:VALARM',
		'ACTION:DISPLAY',
		`TRIGGER:${trigger}`,
		`DESCRIPTION:${escapeText(description)}`,
		'END:VALARM'
	];
}

/** 20260314T033000Z — UTC, so the entry is right wherever the organizer is. */
function utcStamp(date: Date): string {
	return date.toISOString().replace(/[-:]/g, '').replace(/\.\d{3}/, '');
}

/** RFC 5545 §3.3.11: backslash, semicolon, comma and newline are escaped. */
function escapeText(value: string): string {
	return value
		.replace(/\\/g, '\\\\')
		.replace(/;/g, '\\;')
		.replace(/,/g, '\\,')
		.replace(/\r?\n/g, '\\n');
}

/**
 * RFC 5545 §3.1 content lines are folded at 75 octets. Folded on CHARACTERS
 * rather than octets and well under the limit, so a multi-byte character cannot
 * be split down the middle — every string in this module is ASCII today, and a
 * future translated one must not become a mojibake bug in a calendar file.
 */
function fold(line: string): string[] {
	const LIMIT = 70;
	if (line.length <= LIMIT) return [line];
	const out = [line.slice(0, LIMIT)];
	let rest = line.slice(LIMIT);
	while (rest.length > LIMIT - 1) {
		out.push(' ' + rest.slice(0, LIMIT - 1));
		rest = rest.slice(LIMIT - 1);
	}
	if (rest.length > 0) out.push(' ' + rest);
	return out;
}
