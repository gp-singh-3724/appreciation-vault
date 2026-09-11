/**
 * The two signed objects that carry state through the media flow, so that no
 * server-side store is needed for it either.
 *
 *   UPLOAD TICKET     minted by /api/media/init, spent by /api/media/commit.
 *                     Says: "this collection may PUT this key, of this type,
 *                     up to this many bytes, until this instant."
 *
 *   MEDIA DESCRIPTOR  minted by /api/media/commit and by the form path's
 *                     /c/<token>/media, spent by /api/contribute/submit, the
 *                     form action and /api/media/grant.
 *                     Says: "an object of this size, type AND CONTENT HASH
 *                     really does exist at this key, and the server verified
 *                     it." The hash is what `media_commit` records afterwards.
 *
 * ── Why the descriptor has to be signed ───────────────────────────────────
 *
 * `submit_contribution` takes `p_media` as jsonb and inserts `r2_key`, `mime`
 * and `byte_size` into `media_object` without knowing where they came from — it
 * cannot know; it is running inside Postgres. If the client supplied those
 * fields directly, a contributor could attach any key in the bucket to their
 * own item, including one belonging to another vault, and then read it back
 * through a signed grant. The signature is what makes the three values a
 * server-issued fact rather than a client claim.
 *
 * ── Why both are bound to the collection ──────────────────────────────────
 *
 * A ticket or descriptor minted under one collection's session is refused under
 * another's. Two contributors to different collections cannot trade keys.
 */

import { openTicket, randomId, signTicket } from '../crypto';
import type { ServerConfig } from '../env';
import { ApiError } from '../http';
import { MAX_MEDIA_BYTES } from '../schemas';
import type { MediaArgs } from '../schemas';

/** Five minutes to start and finish one PUT. A phone photo over 3G fits. */
export const UPLOAD_TICKET_TTL_SECONDS = 5 * 60;

/**
 * Two minutes on a read grant (TECH.md §6 — "signed short-TTL media URLs").
 * Long enough for an `<img>` to load and be re-requested once; short enough
 * that a URL pasted into a group chat is dead before anyone opens it.
 */
export const READ_GRANT_TTL_SECONDS = 120;

/** How long a committed descriptor stays spendable at /api/contribute/submit. */
const DESCRIPTOR_TTL_SECONDS = 60 * 60;

interface UploadTicket {
	readonly v: 1;
	readonly kind: 'upload';
	readonly cid: string;
	readonly key: string;
	readonly mime: MediaArgs['mime'];
	readonly max: number;
	readonly exp: number;
}

interface MediaDescriptor {
	readonly v: 1;
	readonly kind: 'media';
	readonly cid: string;
	readonly key: string;
	readonly mime: MediaArgs['mime'];
	readonly size: number;
	/**
	 * sha256 of the object's bytes, lowercase hex, computed by the SERVER from
	 * the bytes it stored or read back — never from a client claim. It is what
	 * `media_commit` records as `media_object.content_hash`, and what promotes
	 * the row from `pending` to `uploaded` (0001: `media_uploaded_has_bytes`).
	 */
	readonly sha: string;
	readonly exp: number;
}

const SHA256_HEX = /^[0-9a-f]{64}$/;

function nowSeconds(): number {
	return Math.floor(Date.now() / 1000);
}

/**
 * The object key.
 *
 * Namespaced by collection so a bucket listing is at least organised, and
 * suffixed with 128 random bits so it is not guessable — the bucket is private
 * and every read is signed, but an unguessable key means a leaked *listing*
 * still does not hand anyone an object.
 *
 * No original filename, ever. Filenames carry names, dates and sometimes the
 * contents of a message; TECH.md §6 rules out message content in logs, and an
 * object key ends up in every access log R2 keeps.
 */
export function mintObjectKey(collectionId: string, mime: MediaArgs['mime']): string {
	const extension =
		mime === 'image/jpeg'
			? 'jpg'
			: mime === 'image/png'
				? 'png'
				: mime === 'image/webp'
					? 'webp'
					: 'avif';
	return `collections/${collectionId}/${randomId()}.${extension}`;
}

export async function mintUploadTicket(
	config: ServerConfig,
	options: { collectionId: string; key: string; mime: MediaArgs['mime']; maxBytes: number }
): Promise<string> {
	const ticket: UploadTicket = {
		v: 1,
		kind: 'upload',
		cid: options.collectionId,
		key: options.key,
		mime: options.mime,
		max: Math.min(options.maxBytes, MAX_MEDIA_BYTES),
		exp: nowSeconds() + UPLOAD_TICKET_TTL_SECONDS
	};
	return signTicket(config.sessionKey, 'media.sign.v1', ticket);
}

export async function openUploadTicket(
	config: ServerConfig,
	token: string,
	collectionId: string
): Promise<UploadTicket> {
	const payload = await openTicket(config.sessionKey, 'media.sign.v1', token);
	if (
		payload === null ||
		typeof payload !== 'object' ||
		(payload as UploadTicket).kind !== 'upload'
	) {
		throw new ApiError('upload_invalid');
	}
	const ticket = payload as UploadTicket;
	if (ticket.v !== 1 || ticket.exp <= nowSeconds()) throw new ApiError('upload_invalid');
	if (ticket.cid !== collectionId) throw new ApiError('upload_invalid');
	if (typeof ticket.key !== 'string' || ticket.key.length === 0) {
		throw new ApiError('upload_invalid');
	}
	return ticket;
}

export async function mintDescriptor(
	config: ServerConfig,
	options: {
		collectionId: string;
		key: string;
		mime: MediaArgs['mime'];
		size: number;
		/** Lowercase hex sha256 of the object — see `MediaDescriptor.sha`. */
		contentHashHex: string;
	}
): Promise<string> {
	if (!SHA256_HEX.test(options.contentHashHex)) {
		throw new Error('mintDescriptor: contentHashHex must be 64 lowercase hex characters');
	}
	const descriptor: MediaDescriptor = {
		v: 1,
		kind: 'media',
		cid: options.collectionId,
		key: options.key,
		mime: options.mime,
		size: options.size,
		sha: options.contentHashHex,
		exp: nowSeconds() + DESCRIPTOR_TTL_SECONDS
	};
	return signTicket(config.sessionKey, 'media.sign.v1', descriptor);
}

export interface OpenedDescriptor {
	/** Exactly the three fields `submit_contribution` reads out of `p_media`. */
	readonly args: MediaArgs;
	/** What `media_commit` records. Server-computed; see `MediaDescriptor.sha`. */
	readonly contentHashHex: string;
}

/**
 * Verify a descriptor. Refuses one without a content hash outright: a
 * descriptor is the server's statement that it verified the object, and a
 * statement without the hash verified nothing.
 */
export async function openMediaDescriptor(
	config: ServerConfig,
	token: string,
	collectionId: string
): Promise<OpenedDescriptor> {
	const payload = await openTicket(config.sessionKey, 'media.sign.v1', token);
	if (
		payload === null ||
		typeof payload !== 'object' ||
		(payload as MediaDescriptor).kind !== 'media'
	) {
		throw new ApiError('upload_invalid');
	}
	const descriptor = payload as MediaDescriptor;
	if (descriptor.v !== 1 || descriptor.exp <= nowSeconds()) throw new ApiError('upload_invalid');
	if (descriptor.cid !== collectionId) throw new ApiError('upload_invalid');
	if (
		typeof descriptor.key !== 'string' ||
		descriptor.key.length === 0 ||
		typeof descriptor.size !== 'number' ||
		!Number.isInteger(descriptor.size) ||
		descriptor.size <= 0 ||
		descriptor.size > MAX_MEDIA_BYTES ||
		typeof descriptor.sha !== 'string' ||
		!SHA256_HEX.test(descriptor.sha)
	) {
		throw new ApiError('upload_invalid');
	}

	return {
		args: { r2_key: descriptor.key, mime: descriptor.mime, byte_size: descriptor.size },
		contentHashHex: descriptor.sha
	};
}

/** The three `p_media` fields only. For callers that never commit (the read grant). */
export async function openDescriptor(
	config: ServerConfig,
	token: string,
	collectionId: string
): Promise<MediaArgs> {
	return (await openMediaDescriptor(config, token, collectionId)).args;
}
