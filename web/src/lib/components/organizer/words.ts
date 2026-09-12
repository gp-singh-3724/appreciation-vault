/**
 * Words, never numbers.
 *
 * DESIGN.md §13 is a constitution, and the first line of it is:
 *
 *   > "No counters, streaks or badges. A number turns love into a score, and
 *   > the moment someone reads their vault as a score the premise is dead. This
 *   > is the easiest way to destroy this product, and every consumer design
 *   > instinct pushes toward it."
 *
 * The organizer surface is where that instinct pushes hardest — a progress
 * screen wants to be "7 / 12" more than any other screen in any product. So the
 * quantities never reach a template as integers. They are converted here, once,
 * into names and into number-words, and the organizer templates import from
 * this file rather than doing arithmetic of their own.
 *
 * Number-words are permitted and the approved artboards use them: Main.dc.html
 * reads "Priya, Arjun, your mother and three others wrote something for you."
 * The distinction is not squeamishness about quantity — it is that "three
 * others" is a sentence and "3" is a score. A digit invites comparison against
 * last year, against someone else's collection, against a target. A word does
 * not.
 *
 * These strings are English-only for now and live here rather than in
 * `web/messages/*.json` because the message catalogue is another area's file.
 * They are all in one module precisely so that moving them to Paraglide later
 * is a mechanical change (TECH.md §3.1 — i18n from day one, not a Stage 2
 * retrofit).
 */

const SMALL_NUMBERS = [
	'no',
	'one',
	'two',
	'three',
	'four',
	'five',
	'six',
	'seven',
	'eight',
	'nine',
	'ten',
	'eleven',
	'twelve'
] as const;

/** A quantity as a word. Above a dozen it stops being a quantity worth naming. */
export function inWords(count: number): string {
	if (count < 0) return 'no';
	if (count < SMALL_NUMBERS.length) return SMALL_NUMBERS[count];
	return 'more than a dozen';
}

/** "Priya", "Priya and Arjun", "Priya, Arjun and Meera". */
export function joinNames(names: readonly string[]): string {
	if (names.length === 0) return '';
	if (names.length === 1) return names[0];
	return `${names.slice(0, -1).join(', ')} and ${names[names.length - 1]}`;
}

/**
 * Names first, then a word for the rest — the shape the reveal artboard uses.
 * Showing every name of forty people is not warmer, it is a list.
 */
export function namesAndOthers(names: readonly string[], shown = 3): string {
	if (names.length === 0) return '';
	if (names.length <= shown + 1) return joinNames(names);
	return `${names.slice(0, shown).join(', ')} and ${others(names.length - shown)}`;
}

/** "one other" / "three others". Singular matters: "one others" reads as a bug. */
function others(count: number): string {
	return count === 1 ? 'one other' : `${inWords(count)} others`;
}

/**
 * Who has written. Named people where we know them; a plain count-word where
 * the database will not tell us who they are (see the note on `listMessages`
 * in the organizer data layer — contributor names are not currently visible to
 * an organizer, and inventing one would be worse than saying so).
 */
export function writtenSentence(
	recipientName: string,
	namedAuthors: readonly string[],
	anonymousCount: number
): string {
	const total = namedAuthors.length + anonymousCount;
	if (total === 0) {
		return `Nobody has written for ${recipientName} yet.`;
	}
	if (namedAuthors.length === 0) {
		const people = total === 1 ? 'One person has' : `${capitalise(inWords(total))} people have`;
		return `${people} written for ${recipientName}.`;
	}
	if (anonymousCount === 0) {
		const verb = namedAuthors.length === 1 ? 'has' : 'have';
		return `${namesAndOthers(namedAuthors)} ${verb} written for ${recipientName}.`;
	}
	const shown = namedAuthors.slice(0, 3);
	const rest = anonymousCount + (namedAuthors.length - shown.length);
	return `${shown.join(', ')} and ${others(rest)} have written for ${recipientName}.`;
}

/** Who has not. Only ever names — an unwritten message is a person, not a shortfall. */
export function stillToWriteSentence(names: readonly string[]): string {
	if (names.length === 0) return '';
	const verb = names.length === 1 ? 'has not written yet' : 'have not written yet';
	return `${joinNames(names)} ${verb}.`;
}

/** The moderation queue, in words. */
export function waitingSentence(count: number): string {
	if (count === 0) return 'You have read everything that has arrived.';
	if (count === 1) return 'One message is waiting for you to read it.';
	return `${capitalise(inWords(count))} messages are waiting for you to read.`;
}

export function capitalise(text: string): string {
	return text.length === 0 ? text : text[0].toUpperCase() + text.slice(1);
}

/* ------------------------------------------------------------------------ */
/* Dates and times                                                            */
/* ------------------------------------------------------------------------ */

/**
 * A LOCAL date ('YYYY-MM-DD') rendered as a calendar date, with no timezone
 * arithmetic anywhere near it. Building a Date from the string and formatting
 * it in the viewer's zone is the classic way to print the day before, and on
 * this product that bug prints the wrong birthday.
 */
export function formatLocalDate(isoDate: string, locale = 'en-GB'): string {
	const [year, month, day] = isoDate.split('-').map(Number);
	if (!year || !month || !day) return isoDate;
	return new Intl.DateTimeFormat(locale, {
		timeZone: 'UTC',
		day: 'numeric',
		month: 'long',
		year: 'numeric'
	}).format(new Date(Date.UTC(year, month - 1, day)));
}

/** 'HH:MM' — a wall-clock time with no date and no zone. */
export function formatLocalTime(time: string, locale = 'en-GB'): string {
	const [hour, minute] = time.split(':').map(Number);
	if (Number.isNaN(hour) || Number.isNaN(minute)) return time;
	return new Intl.DateTimeFormat(locale, {
		timeZone: 'UTC',
		hour: 'numeric',
		minute: '2-digit',
		hour12: true
	}).format(new Date(Date.UTC(2000, 0, 1, hour, minute)));
}

/** 'Asia/Kolkata' → 'Kolkata'. The zone as a place, which is how people hold it. */
export function zonePlace(timezone: string): string {
	const tail = timezone.split('/').pop() ?? timezone;
	return tail.replace(/_/g, ' ');
}

/**
 * The reveal intent, said the way the organizer set it: a date and a time IN
 * THE RECIPIENT'S ZONE. Never converted to the organizer's own clock — the
 * whole point of storing the triple is that this sentence stays true when
 * either party travels or when tzdata changes (FEATURES.md §3.1).
 */
export function revealSentence(
	localDate: string,
	localTime: string,
	timezone: string,
	recipientName: string
): string {
	return (
		`${recipientName} will see them on ${formatLocalDate(localDate)} ` +
		`at ${formatLocalTime(localTime)}, ${zonePlace(timezone)} time.`
	);
}

/** An instant, rendered in the recipient's zone rather than the reader's. */
export function formatInstantIn(iso: string, timezone: string, locale = 'en-GB'): string {
	const date = new Date(iso);
	if (Number.isNaN(date.getTime())) return '';
	return new Intl.DateTimeFormat(locale, {
		timeZone: timezone,
		day: 'numeric',
		month: 'long'
	}).format(date);
}

/* ------------------------------------------------------------------------ */
/* Sharing                                                                    */
/* ------------------------------------------------------------------------ */

/**
 * WhatsApp gets a first-class affordance because it is where the link actually
 * goes — in India, and in most of the corridors this product is for.
 * `api.whatsapp.com/send` opens the app on a phone and WhatsApp Web on a
 * desktop.
 *
 * It is NOT where the link goes everywhere. WhatsApp is close to irrelevant in
 * the United States, Japan and Korea, where the same message travels by
 * iMessage or SMS. So the sentence and its destination are now separate things:
 * `invitationText` / `nudgeText` compose the words, and a caller sends them
 * either through the WhatsApp deep link or through the operating system's own
 * share sheet (`navigator.share`, wired in `ShareLink.svelte`). A product that
 * can only be shared one way is not one that travels.
 *
 * ── THE TWO PREFILLS BELOW ARE FOR THE CONTRIBUTORS, AND ONLY THEM ──
 *
 * They are written ABOUT the recipient, in the third person, to a group of
 * relatives: "one thing we remember", "no account". Neither may be put in front
 * of the recipient herself — see `whatsappOpenHref` for what her own link gets
 * instead, and the header of `ShareLink.svelte` for what went wrong when a
 * default did this by accident.
 */

/** Wrap an already-composed sentence into a WhatsApp deep link. */
function whatsappSend(text: string): string {
	return `https://api.whatsapp.com/send?text=${encodeURIComponent(text)}`;
}

/**
 * The contributor invitation. It does NOT carry a deadline countdown or any
 * other urgency device — DESIGN.md §13 rules out "fake deadline urgency on
 * collections", and a real deadline is stated plainly on the page the link
 * opens.
 *
 * The occasion is no longer hardcoded. Only `birthday` can be created today
 * (`OCCASIONS` in `/o/new/+page.server.ts`), so the birthday branch is the one
 * that runs — but the generic branch means the day a second occasion ships,
 * this sentence is not quietly wrong for it. That is the same two-branch shape
 * `RecipientHeader.svelte` already uses for the line the contributor reads, and
 * it deliberately names no occasion it has no copy for rather than guessing one
 * from an identifier like `retirement_do`.
 */
export function invitationText(recipientName: string, occasion: string, url: string): string {
	const opening =
		occasion === 'birthday'
			? `I am putting together something for ${recipientName}'s birthday`
			: `I am putting together something for ${recipientName}`;
	return (
		`${opening} — a few of us writing down one thing we remember. ` +
		`It takes about two minutes and you do not need an account.\n\n${url}`
	);
}

/** A short, plain nudge for people who have not written yet. */
export function nudgeText(recipientName: string, url: string): string {
	return (
		`Still time to write something for ${recipientName} if you would like to. ` +
		`Two minutes, no account.\n\n${url}`
	);
}

export function whatsappHref(recipientName: string, url: string, occasion: string): string {
	return whatsappSend(invitationText(recipientName, occasion, url));
}

export function nudgeHref(recipientName: string, url: string): string {
	return whatsappSend(nudgeText(recipientName, url));
}

/**
 * WhatsApp, opened, with nothing written in it.
 *
 * This is what the RECIPIENT's link gets. One message to one loved one on the
 * morning of her birthday is the exact place a canned sentence is the dark
 * pattern DESIGN.md §13 says the users of this product feel fastest — and the
 * organizer is already writing that sentence in the WhatsApp composer, which is
 * where she should write it. So: no text, no name, no occasion, nothing to
 * proofread. The link is on the screen above the button with a Copy beside it,
 * which is the half that actually has to work.
 *
 * No `text=` parameter at all rather than an empty one: an empty prefill is
 * still a prefill as far as WhatsApp's composer is concerned, and on some
 * versions it lands in the box as a space.
 */
export function whatsappOpenHref(): string {
	return 'https://api.whatsapp.com/send';
}
