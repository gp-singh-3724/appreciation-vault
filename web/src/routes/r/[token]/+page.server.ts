import { error } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { log } from '$lib/log';
import { RATE_LIMITS, rateLimiterFor } from '$lib/server/ratelimit';
import { resolveRevealForRequest } from './reveal-source.server';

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

export const load: PageServerLoad = async ({ params, setHeaders, platform, getClientAddress }) => {
	/*
	 * TECH.md §6 — the link is an opaque secret in the URL path. It must not be
	 * stored by a shared cache, handed to a search engine, or leak sideways
	 * through a Referer header. `src/hooks.server.ts` sets these for /r as well;
	 * they are cheap and idempotent, and this page must not depend on it.
	 */
	setHeaders({
		'cache-control': 'no-store, private',
		'referrer-policy': 'no-referrer',
		'x-robots-tag': 'noindex, nofollow, noarchive'
	});

	/*
	 * Rate limited BEFORE the token is opened: guessing tokens against this
	 * endpoint must cost the guesser, not the database. Keyed by address, since
	 * there is no session here and the token itself must never be a key.
	 */
	const verdict = await rateLimiterFor(platform).consume(
		`reveal:${getClientAddress()}`,
		RATE_LIMITS.reveal
	);
	if (!verdict.allowed) {
		setHeaders({ 'retry-after': String(verdict.retryAfter) });
		error(429, 'not_right_now');
	}

	const payload = await resolveRevealForRequest(params.token, platform);

	/*
	 * Structured fields only — presence and length, never the token, never a
	 * name, never a word of any message ($lib/log throws in dev if you try).
	 */
	log('info', 'reveal_link_opened', {
		token_length: params.token.length,
		messages_present: payload.messages.length > 0
	});

	return { payload };
};
