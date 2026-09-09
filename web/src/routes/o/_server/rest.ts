/**
 * PostgREST transport for the organizer surface.
 *
 * Everything goes out as the signed-in user, on the anon key plus their own
 * access token, so RLS (0002) and the column GRANTs are the enforcement — this
 * file adds none of its own and must never be handed a service-role key
 * (TECH.md §6). The worker owns the only service-role credential in the system.
 *
 * TECH.md §6, again: no message content in logs, ever. Nothing here logs a
 * request body or a response body. Errors carry a status and a PostgREST error
 * code and nothing else; `item.body` travels through this module constantly and
 * a single `console.log(json)` while debugging would put a stranger's message
 * about their dead mother into a log file forever.
 */
import type { SupabaseConfig } from './config';
import { log } from '$lib/log';

export class RestError extends Error {
	constructor(
		readonly status: number,
		/** PostgREST's own code, e.g. '42501' (RLS refusal) or 'PGRST202' (no such function). */
		readonly code: string | null,
		readonly operation: string
	) {
		super(`${operation}: ${status}${code ? ` (${code})` : ''}`);
		this.name = 'RestError';
	}

	/** The database refused it: not the organizer, or a policy said no. */
	get isForbidden(): boolean {
		return this.status === 401 || this.status === 403 || this.code === '42501';
	}

	/** An RPC this deployment's schema does not have yet. */
	get isMissingFunction(): boolean {
		return this.code === 'PGRST202';
	}

	/** A guarded state transition refused — 0003/0004 raise these with errcode 22023. */
	get isIllegalTransition(): boolean {
		return this.code === '22023';
	}
}

export interface RestContext {
	readonly config: SupabaseConfig;
	readonly accessToken: string;
	readonly fetch: typeof fetch;
}

function headers(context: RestContext, extra: Record<string, string> = {}): HeadersInit {
	return {
		apikey: context.config.anonKey,
		authorization: `Bearer ${context.accessToken}`,
		accept: 'application/json',
		'accept-profile': 'public',
		'content-profile': 'public',
		...extra
	};
}

async function fail(response: Response, operation: string): Promise<never> {
	let code: string | null = null;
	try {
		const body = (await response.json()) as { code?: string };
		code = typeof body.code === 'string' ? body.code : null;
	} catch {
		code = null;
	}
	// Status and code only. Never the message, which PostgREST populates with
	// row values on a constraint violation.
	log('warn', 'organizer_rest_error', { operation, status: response.status, code: code ?? '' });
	throw new RestError(response.status, code, operation);
}

/** GET against a table or view. `query` is a raw PostgREST query string, already encoded. */
export async function select<T>(
	context: RestContext,
	table: string,
	query: string,
	operation: string
): Promise<T[]> {
	const response = await context.fetch(`${context.config.url}/rest/v1/${table}?${query}`, {
		method: 'GET',
		headers: headers(context)
	});
	if (!response.ok) await fail(response, operation);
	return (await response.json()) as T[];
}

/**
 * INSERT, returning nothing.
 *
 * `Prefer: return=minimal` is not a preference here, it is required, and the
 * reason is subtle enough to be worth writing down.
 *
 * `INSERT ... RETURNING` makes PostgreSQL apply the table's SELECT policies to
 * the new row as well as its WITH CHECK. `person_select` and `vault_select_owner`
 * (0002) both resolve through `app.current_person_id()`, which is STABLE and so
 * reads the snapshot from the START of the statement — it cannot see the person
 * row the same statement is inserting. So an insert that is perfectly legal
 * fails with 42501 "new row violates row-level security policy" purely because
 * something asked for the row back.
 *
 * Verified against the local Supabase stack: the same insert succeeds with
 * `return=minimal` and fails with `return=representation`. Every caller here
 * generates its own uuid (`id` is in the INSERT grant), so nothing needs the
 * representation anyway.
 */
export async function insert(
	context: RestContext,
	table: string,
	row: Record<string, unknown>,
	operation: string
): Promise<void> {
	const response = await context.fetch(`${context.config.url}/rest/v1/${table}`, {
		method: 'POST',
		headers: headers(context, {
			'content-type': 'application/json',
			prefer: 'return=minimal'
		}),
		body: JSON.stringify(row)
	});
	if (!response.ok) await fail(response, operation);
}

/** PATCH. `query` selects the rows; RLS decides whether the update is allowed. */
export async function update(
	context: RestContext,
	table: string,
	query: string,
	patch: Record<string, unknown>,
	operation: string
): Promise<void> {
	const response = await context.fetch(`${context.config.url}/rest/v1/${table}?${query}`, {
		method: 'PATCH',
		headers: headers(context, { 'content-type': 'application/json', prefer: 'return=minimal' }),
		body: JSON.stringify(patch)
	});
	if (!response.ok) await fail(response, operation);
}

/** A `public` RPC. Everything the organizer writes that is not a plain column goes through one. */
export async function rpc<T>(
	context: RestContext,
	name: string,
	args: Record<string, unknown>,
	operation: string
): Promise<T> {
	const response = await context.fetch(`${context.config.url}/rest/v1/rpc/${name}`, {
		method: 'POST',
		headers: headers(context, { 'content-type': 'application/json' }),
		body: JSON.stringify(args)
	});
	if (!response.ok) await fail(response, operation);
	if (response.status === 204) return undefined as T;
	const text = await response.text();
	return (text ? JSON.parse(text) : undefined) as T;
}
