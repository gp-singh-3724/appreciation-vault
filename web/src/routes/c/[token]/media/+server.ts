import type { RequestHandler } from './$types';
import { json, error } from '@sveltejs/kit';
import { log } from '$lib/log';
import { collectionPreview, LinkUnavailable } from '../rpc.server';

/**
 * Where an attached photo lands, after the browser has already shrunk it
 * (`$lib/components/contribute/compressImage.ts`).
 *
 * The blob goes to R2 through the Worker's own binding rather than through a
 * pre-signed PUT. Both are legitimate; the binding wins here because a signed
 * URL would have to be minted for an unauthenticated stranger holding only a
 * link secret, which means an endpoint that hands out write capabilities to
 * anon — a wider door than the one this replaces, for a flow that uploads at
 * most one 700 kB image per contributor (STRATEGY.md §3, decision 7).
 *
 * The bucket is never public (TECH.md §6). Nothing here returns a readable URL;
 * it returns an `r2_key`, which `submit_contribution` records as a
 * `media_object` in `pending` state, and the recipient's client later fetches
 * through a signed short-TTL URL.
 *
 * FAILING IS ALWAYS SOFT. Every error path below is one the client answers by
 * dropping the photo and sending the words anyway. A photo is optional on every
 * item (DESIGN.md §10 — "assume no photo"); losing a message over one would be
 * an appalling trade.
 */

/** Must exceed the compressor's own budget with headroom, and nothing more. */
const MAX_UPLOAD_BYTES = 2 * 1024 * 1024;

const ALLOWED_MIME: ReadonlySet<string> = new Set([
	'image/webp',
	'image/jpeg',
	'image/png',
	'image/avif'
]);

/**
 * The slice of Cloudflare's `R2Bucket` used here. Declared locally because
 * `web/` does not depend on `@cloudflare/workers-types` and this milestone does
 * not add dependencies; `App.Platform['env']` is `Record<string, unknown>`.
 */
interface R2Put {
	put(
		key: string,
		value: ArrayBuffer,
		options?: { httpMetadata?: { contentType?: string } }
	): Promise<unknown>;
}

function bucket(platform: App.Platform | undefined): R2Put | null {
	const binding = platform?.env?.MEDIA_BUCKET;
	if (binding && typeof (binding as R2Put).put === 'function') return binding as R2Put;
	return null;
}

function extensionFor(mime: string): string {
	if (mime === 'image/jpeg') return 'jpg';
	if (mime === 'image/png') return 'png';
	if (mime === 'image/avif') return 'avif';
	return 'webp';
}

export const POST: RequestHandler = async ({ request, params, platform }) => {
	const mime = (request.headers.get('content-type') ?? '').split(';')[0].trim();
	if (!ALLOWED_MIME.has(mime)) error(415, 'unsupported media type');

	const declared = Number(request.headers.get('content-length') ?? '0');
	if (declared > MAX_UPLOAD_BYTES) error(413, 'too large');

	/*
	 * Resolve the link before writing a byte, with `p_consume = false` so a
	 * photo upload never burns one of the collection's submission slots. This is
	 * what stops the endpoint being an open write to our storage for anyone who
	 * finds the path (TECH.md §6 — "write anything to this person" is an abuse
	 * vector, and so is "write anything to this bucket").
	 */
	try {
		await collectionPreview(params.token);
	} catch (err) {
		if (err instanceof LinkUnavailable) error(403, 'link unavailable');
		error(503, 'unavailable');
	}

	const store = bucket(platform);
	if (!store) {
		// No binding configured: local dev, or a deploy without the bucket. The
		// client drops the photo and keeps the words.
		log('warn', 'media_bucket_unbound', {});
		error(503, 'media unavailable');
	}

	const body = await request.arrayBuffer();
	if (body.byteLength === 0) error(400, 'empty');
	if (body.byteLength > MAX_UPLOAD_BYTES) error(413, 'too large');

	// Random, not derived from the token: an object key must not be a second
	// copy of the link secret, and must not be guessable from one.
	const key = `contrib/${crypto.randomUUID()}.${extensionFor(mime)}`;

	try {
		await store.put(key, body, { httpMetadata: { contentType: mime } });
	} catch {
		log('error', 'media_put_failed', { byte_size: body.byteLength });
		error(503, 'media unavailable');
	}

	log('info', 'media_uploaded', { byte_size: body.byteLength, mime });
	return json({ r2_key: key, mime, byte_size: body.byteLength });
};
