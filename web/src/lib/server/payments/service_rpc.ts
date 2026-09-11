/**
 * The service-role client. One function, and only one.
 *
 * ══════════════════════════════════════════════════════════════════════════
 *  READ `$lib/server/env.ts` FIRST. It says, correctly:
 *
 *   "The service role key bypasses RLS entirely. Putting it in an edge worker
 *    that serves an unauthenticated link would mean one request-handling
 *    mistake stands between a stranger and every message in every vault."
 *
 *  This file introduces that key into the web app anyway, so it owes an
 *  argument.
 * ══════════════════════════════════════════════════════════════════════════
 *
 * The argument is that there is no alternative that is not worse, and that the
 * blast radius can be made structurally small.
 *
 * `public.mark_collection_paid` is service_role ONLY, and must stay that way —
 * `0005_create_collection_and_payment_acl.sql` revoked it from PUBLIC after it
 * was found executable by anyone holding the publishable key, which made the
 * entire payment gate bypassable with one RPC call. So a verified webhook has
 * to arrive as service_role. A webhook has no session to authenticate: that is
 * precisely why its ACL was the real vulnerability and `schedule_reveal`'s was
 * only hygiene.
 *
 * ── How the blast radius is kept small ────────────────────────────────────
 *
 *  1. **One RPC, at the type level.** `ServiceRoleRpc` is a union of exactly
 *     one string, and the argument type is the generated `Database` type for
 *     that function. Widening it is a visible, reviewable act — the same
 *     discipline `supabase.ts` applies to the three anon functions.
 *
 *  2. **No table access, ever.** This client posts to `/rest/v1/rpc/<name>`
 *     and nothing else. There is no `.from()` here to misuse.
 *
 *  3. **Reachable from two routes only**, both of which have already verified
 *     an HMAC over the raw body before this module is imported into the call
 *     path.
 *
 *  4. **The key is read here, not in `serverConfig`.** `env.ts` deliberately
 *     does not expose it, and it stays that way: nothing else in the app can
 *     obtain it by asking for the config object.
 *
 *  5. **`$lib/server` is a SvelteKit-enforced boundary.** A `.svelte` file or a
 *     universal `+page.ts` that imports this fails the build. The key cannot
 *     reach the browser by accident; it would take a deliberate copy into a
 *     response body.
 *
 * Since this was written a second, read-side service-role transport exists at
 * `$lib/server/service_role.ts`, for the recipient's reveal / web vault and the
 * post-write media commit. It keeps the same discipline (a closed union of RPC
 * names, no content column in any projection) and its own header says why it
 * exists. The two are deliberately separate files: this one stays one RPC long.
 *
 * The alternative — putting the webhook endpoint in the Cloudflare worker,
 * which already holds the key — was considered and is a legitimate future move.
 * It is not obviously better: the worker's fetch surface is an admin surface
 * guarded by a bearer token, and giving it a second public, unauthenticated
 * entry point spreads the same risk rather than removing it. If it moves, it
 * moves as one file; `webhook.ts` and both adapters are framework-free and
 * already imported by `worker/src/payments/`.
 */

import type { Database } from '$lib/db/database.types';

type Functions = Database['public']['Functions'];

/** The union is one long. That is the point. */
export type ServiceRoleRpc = 'mark_collection_paid';

export interface ServiceRoleConfig {
	readonly supabaseUrl: string;
	readonly serviceRoleKey: string;
}

export class ServiceRpcError extends Error {
	override readonly name = 'ServiceRpcError';
	/** SQLSTATE or an HTTP status. Never a PostgREST `message`, `details` or `hint`. */
	readonly code: string;
	constructor(code: string) {
		super(`service rpc failed: ${code}`);
		this.code = code;
	}
}

/** Nine seconds. A provider's own webhook timeout is typically ten. */
const TIMEOUT_MS = 9_000;

export async function serviceRpc<Name extends ServiceRoleRpc>(
	config: ServiceRoleConfig,
	name: Name,
	args: Functions[Name]['Args']
): Promise<void> {
	const controller = new AbortController();
	const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);

	let response: Response;
	try {
		response = await fetch(`${config.supabaseUrl}/rest/v1/rpc/${name}`, {
			method: 'POST',
			headers: {
				apikey: config.serviceRoleKey,
				authorization: `Bearer ${config.serviceRoleKey}`,
				'content-type': 'application/json',
				accept: 'application/json',
				'content-profile': 'public',
				// The function returns void; asking for no representation keeps the
				// response body empty and gives nothing to accidentally log.
				prefer: 'return=minimal'
			},
			body: JSON.stringify(args),
			signal: controller.signal
		});
	} catch {
		throw new ServiceRpcError('transport_failed');
	} finally {
		clearTimeout(timer);
	}

	if (response.ok) return;

	// `code` only. A constraint violation on `collection` can quote the row.
	let code = String(response.status);
	try {
		const parsed = JSON.parse(await response.text()) as { code?: unknown };
		if (typeof parsed.code === 'string' && parsed.code.length > 0) code = parsed.code;
	} catch {
		/* a non-JSON body from a proxy; the status is the code */
	}
	throw new ServiceRpcError(code);
}

/**
 * `mark_collection_paid` is a guarded transition (`and paid is false`), so this
 * is safe to call for an event that has already been applied — it succeeds
 * having done nothing, which is TECH.md §7.1 rule 1 exactly.
 *
 * `p_amount_minor` is an integer count of minor units and `p_currency` is
 * `^[A-Z]{3}$`; both are enforced by `money.ts` before a `Money` can exist and
 * again by check constraints in `0001_schema.sql`.
 */
export function markCollectionPaid(
	config: ServiceRoleConfig,
	command: {
		readonly collectionId: string;
		readonly provider: string;
		readonly providerRef: string;
		readonly currency: string;
		readonly amountMinor: number;
	}
): Promise<void> {
	return serviceRpc(config, 'mark_collection_paid', {
		p_collection_id: command.collectionId,
		p_provider: command.provider,
		p_payment_ref: command.providerRef,
		p_currency: command.currency,
		p_amount_minor: command.amountMinor
	});
}
