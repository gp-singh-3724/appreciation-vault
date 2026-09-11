/**
 * The deployment-facing edge of Door B's reseal: turns a request's `platform`
 * into the `JoinResealPort` that `join.ts` runs on. Same shape, same name and
 * same reasons as `reveal/deps.server.ts` — this is the only file under
 * `recovery/` that reads configuration, so `join.ts` and `reseal.ts` stay
 * testable with `node --test` and fakes.
 *
 * ── WHY THE SERVICE ROLE IS INVOLVED AT ALL ────────────────────────────────
 *
 * `service_role.ts` rule 1: the RPC names are a closed union, and widening it
 * is a visible, reviewable act. Two names are added for this:
 *
 *   claim_join_bodies    the bodies of the collection a reveal secret names,
 *                        with the SOURCE vault's key material beside each —
 *                        the `open_for_export` row shape. Gated in SQL on the
 *                        secret exactly as `resolve_recipient_link` is, so the
 *                        link is the authority and the function is an oracle
 *                        for nothing else, and audited into
 *                        `app.key_access_audit` on the way through.
 *   vault_key_material   0006. The DESTINATION vault's ACTIVE wrapped DEK, so
 *                        the resealed bodies are sealed under the key the
 *                        destination vault actually uses. service_role-only
 *                        since 0006 and deliberately not granted wider here.
 *
 * The vault id handed to `vault_key_material` NEVER comes from a form. It is
 * the `to_vault_id` that `claim_join_preview` returned, and that function runs
 * as the signed-in caller, so it can only ever name the caller's own vault.
 * That sentence is the entire reason this is safe; if it ever stops being true,
 * this port is a read-any-vault-key primitive.
 *
 * ── NULL IS A REAL ANSWER ──────────────────────────────────────────────────
 *
 * No service-role key, or no key wrapper, means this deployment cannot reseal.
 * `join.ts` turns that into `unavailable` with NOTHING MOVED, never into a
 * partial join. It is also the ordinary state of a local stack, and it does not
 * stop a join: nothing seals on ingest, so the port is not reached at all.
 */

import { log } from '$lib/log';
import { selectKeyWrapper, type CryptoEnv, type KeyWrapper } from '../crypto/keywrapper';
import type { PlatformLike } from '../env';
import { serviceRpc } from '../service_role';
import { readPrivate as read, serviceRoleConfigFor } from '../service_role.server';
import type { JoinResealPort } from './join';
import type { DestinationKey, JoinBodyRow } from './reseal';
import type { ClaimPresented } from './store';

function cryptoEnv(platform: PlatformLike | undefined): CryptoEnv {
	return {
		APP_ENV: read(platform, 'APP_ENV'),
		DEV_KEY_WRAPPER_ROOT: read(platform, 'DEV_KEY_WRAPPER_ROOT'),
		KMS_KEY_ID: read(platform, 'KMS_KEY_ID'),
		KMS_REGION: read(platform, 'KMS_REGION')
	};
}

/** One row of `public.vault_key_material()`, as PostgREST serialises it. */
interface KeyMaterialRow {
	version?: number;
	wrapped_dek?: string;
	wrap_alg?: string;
	kms_key_id?: string;
	state?: string;
}

/** `null` when this deployment holds no service-role key. */
export function joinResealPort(
	platform: PlatformLike | undefined,
	fetchImpl: typeof fetch = fetch
): JoinResealPort | null {
	const service = serviceRoleConfigFor(platform);
	if (service === null) {
		log('warn', 'vault_join.unconfigured', { missing: 'SUPABASE_SERVICE_ROLE_KEY' });
		return null;
	}
	const env = cryptoEnv(platform);

	return {
		async bodies(
			presented: ClaimPresented,
			toVaultId: string
		): Promise<{ rows: JoinBodyRow[]; destinationKey: DestinationKey | null }> {
			const token = presented.kind === 'reveal' ? presented.secret : presented.code;
			/*
			 * `p_to_vault_id` is the destination, and in SQL it is what names the
			 * ACTING PERSON on the `key_access_audit` row — the audit records who
			 * this call was made for, not just that a service role made it
			 * (CLAIM-JOIN-CONTRACT.md). It is the `to_vault_id`
			 * `claim_join_preview` returned and nothing else; see the header.
			 */
			const rows = (await serviceRpc(
				service,
				'claim_join_bodies',
				{ p_reveal_token: token, p_to_vault_id: toVaultId },
				fetchImpl
			)) as JoinBodyRow[] | null;

			const material = (await serviceRpc(
				service,
				'vault_key_material',
				{ p_vault_id: toVaultId },
				fetchImpl
			)) as KeyMaterialRow[] | null;

			// `vault_key_material` returns at most the active row and the retiring
			// one; a reseal may only ever write the ACTIVE version, so anything
			// else is ignored rather than picked by position.
			const active = (material ?? []).find((row) => row.state === 'active') ?? null;
			const destinationKey: DestinationKey | null =
				active &&
				typeof active.version === 'number' &&
				typeof active.wrapped_dek === 'string' &&
				typeof active.wrap_alg === 'string' &&
				typeof active.kms_key_id === 'string'
					? {
							version: active.version,
							wrapped_dek: active.wrapped_dek,
							wrap_alg: active.wrap_alg,
							kms_key_id: active.kms_key_id
						}
					: null;

			return { rows: rows ?? [], destinationKey };
		},
		wrapper(): KeyWrapper {
			return selectKeyWrapper(env);
		}
	};
}
