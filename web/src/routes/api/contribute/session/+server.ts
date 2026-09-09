/**
 * POST /api/contribute/session — the token exchange (TECH.md §6).
 *
 * In:  { "secret": "<the opaque link secret from the URL>" }
 * Out: { "token", "expires_at", "collection": { ... } }
 *
 * The response carries the recipient's REAL NAME, because PROMPTS.md §5 says
 * every anchor renders with it and never with a pronoun — the client cannot
 * draw a single prompt without it.
 *
 * What the response does NOT carry, and must never carry: how many people have
 * written, who they are, or anything derived from either. DESIGN.md §13 —
 * a number turns love into a score — and a contributor-readable guest list
 * would be a privacy leak on top of that. `collection_preview()` is written not
 * to return it; this route does not reconstruct it.
 */

import type { RequestHandler } from './$types';
import { exchangeLinkSecret } from '$lib/server/contribute';
import { serverConfig } from '$lib/server/env';
import { ApiError, handle, json, readJson, requireSameOrigin } from '$lib/server/http';
import { RATE_LIMITS, rateLimiterFor } from '$lib/server/ratelimit';
import { SessionRequest } from '$lib/server/schemas';

export const POST: RequestHandler = ({ request, url, platform, getClientAddress }) =>
	handle('contribute.session', async () => {
		requireSameOrigin(request, url);

		/*
		 * Keyed on the caller, before the secret is even parsed. This is the
		 * anti-scanning limit: a 256-bit secret is not guessable, but an endpoint
		 * that will check an unlimited number of them for free is still an
		 * endpoint worth pointing a botnet at.
		 */
		const limiter = rateLimiterFor(platform);
		const verdict = await limiter.consume(
			`session:${getClientAddress()}`,
			RATE_LIMITS.session
		);
		if (!verdict.allowed) throw new ApiError('too_many_requests', verdict.retryAfter);

		const parsed = SessionRequest.safeParse(await readJson(request));
		if (!parsed.success) throw new ApiError('bad_request');

		const { token, expiresAt, preview } = await exchangeLinkSecret(
			serverConfig(platform),
			parsed.data.secret
		);

		return json({
			token,
			expires_at: expiresAt.toISOString(),
			collection: {
				collection_id: preview.collection_id,
				recipient_name: preview.recipient_name,
				recipient_locale: preview.recipient_locale,
				occasion: preview.occasion,
				deadline_at: preview.deadline_at,
				/*
				 * The anchors the database says are active, in its order. The client
				 * renders the wording; the ids come from here so there is one source
				 * of truth for which anchors exist, and so a sentinel (`self.note`,
				 * `import.screenshot`) can never appear in a picker.
				 */
				prompts: preview.prompts
			}
		});
	});
