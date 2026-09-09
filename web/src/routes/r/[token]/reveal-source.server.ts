/**
 * Where the reveal's content comes from.
 *
 * This is the seam, and it is deliberately the only thing in the reveal that
 * knows anything about tokens or storage.
 *
 * ── WHAT IS NOT WIRED, AND WHY ──
 * TECH.md §6: "Contributor links carry an opaque secret, not a JWT. Only its
 * hash is stored; it is exchanged server-side for a short-lived scoped token."
 * The reveal link is the same class of secret. That exchange needs a database
 * client, and `web/package.json` has none at this milestone — the data plane is
 * a separate piece of work. So `resolveReveal()` validates the token's shape,
 * refuses anything that is not one, and returns `null` until the exchange is
 * plugged in at the marked point below. It never guesses, and it never renders
 * a reveal it could not authenticate.
 *
 * When it is wired, four things must be true and none of them are optional:
 *
 * 1. Look the link up BY HASH (sha-256 of the token bytes), never by the token.
 *    The secret itself is never stored (`collection_link.token_hash`).
 * 2. Constant-time comparison, and rate limiting on the lookup: an open link is
 *    an abuse vector (TECH.md §6).
 * 3. Only items with `moderation_state = 'approved'` and `revealed_at is not
 *    null` may be returned. The organizer decides acceptability and the CLOCK
 *    decides the moment (FEATURES.md §3.1) — this page decides neither, and in
 *    particular opening the link must NOT set `revealed_at`.
 * 4. Media is a signed short-TTL R2 URL minted here, per request. No public
 *    bucket, ever (TECH.md §6).
 *
 * NOTHING IN HERE LOGS MESSAGE CONTENT, a name, or a token — TECH.md §6, "no
 * message content in logs, ever," and `$lib/log` throws in dev if you try.
 */

import { dev } from '$app/environment';
import type { RevealPayload } from '$lib/components/reveal/types';

/**
 * An opaque, high-entropy secret in base64url. Length is bounded on both sides
 * so a pathological path segment never reaches a lookup, and the character
 * class is checked before anything else happens.
 */
const TOKEN_PATTERN = /^[A-Za-z0-9_-]{22,128}$/;

export function isWellFormedToken(token: string): boolean {
	return TOKEN_PATTERN.test(token);
}

/**
 * Dev-only fixtures, so the ceremony can be run and reviewed before the data
 * plane exists. Guarded by `dev`, which Vite replaces with a literal at build
 * time — the whole branch is dead code in a production bundle.
 *
 * The content is `design/Main.dc.html`'s own example set, including its Hindi
 * card, which is what exercises the Devanagari face and its taller line boxes
 * (DESIGN.md §4.1). `photoUrl` is null throughout: there is no imagery in this
 * product, and a decorative gradient standing in for a photograph would be
 * exactly the thing DESIGN.md §1 rules out.
 */
const FIXTURE_TOKENS = {
	'dev-preview-birthday': 'birthday',
	'dev-preview-hardtime': 'hard_time',
	'dev-preview-single': 'birthday'
} as const;

type FixtureToken = keyof typeof FIXTURE_TOKENS;

function isFixtureToken(token: string): token is FixtureToken {
	return Object.prototype.hasOwnProperty.call(FIXTURE_TOKENS, token);
}

function fixture(token: FixtureToken): RevealPayload {
	const messages = [
		{
			id: 'f1',
			whatHappened:
				'When my dad was in hospital you drove four hours and sat with me and didn’t say anything, and that was the right thing.',
			whyItMattered: '',
			bodyLang: 'en',
			authorName: 'Priya',
			dateLabel: 'March 2024',
			photoUrl: null
		},
		{
			id: 'f2',
			whatHappened:
				'You told me to apply for it anyway. Twice. I had already decided not to.',
			whyItMattered: 'I got it in the end, and I don’t think you know that was you.',
			bodyLang: 'en',
			authorName: 'Arjun',
			dateLabel: 'March 2024',
			photoUrl: null
		},
		{
			id: 'f3',
			whatHappened: 'तुम बचपन में भी हार नहीं मानती थीं। वो आज भी नहीं बदला।',
			whyItMattered: '',
			bodyLang: 'hi',
			authorName: 'माँ',
			dateLabel: 'मार्च 2024',
			photoUrl: null
		},
		{
			id: 'f4',
			whatHappened:
				'You remember what people tell you. Not the big things — the small ones. My sister’s name. The exam I was dreading.',
			whyItMattered: 'It makes people feel held.',
			bodyLang: 'en',
			authorName: 'Sana',
			dateLabel: 'March 2024',
			photoUrl: null
		},
		{
			id: 'f5',
			whatHappened: 'The week I moved cities you called every night for nine nights.',
			whyItMattered: 'You never mentioned it afterwards, so I am mentioning it now.',
			bodyLang: 'en',
			authorName: 'Dev',
			dateLabel: 'March 2024',
			photoUrl: null
		},
		{
			id: 'f6',
			whatHappened:
				'At Nani’s funeral you said the thing everyone was thinking, and you said it kindly. I have thought about that a lot since.',
			whyItMattered: '',
			bodyLang: 'en',
			authorName: 'Ravi',
			dateLabel: 'March 2024',
			photoUrl: null
		}
	];

	const selected = token === 'dev-preview-single' ? messages.slice(0, 1) : messages;

	return {
		// PROMPTS.md §5 — the recipient's real name, never a pronoun.
		recipientName: 'Ananya',
		occasion: FIXTURE_TOKENS[token],
		occasionDateLabel: '14 March',
		namedContributors: selected.length > 1 ? ['Priya', 'Arjun', 'your mother'] : ['Priya'],
		otherContributorCount: Math.max(0, selected.length - 3),
		messages: selected,
		vaultPath: null,
		alreadyOpened: false,
		forcedIntensity: null
	};
}

/**
 * Resolves a reveal link to what may be rendered, or `null` if the link is not
 * one. `null` is the ONLY failure signal on purpose: a link that has expired, a
 * link that never existed and a link for a collection that has not revealed yet
 * must all look identical from outside, or the page becomes an oracle for
 * guessing tokens.
 */
export async function resolveReveal(token: string): Promise<RevealPayload | null> {
	if (!isWellFormedToken(token) && !(dev && isFixtureToken(token))) return null;

	if (dev && isFixtureToken(token)) return fixture(token);

	/*
	 * ── THE EXCHANGE GOES HERE ──
	 * hash → collection_link → collection (state must be 'revealed') → the
	 * approved, revealed items and their signed media URLs. See the four rules
	 * at the top of this file. Until then the link resolves to nothing, which
	 * renders as "this link is not valid" rather than as a half-built ceremony.
	 */
	return null;
}
