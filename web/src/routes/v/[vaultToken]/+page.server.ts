import type { PageServerLoad } from './$types';
import { log } from '$lib/log';

/**
 * The read-only web vault. TECH.md §4 — "iPhone recipients in v1 get the
 * read-only web vault. Adequate, not good." It exists until the iOS target
 * arrives at Stage 2, and no iOS source set is created before then.
 *
 * SCAFFOLD ONLY — milestone 1. Milestone 2 adds:
 *   - opaque token exchange, same rules as /c (TECH.md §6)
 *   - server-side decrypt of the items this token may read, per-request, and a
 *     signed short-TTL R2 URL per media object (never a public bucket)
 *   - the one-at-a-time reader (DESIGN.md §8.3). Never a scrolling wall: a wall
 *     of praise reads as noise and invites dismissal — and DESIGN.md §13 rules
 *     out a feed outright.
 *
 * NO SEARCH HERE, DELIBERATELY. TECH.md §6.2 — the web vault has no local
 * corpus, and the alternative (decrypting the whole vault into the browser tab)
 * changes what the privacy policy has to say. Do not add a blind index or
 * deterministic encryption to recover it either; both leak frequency, and these
 * messages are short and emotionally templated.
 */

/** Never prerender: the path segment is a secret. */
export const prerender = false;

export const load: PageServerLoad = ({ params }) => {
	// TECH.md §6 — structured fields only. Never the token, never any body.
	log('info', 'web_vault_opened', { token_length: params.vaultToken.length });

	return {};
};
