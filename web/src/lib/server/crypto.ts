/**
 * The only cryptography in the web app. WebCrypto only — it is present in the
 * Cloudflare Workers runtime and in Node 24, so nothing here needs a polyfill
 * and nothing here needs a dependency.
 *
 * Two primitives are used, and only two:
 *
 *   HMAC-SHA256   for tickets the CLIENT may hold and hand back to us
 *                 (the media upload ticket, the media descriptor). The client
 *                 is allowed to read those fields; it must not be able to forge
 *                 them.
 *
 *   AES-256-GCM   for the one field the client must NOT read out of a token it
 *                 holds — the wrapped collection link secret inside a
 *                 contributor session (see session.ts).
 *
 * There is no key derivation on the link secret itself, on purpose and for the
 * same reason 0003_functions.sql gives: these are 256-bit CSPRNG values, so
 * there is nothing to brute-force and a slow hash only adds latency.
 *
 * Every subkey is HKDF-derived from one root secret with a distinct info
 * string, so a signing key can never be used as an encryption key by accident.
 */

const enc = new TextEncoder();
const dec = new TextDecoder();

/* ── base64url ─────────────────────────────────────────────────────────────
 * No padding, URL-safe. Tokens travel in JSON bodies and Authorization
 * headers; `+`, `/` and `=` cause trouble in both.
 */

export function b64urlEncode(bytes: Uint8Array): string {
	let binary = '';
	for (const byte of bytes) binary += String.fromCharCode(byte);
	return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export function b64urlDecode(value: string): Uint8Array {
	const normalised = value.replace(/-/g, '+').replace(/_/g, '/');
	const padded = normalised + '='.repeat((4 - (normalised.length % 4)) % 4);
	const binary = atob(padded);
	const bytes = new Uint8Array(binary.length);
	for (let i = 0; i < binary.length; i += 1) bytes[i] = binary.charCodeAt(i);
	return bytes;
}

export function utf8(value: string): Uint8Array {
	return enc.encode(value);
}

export function fromUtf8(bytes: Uint8Array): string {
	return dec.decode(bytes);
}

/**
 * `crypto.subtle` wants a plain ArrayBuffer. A Uint8Array over a larger pooled
 * buffer (which is what Node hands back from `Buffer`-adjacent APIs) would
 * otherwise silently sign the wrong bytes.
 */
function view(bytes: Uint8Array): ArrayBuffer {
	const copy = new Uint8Array(bytes.byteLength);
	copy.set(bytes);
	return copy.buffer;
}

/* ── digests ──────────────────────────────────────────────────────────────── */

export async function sha256(bytes: Uint8Array): Promise<Uint8Array> {
	return new Uint8Array(await crypto.subtle.digest('SHA-256', view(bytes)));
}

/**
 * A non-reversible, non-secret handle for a value we may never log.
 *
 * TECH.md §6 forbids message content in logs, and the link secret is a secret
 * of the same class. This gives a stable 12-hex-character correlation id for a
 * link so two log lines about the same link can be joined during an incident,
 * without the log line carrying anything that can be replayed. It is domain
 * separated from `app.hash_secret()` so it is not the value stored in
 * `collection_link.token_hash` either.
 */
export async function correlationId(secret: string): Promise<string> {
	const digest = await sha256(utf8(`av.corr.v1:${secret}`));
	return Array.from(digest.slice(0, 6))
		.map((byte) => byte.toString(16).padStart(2, '0'))
		.join('');
}

/* ── constant time ────────────────────────────────────────────────────────── */

export function timingSafeEqual(a: Uint8Array, b: Uint8Array): boolean {
	if (a.length !== b.length) return false;
	let diff = 0;
	for (let i = 0; i < a.length; i += 1) diff |= a[i] ^ b[i];
	return diff === 0;
}

/* ── key derivation ───────────────────────────────────────────────────────── */

export type SubkeyPurpose =
	/** HMAC over a contributor session token. */
	| 'session.sign.v1'
	/** AES-GCM over the wrapped collection link secret. */
	| 'session.wrap.v1'
	/** HMAC over a media upload ticket and a media descriptor. */
	| 'media.sign.v1'
	/** HMAC over a recipient's reveal / web-vault capability (see reveal/token.ts). */
	| 'reveal.sign.v1';

const subkeyCache = new Map<string, Promise<CryptoKey>>();

async function hkdf(root: Uint8Array, purpose: SubkeyPurpose, bits: number): Promise<Uint8Array> {
	const base = await crypto.subtle.importKey('raw', view(root), 'HKDF', false, ['deriveBits']);
	const derived = await crypto.subtle.deriveBits(
		{
			name: 'HKDF',
			hash: 'SHA-256',
			// Static salt: the root secret is already high-entropy, and a random
			// salt would have to be stored alongside every token for no gain.
			salt: view(utf8('appreciation-vault/v1')),
			info: view(utf8(purpose))
		},
		base,
		bits
	);
	return new Uint8Array(derived);
}

async function subkey(root: Uint8Array, purpose: SubkeyPurpose): Promise<CryptoKey> {
	const cacheKey = `${purpose}:${b64urlEncode(root).slice(0, 8)}`;
	let cached = subkeyCache.get(cacheKey);
	if (!cached) {
		cached = (async () => {
			const material = await hkdf(root, purpose, 256);
			if (purpose === 'session.wrap.v1') {
				return crypto.subtle.importKey('raw', view(material), { name: 'AES-GCM' }, false, [
					'encrypt',
					'decrypt'
				]);
			}
			return crypto.subtle.importKey(
				'raw',
				view(material),
				{ name: 'HMAC', hash: 'SHA-256' },
				false,
				['sign', 'verify']
			);
		})();
		subkeyCache.set(cacheKey, cached);
	}
	return cached;
}

/* ── signed, readable tickets ─────────────────────────────────────────────── */

/**
 * `<base64url(json)>.<base64url(hmac)>`.
 *
 * The payload is READABLE by whoever holds the ticket. Only put values in here
 * that the holder already knows: an r2 key we just gave them, the byte size of
 * the file they just uploaded. Never a message body, never a link secret.
 */
export async function signTicket(
	root: Uint8Array,
	purpose: SubkeyPurpose,
	payload: unknown
): Promise<string> {
	const body = b64urlEncode(utf8(JSON.stringify(payload)));
	const key = await subkey(root, purpose);
	const mac = new Uint8Array(await crypto.subtle.sign('HMAC', key, view(utf8(body))));
	return `${body}.${b64urlEncode(mac)}`;
}

/** Returns `null` for anything that is not a well-formed, correctly-signed ticket. */
export async function openTicket(
	root: Uint8Array,
	purpose: SubkeyPurpose,
	ticket: string
): Promise<unknown | null> {
	const dot = ticket.indexOf('.');
	if (dot <= 0 || dot === ticket.length - 1) return null;
	const body = ticket.slice(0, dot);
	const mac = ticket.slice(dot + 1);
	if (!/^[A-Za-z0-9_-]+$/.test(body) || !/^[A-Za-z0-9_-]+$/.test(mac)) return null;

	const key = await subkey(root, purpose);
	const expected = new Uint8Array(await crypto.subtle.sign('HMAC', key, view(utf8(body))));
	let presented: Uint8Array;
	try {
		presented = b64urlDecode(mac);
	} catch {
		return null;
	}
	if (!timingSafeEqual(expected, presented)) return null;

	try {
		return JSON.parse(fromUtf8(b64urlDecode(body))) as unknown;
	} catch {
		return null;
	}
}

/* ── sealed values ────────────────────────────────────────────────────────── */

/**
 * AES-256-GCM. Output is `<base64url(iv)>~<base64url(ciphertext||tag)>`.
 *
 * `aad` binds the ciphertext to its context, so a sealed link secret lifted out
 * of one session token cannot be pasted into another.
 */
export async function seal(
	root: Uint8Array,
	plaintext: string,
	aad: string
): Promise<{ iv: string; ct: string }> {
	const key = await subkey(root, 'session.wrap.v1');
	const iv = crypto.getRandomValues(new Uint8Array(12));
	const ct = new Uint8Array(
		await crypto.subtle.encrypt(
			{ name: 'AES-GCM', iv: view(iv), additionalData: view(utf8(aad)) },
			key,
			view(utf8(plaintext))
		)
	);
	return { iv: b64urlEncode(iv), ct: b64urlEncode(ct) };
}

export async function unseal(
	root: Uint8Array,
	sealed: { iv: string; ct: string },
	aad: string
): Promise<string | null> {
	try {
		const key = await subkey(root, 'session.wrap.v1');
		const plain = await crypto.subtle.decrypt(
			{
				name: 'AES-GCM',
				iv: view(b64urlDecode(sealed.iv)),
				additionalData: view(utf8(aad))
			},
			key,
			view(b64urlDecode(sealed.ct))
		);
		return fromUtf8(new Uint8Array(plain));
	} catch {
		return null;
	}
}

/** 128 bits, base64url. Used for op ids and r2 key suffixes, never for secrets. */
export function randomId(): string {
	return b64urlEncode(crypto.getRandomValues(new Uint8Array(16)));
}
