import type { LayoutServerLoad } from './$types';
import { readSession } from './_server/auth';
import { readSupabaseConfig } from './_server/config';

/**
 * The organizer surface never gets cached or indexed.
 *
 * `src/hooks.server.ts` already does this for /c and /v — the contributor link
 * and the read-only vault link — but not for /o, and /o is at least as
 * sensitive: /o/c/[id]/share renders a freshly minted link secret in the
 * response body exactly once (TECH.md §6), and /o/c/[id]/review renders other
 * people's messages. A shared cache holding either of those is the failure this
 * header exists to prevent, so it is set here rather than assumed.
 */
export const prerender = false;

export const load: LayoutServerLoad = ({ cookies, setHeaders }) => {
	setHeaders({
		'cache-control': 'no-store, private',
		'referrer-policy': 'no-referrer',
		'x-robots-tag': 'noindex, nofollow, noarchive'
	});

	return {
		configured: readSupabaseConfig() !== null,
		signedIn: readSession(cookies) !== null
	};
};
