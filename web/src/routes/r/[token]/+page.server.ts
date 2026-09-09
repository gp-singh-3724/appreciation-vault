import { error } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { log } from '$lib/log';
import { resolveReveal } from './reveal-source.server';

/**
 * The reveal. DESIGN.md §7 and design/Main.dc.html.
 *
 * The recipient reaches this from a notification or a message on their
 * birthday. It is the single most consequential surface in the product —
 * TECH.md §7.1: "a missed or mistimed reveal is a ruined birthday and an
 * unrecoverable first impression."
 *
 * WHAT THIS ENDPOINT MUST NOT DO: it must not decide that the reveal has
 * happened. `Item.revealed_at` is the CLOCK's column (FEATURES.md §3.1 — three
 * separate states, three different actors), written by `app.execute_reveal()`
 * in the scheduler. Opening the link is not the reveal; it is reading it. A page
 * that stamped `revealed_at` on GET would fire the reveal early for anyone who
 * pasted the URL, and would make it impossible to hold a late one back
 * (TECH.md §7.1 rule 3).
 */

/** Never prerender: the path segment is a secret. */
export const prerender = false;

/**
 * SSR stays on. The sealed state — the pile, and the sentence saying who wrote
 * — is server-rendered, so the first frame on a slow 3am connection is the
 * right one. Nothing has moved at that point, so there is nothing to flash.
 */
export const ssr = true;

export const load: PageServerLoad = async ({ params, setHeaders }) => {
	/*
	 * TECH.md §6 — the link is an opaque secret in the URL path. It must not be
	 * stored by a shared cache, handed to a search engine, or leak sideways
	 * through a Referer header.
	 *
	 * `src/hooks.server.ts` applies these to /c and /v only; /r did not exist
	 * when it was written, so they are set here too. They are cheap and
	 * idempotent, and this page must not depend on someone remembering to add
	 * a third prefix to that list.
	 */
	setHeaders({
		'cache-control': 'no-store, private',
		'referrer-policy': 'no-referrer',
		'x-robots-tag': 'noindex, nofollow, noarchive'
	});

	const payload = await resolveReveal(params.token);

	/*
	 * Structured fields only — presence and length, never the token, never a
	 * name, never a word of any message ($lib/log throws in dev if you try).
	 */
	log('info', 'reveal_link_opened', {
		token_length: params.token.length,
		resolved: payload !== null
	});

	if (payload === null) {
		// Identical for expired, revoked, mistyped and never-existed. The page is
		// not an oracle for guessing tokens.
		error(404, 'link_not_valid');
	}

	return { payload };
};
