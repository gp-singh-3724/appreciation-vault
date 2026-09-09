/**
 * POST /api/media/init — step one of init → PUT → commit → grant.
 *
 * Authorization: Bearer <session token>
 * In:  { "mime": "image/jpeg", "byte_size": 812345 }
 * Out: { "ticket", "upload_url", "method": "PUT", "headers", "expires_at", "max_bytes" }
 *
 * The client PUTs the file straight to `upload_url`. The bytes never touch this
 * app: a phone photo through a Worker is CPU time spent on the one request the
 * contributor is watching, and it puts image bytes through the same process
 * that handles message text.
 *
 * ── The client compresses first ───────────────────────────────────────────
 *
 * TECH.md §5 — "client-side image compression". A modern phone photo is 4–8 MB
 * and the recipient will see it at phone size; uploading the original costs the
 * contributor's data plan and buys nothing. `max_bytes` here is a ceiling for
 * abuse, not a target: a compressed photo should land well under it, and the
 * ceiling exists so that someone who skips compression is refused rather than
 * quietly charged for.
 *
 * ── `byte_size` here is a claim ───────────────────────────────────────────
 *
 * It is checked so an oversized file is refused before a byte crosses the
 * network. It is not trusted: /api/media/commit reads the real size back from
 * R2 and refuses a mismatch.
 */

import type { RequestHandler } from './$types';
import { serverConfig } from '$lib/server/env';
import { ApiError, bearerToken, handle, json, readJson, requireSameOrigin } from '$lib/server/http';
import { presign } from '$lib/server/media/r2';
import {
	UPLOAD_TICKET_TTL_SECONDS,
	mintObjectKey,
	mintUploadTicket
} from '$lib/server/media/tickets';
import { RATE_LIMITS, rateLimiterFor } from '$lib/server/ratelimit';
import { MAX_MEDIA_BYTES, MediaInitRequest } from '$lib/server/schemas';
import { requireSession } from '$lib/server/session';

export const POST: RequestHandler = ({ request, url, platform, getClientAddress }) =>
	handle('media.init', async () => {
		requireSameOrigin(request, url);

		const config = serverConfig(platform);
		const session = await requireSession(config, bearerToken(request), 'media');

		if (config.r2 === null) {
			// Media is optional in the contributor flow ("optionally attach a
			// photo", STRATEGY.md §4). A deployment without R2 still takes words.
			throw new ApiError('media_unavailable');
		}

		const limiter = rateLimiterFor(platform);
		const verdict = await limiter.consume(
			`media-init:${session.collectionId}:${getClientAddress()}`,
			RATE_LIMITS.mediaInit
		);
		if (!verdict.allowed) throw new ApiError('too_many_requests', verdict.retryAfter);

		const parsed = MediaInitRequest.safeParse(await readJson(request));
		if (!parsed.success) throw new ApiError('bad_request');

		const key = mintObjectKey(session.collectionId, parsed.data.mime);
		const uploadUrl = await presign(config.r2, {
			method: 'PUT',
			key,
			expiresInSeconds: UPLOAD_TICKET_TTL_SECONDS
		});
		const ticket = await mintUploadTicket(config, {
			collectionId: session.collectionId,
			key,
			mime: parsed.data.mime,
			maxBytes: MAX_MEDIA_BYTES
		});

		return json({
			ticket,
			upload_url: uploadUrl,
			method: 'PUT',
			/** Send exactly these. The URL is signed for one method on one object. */
			headers: { 'content-type': parsed.data.mime },
			expires_at: new Date(Date.now() + UPLOAD_TICKET_TTL_SECONDS * 1000).toISOString(),
			max_bytes: MAX_MEDIA_BYTES
		});
	});
