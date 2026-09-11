import type { RequestHandler } from './$types';
import { json, error } from '@sveltejs/kit';
import { log } from '$lib/log';
import { correlationId } from '$lib/server/crypto';
import { ConfigError, serverConfig } from '$lib/server/env';
import { mintDescriptor } from '$lib/server/media/tickets';
import { sha256Hex } from '$lib/server/media/verify';
import { RATE_LIMITS, rateLimiterFor } from '$lib/server/ratelimit';
import { AllowedMediaMime } from '$lib/server/schemas';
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
 * The bucket is never public (TECH.md §6). Nothing here returns a readable URL.
 * It returns a signed DESCRIPTOR (`$lib/server/media/tickets.ts`): the server's
 * own statement of `{ r2_key, mime, byte_size, sha256 }`, computed from the
 * bytes it just stored. The form action opens that descriptor to fill
 * `p_media`, so `submit_contribution` only ever records values this server
 * established — and `media_commit` records the hash afterwards. The client
 * cannot edit any of it; the old `{ r2_key, mime, byte_size }` JSON is refused.
 *
 * Rate limited by collection and address with the SAME rule as a submission:
 * this is a write to our storage on an open link, and it costs exactly what a
 * write to the vault costs.
 *
 * FAILING IS ALWAYS SOFT. Every error path below is one the client answers by
 * dropping the photo and sending the words anyway. A photo is optional on every
 * item (DESIGN.md §10 — "assume no photo"); losing a message over one would be
 * an appalling trade.
 */

/** Must exceed the compressor's own budget with headroom, and nothing more. */
const MAX_UPLOAD_BYTES = 2 * 1024 * 1024;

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

export const POST: RequestHandler = async ({ request, params, platform, getClientAddress }) => {
	const mimeHeader = (request.headers.get('content-type') ?? '').split(';')[0].trim();
	const mime = AllowedMediaMime.safeParse(mimeHeader);
	if (!mime.success) error(415, 'unsupported media type');

	const declared = Number(request.headers.get('content-length') ?? '0');
	if (declared > MAX_UPLOAD_BYTES) error(413, 'too large');

	/*
	 * Resolve the link before writing a byte, with `p_consume = false` so a
	 * photo upload never burns one of the collection's submission slots. This is
	 * what stops the endpoint being an open write to our storage for anyone who
	 * finds the path (TECH.md §6 — "write anything to this person" is an abuse
	 * vector, and so is "write anything to this bucket").
	 */
	let collectionId: string;
	try {
		collectionId = (await collectionPreview(params.token)).collectionId;
	} catch (err) {
		if (err instanceof LinkUnavailable) error(403, 'link unavailable');
		error(503, 'unavailable');
	}

	// Same rule as a submission, keyed the same way. The link's correlation id
	// is a sha256 derivative, never the secret itself.
	const verdict = await rateLimiterFor(platform).consume(
		`media-upload:${collectionId}:${getClientAddress()}`,
		RATE_LIMITS.submit
	);
	if (!verdict.allowed) error(429, 'too many uploads');

	// The descriptor is signed under AV_SESSION_KEY. Without it the photo cannot
	// be vouched for, so it is refused — and the words still go through.
	let config;
	try {
		config = serverConfig(platform);
	} catch (err) {
		if (err instanceof ConfigError) {
			log('warn', 'media_unconfigured', { name: err.name });
			error(503, 'media unavailable');
		}
		throw err;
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

	// Hashed BEFORE the put, from the bytes about to be stored. This is the
	// hash `media_commit` records; nothing the client sent can change it.
	const contentHashHex = await sha256Hex(body);

	// Random, not derived from the token: an object key must not be a second
	// copy of the link secret, and must not be guessable from one.
	const key = `contrib/${crypto.randomUUID()}.${extensionFor(mime.data)}`;

	try {
		await store.put(key, body, { httpMetadata: { contentType: mime.data } });
	} catch {
		log('error', 'media_put_failed', { byte_size: body.byteLength });
		error(503, 'media unavailable');
	}

	const media = await mintDescriptor(config, {
		collectionId,
		key,
		mime: mime.data,
		size: body.byteLength,
		contentHashHex
	});

	log('info', 'media_uploaded', {
		byte_size: body.byteLength,
		mime: mime.data,
		link_ref: await correlationId(params.token)
	});
	return json({ media, mime: mime.data, byte_size: body.byteLength });
};
