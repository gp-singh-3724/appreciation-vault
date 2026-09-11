/**
 * The service-role transport for the two surfaces that legitimately need it:
 * the recipient's reveal / web vault (reads), and the media commit that runs
 * after a contribution is written (one RPC).
 *
 * ══════════════════════════════════════════════════════════════════════════
 *  READ `env.ts` FIRST. It says, correctly, that the service-role key
 *  bypasses RLS and that the contributor flow must never hold it. This module does not change that: `serverConfig()` still
 *  does not expose the key, and nothing under /c or /api/contribute reads
 *  tables through it. What it adds is the surface `$lib/server/crypto/README.md`
 *  already named as the consumer that would need one — "the read-only web
 *  vault for iPhone recipients, which has no local corpus and therefore has to
 *  open bodies server-side ... it will need its own authenticated surface".
 * ══════════════════════════════════════════════════════════════════════════
 *
 * ── The rules that keep the blast radius small ────────────────────────────
 *
 *  1. **RPC names are a closed union.** `ServiceRpcName` lists every function
 *     this transport may call. Widening it is a visible, reviewable act.
 *
 *  2. **Table reads are PROJECTIONS, and the projection never names a content
 *     column.** `readRows()` takes a column list; `assertNoContentColumns()`
 *     refuses `body`, `body_sealed`, `token_hash` and `receipt_token_hash` at
 *     call time, so the only way a message body leaves Postgres through this
 *     module is `open_for_export`, which is gated to `revealed_at is not null`
 *     and writes an `app.key_access_audit` row (0006).
 *
 *  3. **No writes to tables.** There is no insert, update or delete here, and
 *     there is no `.from()` to misuse. Writes go through SECURITY DEFINER
 *     functions that verify their own preconditions.
 *
 *  4. **Nothing here is logged but a name, a status and a SQLSTATE.** PostgREST
 *     puts row values into `message` and `details` on a constraint violation;
 *     neither is read.
 *
 *  5. **`$lib/server` is a SvelteKit-enforced boundary**, so this cannot reach
 *     a client bundle by accident.
 */

import { log } from '$lib/log';

export interface ServiceRoleConfig {
	readonly supabaseUrl: string;
	readonly serviceRoleKey: string;
}

/**
 * The only service-role functions this app calls. Each entry names the
 * migration that defines it, because the generated `Database` type does not yet
 * carry all of them (`make types` against the live stack does).
 */
export type ServiceRpcName =
	/** 0006 — revealed items plus the wrapped DEK beside each; audited. */
	| 'open_for_export'
	/** 0003 — the vault's people: names and locales, never anything they wrote. */
	| 'sync_people'
	/**
	 * 0010 §5 — a reveal secret to (collection, person, vault) ids for the
	 * reveal route. service_role only; 42501 for anything that is not a live
	 * reveal link, so the route is not an oracle. Never returns content.
	 */
	| 'resolve_recipient_link'
	/**
	 * 0008 §6 — promotes a `media_object` from `pending` to `uploaded` once the
	 * server has verified the object's bytes. service_role only, three
	 * arguments, no receipt; see `media/commit.ts`.
	 */
	| 'media_commit';

export class ServiceRoleError extends Error {
	override readonly name = 'ServiceRoleError';
	/** SQLSTATE or PostgREST code when one was given, else the HTTP status. */
	readonly code: string;
	readonly status: number;
	constructor(operation: string, status: number, code: string) {
		super(`${operation}: ${status} (${code})`);
		this.code = code;
		this.status = status;
	}

	/** PGRST202: the function does not exist on this deployment's schema. */
	get isMissingFunction(): boolean {
		return this.code === 'PGRST202';
	}

	/** 42501: the function verified its own precondition and refused. */
	get isForbidden(): boolean {
		return this.code === '42501' || this.status === 401 || this.status === 403;
	}
}

/** Nine seconds. A recipient is waiting on the other end of this. */
const TIMEOUT_MS = 9_000;

function headers(config: ServiceRoleConfig, extra: Record<string, string> = {}): HeadersInit {
	return {
		apikey: config.serviceRoleKey,
		authorization: `Bearer ${config.serviceRoleKey}`,
		accept: 'application/json',
		'accept-profile': 'public',
		'content-profile': 'public',
		...extra
	};
}

async function refuse(response: Response, operation: string): Promise<never> {
	let code = String(response.status);
	try {
		const parsed = JSON.parse(await response.text()) as { code?: unknown };
		if (typeof parsed.code === 'string' && parsed.code.length > 0) code = parsed.code;
	} catch {
		/* a non-JSON body from a proxy; the status is the code */
	}
	log('warn', 'service_role.refused', { operation, http_status: response.status, pg_code: code });
	throw new ServiceRoleError(operation, response.status, code);
}

async function send(
	config: ServiceRoleConfig,
	url: string,
	init: RequestInit,
	operation: string,
	fetchImpl: typeof fetch
): Promise<unknown> {
	const controller = new AbortController();
	const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);
	let response: Response;
	try {
		response = await fetchImpl(url, { ...init, signal: controller.signal });
	} catch {
		log('error', 'service_role.transport_failed', { operation });
		throw new ServiceRoleError(operation, 0, 'transport_failed');
	} finally {
		clearTimeout(timer);
	}
	if (!response.ok) await refuse(response, operation);
	const text = await response.text();
	if (text.length === 0) return null;
	try {
		return JSON.parse(text) as unknown;
	} catch {
		log('error', 'service_role.unparseable_response', { operation });
		throw new ServiceRoleError(operation, response.status, 'unparseable');
	}
}

/** A `public` RPC, as service_role. */
export function serviceRpc(
	config: ServiceRoleConfig,
	name: ServiceRpcName,
	args: Record<string, unknown>,
	fetchImpl: typeof fetch = fetch
): Promise<unknown> {
	return send(
		config,
		`${config.supabaseUrl}/rest/v1/rpc/${name}`,
		{
			method: 'POST',
			headers: headers(config, { 'content-type': 'application/json' }),
			body: JSON.stringify(args)
		},
		`rpc.${name}`,
		fetchImpl
	);
}

/**
 * Columns that carry a message or a secret. A projection naming any of these is
 * refused before a request is built — rule 2 above, enforced rather than
 * remembered.
 */
const CONTENT_COLUMNS: ReadonlySet<string> = new Set([
	'body',
	'body_sealed',
	'token_hash',
	'receipt_token_hash',
	'wrapped_dek',
	'wrapped_object_key'
]);

export function assertNoContentColumns(columns: readonly string[]): void {
	for (const column of columns) {
		const bare = column.split(':').pop() ?? column;
		if (CONTENT_COLUMNS.has(bare.trim())) {
			throw new Error(`service_role projection must not include ${bare}`);
		}
	}
}

/**
 * A read-only projection of one table, as service_role.
 *
 * `filters` are PostgREST query parameters already in their operator form
 * (`{ vault_id: 'eq.<uuid>' }`); values are encoded here. The column list is
 * checked against `CONTENT_COLUMNS` on every call.
 */
export function readRows<T>(
	config: ServiceRoleConfig,
	table: string,
	columns: readonly string[],
	filters: Record<string, string>,
	options: { order?: string; limit?: number } = {},
	fetchImpl: typeof fetch = fetch
): Promise<T[]> {
	assertNoContentColumns(columns);
	const query = new URLSearchParams();
	query.set('select', columns.join(','));
	for (const [key, value] of Object.entries(filters)) query.set(key, value);
	if (options.order) query.set('order', options.order);
	query.set('limit', String(options.limit ?? 2000));
	return send(
		config,
		`${config.supabaseUrl}/rest/v1/${table}?${query.toString()}`,
		{ method: 'GET', headers: headers(config) },
		`read.${table}`,
		fetchImpl
	) as Promise<T[]>;
}
