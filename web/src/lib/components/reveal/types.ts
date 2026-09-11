/**
 * What the reveal and the web vault are given to render.
 *
 * These are VIEW shapes, not the schema. They are the narrow projection of
 * `Item` (FEATURES.md §3) that a browser is allowed to hold, and they are
 * deliberately missing everything a reader has no use for: no
 * `moderation_state`, no `author_person_id`, no `collection_id`, no
 * `prompt_id`. TECH.md §6 — the web vault has no local corpus and the tab is
 * the one copy an attacker reaches most easily; it gets the text and nothing to
 * correlate it with.
 *
 * Two things are formatted on the server on purpose:
 *
 * - `dateLabel`, because `event_date_precision` is `day | month | year |
 *   unknown` (FEATURES.md §3) and only the server knows the precision. It also
 *   avoids an `Intl` hydration mismatch between the edge and the device.
 * - `photoUrl`, because media is a signed short-TTL R2 URL (TECH.md §6). Never
 *   a bucket path, never a public URL, and never minted in the browser.
 */

import type { CeremonyIntensity } from '$lib/motion';

export interface RevealMessage {
	readonly id: string;
	/**
	 * `Item.body`, kept as the two fields it was written in. PROMPTS.md §2 fixes
	 * the structure — fact first, significance second — and FEATURES.md §3.1
	 * says flattening it to one string is what "loses the two-field scaffold
	 * that the one-at-a-time reader and the printed book both need."
	 */
	readonly whatHappened: string;
	readonly whyItMattered: string;
	/** `Item.body_lang` — en | hi | pa | ta … Picks the face, not the UI locale. */
	readonly bodyLang: string;
	/** The contributor's display name, as they gave it. */
	readonly authorName: string;
	/** Preformatted on the server from `event_date` + `event_date_precision`. */
	readonly dateLabel: string | null;
	/** A signed, short-TTL R2 URL, or null. Every card must be complete without one. */
	readonly photoUrl: string | null;
}

export interface RevealPayload {
	/** PROMPTS.md §5 — the recipient's real name. Never a pronoun, anywhere. */
	readonly recipientName: string;
	/** `collection.occasion`. Drives ceremony intensity through the tokens. */
	readonly occasion: string;
	/** Preformatted, e.g. "14 March". Null when there is no date to show. */
	readonly occasionDateLabel: string | null;
	/**
	 * Up to three contributor names for the sealed line, with the rest counted
	 * in `otherContributorCount`. DESIGN.md §13 forbids counters, so that number
	 * is only ever rendered as a WORD ("and three others"), never as a numeral.
	 */
	readonly namedContributors: readonly string[];
	readonly otherContributorCount: number;
	readonly messages: readonly RevealMessage[];
	/** Where the stack settles: the reader's own vault, if they have a link to it. */
	readonly vaultPath: string | null;
	/**
	 * Whether "keep these in the app" is offered. False once the recipient has
	 * bound an account (0010: `person_claimed`) — the link still opens the
	 * reveal, but it can no longer move the vault, so the offer would only ever
	 * be refused.
	 */
	readonly claimable: boolean;
	/** True once this reveal has been opened. The ceremony happens once. */
	readonly alreadyOpened: boolean;
	/**
	 * Set only when the server has decided the intensity itself. Normally null,
	 * and the client resolves it from `occasion` through the ceremony tokens
	 * (DESIGN.md §7.1).
	 */
	readonly forcedIntensity: CeremonyIntensity | null;
}

export interface VaultPayload {
	readonly recipientName: string;
	readonly messages: readonly RevealMessage[];
}
