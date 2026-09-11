import { fail, redirect, type Actions } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import {
	beginGoogleSignIn,
	beginMagicLink,
	peekReturnTo,
	readSession,
	rememberReturnTo,
	SignInFailed
} from '../_server/auth';
import { googleEnabled, readSupabaseConfig } from '../_server/config';
import { isClaimReturnTo } from '$lib/recipient';
import { log } from '$lib/log';

/**
 * The ORGANIZER signs in — and, since 0010, so does the RECIPIENT, once.
 *
 * The contributor never does, anywhere, ever (TECH.md §2, STRATEGY.md §4:
 * "web, no install — non-negotiable"). If an auth wall ever appears on /c the
 * growth loop in IDEA.md §5 is dead, so this route lives under /o.
 *
 * This file used to say "nothing outside /o links to it". That stopped being
 * true the moment `r/[token]` grew a "Keep these in the app" link: a recipient
 * who has just read what her family wrote lands here, on her way to
 * /o/account/claim, and the page was still telling her she only needs an
 * account to organise a collection. `forClaim` is how the page knows, read from
 * the httpOnly return-to cookie that `requireAccessToken` has just written —
 * peeked, never consumed, and never rendered, because its query string may
 * carry the reveal secret.
 */
export const load: PageServerLoad = ({ url, cookies }) => {
	if (readSession(cookies)) redirect(303, '/o');

	const next = url.searchParams.get('next');
	if (next) rememberReturnTo(cookies, next, url.protocol === 'https:');

	return {
		google: googleEnabled(),
		/** Set when the callback landed without a usable session and we are asking again. */
		again: url.searchParams.get('again') === '1',
		sent: url.searchParams.get('sent') === '1',
		/** True when the person signing in is on their way to claim a vault. */
		forClaim: isClaimReturnTo(next ?? peekReturnTo(cookies))
	};
};

export const actions: Actions = {
	/** Google Sign-In. TECH.md §2 names it first; email is the fallback, not the other way round. */
	google: async (event) => {
		const config = readSupabaseConfig();
		if (!config) return fail(503, { problem: 'unconfigured' as const });
		const destination = await beginGoogleSignIn(event, config);
		redirect(303, destination);
	},

	/**
	 * Email magic link. No password anywhere in this product: a password is one
	 * more thing to lose, and TECH.md §7 already names account recovery as the
	 * support case that deserves real design attention.
	 */
	email: async (event) => {
		const config = readSupabaseConfig();
		if (!config) return fail(503, { problem: 'unconfigured' as const });

		const form = await event.request.formData();
		const email = String(form.get('email') ?? '').trim();

		// Deliberately loose. GoTrue is the authority on what an address is, and
		// a clever client-side regex only ever rejects somebody's real address.
		if (!email.includes('@') || email.length < 3 || email.length > 320) {
			return fail(400, { problem: 'email_shape' as const });
		}

		try {
			await beginMagicLink(event, config, email);
		} catch (error) {
			if (error instanceof SignInFailed) {
				// TECH.md §6 — the address is on the forbidden-field list in the
				// logger. Reason only.
				log('warn', 'organizer_signin_failed', { reason: error.reason });
				return fail(error.reason === 'rate_limited' ? 429 : 400, { problem: error.reason });
			}
			throw error;
		}

		// A GET after the POST, so a refresh does not re-send the mail.
		redirect(303, '/o/signin?sent=1');
	}
};
