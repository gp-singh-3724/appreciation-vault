/**
 * The cryptographic primitives both adapters share, and nothing else.
 *
 * Deliberately self-contained — no import of `$lib/server/crypto`, no import of
 * anything with a SvelteKit alias. Two reasons:
 *
 *  1. This module is imported by the Cloudflare worker (`worker/src/payments/`)
 *     for reconciliation and by its vitest suite. A `$lib/...` specifier would
 *     make that impossible.
 *  2. Webhook signature verification is the one piece of this milestone where a
 *     mistake is a security hole rather than a bug. Keeping its dependency set
 *     at zero means the thing under test is the thing that runs.
 *
 * WebCrypto only. Present in Workers, in Node 24+, and in the browser — so no
 * polyfill, no dependency, and the same code path everywhere.
 */

const encoder = new TextEncoder();

/**
 * `crypto.subtle` wants an `ArrayBuffer`. A `Uint8Array` that is a view over a
 * larger pooled buffer would otherwise sign the wrong bytes — silently, and
 * only sometimes.
 */
function bytes(value: string): ArrayBuffer {
	const encoded = encoder.encode(value);
	const copy = new Uint8Array(encoded.byteLength);
	copy.set(encoded);
	return copy.buffer;
}

function toHex(buffer: ArrayBuffer): string {
	let out = '';
	for (const byte of new Uint8Array(buffer)) out += byte.toString(16).padStart(2, '0');
	return out;
}

/** Lowercase hex HMAC-SHA256. Both providers sign this way; only the payload differs. */
export async function hmacSha256Hex(secret: string, payload: string): Promise<string> {
	const key = await crypto.subtle.importKey(
		'raw',
		bytes(secret),
		{ name: 'HMAC', hash: 'SHA-256' },
		false,
		['sign']
	);
	return toHex(await crypto.subtle.sign('HMAC', key, bytes(payload)));
}

/** Base64 HMAC-SHA256. Razorpay's older webhook docs allow this encoding. */
export async function hmacSha256Base64(secret: string, payload: string): Promise<string> {
	const key = await crypto.subtle.importKey(
		'raw',
		bytes(secret),
		{ name: 'HMAC', hash: 'SHA-256' },
		false,
		['sign']
	);
	const signature = new Uint8Array(await crypto.subtle.sign('HMAC', key, bytes(payload)));
	let binary = '';
	for (const byte of signature) binary += String.fromCharCode(byte);
	return btoa(binary);
}

/**
 * Constant-time string comparison.
 *
 * `a === b` on a signature leaks, through timing, how many leading characters
 * of a guess were right — which turns forging a signature from "break
 * HMAC-SHA256" into "make 64 × 16 requests." The comparison is over UTF-16 code
 * units because both inputs here are hex or base64 ASCII.
 *
 * Length is compared up front and then the full length is still walked: the
 * length of a signature is not a secret (it is fixed by the algorithm), but
 * returning early on the first differing character is.
 */
export function timingSafeEqualString(a: string, b: string): boolean {
	let diff = a.length === b.length ? 0 : 1;
	const max = Math.max(a.length, b.length);
	for (let i = 0; i < max; i += 1) {
		diff |= (a.charCodeAt(i) || 0) ^ (b.charCodeAt(i) || 0);
	}
	return diff === 0;
}

/** Hex signatures are case-insensitive; normalise before a constant-time compare. */
export function timingSafeEqualHex(a: string, b: string): boolean {
	return timingSafeEqualString(a.toLowerCase(), b.toLowerCase());
}

export function isHex(value: string, expectedLength?: number): boolean {
	if (expectedLength !== undefined && value.length !== expectedLength) return false;
	return /^[0-9a-fA-F]+$/.test(value);
}

/** 64 hex characters — the only length a SHA-256 HMAC can have. */
export const SHA256_HEX_LENGTH = 64;
