import { error } from '@sveltejs/kit';
import type { PageServerLoad } from './$types';
import { log } from '$lib/log';
import type { VaultPayload } from '$lib/components/reveal/types';
import { RATE_LIMITS, rateLimiterFor } from '$lib/server/ratelimit';
import { fixturesEnabled, revealDeps } from '$lib/server/reveal/deps.server';
import { vaultFixture } from '$lib/server/reveal/fixtures';
import { resolveVault } from '$lib/server/reveal/resolve';
import { RevealUnavailable } from '$lib/server/reveal/source';
import { isWellFormedToken } from '$lib/server/reveal/token';

/**
 * The read-only web vault. TECH.md §4 — "iPhone recipients in v1 get the
 * read-only web vault. Adequate, not good." It exists until the iOS target
 * arrives at Stage 2, and no iOS source set is created before then.
 *
 * The reader is `$lib/components/reveal/VaultReader.svelte`: one message at a
 * time, never a scrolling wall (DESIGN.md §8.3), content-sized cards (§11), no
 * feed (§13).
 *
 * NO SEARCH HERE, DELIBERATELY. TECH.md §6.2 — the web vault has no local
 * corpus, and the alternative (decrypting the whole vault into the browser tab)
 * changes what the privacy policy has to say. Do not add a blind index or
 * deterministic encryption to recover it either; both leak frequency, and these
 * messages are short and emotionally templated.
 *
 * THE DATA PATH is the reveal's, exactly: the token is a signed recipient
 * capability (`$lib/server/reveal/token.ts`), the rows come through
 * `open_for_export()` as service_role — gated to `revealed_at is not null`,
 * audited — and bodies are opened server-side, per request, through the one
 * envelope format. Photos are signed short-TTL R2 URLs. Never a public bucket.
 */

/** Never prerender: the path segment is a secret. */
export const prerender = false;

export const load: PageServerLoad = async ({ params, setHeaders, platform, getClientAddress }) => {
	// Belt and braces with `hooks.server.ts`, which already sets these for /v.
	setHeaders({
		'cache-control': 'no-store, private',
		'referrer-policy': 'no-referrer',
		'x-robots-tag': 'noindex, nofollow, noarchive'
	});

	const token = params.vaultToken;

	const verdict = await rateLimiterFor(platform).consume(
		`vault:${getClientAddress()}`,
		RATE_LIMITS.reveal
	);
	if (!verdict.allowed) {
		setHeaders({ 'retry-after': String(verdict.retryAfter) });
		error(429, 'not_right_now');
	}

	let payload: VaultPayload | null = null;

	if (fixturesEnabled(platform)) payload = vaultFixture(token);

	if (payload === null) {
		// The shape is checked before anything else looks at it. A token that is
		// not one never reaches HMAC, let alone a lookup.
		if (!isWellFormedToken(token)) error(404, 'link_not_valid');

		const deps = revealDeps(platform);
		if (deps === null) error(503, 'not_right_now');

		try {
			payload = await resolveVault(token, deps);
		} catch (thrown) {
			if (thrown instanceof RevealUnavailable) {
				log('error', 'web_vault_unavailable', { code: thrown.code });
				error(503, 'not_right_now');
			}
			log('error', 'web_vault_failed', {
				kind: thrown instanceof Error ? thrown.name : 'unknown'
			});
			error(503, 'not_right_now');
		}
	}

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
