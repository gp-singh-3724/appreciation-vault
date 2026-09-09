import type { Actions, PageServerLoad } from './$types';
import { log } from '$lib/log';
import { revokeByReceipt } from '../../[token]/rpc.server';

/**
 * The other half of `Consent.author_revocable`.
 *
 * FEATURES.md §3.1, correction ten: the flag "had no mechanism. A contributor
 * has no account and no way back in, so the flag was decorative. It needs a
 * receipt token issued at submit time." `submit_contribution` mints one and
 * returns it exactly once; this is where it is spent.
 *
 * THE REVOKE IS A POST, NEVER A GET, and that is not pedantry. This link is
 * shown inside a flow that people reach from WhatsApp, and WhatsApp — like
 * every other messenger, mail scanner and browser prefetcher — issues a GET
 * against any URL it sees. A destructive GET here would mean a contributor's
 * message quietly deleting itself because someone pasted the link somewhere.
 * So the GET renders a question and the POST answers it.
 *
 * `revoke_by_receipt` returns a plain false rather than raising when nothing
 * matches, so this endpoint is not a probe for valid receipts, and the page
 * below says the same thing either way.
 */

export const prerender = false;

export const load: PageServerLoad = ({ params }) => {
	log('info', 'revoke_page_opened', { receipt_length: params.receipt.length });
	return { done: false as const };
};

export const actions: Actions = {
	default: async ({ params }) => {
		try {
			const matched = await revokeByReceipt(params.receipt);
			return { done: true as const, matched };
		} catch (err) {
			log('error', 'revoke_failed', { kind: err instanceof Error ? err.name : 'unknown' });
			return { done: true as const, matched: false };
		}
	}
};
