import { dev } from '$app/environment';
import { error } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { log } from '$lib/log';
import type { VaultPayload } from '$lib/components/reveal/types';

/**
 * The read-only web vault. TECH.md §4 — "iPhone recipients in v1 get the
 * read-only web vault. Adequate, not good." It exists until the iOS target
 * arrives at Stage 2, and no iOS source set is created before then.
 *
 * Milestone 2 builds the reader (see `+page.svelte` and
 * `$lib/components/reveal/VaultReader.svelte`): one message at a time, never a
 * scrolling wall (DESIGN.md §8.3), content-sized cards (§11), no feed (§13).
 *
 * NO SEARCH HERE, DELIBERATELY. TECH.md §6.2 — the web vault has no local
 * corpus, and the alternative (decrypting the whole vault into the browser tab)
 * changes what the privacy policy has to say. Do not add a blind index or
 * deterministic encryption to recover it either; both leak frequency, and these
 * messages are short and emotionally templated.
 *
 * STILL TO WIRE, exactly as for /r: exchange the opaque token server-side for a
 * short-lived scoped token (TECH.md §6 — a JWT is explicitly rejected),
 * server-side decrypt of the items this token may read, per request, and a
 * signed short-TTL R2 URL per media object. Never a public bucket. Until that
 * exists the token resolves to nothing and the page says the link is not valid,
 * rather than rendering a half-built vault.
 */

/** Never prerender: the path segment is a secret. */
export const prerender = false;

const TOKEN_PATTERN = /^[A-Za-z0-9_-]{22,128}$/;

/** Dev-only, so the reader can be run before the data plane exists. */
const FIXTURE_TOKEN = 'dev-preview-vault';

function fixture(): VaultPayload {
	return {
		recipientName: 'Ananya',
		messages: [
			{
				id: 'v1',
				whatHappened:
					'When my dad was in hospital you drove four hours and sat with me and didn’t say anything, and that was the right thing.',
				whyItMattered: '',
				bodyLang: 'en',
				authorName: 'Priya',
				dateLabel: 'March 2024',
				photoUrl: null
			},
			{
				id: 'v2',
				whatHappened: 'तुम बचपन में भी हार नहीं मानती थीं। वो आज भी नहीं बदला।',
				whyItMattered: '',
				bodyLang: 'hi',
				authorName: 'माँ',
				dateLabel: 'मार्च 2024',
				photoUrl: null
			},
			{
				id: 'v3',
				whatHappened: 'The week I moved cities you called every night for nine nights.',
				whyItMattered: 'You never mentioned it afterwards, so I am mentioning it now.',
				bodyLang: 'en',
				authorName: 'Dev',
				dateLabel: 'March 2024',
				photoUrl: null
			}
		]
	};
}

export const load: PageServerLoad = ({ params, setHeaders }) => {
	// Belt and braces with `hooks.server.ts`, which already sets these for /v.
	setHeaders({
		'cache-control': 'no-store, private',
		'referrer-policy': 'no-referrer',
		'x-robots-tag': 'noindex, nofollow, noarchive'
	});

	const token = params.vaultToken;

	// The shape is checked before anything else looks at it. A token that is not
	// one never reaches a lookup.
	const wellFormed = TOKEN_PATTERN.test(token) || (dev && token === FIXTURE_TOKEN);
	const payload = wellFormed && dev && token === FIXTURE_TOKEN ? fixture() : null;

	// TECH.md §6 — structured fields only. Never the token, never any body.
	log('info', 'web_vault_opened', {
		token_length: token.length,
		resolved: payload !== null
	});

	/*
	 * Malformed, expired, revoked and never-existed all give the same answer, so
	 * the page is not an oracle for guessing tokens.
	 */
	if (payload === null) error(404, 'link_not_valid');

	return { payload };
};
