/**
 * `open_for_export` rows → opened bodies, keyed by item id.
 *
 * Each row carries either a plaintext `body` (a message the reseal pass has not
 * reached yet — see `crypto/README.md`) or a `body_sealed` ciphertext with the
 * wrapped data key beside it. The sealed half opens through the envelope code
 * that is byte-identical to the worker's (`crypto/envelope.ts`,
 * `crypto/vault-keys.ts`), so there is exactly one envelope format in the
 * product.
 *
 * Every failure is `RevealUnavailable`, never a skipped row. A row that will
 * not open is a message the recipient cannot be shown, and a reveal that
 * quietly omits it is the failure this product must never have (source.ts,
 * rule 3).
 */

import { fromPgBytea } from '../crypto/envelope';
import type { KeyWrapper } from '../crypto/keywrapper';
import { VaultKeyService, type VaultKeyRow, type VaultKeyStore } from '../crypto/vault-keys';
import { RevealUnavailable, type OpenedBody } from './source';

/** One row of `public.open_for_export()` (0006), as PostgREST serialises it. */
export interface ExportRow {
	readonly item_id: string;
	readonly body: unknown;
	readonly body_sealed: string | null;
	readonly body_key_version: number | null;
	readonly wrapped_dek: string | null;
	readonly wrap_alg: string | null;
	readonly kms_key_id: string | null;
}

function isBody(value: unknown): value is OpenedBody {
	return (
		typeof value === 'object' &&
		value !== null &&
		typeof (value as OpenedBody).what_happened === 'string' &&
		typeof (value as OpenedBody).why_it_mattered === 'string'
	);
}

/**
 * The three audited decrypt paths return the key columns with every row, so
 * `VaultKeyService.dek()` never has to ask the store. This store exists to make
 * that a hard fact: reaching it is a bug, and it says so.
 */
const noStore: VaultKeyStore = {
	async material() {
		throw new Error('reveal: key material must come from the open_for_export row');
	},
	async provision() {
		throw new Error('reveal: never provisions keys');
	}
};

export interface OpenBodiesOptions {
	/** Built lazily: a vault with no sealed rows needs no KMS at all. */
	readonly wrapper: () => KeyWrapper;
	readonly vaultId: string;
}

export async function openBodies(
	rows: readonly ExportRow[],
	options: OpenBodiesOptions
): Promise<Map<string, OpenedBody>> {
	const out = new Map<string, OpenedBody>();
	let service: VaultKeyService | null = null;

	for (const row of rows) {
		if (row.body !== null && row.body !== undefined) {
			if (!isBody(row.body)) throw new RevealUnavailable('body_unopenable');
			out.set(row.item_id, {
				what_happened: row.body.what_happened,
				why_it_mattered: row.body.why_it_mattered
			});
			continue;
		}

		if (
			typeof row.body_sealed !== 'string' ||
			typeof row.body_key_version !== 'number' ||
			typeof row.wrapped_dek !== 'string' ||
			typeof row.wrap_alg !== 'string' ||
			typeof row.kms_key_id !== 'string'
		) {
			// Sealed with no live key beside it: the key was retired without a
			// reseal, or the row is malformed. Either way it cannot be shown.
			throw new RevealUnavailable('body_unopenable');
		}

		if (service === null) {
			let wrapper: KeyWrapper;
			try {
				wrapper = options.wrapper();
			} catch {
				throw new RevealUnavailable('no_key_wrapper');
			}
			service = new VaultKeyService(noStore, wrapper);
		}

		const keyRow: VaultKeyRow = {
			version: row.body_key_version,
			wrappedDek: fromPgBytea(row.wrapped_dek),
			wrapAlg: row.wrap_alg,
			kmsKeyId: row.kms_key_id,
			state: 'active'
		};

		try {
			const body = await service.open(
				options.vaultId,
				row.item_id,
				row.body_key_version,
				fromPgBytea(row.body_sealed),
				keyRow
			);
			out.set(row.item_id, body);
		} catch {
			// Wrong key, wrong AAD, a KMS that is not configured — the reason is
			// logged by the caller as a code, never with the row.
			throw new RevealUnavailable('body_unopenable');
		}
	}
	return out;
}
