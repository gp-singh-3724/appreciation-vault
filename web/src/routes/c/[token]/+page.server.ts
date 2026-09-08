import type { PageServerLoad } from './$types';
import { log } from '$lib/log';

/**
 * The contributor flow. TECH.md §10 build order: "This is the surface that
 * decides whether the product works."
 *
 * SCAFFOLD ONLY — milestone 1. Still to come in milestone 2:
 *   - exchange the opaque token for a short-lived scoped token, server-side
 *     (TECH.md §6 — a JWT is explicitly rejected: rotating its signing secret
 *     would dead-link every collection already sitting in a WhatsApp thread)
 *   - resolve the Collection, its state and its recipient name
 *   - rate limit; "write anything to this person" is an abuse vector (§6)
 *   - the anchor picker, the two-field form, drafts to localStorage,
 *     the soft nudge (PROMPTS.md §4) and the receipt token that makes
 *     `Consent.author_revocable` mean anything (FEATURES.md §3.1)
 *
 * Contributors never authenticate (TECH.md §8). Any auth wall here breaks the
 * growth loop outright.
 */

/** Never prerender: the path segment is a secret. */
export const prerender = false;

export const load: PageServerLoad = ({ params }) => {
	/*
	 * TECH.md §6 — no message content in logs, ever, and the token is a secret
	 * of the same class. Structured fields only; presence and length, never the
	 * value.
	 */
	log('info', 'contributor_link_opened', { token_length: params.token.length });

	return {
		/*
		 * Placeholder. Milestone 2 reads this from Collection.recipient_person_id
		 * (FEATURES.md §3). PROMPTS.md §5 — every prompt renders with the
		 * recipient's real name, never a pronoun.
		 */
		recipientName: 'Ananya'
	};
};
