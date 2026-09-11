/**
 * Establishing what an uploaded object actually IS, from its bytes.
 *
 * Two upload paths reach a descriptor (`tickets.ts`), and both must arrive with
 * the same three server-established facts — size, type and sha256:
 *
 *   direct PUT to R2      /api/media/commit reads the object back over a
 *                         presigned GET and hashes it here (`verifyObject`).
 *                         HEAD alone proves existence and length; it cannot
 *                         prove content, and the hash is what gets committed.
 *   through the Worker    /c/<token>/media holds the bytes it is about to store
 *                         and hashes them before the put (`sha256Hex`).
 *
 * Either way `media_object.content_hash` is a fact the server computed, never
 * a value a client asserted (TECH.md §6: an open link is an abuse vector, and
 * "attach any key in the bucket to my item" is one of the abuses).
 *
 * No SvelteKit imports: exercised by `node --test`.
 */

import { MAX_MEDIA_BYTES } from '../schemas';

function hex(bytes: Uint8Array): string {
	let out = '';
	for (const byte of bytes) out += byte.toString(16).padStart(2, '0');
	return out;
}

export async function sha256Hex(bytes: ArrayBuffer | Uint8Array): Promise<string> {
	const view =
		bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes as ArrayBuffer);
	const copy = new Uint8Array(view.byteLength);
	copy.set(view);
	return hex(new Uint8Array(await crypto.subtle.digest('SHA-256', copy.buffer)));
}

export type VerifyFailure = 'absent' | 'oversize' | 'size_mismatch' | 'empty';

export class VerifyError extends Error {
	override readonly name = 'VerifyError';
	readonly reason: VerifyFailure;
	constructor(reason: VerifyFailure) {
		super(`upload verification failed: ${reason}`);
		this.reason = reason;
	}
}

export interface VerifiedObject {
	readonly byteSize: number;
	readonly contentHashHex: string;
}

/**
 * Read the whole object back and hash it.
 *
 * `expectedSize` is what HEAD reported a moment earlier; a body of a different
 * length means the object changed between the two reads (or a proxy truncated
 * it), and a hash of the wrong bytes is worse than no hash. `maxBytes` is
 * enforced on the bytes actually received, not on a header.
 */
export async function verifyObject(
	fetchImpl: typeof fetch,
	url: string,
	expectedSize: number,
	maxBytes: number = MAX_MEDIA_BYTES
): Promise<VerifiedObject> {
	const response = await fetchImpl(url, { method: 'GET' });
	if (response.status === 404 || response.status === 403 || !response.ok) {
		throw new VerifyError('absent');
	}

	const declared = Number(response.headers.get('content-length') ?? '');
	if (Number.isFinite(declared) && declared > maxBytes) throw new VerifyError('oversize');

	const bytes = await response.arrayBuffer();
	if (bytes.byteLength === 0) throw new VerifyError('empty');
	if (bytes.byteLength > maxBytes) throw new VerifyError('oversize');
	if (bytes.byteLength !== expectedSize) throw new VerifyError('size_mismatch');

	return { byteSize: bytes.byteLength, contentHashHex: await sha256Hex(bytes) };
}
