import type { RequestHandler } from './$types';
import { error } from '@sveltejs/kit';
import { requireOrganizer } from '../../../_server/guard';
import { rpc, select } from '../../../_server/rest';
import { log } from '$lib/log';

/**
 * "Export everything, any time, no account needed to keep it." — STRATEGY.md §4
 *
 * This lives under /o/account because it is part of the same promise as the
 * rest of this directory: a vault you cannot take with you is not yours, and a
 * backup only we hold is only as durable as we are (TECH.md C3). Recovery gets
 * you back into an account; this is the copy that needs no account at all.
 *
 * It is `export_vault(uuid)` from 0003, called as the signed-in owner. That
 * function is SECURITY INVOKER, so it exports exactly what the caller may read
 * and nothing more — the RLS of 0002 is the enforcement, and this endpoint adds
 * no filtering of its own.
 *
 * ── The sealed half, and why this file says so out loud ─────────────────────
 *
 * 0006 moved message bodies behind an envelope. `vault_key_apply_reseal` sets
 * `item.body` to null and fills `item.body_sealed`, and `export_vault` is built
 * on `sync_pull`, whose item projection is an explicit column list carrying
 * `body, body_sealed, body_key_version`. So once a vault has been resealed this
 * download contains a null body and a raw ciphertext blob for every resealed
 * message. It is still the owner's data, and it is still worth having — but it
 * is not, on its own, readable.
 *
 * 0006 provides `public.open_for_export(actor, vault, ref, limit)` for exactly
 * this path. It returns the wrapped DEK beside each row and writes an
 * `app.key_access_audit` row, because a full-vault decrypt is the highest-volume
 * privileged decrypt in the product and the one most worth being able to
 * account for afterwards.
 *
 * THIS ROUTE CANNOT CALL IT, and that is not an oversight. Every function in
 * 0006 is revoked from `anon` and `authenticated` and granted to `service_role`
 * alone, and this app holds the anon key and must never hold a service-role key
 * — `o/_server/config.ts` forbids it and `$lib/server/crypto/README.md` explains
 * why in full: "one request-handling mistake stands between a stranger and every
 * message in every vault." Handing the web app that credential to make an export
 * prettier would be a far worse trade than the one made here.
 *
 * INTEGRATION POINT. Opening these bodies needs an authenticated surface that
 * legitimately holds the service-role credential — the worker, or a route with
 * its own secret — calling `open_for_export()` and then the envelope code that
 * is already written and already byte-identical to the worker's copy:
 * `$lib/server/crypto/vault-keys.ts` and `$lib/server/crypto/envelope.ts`. When
 * that lands, this route hands the audit reference through as `p_request_ref`
 * and the `key_access_audit` row is written by `open_for_export` itself.
 *
 * Until then this route decrypts nothing, and therefore writes no key-access
 * audit row — there is no key access to audit. What it must NOT do is promise a
 * file that opens with no account and then quietly hand over one that does not.
 * So it counts the sealed bodies and says so, in the file and on the page that
 * links to it. An honest incomplete export beats a silent one.
 *
 * ── This is the one response in the organizer surface that IS the messages ──
 *
 * Three rules follow, and none of them is optional:
 *
 *   1. Nothing here logs the body. Not the payload, not its size in a way that
 *      leaks, not an excerpt in an error. The log lines below carry a boolean
 *      and a count of items that could not be read — never a body, never a key.
 *   2. `no-store`, and the /o layout already sets it — repeated here because
 *      this is a `+server.ts` and the layout's `setHeaders` does not reach it.
 *   3. The filename carries a date and nothing else. Never a recipient's name,
 *      never an occasion: a file called `appreciation-vault-priya-funeral.json`
 *      in a Downloads folder is a disclosure, and filenames leak into backup
 *      indexes, sync clients and screen shares.
 */

/** The only shape of the export payload this route needs to look at. */
interface ExportPayload {
	items?: ReadonlyArray<{ body?: unknown; body_sealed?: unknown }>;
}

/**
 * How many item bodies came back sealed rather than readable.
 *
 * The test is the one 0006 actually produces: `body` null AND `body_sealed`
 * present. A body that is simply absent for some other reason is not counted as
 * sealed, because telling somebody their file is encrypted when it is merely
 * empty is its own kind of dishonesty.
 */
function countSealedBodies(payload: unknown): number {
	const items = (payload as ExportPayload | null)?.items;
	if (!Array.isArray(items)) return 0;
	return items.filter(
		(item) =>
			item !== null &&
			typeof item === 'object' &&
			(item.body === null || item.body === undefined) &&
			item.body_sealed !== null &&
			item.body_sealed !== undefined
	).length;
}

export const GET: RequestHandler = async (event) => {
	const { context } = await requireOrganizer(event);

	// `export_vault` takes the vault id, and the owner's own vault is the only
	// row `vault_select_owner` (0002) returns — so this is both the lookup and
	// the authorisation.
	const vaults = await select<{ id: string }>(
		context,
		'vault',
		'select=id&limit=1',
		'export.vault'
	);
	const vaultId = vaults[0]?.id;
	if (!vaultId) {
		log('warn', 'export_no_vault', { ok: false });
		error(404, 'There is no vault on this account yet.');
	}

	const payload = await rpc<unknown>(
		context,
		'export_vault',
		{ p_vault_id: vaultId },
		'export.run'
	);

	const sealed = countSealedBodies(payload);

	// A count and a boolean. No body, no key, no ciphertext, no vault id.
	log('info', 'export_downloaded', { ok: true, sealed_bodies: sealed });

	// The note travels INSIDE the file, because the file is the artefact that
	// outlives this page, this session and possibly us. Somebody opening it in
	// five years should not have to guess why a body is null.
	const body =
		sealed === 0
			? payload
			: {
					...(payload as Record<string, unknown>),
					sealed_bodies: {
						count: sealed,
						note:
							'These messages are encrypted where they are stored, with keys held by ' +
							'Appreciation Vault. Their text is in `body_sealed` as ciphertext and ' +
							'`body` is null. This file alone is not enough to read them — that needs ' +
							'the key, which means it needs us. Everything else in this file, ' +
							'including every other message, is readable exactly as it stands.'
					}
				};

	// Date only. See rule 3 above.
	const day = new Date().toISOString().slice(0, 10);

	return new Response(JSON.stringify(body, null, 2), {
		headers: {
			'content-type': 'application/json; charset=utf-8',
			'content-disposition': `attachment; filename="appreciation-vault-${day}.json"`,
			'cache-control': 'no-store, private',
			'referrer-policy': 'no-referrer',
			'x-robots-tag': 'noindex, nofollow, noarchive'
		}
	});
};
