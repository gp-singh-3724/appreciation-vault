/**
 * POST /api/media/grant — step four: a short-TTL signed read.
 *
 * Authorization: Bearer <session token>
 * In:  { "media": "<descriptor from /api/media/commit>" }
 * Out: { "url", "expires_at" }
 *
 * TECH.md §6: "Signed short-TTL media URLs. No public buckets, ever." The
 * bucket is private, there is no code path in this app that emits an unsigned
 * object URL, and a grant is good for two minutes.
 *
 * ── Why two minutes ───────────────────────────────────────────────────────
 *
 * Long enough for an `<img>` to load and be re-requested once after a dropped
 * connection. Short enough that a URL copied out of devtools and pasted into a
 * group chat is dead before anyone opens it. If a page needs the image for
 * longer than that, it asks again — which is cheap, and which means revocation
 * takes effect within two minutes rather than never.
 *
 * ── Scope ─────────────────────────────────────────────────────────────────
 *
 * A contributor can only be granted an object whose descriptor they hold, and a
 * descriptor is bound to the collection its session belongs to. So this route
 * lets someone re-display the photo they just uploaded, and nothing else. It is
 * NOT the read path for the vault: the recipient's media is granted through the
 * authenticated vault surface, against an item the caller is allowed to read.
 */

import type { RequestHandler } from './$types';
import { serverConfig } from '$lib/server/env';
import { ApiError, bearerToken, handle, json, readJson, requireSameOrigin } from '$lib/server/http';
import { presign } from '$lib/server/media/r2';
import { READ_GRANT_TTL_SECONDS, openDescriptor } from '$lib/server/media/tickets';
import { RATE_LIMITS, rateLimiterFor } from '$lib/server/ratelimit';
import { MediaGrantRequest } from '$lib/server/schemas';
import { requireSession } from '$lib/server/session';

export const POST: RequestHandler = ({ request, url, platform, getClientAddress }) =>
	handle('media.grant', async () => {
		requireSameOrigin(request, url);

		const config = serverConfig(platform);
		const session = await requireSession(config, bearerToken(request), 'media');
		if (config.r2 === null) throw new ApiError('media_unavailable');

		const limiter = rateLimiterFor(platform);
		const verdict = await limiter.consume(
			`media-grant:${session.collectionId}:${getClientAddress()}`,
			RATE_LIMITS.mediaGrant
		);
		if (!verdict.allowed) throw new ApiError('too_many_requests', verdict.retryAfter);

		const parsed = MediaGrantRequest.safeParse(await readJson(request));
		if (!parsed.success) throw new ApiError('bad_request');

		const descriptor = await openDescriptor(config, parsed.data.media, session.collectionId);

		return json({
			url: await presign(config.r2, {
				method: 'GET',
				key: descriptor.r2_key,
				expiresInSeconds: READ_GRANT_TTL_SECONDS
			}),
			expires_at: new Date(Date.now() + READ_GRANT_TTL_SECONDS * 1000).toISOString()
		});
	});
