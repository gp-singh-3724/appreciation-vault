/**
 * POST /api/media/commit — step three of init → PUT → commit → grant.
 *
 * Authorization: Bearer <session token>
 * In:  { "ticket": "<from /api/media/init>" }
 * Out: { "media": "<signed descriptor>", "byte_size", "mime" }
 *
 * ── What this step is actually for ────────────────────────────────────────
 *
 * The direct PUT means the server never saw the file. So before that object can
 * be attached to an item, something has to establish that it exists, that it is
 * the size it is allowed to be, and that it belongs to this collection. That is
 * this route: it reads the facts back from R2 over a signed HEAD and mints a
 * DESCRIPTOR — a short-lived signed statement of `{ r2_key, mime, byte_size }`.
 *
 * `submit_contribution` inserts those three values into `media_object` by
 * reading them out of `p_media` jsonb; it has no way to tell a server-issued
 * value from a client-invented one. The signature is what supplies that
 * difference. Without it, a contributor could attach an arbitrary key — say one
 * belonging to another vault — to their own item and then read it back through
 * a grant.
 *
 * A committed object is NOT yet `media_state = 'uploaded'`: the row is created
 * `pending` by `submit_contribution`, and the constraint on `media_object`
 * requires a content hash before it can be promoted. That promotion is an
 * organizer- or worker-side step, and it is deliberately not reachable from an
 * unauthenticated route.
 */

import type { RequestHandler } from './$types';
import { serverConfig } from '$lib/server/env';
import { ApiError, bearerToken, handle, json, readJson, requireSameOrigin } from '$lib/server/http';
import { log } from '$lib/log';
import { headObject } from '$lib/server/media/r2';
import { mintDescriptor, openUploadTicket } from '$lib/server/media/tickets';
import { MAX_MEDIA_BYTES, MediaCommitRequest } from '$lib/server/schemas';
import { requireSession } from '$lib/server/session';

export const POST: RequestHandler = ({ request, url, platform }) =>
	handle('media.commit', async () => {
		requireSameOrigin(request, url);

		const config = serverConfig(platform);
		const session = await requireSession(config, bearerToken(request), 'media');
		if (config.r2 === null) throw new ApiError('media_unavailable');

		const parsed = MediaCommitRequest.safeParse(await readJson(request));
		if (!parsed.success) throw new ApiError('bad_request');

		const ticket = await openUploadTicket(config, parsed.data.ticket, session.collectionId);

		const facts = await headObject(config.r2, ticket.key);
		if (facts === null) {
			// The PUT did not land. Not an error the contributor caused, and not one
			// that should cost them their words — the client retries the upload, or
			// submits without the photo.
			log('info', 'media.commit_absent', { collection_id: session.collectionId });
			throw new ApiError('upload_invalid');
		}

		// R2's own content-length, not the client's earlier claim.
		if (facts.byteSize > Math.min(ticket.max, MAX_MEDIA_BYTES)) {
			log('warn', 'media.commit_oversize', { collection_id: session.collectionId });
			throw new ApiError('upload_invalid');
		}

		const media = await mintDescriptor(config, {
			collectionId: session.collectionId,
			key: ticket.key,
			// From the ticket, not from the upload: a `content-type` header is
			// whatever the uploader sent, and the ticket is what the server agreed
			// to. `AllowedMediaMime` already constrained it at init.
			mime: ticket.mime,
			size: facts.byteSize
		});

		log('info', 'media.committed', { collection_id: session.collectionId });

		return json({ media, byte_size: facts.byteSize, mime: ticket.mime });
	});
