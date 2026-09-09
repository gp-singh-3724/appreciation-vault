/**
 * Cloudflare R2, over the S3 API, with AWS SigV4 presigned URLs.
 *
 * ── Why presigned URLs rather than proxying the bytes ─────────────────────
 *
 * A photo from a phone is megabytes. Streaming it through a Worker costs CPU
 * time on the one request the contributor is watching a spinner for, and it
 * puts message-adjacent bytes through a process that also handles text. Direct
 * PUT keeps this app out of the data path entirely: it hands out a URL that is
 * good for one object, one method and a few minutes, and never sees the file.
 *
 * ── Why not the R2 binding ────────────────────────────────────────────────
 *
 * An `R2Bucket` binding would be simpler, but it lives in `web/wrangler.jsonc`,
 * which this milestone does not own — and a binding cannot be handed to a
 * browser for a direct upload anyway, which is the whole point. Credentials
 * stay server-side in either case (env.ts).
 *
 * NEVER A PUBLIC BUCKET (TECH.md §6). There is no code path here that produces
 * an unsigned URL, and reads are granted for two minutes at a time.
 */

import type { R2Config } from '../env';
import { utf8 } from '../crypto';

const ALGORITHM = 'AWS4-HMAC-SHA256';
/** R2 has one region and it is called `auto`. */
const REGION = 'auto';
const SERVICE = 's3';

function hex(bytes: Uint8Array): string {
	return Array.from(bytes)
		.map((byte) => byte.toString(16).padStart(2, '0'))
		.join('');
}

function buffer(bytes: Uint8Array): ArrayBuffer {
	const copy = new Uint8Array(bytes.byteLength);
	copy.set(bytes);
	return copy.buffer;
}

async function sha256Hex(value: string): Promise<string> {
	return hex(new Uint8Array(await crypto.subtle.digest('SHA-256', buffer(utf8(value)))));
}

async function hmac(key: Uint8Array, message: string): Promise<Uint8Array> {
	const cryptoKey = await crypto.subtle.importKey(
		'raw',
		buffer(key),
		{ name: 'HMAC', hash: 'SHA-256' },
		false,
		['sign']
	);
	return new Uint8Array(await crypto.subtle.sign('HMAC', cryptoKey, buffer(utf8(message))));
}

/**
 * RFC 3986. `encodeURIComponent` leaves `!'()*` alone and S3 does not, so a key
 * containing one would sign correctly and then 403 on use.
 */
function uriEncode(value: string, encodeSlash: boolean): string {
	let out = '';
	for (const char of value) {
		if (/[A-Za-z0-9\-._~]/.test(char)) {
			out += char;
		} else if (char === '/') {
			out += encodeSlash ? '%2F' : '/';
		} else {
			for (const byte of utf8(char)) {
				out += `%${byte.toString(16).toUpperCase().padStart(2, '0')}`;
			}
		}
	}
	return out;
}

/** `20260909T061500Z` and `20260909`. */
function amzDates(now: Date): { amzDate: string; dateStamp: string } {
	const amzDate = now.toISOString().replace(/[:-]|\.\d{3}/g, '');
	return { amzDate, dateStamp: amzDate.slice(0, 8) };
}

async function signingKey(config: R2Config, dateStamp: string): Promise<Uint8Array> {
	const kDate = await hmac(utf8(`AWS4${config.secretAccessKey}`), dateStamp);
	const kRegion = await hmac(kDate, REGION);
	const kService = await hmac(kRegion, SERVICE);
	return hmac(kService, 'aws4_request');
}

export type R2Method = 'PUT' | 'GET' | 'HEAD';

/**
 * A URL good for exactly one method on one object, for `expiresInSeconds`.
 *
 * Only `host` is signed. Signing `content-type` as well would look stricter and
 * is worse in practice: browsers and CDNs normalise that header, so a mismatch
 * turns into a 403 the contributor cannot act on, and the declared type is
 * pinned in the upload ticket regardless. What actually matters — that the
 * object is the size it claims to be — is verified server-side at commit, from
 * R2's own metadata rather than from anything the client asserts.
 */
export async function presign(
	config: R2Config,
	options: {
		method: R2Method;
		key: string;
		expiresInSeconds: number;
		now?: Date;
	}
): Promise<string> {
	const endpoint = new URL(config.endpoint);
	const { amzDate, dateStamp } = amzDates(options.now ?? new Date());
	const scope = `${dateStamp}/${REGION}/${SERVICE}/aws4_request`;

	const canonicalUri = `/${uriEncode(config.bucket, true)}/${uriEncode(options.key, false)}`;

	const query: [string, string][] = [
		['X-Amz-Algorithm', ALGORITHM],
		['X-Amz-Credential', `${config.accessKeyId}/${scope}`],
		['X-Amz-Date', amzDate],
		['X-Amz-Expires', String(Math.max(1, Math.floor(options.expiresInSeconds)))],
		['X-Amz-SignedHeaders', 'host']
	];
	const canonicalQuery = query
		.map(([name, value]): [string, string] => [uriEncode(name, true), uriEncode(value, true)])
		.sort((a, b) => (a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0))
		.map(([name, value]) => `${name}=${value}`)
		.join('&');

	const canonicalRequest = [
		options.method,
		canonicalUri,
		canonicalQuery,
		`host:${endpoint.host}\n`,
		'host',
		'UNSIGNED-PAYLOAD'
	].join('\n');

	const stringToSign = [ALGORITHM, amzDate, scope, await sha256Hex(canonicalRequest)].join('\n');
	const signature = hex(await hmac(await signingKey(config, dateStamp), stringToSign));

	return `${endpoint.origin}${canonicalUri}?${canonicalQuery}&X-Amz-Signature=${signature}`;
}

export interface R2ObjectFacts {
	readonly byteSize: number;
	readonly contentType: string | null;
}

/**
 * What R2 says about an object, read back over a presigned HEAD.
 *
 * This is the only trustworthy source for the uploaded size — the client's
 * declared `byte_size` is a claim made before the bytes existed. Returns null
 * when the object is not there, which is the normal answer for "the upload
 * failed" and must not be an error.
 */
export async function headObject(config: R2Config, key: string): Promise<R2ObjectFacts | null> {
	const url = await presign(config, { method: 'HEAD', key, expiresInSeconds: 60 });
	const response = await fetch(url, { method: 'HEAD' });
	if (response.status === 404 || response.status === 403) return null;
	if (!response.ok) return null;

	const length = Number(response.headers.get('content-length') ?? '');
	if (!Number.isFinite(length) || length <= 0) return null;

	return { byteSize: length, contentType: response.headers.get('content-type') };
}
