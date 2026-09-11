/**
 * Dev-only fixtures, so the ceremony and the reader can be run and reviewed
 * without a database. Reachable only through `fixturesEnabled()` in
 * `deps.server.ts` — `vite dev` AND `AV_DEV_FIXTURES=1` — and never from a
 * production bundle.
 *
 * The content is `design/Main.dc.html`'s own example set, including its Hindi
 * card, which is what exercises the Devanagari face and its taller line boxes
 * (DESIGN.md §4.1). `photoUrl` is null throughout: there is no imagery in this
 * product, and a decorative gradient standing in for a photograph would be
 * exactly the thing DESIGN.md §1 rules out.
 */

import type { RevealMessage, RevealPayload, VaultPayload } from '$lib/components/reveal/types';

const FIXTURE_TOKENS = {
	'dev-preview-birthday': 'birthday',
	'dev-preview-hardtime': 'hard_time',
	'dev-preview-single': 'birthday'
} as const;

export const VAULT_FIXTURE_TOKEN = 'dev-preview-vault';

type FixtureToken = keyof typeof FIXTURE_TOKENS;

export function isRevealFixtureToken(token: string): token is FixtureToken {
	return Object.prototype.hasOwnProperty.call(FIXTURE_TOKENS, token);
}

const MESSAGES: readonly RevealMessage[] = [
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
		whatHappened: 'You told me to apply for it anyway. Twice. I had already decided not to.',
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

export function revealFixture(token: string): RevealPayload | null {
	if (!isRevealFixtureToken(token)) return null;
	const selected = token === 'dev-preview-single' ? MESSAGES.slice(0, 1) : MESSAGES;
	return {
		// PROMPTS.md §5 — the recipient's real name, never a pronoun.
		recipientName: 'Ananya',
		occasion: FIXTURE_TOKENS[token],
		occasionDateLabel: '14 March',
		namedContributors: selected.length > 1 ? ['Priya', 'Arjun', 'your mother'] : ['Priya'],
		otherContributorCount: Math.max(0, selected.length - 3),
		messages: selected,
		vaultPath: `/v/${VAULT_FIXTURE_TOKEN}`,
		claimable: true,
		alreadyOpened: false,
		forcedIntensity: null
	};
}

export function vaultFixture(token: string): VaultPayload | null {
	if (token !== VAULT_FIXTURE_TOKEN) return null;
	return {
		recipientName: 'Ananya',
		messages: [MESSAGES[0], MESSAGES[2], MESSAGES[4]].map((message, index) => ({
			...(message as RevealMessage),
			id: `v${index + 1}`
		}))
	};
}
