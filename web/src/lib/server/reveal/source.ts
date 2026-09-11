/**
 * From database rows to the two view shapes the browser is allowed to hold —
 * `RevealPayload` and `VaultPayload` (`$lib/components/reveal/types.ts`).
 *
 * Pure: no fetch, no crypto, no SvelteKit. Everything arrives as arguments so
 * the rules below can be tested with `node --test` and nothing else running.
 *
 * ── The rules ─────────────────────────────────────────────────────────────
 *
 * 1. THE CLOCK DECIDES THE MOMENT, THE ORGANIZER DECIDES ACCEPTABILITY, THE
 *    OWNER DECIDES VISIBILITY (FEATURES.md §3.1). So an item is rendered only
 *    when `revealed_at` is set, `moderation_state` is `approved`, and the owner
 *    has not hidden it. Nothing here writes any of the three.
 *
 * 2. A REVEAL IS ONE COLLECTION, AND ONLY AFTER IT HAS REVEALED. A collection
 *    in any other state resolves to nothing — the same nothing as a bad token,
 *    so the page cannot be used to learn whether a birthday is coming.
 *
 * 3. NOTHING IS DROPPED SILENTLY. Every item that passes the filters must have
 *    an opened body. If one does not — a key that would not unwrap, a
 *    ciphertext that would not open — the whole render is refused with
 *    `RevealUnavailable`, which the route turns into "not right now", never
 *    into a ceremony one card short. A message missing from a reveal without
 *    anyone knowing is the failure IDEA.md §6 and TECH.md §1 exist to prevent.
 *
 * 4. NO NUMERALS LEAVE HERE. `otherContributorCount` is an integer the
 *    components render as a word (`copy.ts`); nothing else is counted.
 *
 * 5. THE TOKEN'S CLAIMS ARE RE-CHECKED AGAINST THE ROWS. The collection must
 *    belong to the vault and the person the token names. The database already
 *    refused `open_for_export` for a mismatched pair; this is the second lock
 *    on the same door.
 */

import type { RevealMessage, RevealPayload, VaultPayload } from '$lib/components/reveal/types';
import type { RecipientClaims } from './token';

export type RevealUnavailableCode =
	| 'body_missing'
	| 'body_unopenable'
	| 'no_key_wrapper'
	| 'recipient_missing'
	| 'store_failed';

/**
 * "Not right now." Distinct from `null` (not a link) on purpose: a link that IS
 * valid but cannot be rendered completely must say so rather than pretend to be
 * invalid — a recipient told "this link is not valid" on their birthday has no
 * reason to try again in five minutes.
 */
export class RevealUnavailable extends Error {
	override readonly name = 'RevealUnavailable';
	readonly code: RevealUnavailableCode;
	constructor(code: RevealUnavailableCode) {
		super(`reveal unavailable: ${code}`);
		this.code = code;
	}
}

/* ── inputs ───────────────────────────────────────────────────────────────── */

export interface PersonRow {
	readonly id: string;
	readonly display_name: string;
	readonly locale: string | null;
}

export interface CollectionRow {
	readonly id: string;
	readonly state: string;
	readonly occasion: string;
	readonly reveal_local_date: string;
	readonly recipient_person_id: string;
	readonly recipient_vault_id: string;
}

/** The item PROJECTION — never `body`, never `body_sealed`. Bodies arrive separately. */
export interface ItemRow {
	readonly id: string;
	readonly author_person_id: string | null;
	readonly body_lang: string;
	readonly collection_id: string | null;
	readonly created_at: string;
	readonly event_date: string | null;
	readonly event_date_precision: 'day' | 'month' | 'year' | 'unknown';
	readonly visibility: 'normal' | 'archived' | 'hidden';
	readonly moderation_state: 'pending' | 'approved' | 'rejected' | 'auto_held';
	readonly revealed_at: string | null;
}

export interface ItemMediaRow {
	readonly item_id: string;
	readonly media_id: string;
	readonly ordinal: number;
}

export interface MediaObjectRow {
	readonly id: string;
	readonly r2_key: string;
	readonly state: 'pending' | 'uploaded' | 'missing' | 'quarantined';
}

export interface OpenedBody {
	readonly what_happened: string;
	readonly why_it_mattered: string;
}

export interface VaultRecords {
	readonly people: readonly PersonRow[];
	readonly items: readonly ItemRow[];
	readonly itemMedia: readonly ItemMediaRow[];
	readonly media: readonly MediaObjectRow[];
	/** Keyed by item id. Produced by `open.ts` from `open_for_export` rows. */
	readonly bodies: ReadonlyMap<string, OpenedBody>;
}

/** Mints a short-TTL signed read URL for one object, or null when media is not configured. */
export type PhotoSigner = (r2Key: string) => Promise<string | null>;

/* ── date labels ──────────────────────────────────────────────────────────── */

function parseIsoDate(value: string): Date | null {
	const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(value);
	if (!match) return null;
	const date = new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])));
	return Number.isNaN(date.getTime()) ? null : date;
}

/**
 * `person.locale` is a bare language tag ('en', 'hi' — 0001's check constraint
 * allows a region but the app stores none). A bare 'en' means en-US to Intl,
 * which writes "March 14"; this product is India-first and its design fixtures
 * say "14 March", so a bare English tag is read as Indian English. Any other
 * tag is passed through as it stands.
 */
function intlLocale(locale: string): string {
	return locale.toLowerCase() === 'en' ? 'en-IN' : locale;
}

function formatUtc(date: Date, locale: string, options: Intl.DateTimeFormatOptions): string {
	try {
		return new Intl.DateTimeFormat(intlLocale(locale), { ...options, timeZone: 'UTC' }).format(date);
	} catch {
		return new Intl.DateTimeFormat('en-IN', { ...options, timeZone: 'UTC' }).format(date);
	}
}

/**
 * `event_date` + `event_date_precision` → "14 March 2024" / "March 2024" /
 * "2024", in the recipient's locale. An item with no event date is labelled
 * with the month it was written, which is what the design fixtures show and is
 * a fact about the message rather than a guess about the memory.
 */
export function dateLabelFor(item: ItemRow, locale: string): string | null {
	if (item.event_date && item.event_date_precision !== 'unknown') {
		const date = parseIsoDate(item.event_date);
		if (date) {
			if (item.event_date_precision === 'day') {
				return formatUtc(date, locale, { day: 'numeric', month: 'long', year: 'numeric' });
			}
			if (item.event_date_precision === 'month') {
				return formatUtc(date, locale, { month: 'long', year: 'numeric' });
			}
			return formatUtc(date, locale, { year: 'numeric' });
		}
	}
	const written = parseIsoDate(item.created_at);
	return written ? formatUtc(written, locale, { month: 'long', year: 'numeric' }) : null;
}

/** "14 March", for the sealed line. Year-free: it is this year's birthday. */
export function occasionDateLabelFor(localDate: string, locale: string): string | null {
	const date = parseIsoDate(localDate);
	return date ? formatUtc(date, locale, { day: 'numeric', month: 'long' }) : null;
}

/* ── assembly ─────────────────────────────────────────────────────────────── */

function byCreation(a: ItemRow, b: ItemRow): number {
	if (a.created_at < b.created_at) return -1;
	if (a.created_at > b.created_at) return 1;
	return a.id < b.id ? -1 : a.id > b.id ? 1 : 0;
}

function personIndex(people: readonly PersonRow[]): Map<string, PersonRow> {
	return new Map(people.map((person) => [person.id, person]));
}

/** Rule 1, for the reveal: revealed, approved, not hidden by the owner. */
export function isRevealable(item: ItemRow): boolean {
	return (
		item.revealed_at !== null &&
		item.moderation_state === 'approved' &&
		item.visibility !== 'hidden'
	);
}

/** Rule 1, for the vault: revealed, approved, and still in rotation. */
export function isInVaultRotation(item: ItemRow): boolean {
	return (
		item.revealed_at !== null &&
		item.moderation_state === 'approved' &&
		item.visibility === 'normal'
	);
}

async function toMessages(
	items: readonly ItemRow[],
	records: VaultRecords,
	locale: string,
	sign: PhotoSigner
): Promise<RevealMessage[]> {
	const people = personIndex(records.people);
	const objects = new Map(records.media.map((row) => [row.id, row]));
	const firstMedia = new Map<string, MediaObjectRow>();
	for (const link of [...records.itemMedia].sort((a, b) => a.ordinal - b.ordinal)) {
		if (firstMedia.has(link.item_id)) continue;
		const object = objects.get(link.media_id);
		// Only an object the server has verified (rule: `media_commit` promotes
		// `pending` → `uploaded` after checking the bytes). A pending key may not
		// exist in the bucket, and a card must be complete without its photo.
		if (object && object.state === 'uploaded') firstMedia.set(link.item_id, object);
	}

	const out: RevealMessage[] = [];
	for (const item of items) {
		const body = records.bodies.get(item.id);
		// Rule 3. Never a card with an empty face.
		if (!body) throw new RevealUnavailable('body_missing');
		const author = item.author_person_id ? people.get(item.author_person_id) : undefined;
		const object = firstMedia.get(item.id);
		out.push({
			id: item.id,
			whatHappened: body.what_happened,
			whyItMattered: body.why_it_mattered,
			bodyLang: item.body_lang,
			// `submit_contribution` stores 'Someone' for a blank name, so this
			// fallback is only reached for a row with no author at all.
			authorName: author?.display_name ?? 'Someone',
			dateLabel: dateLabelFor(item, locale),
			photoUrl: object ? await sign(object.r2_key) : null
		});
	}
	return out;
}

/** Up to three names for the sealed line; the rest become a word, never a digit. */
export function contributorsLine(messages: readonly RevealMessage[]): {
	named: string[];
	others: number;
} {
	const distinct: string[] = [];
	for (const message of messages) {
		if (!distinct.includes(message.authorName)) distinct.push(message.authorName);
	}
	return { named: distinct.slice(0, 3), others: Math.max(0, distinct.length - 3) };
}

export interface AssembleRevealInput {
	readonly claims: RecipientClaims;
	readonly collection: CollectionRow | null;
	readonly records: VaultRecords;
	readonly sign: PhotoSigner;
	/** `/v/<token>` for the same recipient, or null when it could not be minted. */
	readonly vaultPath: string | null;
	/** False once the recipient has bound an account (0010 `person_claimed`). */
	readonly claimable: boolean;
}

/**
 * The reveal. `null` means "not a link" (rule 2); a throw means "not right now"
 * (rule 3). The route maps those to 404 and 503 respectively.
 */
export async function assembleReveal(input: AssembleRevealInput): Promise<RevealPayload | null> {
	const { claims, collection, records } = input;
	if (claims.kind !== 'reveal' || claims.collectionId === null) return null;
	if (collection === null) return null;
	// Rule 5.
	if (
		collection.id !== claims.collectionId ||
		collection.recipient_vault_id !== claims.vaultId ||
		collection.recipient_person_id !== claims.personId
	) {
		return null;
	}
	// Rule 2. Opening the link is not the reveal; the clock is (0004).
	if (collection.state !== 'revealed') return null;

	const recipient = personIndex(records.people).get(claims.personId);
	if (!recipient) throw new RevealUnavailable('recipient_missing');
	const locale = recipient.locale ?? 'en';

	const items = records.items
		.filter((item) => item.collection_id === collection.id && isRevealable(item))
		.sort(byCreation);

	const messages = await toMessages(items, records, locale, input.sign);
	const { named, others } = contributorsLine(messages);

	return {
		recipientName: recipient.display_name,
		occasion: collection.occasion,
		occasionDateLabel: occasionDateLabelFor(collection.reveal_local_date, locale),
		namedContributors: named,
		otherContributorCount: others,
		messages,
		vaultPath: input.vaultPath,
		claimable: input.claimable,
		alreadyOpened: false,
		forcedIntensity: null
	};
}

export interface AssembleVaultInput {
	readonly claims: RecipientClaims;
	readonly records: VaultRecords;
	readonly sign: PhotoSigner;
}

/** The web vault: everything revealed and in rotation, oldest first. */
export async function assembleVault(input: AssembleVaultInput): Promise<VaultPayload | null> {
	const { claims, records } = input;
	if (claims.kind !== 'vault') return null;
	const recipient = personIndex(records.people).get(claims.personId);
	if (!recipient) throw new RevealUnavailable('recipient_missing');
	const locale = recipient.locale ?? 'en';

	const items = records.items.filter(isInVaultRotation).sort(byCreation);
	const messages = await toMessages(items, records, locale, input.sign);

	return { recipientName: recipient.display_name, messages };
}
