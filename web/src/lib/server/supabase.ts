/**
 * The only place this app talks to Postgres, and it does so through exactly the
 * three functions `0002_rls.sql` grants to `anon`:
 *
 *   public.collection_preview(text)
 *   public.submit_contribution(...)
 *   public.revoke_by_receipt(text)
 *
 * There is no table access here and there cannot be — `anon` holds no privilege
 * on `item`, `person`, `vault`, `collection` or `collection_link`, and
 * `auto_expose_new_tables = false` in `config.toml` means a table added later
 * does not quietly become reachable. If this file is ever the reason a fourth
 * function is called, that function has to be granted in a migration first,
 * which is the review gate working as intended.
 *
 * Typed against the generated `Database`, so a renamed parameter or a changed
 * return type is a `svelte-check` failure rather than a 404 on a birthday.
 */

import type { Database } from '$lib/db/database.types';
import { ApiError } from './http';
import { log } from '$lib/log';
import type { ServerConfig } from './env';

type Functions = Database['public']['Functions'];

/** The three, and only the three. Widening this type is a deliberate act. */
export type AnonRpc = 'collection_preview' | 'submit_contribution' | 'revoke_by_receipt';

/**
 * PostgREST's error body. `message`, `details` and `hint` are read but NEVER
 * logged and NEVER returned: a constraint violation on `item` can quote the row
 * that violated it, and that row is a message body (TECH.md §6).
 */
interface PostgrestError {
	code?: string;
	message?: string;
}

/** Nine seconds. Cloudflare's own limit is higher, but a contributor is waiting. */
const TIMEOUT_MS = 9_000;

/**
 * SQLSTATE → API error, and the mapping is the security-relevant part.
 *
 * `42501` is raised identically by `app.resolve_link()` for "no such link",
 * "revoked", "expired" and "full" — see the comment on that function. This
 * collapses all four into one `link_unavailable`, so the API surface does not
 * reintroduce the oracle the SQL was careful to avoid.
 */
function translate(status: number, error: PostgrestError): ApiError {
	switch (error.code) {
		case '42501':
			return new ApiError('link_unavailable');
		case '53400':
			// `app.resolve_link()`'s per-link burst cap. The window there is one
			// minute, so that is the honest retry hint.
			return new ApiError('too_many_requests', 60);
		case '22023':
			return new ApiError('rejected');
		default:
			return new ApiError(status >= 400 && status < 500 ? 'rejected' : 'server_error');
	}
}

export async function rpc<Name extends AnonRpc>(
	config: ServerConfig,
	name: Name,
	args: Functions[Name]['Args']
): Promise<Functions[Name]['Returns']> {
	const controller = new AbortController();
	const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);

	let response: Response;
	try {
		response = await fetch(`${config.supabaseUrl}/rest/v1/rpc/${name}`, {
			method: 'POST',
			headers: {
				apikey: config.supabaseAnonKey,
				authorization: `Bearer ${config.supabaseAnonKey}`,
				'content-type': 'application/json',
				// Single JSON object rather than a one-element array.
				accept: 'application/json',
				// PostgREST caches the schema; nothing here depends on a warm cache.
				'accept-profile': 'public',
				'content-profile': 'public'
			},
			body: JSON.stringify(args),
			signal: controller.signal
		});
	} catch {
		// Timeout or transport failure. Never surfaces the URL or the args.
		log('error', 'rpc.transport_failed', { rpc: name });
		throw new ApiError('server_error');
	} finally {
		clearTimeout(timer);
	}

	const text = await response.text();

	if (!response.ok) {
		let parsed: PostgrestError = {};
		try {
			parsed = JSON.parse(text) as PostgrestError;
		} catch {
			/* a non-JSON body from a proxy; treated as unknown */
		}
		// `pg_code` only. Never `message`.
		log('warn', 'rpc.rejected', {
			rpc: name,
			http_status: response.status,
			pg_code: parsed.code ?? null
		});
		throw translate(response.status, parsed);
	}

	if (text.length === 0) return null as Functions[Name]['Returns'];

	try {
		return JSON.parse(text) as Functions[Name]['Returns'];
	} catch {
		log('error', 'rpc.unparseable_response', { rpc: name });
		throw new ApiError('server_error');
	}
}
