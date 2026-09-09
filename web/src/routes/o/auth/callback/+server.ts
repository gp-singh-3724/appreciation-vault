import { redirect, type RequestHandler } from '@sveltejs/kit';
import { completeSignIn, takeReturnTo, writePersonId, SignInFailed } from '../../_server/auth';
import { readSupabaseConfig } from '../../_server/config';
import { bootstrapPerson } from '../../_server/data';
import { log } from '$lib/log';

/**
 * Where Google and the magic link come back to.
 *
 * PKCE, so what arrives is a one-time `code` on a normal server-rendered GET.
 * It is exchanged here and the tokens are written straight into httpOnly
 * cookies — no access token is ever handed to a script, and the whole flow
 * works with JavaScript disabled.
 *
 * The person and vault bootstrap happens here too, once, rather than lazily on
 * first use. FEATURES.md §1.1's second front door assumes a signed-in human
 * already has a vault waiting; DESIGN.md §8 makes its empty state the most
 * important screen in the app rather than an error to recover from.
 */
export const GET: RequestHandler = async (event) => {
	const config = readSupabaseConfig();
	if (!config) redirect(303, '/o/signin');

	const code = event.url.searchParams.get('code');
	if (!code) {
		// GoTrue redirects here with error_description on a denied consent
		// screen. It is not an error worth a page — send them back to the door.
		log('info', 'organizer_callback_without_code', {
			denied: event.url.searchParams.has('error')
		});
		redirect(303, '/o/signin');
	}

	let session;
	try {
		session = await completeSignIn(event, config, code);
	} catch (error) {
		if (error instanceof SignInFailed) redirect(303, '/o/signin?again=1');
		throw error;
	}

	/*
	 * The organizer's OWN timezone, which is not the recipient's and is never
	 * used for a reveal. Cloudflare resolves it at the edge; `Etc/UTC` is the
	 * honest fallback rather than guessing.
	 */
	const timezone = event.platform?.cf?.timezone ?? 'Etc/UTC';

	try {
		const personId = await bootstrapPerson(
			{ config, accessToken: session.session.accessToken, fetch: event.fetch },
			session.authUserId,
			session.suggestedName ?? 'You',
			timezone,
			'en'
		);
		writePersonId(event.cookies, personId, event.url.protocol === 'https:');
	} catch (error) {
		// The session is real; only the profile write failed. /o/signin?again=1
		// retries the whole thing, which is idempotent.
		log('error', 'organizer_bootstrap_failed', {
			kind: error instanceof Error ? error.name : 'unknown'
		});
		redirect(303, '/o/signin?again=1');
	}

	redirect(303, takeReturnTo(event.cookies));
};
