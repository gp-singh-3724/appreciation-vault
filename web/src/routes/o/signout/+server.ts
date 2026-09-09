import { redirect, type RequestHandler } from '@sveltejs/kit';
import { clearSession, readSession } from '../_server/auth';
import { readSupabaseConfig } from '../_server/config';

/**
 * POST only. A sign-out on GET can be triggered by an image tag on any other
 * site, and SvelteKit checks the origin of form POSTs by default — which is
 * exactly the protection wanted here.
 *
 * The refresh token is revoked server-side as well as dropped locally. Refresh
 * token rotation is on (`config.toml [auth]`), so a copy that leaked from a
 * shared machine would otherwise stay usable until it expired.
 */
export const POST: RequestHandler = async (event) => {
	const session = readSession(event.cookies);
	const config = readSupabaseConfig();

	if (session && config) {
		try {
			await event.fetch(`${config.url}/auth/v1/logout?scope=local`, {
				method: 'POST',
				headers: {
					apikey: config.anonKey,
					authorization: `Bearer ${session.accessToken}`
				}
			});
		} catch {
			// Best effort. The cookies go regardless, which is the part the person
			// in front of the screen is asking for.
		}
	}

	clearSession(event.cookies);
	redirect(303, '/o/signin');
};
