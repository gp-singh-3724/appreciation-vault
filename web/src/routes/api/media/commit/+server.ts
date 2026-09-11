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
 * the size it is allowed to be, WHAT ITS BYTES ARE, and that it belongs to this
 * collection. That is this route: it HEADs the object over a signed URL for
 * its length, reads it back over a signed GET and hashes it (`verify.ts`), and
 * mints a DESCRIPTOR — a short-lived signed statement of
 * `{ r2_key, mime, byte_size, sha256 }`.
 *
 * `submit_contribution` inserts the first three into `media_object` by reading
 * them out of `p_media` jsonb; it has no way to tell a server-issued value from
 * a client-invented one. The signature is what supplies that difference.
 * Without it, a contributor could attach an arbitrary key — say one belonging
 * to another vault — to their own item and then read it back through a grant.
 *
 * The hash is what makes the row committable afterwards: `media_object` is
 * created `pending` by `submit_contribution` and the constraint on it requires
 * a content hash before it can be `uploaded`. `media_commit` (`commit.ts`)
 * records the hash from this descriptor once the item exists — a hash the
 * SERVER computed from the bytes, never one the uploader asserted.
 */

import type { RequestHandler } from './$types';
import { serverConfig } from '$lib/server/env';
import { ApiError, bearerToken, handle, json, readJson, requireSameOrigin } from '$lib/server/http';
import { log } from '$lib/log';
import { headObject, presign } from '$lib/server/media/r2';
import { mintDescriptor, openUploadTicket } from '$lib/server/media/tickets';
import { VerifyError, verifyObject } from '$lib/server/media/verify';
import { MAX_MEDIA_BYTES, MediaCommitRequest } from '$lib/server/schemas';
import { requireSession } from '$lib/server/session';

/** Long enough to read 12 MB back on a slow edge; a fresh URL per commit. */
const READ_BACK_TTL_SECONDS = 120;

export const POST: RequestHandler = ({ request, url, platform, fetch }) =>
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

		// The bytes themselves. What is hashed here is what gets committed.
		const readBack = await presign(config.r2, {
			method: 'GET',
			key: ticket.key,
			expiresInSeconds: READ_BACK_TTL_SECONDS
		});
		let verified;
		try {
			verified = await verifyObject(fetch, readBack, facts.byteSize, Math.min(ticket.max, MAX_MEDIA_BYTES));
		} catch (error) {
			log('warn', 'media.commit_unverified', {
				collection_id: session.collectionId,
				reason: error instanceof VerifyError ? error.reason : 'read_failed'
			});
			throw new ApiError('upload_invalid');
		}

		const media = await mintDescriptor(config, {
			collectionId: session.collectionId,
			key: ticket.key,
			// From the ticket, not from the upload: a `content-type` header is
			// whatever the uploader sent, and the ticket is what the server agreed
			// to. `AllowedMediaMime` already constrained it at init.
			mime: ticket.mime,
			size: verified.byteSize,
			contentHashHex: verified.contentHashHex
		});

		log('info', 'media.committed', { collection_id: session.collectionId });

		return json({ media, byte_size: verified.byteSize, mime: ticket.mime });
	});
