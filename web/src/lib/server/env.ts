/**
 * Server-only configuration. Nothing in this file may be imported from a
 * `.svelte` component or from a `+page.ts` — `$lib/server` is a SvelteKit
 * enforced boundary and the build fails if that is attempted.
 *
 * Two sources, in order:
 *
 *   1. `platform.env` — Cloudflare Workers secrets and vars, in production.
 *   2. `$env/dynamic/private` — `.dev.vars` / process env, in `vite dev`.
 *
 * Reading `platform.env` first is what lets the same code run in `wrangler dev`
 * and at the edge without a build-time flag.
 *
 * ── Variables ─────────────────────────────────────────────────────────────
 *
 *   SUPABASE_URL            https://<ref>.supabase.co  (local: http://127.0.0.1:54321)
 *   SUPABASE_ANON_KEY       the anon key. NOT the service role key — see below.
 *   AV_SESSION_KEY          base64url, >= 32 bytes. Root secret for session
 *                           tokens, media tickets and media descriptors.
 *   R2_ACCOUNT_ID           Cloudflare account id
 *   R2_BUCKET               bucket name. Private. Never public.
 *   R2_ACCESS_KEY_ID        R2 S3 API credentials, server-only
 *   R2_SECRET_ACCESS_KEY
 *   R2_ENDPOINT             optional override; defaults to the account endpoint
 *
 * ── Why the anon key and never the service role key ───────────────────────
 *
 * 0002_rls.sql revokes everything from `anon` and then grants EXECUTE on
 * exactly three functions: `collection_preview`, `submit_contribution` and
 * `revoke_by_receipt`. That is the complete unauthenticated surface of the
 * database, and it is enforced by Postgres rather than by this app.
 *
 * The service role key bypasses RLS entirely. Putting it in an edge worker that
 * serves an unauthenticated link would mean one request-handling mistake stands
 * between a stranger and every message in every vault. The contributor path
 * needs none of it: the whole point of `submit_contribution` being SECURITY
 * DEFINER is that the contributor cannot hold the vault key.
 */

import { env as privateEnv } from '$env/dynamic/private';
import { b64urlDecode } from './crypto';

export interface ServerConfig {
	readonly supabaseUrl: string;
	readonly supabaseAnonKey: string;
	readonly sessionKey: Uint8Array;
	readonly r2: R2Config | null;
}

export interface R2Config {
	readonly endpoint: string;
	readonly bucket: string;
	readonly accessKeyId: string;
	readonly secretAccessKey: string;
}

/**
 * The `platform` SvelteKit hands a request handler. Typed structurally rather
 * than against `App.Platform` so this module does not depend on bindings being
 * declared in `app.d.ts` — the contributor path needs secrets, not bindings.
 */
export interface PlatformLike {
	env?: Record<string, unknown>;
}

export class ConfigError extends Error {
	constructor(name: string, detail: string) {
		super(`configuration: ${name} ${detail}`);
		this.name = 'ConfigError';
	}
}

function read(platform: PlatformLike | undefined, name: string): string | undefined {
	const fromPlatform = platform?.env?.[name];
	if (typeof fromPlatform === 'string' && fromPlatform.length > 0) return fromPlatform;
	const fromProcess = (privateEnv as Record<string, string | undefined>)[name];
	if (typeof fromProcess === 'string' && fromProcess.length > 0) return fromProcess;
	return undefined;
}

function require(platform: PlatformLike | undefined, name: string): string {
	const value = read(platform, name);
	if (value === undefined) throw new ConfigError(name, 'is not set');
	return value;
}

/**
 * Config is resolved per request. It is deliberately NOT cached in a module
 * variable: an isolate is reused across requests, and in `wrangler dev` a
 * secret can change under it. Resolution is a handful of property reads plus
 * one base64 decode, so caching would buy nothing measurable.
 */
export function serverConfig(platform: PlatformLike | undefined): ServerConfig {
	const rawKey = require(platform, 'AV_SESSION_KEY');
	let sessionKey: Uint8Array;
	try {
		sessionKey = b64urlDecode(rawKey);
	} catch {
		throw new ConfigError('AV_SESSION_KEY', 'is not valid base64url');
	}
	if (sessionKey.length < 32) {
		throw new ConfigError('AV_SESSION_KEY', 'must decode to at least 32 bytes');
	}

	return {
		supabaseUrl: require(platform, 'SUPABASE_URL').replace(/\/+$/, ''),
		supabaseAnonKey: require(platform, 'SUPABASE_ANON_KEY'),
		sessionKey,
		r2: r2Config(platform)
	};
}

/**
 * Null when R2 is not configured. Media is optional in the contributor flow —
 * "optionally attach a photo" (STRATEGY.md §4) — so a deployment without R2
 * must still be able to take text, and the media routes must 503 rather than
 * the whole app failing to boot.
 */
function r2Config(platform: PlatformLike | undefined): R2Config | null {
	const accountId = read(platform, 'R2_ACCOUNT_ID');
	const bucket = read(platform, 'R2_BUCKET');
	const accessKeyId = read(platform, 'R2_ACCESS_KEY_ID');
	const secretAccessKey = read(platform, 'R2_SECRET_ACCESS_KEY');
	const endpoint = read(platform, 'R2_ENDPOINT');

	if (!bucket || !accessKeyId || !secretAccessKey) return null;
	if (!endpoint && !accountId) return null;

	return {
		endpoint: (endpoint ?? `https://${accountId}.r2.cloudflarestorage.com`).replace(/\/+$/, ''),
		bucket,
		accessKeyId,
		secretAccessKey
	};
}
