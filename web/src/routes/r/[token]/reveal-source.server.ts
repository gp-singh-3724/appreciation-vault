/**
 * Where the reveal's content comes from.
 *
 * This is the seam, and it is deliberately the only thing in the route that
 * knows anything about tokens, storage or keys. The work itself lives in
 * `$lib/server/reveal/*`, so it can be tested without a request:
 *
 *   secret.ts   the reveal secret's shape — an opaque, hash-stored secret
 *               (`recipient_link`, 0010), resolved to ids by the database
 *   store.ts    service_role reads: `resolve_recipient_link()` (0010), then
 *               projections without content columns, and `open_for_export()`
 *               (0006) — gated to revealed items, audited
 *   open.ts     the envelope, byte-identical to the worker's
 *   source.ts   the product rules: revealed + approved + not hidden, nothing
 *               dropped silently, no numerals
 *
 * Four things are true of this path and none of them are optional:
 *
 * 1. The secret is resolved by the database before anything is read — one
 *    42501 for missing, revoked, expired and handover alike — and the ids it
 *    yields are then re-verified (`open_for_export` refuses a person who does
 *    not own the vault; the collection is checked against both ids).
 * 2. The lookup is rate limited (`+page.server.ts`): an open link is an abuse
 *    vector (TECH.md §6).
 * 3. Only items with `moderation_state = 'approved'` and `revealed_at is not
 *    null` are returned. The organizer decides acceptability and the CLOCK
 *    decides the moment (FEATURES.md §3.1) — this page decides neither, and
 *    opening the link does NOT set `revealed_at`.
 * 4. Media is a signed short-TTL R2 URL minted here, per request. No public
 *    bucket, ever (TECH.md §6).
 *
 * NOTHING IN HERE LOGS MESSAGE CONTENT, a name, or a token — TECH.md §6, "no
 * message content in logs, ever," and `$lib/log` throws in dev if you try.
 */

import { error } from '@sveltejs/kit';
import type { RevealPayload } from '$lib/components/reveal/types';
import { log } from '$lib/log';
import type { PlatformLike } from '$lib/server/env';
import { fixturesEnabled, revealDeps } from '$lib/server/reveal/deps.server';
import { revealFixture } from '$lib/server/reveal/fixtures';
import { resolveReveal } from '$lib/server/reveal/resolve';
import { isWellFormedRevealSecret } from '$lib/server/reveal/secret';
import { RevealUnavailable } from '$lib/server/reveal/source';

/**
 * Resolves a reveal link to what may be rendered.
 *
 * Throws the route's two errors and nothing else:
 *
 *   404 `link_not_valid`      not a link. Expired-by-rotation, forged, mistyped,
 *                             a collection that has not revealed yet — all
 *                             identical from outside, so the page is not an
 *                             oracle for guessing tokens.
 *   503 `not_right_now`       a real link this deployment could not render
 *                             completely — a key that would not open, the
 *                             database unreachable, the service-role key
 *                             absent. Never rendered as a ceremony one card
 *                             short.
 */
export async function resolveRevealForRequest(
	token: string,
	platform: PlatformLike | undefined
): Promise<RevealPayload> {
	if (fixturesEnabled(platform)) {
		const fixture = revealFixture(token);
		if (fixture) return fixture;
	}

	if (!isWellFormedRevealSecret(token)) error(404, 'link_not_valid');

	const deps = revealDeps(platform);
	if (deps === null) error(503, 'not_right_now');

	let payload: RevealPayload | null;
	try {
		payload = await resolveReveal(token, deps);
	} catch (thrown) {
		if (thrown instanceof RevealUnavailable) {
			// A code, never a row: `body_unopenable` says a key did not open;
			// it does not say whose.
			log('error', 'reveal_unavailable', { code: thrown.code });
			error(503, 'not_right_now');
		}
		log('error', 'reveal_failed', { kind: thrown instanceof Error ? thrown.name : 'unknown' });
		error(503, 'not_right_now');
	}

	if (payload === null) error(404, 'link_not_valid');
	return payload;
}
